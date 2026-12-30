package io.github.openshooter3.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.view.InputDevice
import io.github.openshooter3.dfu.DfuResponseAssembler
import io.github.openshooter3.logging.AppLogger
import io.github.openshooter3.dfu.HidDfuProtocol
import io.github.openshooter3.dfu.UfwImage
import io.github.openshooter3.driver.ControllerCapabilities
import io.github.openshooter3.driver.ControllerDriver
import io.github.openshooter3.driver.ControllerRegistry
import io.github.openshooter3.driver.DriverMatchConfidence
import io.github.openshooter3.driver.DriverUsbHint
import io.github.openshooter3.driver.FantechShooter3Driver
import io.github.openshooter3.protocol.ControllerProfile
import io.github.openshooter3.protocol.GamepadInputState
import io.github.openshooter3.protocol.HidCommands
import io.github.openshooter3.protocol.HidConstants
import io.github.openshooter3.protocol.HidResponse
import io.github.openshooter3.protocol.ProfileCodec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class ConnectionState {
    DISCONNECTED,
    PERMISSION_REQUIRED,
    CONNECTED_GAMEPAD_OTHER_MODE,
    CONNECTED_CONFIG,
    CONNECTED_UDISK_DFU
}

data class UsbDeviceSummary(
    val deviceId: Int,
    val vendorId: Int,
    val productId: Int,
    val productName: String,
    val interfaceSummary: String,
    val isConfigMode: Boolean,
    val hasPermission: Boolean
) {
    val vidPidHex: String
        get() = "0x%04X:0x%04X".format(vendorId, productId)
}

data class InputDeviceSummary(
    val id: Int,
    val name: String,
    val vendorId: Int,
    val productId: Int
)

data class ControllerSessionState(
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val activeDriverId: String = FantechShooter3Driver.id,
    val capabilities: ControllerCapabilities = FantechShooter3Driver.capabilities,
    val deviceName: String = "No Controller Detected",
    val firmwareVersion: String = "--",
    val activeProfileIndex: Int = 1,
    val profile: ControllerProfile = ControllerProfile(),
    val inputState: GamepadInputState = GamepadInputState(),
    val calibrationStatus: HidResponse.CalibrationStatus? = null,
    val dfuProgress: Int? = null,
    val detectedUsbDevices: List<UsbDeviceSummary> = emptyList(),
    val detectedInputDevices: List<InputDeviceSummary> = emptyList(),
    val diagnosticsLog: String = "",
    val statusLog: String = "Connect a controller via USB-OTG"
)

class UsbControllerManager(private val context: Context) {
    companion object {
        private const val ACTION_USB_PERMISSION = "io.github.openshooter3.USB_PERMISSION"
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(ControllerSessionState())
    val state: StateFlow<ControllerSessionState> = _state.asStateFlow()

    private var connection: UsbDeviceConnection? = null
    private var claimedInterfaces = mutableListOf<UsbInterface>()
    private var configInterface: UsbInterface? = null
    private var configInEp: UsbEndpoint? = null
    private var configOutEp: UsbEndpoint? = null
    private var gamepadInEp: UsbEndpoint? = null
    private var currentDevice: UsbDevice? = null
    private var activeDriver: ControllerDriver? = null

    private var configReaderJob: Job? = null
    private var gamepadReaderJob: Job? = null
    private var heartbeatJob: Job? = null
    @Volatile
    private var testModeActive: Boolean = false

    private val profileBuffer = ByteArray(HidConstants.PROFILE_LENGTH)

    // Serializes profile writes so chunk ACKs can't be stolen by a concurrent save.
    private val profileWriteMutex = Mutex()
    @Volatile
    private var pendingConfigAck: CompletableDeferred<HidResponse.Ack>? = null

    // Index currently being loaded from the controller, if any. Loads are
    // sequential and ACK-gated (one chunk in flight at a time, previous load
    // job cancelled), so chunks are matched by offset, not by the echoed
    // profile index — firmware does not reliably echo the requested slot.
    @Volatile
    private var loadRequestedIndex: Int? = null
    private var loadJob: Job? = null
    @Volatile
    private var pendingChunkWaiter: CompletableDeferred<HidResponse.ProfileChunk>? = null
    @Volatile
    private var pendingChunkOffset: Int? = null
    @Volatile
    private var lastLoadedProfileIndex: Int = 1
    @Volatile
    private var hasLoadedProfile: Boolean = false
    @Volatile
    private var saveInProgress: Boolean = false
    @Volatile
    private var deviceInfoWaiter: CompletableDeferred<HidResponse.DeviceInfo>? = null

    // Host-side slots 1-4 keyed by device ID (desktop model: firmware has a
    // single working profile, so slots are mirrored on the host and the
    // selected one is materialized into the device on switch).
    private val slotStore = ProfileSlotStore(context)
    @Volatile
    private var deviceIdForSlots: String = "default"
    @Volatile
    private var dfuResponseWaiter: ((ByteArray) -> Unit)? = null
    private val dfuAssembler = DfuResponseAssembler()

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val dev = getParcelableDevice(intent)
                    if (granted && dev != null) {
                        openDevice(dev)
                    } else {
                        updateState { copy(statusLog = "USB permission denied for ${dev?.productName ?: "device"}") }
                        refreshDeviceLists()
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> scanAndConnect()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val dev = getParcelableDevice(intent)
                    if (dev?.deviceId == currentDevice?.deviceId) {
                        disconnect()
                    }
                    refreshDeviceLists()
                }
            }
        }
    }

    fun register() {
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // RECEIVER_EXPORTED is required for system USB broadcasts on Android 13/14+
            context.registerReceiver(usbReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(usbReceiver, filter)
        }
        scanAndConnect()
    }

    fun unregister() {
        runCatching { context.unregisterReceiver(usbReceiver) }
        disconnect()
    }

    fun refreshDeviceLists() {
        val usbSummaries = usbManager.deviceList.values.map { dev ->
            val ifDesc = (0 until dev.interfaceCount).joinToString(", ") { i ->
                val intf = dev.getInterface(i)
                "IF$i(cls=${intf.interfaceClass},sub=${intf.interfaceSubclass},ep=${intf.endpointCount})"
            }
            UsbDeviceSummary(
                deviceId = dev.deviceId,
                vendorId = dev.vendorId,
                productId = dev.productId,
                productName = runCatching { dev.productName }.getOrNull() ?: dev.deviceName,
                interfaceSummary = ifDesc,
                isConfigMode = ControllerRegistry.resolve(buildQuickHint(dev)).confidence == DriverMatchConfidence.CONFIG_CAPABLE,
                hasPermission = usbManager.hasPermission(dev)
            )
        }

        val inputSummaries = InputDevice.getDeviceIds().toList().mapNotNull { id ->
            val d = InputDevice.getDevice(id) ?: return@mapNotNull null
            val isGamepad = (d.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (d.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (!isGamepad) return@mapNotNull null
            InputDeviceSummary(
                id = d.id,
                name = d.name ?: "Gamepad $id",
                vendorId = d.vendorId,
                productId = d.productId
            )
        }

        updateState {
            copy(
                detectedUsbDevices = usbSummaries,
                detectedInputDevices = inputSummaries
            )
        }
    }

    fun scanAndConnect() {
        refreshDeviceLists()
        val devices = usbManager.deviceList.values
        val target = devices.firstOrNull {
            ControllerRegistry.resolve(buildQuickHint(it)).confidence == DriverMatchConfidence.CONFIG_CAPABLE
        } ?: devices.firstOrNull { isKnownRelatedUsbDevice(it) }
            ?: devices.firstOrNull()

        if (target == null) {
            val btGamepad = _state.value.detectedInputDevices.firstOrNull()
            updateState {
                copy(
                    connectionState = ConnectionState.DISCONNECTED,
                    deviceName = btGamepad?.name ?: "No USB Controller Detected",
                    statusLog = if (btGamepad != null) {
                        "Input device '${btGamepad.name}' detected via Android Input (no USB-OTG config interface)"
                    } else {
                        "No USB devices found. Check OTG cable / phone OTG setting."
                    }
                )
            }
            return
        }

        connectToUsbDevice(target)
    }

    fun connectByDeviceId(deviceId: Int) {
        val dev = usbManager.deviceList.values.firstOrNull { it.deviceId == deviceId } ?: return
        connectToUsbDevice(dev)
    }

    private fun connectToUsbDevice(target: UsbDevice) {
        if (usbManager.hasPermission(target)) {
            openDevice(target)
        } else {
            val safeName = runCatching { target.productName }.getOrNull() ?: "USB Device"
            updateState {
                copy(
                    connectionState = ConnectionState.PERMISSION_REQUIRED,
                    deviceName = "$safeName (0x%04X:0x%04X)".format(target.vendorId, target.productId),
                    statusLog = "Requesting USB permission..."
                )
            }
            runCatching {
                val permIntent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pi = PendingIntent.getBroadcast(context, target.deviceId, permIntent, flags)
                usbManager.requestPermission(target, pi)
            }.onFailure { err ->
                updateState { copy(statusLog = "USB permission request error: ${err.message}") }
            }
        }
    }

    private fun buildQuickHint(dev: UsbDevice, descriptors: List<ByteArray> = emptyList()): DriverUsbHint =
        DriverUsbHint(
            vendorId = dev.vendorId,
            productId = dev.productId,
            productName = runCatching { dev.productName }.getOrNull(),
            interfaceClasses = (0 until dev.interfaceCount).map { dev.getInterface(it).interfaceClass },
            hidReportDescriptors = descriptors
        )

    private fun isKnownRelatedUsbDevice(dev: UsbDevice): Boolean =
        ControllerRegistry.resolve(buildQuickHint(dev)).confidence != DriverMatchConfidence.NONE ||
            dev.vendorId == 0x045E ||
            dev.vendorId == 0x057E ||
            dev.vendorId == 0x054C

    private fun openDevice(device: UsbDevice) {
        disconnect()
        val conn = usbManager.openDevice(device)
        if (conn == null) {
            updateState { copy(statusLog = "Failed to open USB device 0x%04X:0x%04X".format(device.vendorId, device.productId)) }
            return
        }

        currentDevice = device
        connection = conn

        val mscIf = (0 until device.interfaceCount)
            .map { device.getInterface(it) }
            .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE }
        if (mscIf != null && device.vendorId == HidConstants.VID_JIELI_DFU) {
            updateState {
                copy(
                    connectionState = ConnectionState.CONNECTED_UDISK_DFU,
                    deviceName = device.productName ?: "JieLi UDisk DFU",
                    statusLog = "Device in UDisk DFU recovery mode"
                )
            }
            refreshDeviceLists()
            return
        }

        val hidInterfaces = (0 until device.interfaceCount)
            .map { device.getInterface(it) }
            .filter { it.interfaceClass == UsbConstants.USB_CLASS_HID }

        val hidDescriptors = mutableListOf<ByteArray>()
        for (iface in hidInterfaces) {
            if (!conn.claimInterface(iface, true)) continue
            claimedInterfaces += iface
            var inEp: UsbEndpoint? = null
            var outEp: UsbEndpoint? = null
            for (i in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(i)
                if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep
                if (ep.direction == UsbConstants.USB_DIR_OUT) outEp = ep
            }

            val desc = UsbDescriptorDumper.readHidReportDescriptor(conn, iface.id)
            if (desc != null) hidDescriptors += desc
            val hasVendorConfigPage = desc != null && FantechShooter3Driver.containsVendorUsagePageFff0(desc)

            if (hasVendorConfigPage || (configInterface == null && outEp != null)) {
                configInterface = iface
                configInEp = inEp
                configOutEp = outEp
            } else if (gamepadInEp == null && inEp != null) {
                gamepadInEp = inEp
            }
        }

        if (configInterface == null && hidInterfaces.isNotEmpty()) {
            val fallback = hidInterfaces.last()
            configInterface = fallback
            for (i in 0 until fallback.endpointCount) {
                val ep = fallback.getEndpoint(i)
                if (ep.direction == UsbConstants.USB_DIR_IN) configInEp = ep
                if (ep.direction == UsbConstants.USB_DIR_OUT) configOutEp = ep
            }
        }

        val resolution = ControllerRegistry.resolve(buildQuickHint(device, hidDescriptors))
        val safeProdName = runCatching { device.productName }.getOrNull()?.takeIf { it.isNotBlank() }

        if (resolution.confidence != DriverMatchConfidence.CONFIG_CAPABLE || resolution.driver == null) {
            val fallbackDriver = resolution.driver
            activeDriver = fallbackDriver
            val statusMsg = fallbackDriver?.modeGuidance(device.vendorId, device.productId)
                ?: "Unrecognized controller (0x%04X:0x%04X). Tap 'Dump USB Info' below to copy diagnostics for driver support."
                    .format(device.vendorId, device.productId)
            val fallbackId = fallbackDriver?.id ?: ControllerRegistry.genericDiagnosticCapabilities.driverId
            updateState {
                copy(
                    connectionState = ConnectionState.CONNECTED_GAMEPAD_OTHER_MODE,
                    activeDriverId = fallbackId,
                    capabilities = ControllerRegistry.genericDiagnosticCapabilities,
                    deviceName = "${safeProdName ?: "USB Gamepad"} (0x%04X:0x%04X)".format(device.vendorId, device.productId),
                    statusLog = statusMsg
                )
            }
            refreshDeviceLists()
            dumpUsbDescriptors()
            return
        }

        val driver = resolution.driver
        activeDriver = driver
        AppLogger.log(
            "USB",
            "connected driver=${driver.id} vidPid=0x%04X:0x%04X name=$safeProdName".format(device.vendorId, device.productId)
        )
        updateState {
            copy(
                connectionState = ConnectionState.CONNECTED_CONFIG,
                activeDriverId = driver.id,
                capabilities = driver.capabilities,
                deviceName = "${safeProdName ?: driver.capabilities.displayName} (0x%04X:0x%04X)".format(device.vendorId, device.productId),
                statusLog = "Connected via ${driver.capabilities.brand} ${driver.capabilities.displayName} — reading profile..."
            )
        }
        refreshDeviceLists()

        startReadLoops()
        startHeartbeat()
        scope.launch {
            driver.buildEnterConfigCommand()?.let { sendHid(it); delay(60) }
            driver.buildReadFirmwareCommand()?.let { sendHid(it); delay(60) }
            // Load the profile the controller itself reports as current, not
            // whatever index a previous session left in state.
            driver.buildReadDeviceInfoCommand(1)?.let { cmd ->
                val waiter = CompletableDeferred<HidResponse.DeviceInfo>()
                deviceInfoWaiter = waiter
                sendHid(cmd)
                withTimeoutOrNull(1000) { waiter.await() }
                if (deviceInfoWaiter === waiter) deviceInfoWaiter = null
            }
            if (_state.value.connectionState == ConnectionState.CONNECTED_CONFIG) {
                loadProfile(_state.value.activeProfileIndex)
            }
        }
    }

    private fun startReadLoops() {
        configReaderJob?.cancel()
        gamepadReaderJob?.cancel()

        configInEp?.let { ep ->
            configReaderJob = scope.launch {
                val buf = ByteArray(maxOf(HidConstants.REPORT_SIZE, ep.maxPacketSize))
                var lastEmitNs = 0L
                var prevButtons: Set<String> = emptySet()
                var prevHat = 0x0F
                var prevLt = 0
                var prevRt = 0
                while (isActive) {
                    val read = connection?.bulkTransfer(ep, buf, buf.size, 150) ?: -1
                    if (read > 0) {
                        val pkt = buf.copyOf(read)
                        val dfuBlock = dfuAssembler.feedHidReport(pkt)
                        if (dfuBlock != null) {
                            dfuResponseWaiter?.invoke(dfuBlock)
                        } else {
                            val driver = activeDriver
                            val configResp = driver?.parseConfigPacket(pkt)
                            if (configResp != null) {
                                handleConfigResponse(configResp)
                            } else {
                                driver?.parseInputReport(pkt)?.let { gp ->
                                    val now = System.nanoTime()
                                    val btnChanged = gp.buttons != prevButtons || gp.dpadHat != prevHat ||
                                        gp.leftTrigger != prevLt || gp.rightTrigger != prevRt
                                    if (btnChanged || (now - lastEmitNs) >= 20_000_000L) {
                                        lastEmitNs = now
                                        prevButtons = gp.buttons
                                        prevHat = gp.dpadHat
                                        prevLt = gp.leftTrigger
                                        prevRt = gp.rightTrigger
                                        updateState { copy(inputState = gp) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        gamepadInEp?.let { ep ->
            gamepadReaderJob = scope.launch {
                val buf = ByteArray(maxOf(HidConstants.REPORT_SIZE, ep.maxPacketSize))
                while (isActive) {
                    val read = connection?.bulkTransfer(ep, buf, buf.size, 100) ?: -1
                    if (read > 0) {
                        activeDriver?.parseInputReport(buf.copyOf(read))?.let { gp ->
                            updateState { copy(inputState = gp) }
                        }
                    }
                }
            }
        }
    }

    fun setTestMode(enabled: Boolean) {
        if (testModeActive == enabled) return
        testModeActive = enabled
        if (_state.value.connectionState == ConnectionState.CONNECTED_CONFIG) {
            activeDriver?.buildHeartbeatCommand(enabled)?.let { cmd ->
                scope.launch { sendHid(cmd) }
            }
        }
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                activeDriver?.buildHeartbeatCommand(testModeActive)?.let { sendHid(it) }
                delay(1000)
            }
        }
    }

    private fun handleConfigResponse(resp: HidResponse) {
        when (resp) {
            is HidResponse.FirmwareVersion -> {
                updateState { copy(firmwareVersion = resp.version) }
            }
            is HidResponse.DeviceInfo -> {
                if (resp.deviceId.isNotBlank()) deviceIdForSlots = resp.deviceId
                AppLogger.log("USB", "DeviceInfo current=${resp.currentProfileIndex} deviceId=${resp.deviceId}")
                deviceInfoWaiter?.complete(resp)
                // A load already in flight is authoritative; a late DeviceInfo
                // must not silently re-point the UI at a different profile
                // than the one being loaded into the draft.
                if (loadRequestedIndex == null) {
                    updateState { copy(activeProfileIndex = resp.currentProfileIndex) }
                }
            }
            is HidResponse.ProfileChunk -> {
                if (resp.offset + resp.data.size <= profileBuffer.size) {
                    System.arraycopy(resp.data, 0, profileBuffer, resp.offset, resp.data.size)
                }
                if (pendingChunkOffset == resp.offset) {
                    pendingChunkOffset = null
                    val waiter = pendingChunkWaiter
                    pendingChunkWaiter = null
                    waiter?.complete(resp)
                }
                if (resp.isComplete) {
                    val loadedIndex = loadRequestedIndex
                        ?: resp.profileIndex.takeIf { it in 1..4 }
                        ?: _state.value.activeProfileIndex
                    loadRequestedIndex = null
                    lastLoadedProfileIndex = loadedIndex
                    hasLoadedProfile = true
                    slotStore.save(deviceIdForSlots, loadedIndex, profileBuffer.copyOf())
                    AppLogger.log(
                        "Profile",
                        "read complete echoedProfile=${resp.profileIndex} loadedAs=$loadedIndex deviceId=$deviceIdForSlots"
                    )
                    val decoded = activeDriver?.decodeProfile(profileBuffer) ?: ProfileCodec.decode(profileBuffer)
                    updateState {
                        copy(
                            activeProfileIndex = loadedIndex,
                            profile = decoded,
                            statusLog = "Loaded ${decoded.profileName} (Profile $loadedIndex)"
                        )
                    }
                }
            }
            is HidResponse.ProfileChanged -> {
                // Controller-side profile switch (hardware button / other
                // software): reload so the UI mirrors the now-current profile.
                val target = resp.profileIndex
                AppLogger.log("Profile", "ProfileChanged target=$target offset=${resp.offset} len=${resp.length} saveInProgress=$saveInProgress loadRequested=$loadRequestedIndex")
                if (!saveInProgress && target in 1..4 && loadRequestedIndex != target) {
                    loadProfile(target)
                }
            }
            is HidResponse.CalibrationStatus -> {
                updateState { copy(calibrationStatus = resp) }
            }
            is HidResponse.Ack -> {
                pendingConfigAck?.complete(resp)
            }
            else -> Unit
        }
    }

    fun sendHid(report: ByteArray): Boolean {
        val conn = connection ?: return false
        val outEp = configOutEp
        if (outEp != null) {
            return conn.bulkTransfer(outEp, report, report.size, 500) >= 0
        }
        val iface = configInterface ?: return false
        val reportId = report.firstOrNull()?.toInt()?.and(0xFF) ?: 0
        return conn.controlTransfer(
            0x21,
            0x09,
            (0x02 shl 8) or reportId,
            iface.id,
            report,
            report.size,
            500
        ) >= 0
    }

    fun loadProfile(profileIndex: Int) {
        val driver = activeDriver ?: return
        loadJob?.cancel()
        loadRequestedIndex = profileIndex
        loadJob = scope.launch {
            val fromIndex = _state.value.activeProfileIndex
            val switching = !hasLoadedProfile || fromIndex != profileIndex
            val devId = deviceIdForSlots
            AppLogger.log(
                "Profile",
                "loadProfile($profileIndex) from=$fromIndex switching=$switching hasLoaded=$hasLoadedProfile deviceId=$devId"
            )
            // Stash the outgoing working profile host-side before leaving it,
            // so each slot keeps its own contents (desktop model).
            if (hasLoadedProfile && switching) {
                slotStore.save(devId, fromIndex, driver.encodeProfile(_state.value.profile))
                AppLogger.log("Profile", "stashed slot $fromIndex host-side")
            }
            profileBuffer.fill(0)
            updateState { copy(activeProfileIndex = profileIndex, statusLog = "Reading Profile $profileIndex...") }

            // Known host slot: materialize it into the device instead of
            // reading — device reads only ever return the working profile.
            // First load after connect (hasLoadedProfile=false) always reads
            // the device so the current slot reflects the controller.
            val hostBytes = if (hasLoadedProfile && switching) slotStore.load(devId, profileIndex) else null
            if (hostBytes != null) {
                AppLogger.log("Profile", "materializing host slot $profileIndex into device")
                saveInProgress = true // suppress ProfileChanged reload during writes
                val ok = try {
                    switchDeviceTo(driver, profileIndex)
                    writeWorkingProfile(driver, driver.decodeProfile(hostBytes), profileIndex)
                } finally {
                    saveInProgress = false
                }
                if (!ok) {
                    AppLogger.log("Profile", "materialize slot $profileIndex FAILED")
                    failLoad(driver, profileIndex)
                    return@launch
                }
                if (loadRequestedIndex != profileIndex) return@launch // superseded by a newer load
                loadRequestedIndex = null
                lastLoadedProfileIndex = profileIndex
                hasLoadedProfile = true
                val decoded = driver.decodeProfile(hostBytes)
                updateState {
                    copy(
                        activeProfileIndex = profileIndex,
                        profile = decoded,
                        statusLog = "Loaded ${decoded.profileName} (Profile $profileIndex)"
                    )
                }
                return@launch
            }

            // Device-read path: first load after connect, same-profile
            // refresh, or no host slot stored yet for this profile.
            if (switching) switchDeviceTo(driver, profileIndex)
            var ok = true
            for (cmd in driver.buildReadProfileCommands(profileIndex)) {
                val offset = ((cmd[6].toInt() and 0xFF) shl 8) or (cmd[7].toInt() and 0xFF)
                if (!sendChunkWithAck(cmd, offset)) {
                    ok = false
                    break
                }
            }
            if (!ok) failLoad(driver, profileIndex)
        }
    }

    /** Switches the device's current-profile index, ACK-gated, with settle time. */
    private suspend fun switchDeviceTo(driver: ControllerDriver, profileIndex: Int): Boolean {
        val cmd = driver.buildSwitchProfileCommand(profileIndex) ?: return false
        val acked = sendWithAck(cmd, expectedCmd = 3)
        AppLogger.log("Profile", "switch to $profileIndex acked=$acked")
        delay(250)
        return acked
    }

    /** Writes a full profile to the device working set and commits it (exit-with-save). */
    private suspend fun writeWorkingProfile(driver: ControllerDriver, profile: ControllerProfile, headerIndex: Int): Boolean {
        for (pkt in driver.buildWriteProfileCommands(profile, headerIndex)) {
            if (!sendWithAck(pkt, expectedCmd = 3)) return false
        }
        val exitCmd = driver.buildExitConfigCommand(save = true)
        if (exitCmd != null && !sendWithAck(exitCmd, expectedCmd = 2)) return false
        delay(250)
        driver.buildEnterConfigCommand()?.let { sendHid(it) }
        return true
    }

    /**
     * Fails a load cleanly instead of hanging in "Reading...": clears the
     * loading state so saving is unblocked, switches the device back to the
     * last profile that actually loaded, and reverts the UI there.
     */
    private suspend fun failLoad(driver: ControllerDriver, target: Int) {
        if (loadRequestedIndex != target) return
        loadRequestedIndex = null
        val fallback = lastLoadedProfileIndex
        AppLogger.log("Profile", "load of profile $target FAILED; switching device back to $fallback")
        saveInProgress = true // suppress ProfileChanged reload during switch-back
        try {
            switchDeviceTo(driver, fallback)
        } finally {
            saveInProgress = false
        }
        if (loadRequestedIndex == null) {
            updateState {
                copy(
                    activeProfileIndex = fallback,
                    statusLog = "Failed to read Profile $target from controller — still showing Profile $fallback"
                )
            }
        }
    }

    /**
     * Sends one read-chunk request and waits for the matching chunk reply,
     * resending like the desktop app's queue (500 ms timeout, 3 attempts).
     * Blasting read requests back-to-back drops chunks while the controller
     * is busy (notably right after a profile switch), leaving holes that
     * never complete.
     */
    private suspend fun sendChunkWithAck(report: ByteArray, offset: Int): Boolean {
        repeat(3) {
            val waiter = CompletableDeferred<HidResponse.ProfileChunk>()
            pendingChunkOffset = offset
            pendingChunkWaiter = waiter
            val sent = sendHid(report)
            val chunk = if (sent) withTimeoutOrNull(500) { waiter.await() } else null
            if (pendingChunkWaiter === waiter) pendingChunkWaiter = null
            if (pendingChunkOffset == offset) pendingChunkOffset = null
            if (chunk != null) return true
            AppLogger.log("USB", "read chunk offset=$offset attempt=${it + 1} no reply (sent=$sent)")
        }
        return false
    }

    /**
     * Sends one report and waits for the controller's ACK, resending like the
     * desktop app's writeWithAck queue (500 ms timeout, 3 attempts). The
     * expected command is the outgoing sub-command (3=write, 2=exit); the
     * firmware may instead reply with the generic ACK (6).
     */
    private suspend fun sendWithAck(report: ByteArray, expectedCmd: Int): Boolean {
        repeat(3) {
            val waiter = CompletableDeferred<HidResponse.Ack>()
            pendingConfigAck = waiter
            val sent = sendHid(report)
            val ack = if (sent) withTimeoutOrNull(500) { waiter.await() } else null
            pendingConfigAck = null
            if (ack != null && (ack.command == expectedCmd || ack.command == 6)) return true
        }
        return false
    }

    fun saveProfile(profile: ControllerProfile, statusMessage: String? = null) {
        val driver = activeDriver ?: return
        scope.launch {
            if (!profileWriteMutex.tryLock()) {
                updateState { copy(statusLog = "Save already in progress...") }
                return@launch
            }
            try {
                // Draft still holds the previous profile while a load is in
                // flight — saving now would write it into the wrong slot.
                if (loadRequestedIndex != null) {
                    updateState { copy(statusLog = "Profile is still loading from the controller — wait for it to finish before saving") }
                    return@launch
                }
                saveInProgress = true
                val idx = _state.value.activeProfileIndex
                AppLogger.log("Profile", "saveProfile($idx) name=${profile.profileName}")
                updateState { copy(statusLog = "Writing Profile $idx...") }
                // Chunks must be ACK-gated: blasting all 21 back-to-back drops
                // writes while the controller is busy, leaving only the RAM
                // shadow updated — which is lost on disconnect/power loss.
                var ok = true
                for (pkt in driver.buildWriteProfileCommands(profile, idx)) {
                    if (!sendWithAck(pkt, expectedCmd = 3)) {
                        ok = false
                        break
                    }
                }
                // Only commit (exit with save=true) once every chunk landed;
                // a partial profile must never be committed to EEPROM.
                if (ok) {
                    val exitCmd = driver.buildExitConfigCommand(save = true)
                    if (exitCmd != null && !sendWithAck(exitCmd, expectedCmd = 2)) ok = false
                }
                if (ok) {
                    // Let the EEPROM commit settle before re-entering config mode.
                    delay(250)
                    driver.buildEnterConfigCommand()?.let { sendHid(it) }
                    slotStore.save(deviceIdForSlots, idx, driver.encodeProfile(profile))
                    AppLogger.log("Profile", "saveProfile($idx) committed + stored host-side deviceId=$deviceIdForSlots")
                    updateState {
                        copy(
                            profile = profile,
                            statusLog = statusMessage ?: "Saved Profile $idx to controller"
                        )
                    }
                } else {
                    AppLogger.log("Profile", "saveProfile($idx) FAILED: no ACK from controller")
                    updateState {
                        copy(
                            statusLog = "Save failed: controller did not acknowledge Profile $idx. " +
                                "Profile was NOT committed — reconnect and try again."
                        )
                    }
                }
            } finally {
                saveInProgress = false
                profileWriteMutex.unlock()
            }
        }
    }

    fun createFactoryDefaultProfile(profileIndex: Int, preserveRawFrom: ByteArray?): ControllerProfile =
        activeDriver?.factoryDefaultProfile(profileIndex, preserveRawFrom)
            ?: ProfileCodec.factoryDefault(profileIndex, preserveRawFrom)

    fun testVibration(left: Int, right: Int) {
        val cmd = activeDriver?.buildVibrationCommand(left, right) ?: return
        scope.launch {
            sendHid(cmd)
        }
    }

    fun setCalibration(state: Int) {
        val cmd = activeDriver?.buildCalibrationCommand(state) ?: return
        scope.launch {
            sendHid(cmd)
            updateState { copy(statusLog = if (state == 1) "Calibration started" else "Calibration command $state sent") }
        }
    }

    fun flashHidFirmware(ufwBytes: ByteArray) {
        scope.launch {
            val image = UfwImage.parse(ufwBytes)
            if (image == null) {
                updateState { copy(statusLog = "Invalid or encrypted .ufw image (expected No_Key .ufw)") }
                return@launch
            }
            updateState { copy(dfuProgress = 0, statusLog = "Entering HID DFU mode (${image.pid})...") }
            heartbeatJob?.cancel()
            sendHid(HidCommands.enterUpgradeMode())
            delay(600)

            suspend fun sendJusdAndWait(block: ByteArray, timeoutMs: Long = 2000): ByteArray? =
                withContext(Dispatchers.IO) {
                    var result: ByteArray? = null
                    val latch = java.util.concurrent.CountDownLatch(1)
                    dfuResponseWaiter = {
                        result = it
                        latch.countDown()
                    }
                    for (pkt in HidDfuProtocol.toHidOutputReports(block)) {
                        sendHid(pkt)
                        delay(4)
                    }
                    latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    dfuResponseWaiter = null
                    result
                }

            sendJusdAndWait(HidDfuProtocol.buildHandshakeBlock())
            sendJusdAndWait(HidDfuProtocol.buildQueryInfoBlock())
            sendJusdAndWait(HidDfuProtocol.buildStartEraseBlock(image.dataCrc16, image.fileSize))

            var offset = 0
            val chunkSize = 256
            while (offset < image.fileSize) {
                val len = minOf(chunkSize, image.fileSize - offset)
                val block = HidDfuProtocol.buildDataBlock(offset, image.rawBytes, offset, len)
                sendJusdAndWait(block, timeoutMs = 1500)
                offset += len
                val pct = ((offset.toLong() * 100) / image.fileSize).toInt().coerceIn(0, 99)
                updateState { copy(dfuProgress = pct, statusLog = "Flashing firmware... $pct%") }
            }

            sendJusdAndWait(HidDfuProtocol.buildFinalizeCheckBlock(image.dataCrc16, image.fileSize))
            sendJusdAndWait(HidDfuProtocol.buildVerifyCompleteBlock())
            sendJusdAndWait(HidDfuProtocol.buildResetBlock())
            updateState { copy(dfuProgress = 100, statusLog = "Firmware flash complete. Controller resetting.") }
        }
    }

    fun enterUDiskRecoveryMode() {
        scope.launch {
            sendHid(HidCommands.goToUDiskMode())
            updateState { copy(statusLog = "Sent UDisk DFU command (0xF2). Reconnect if re-enumerated.") }
        }
    }

    /**
     * Strictly read-only diagnostic dump across ALL connected USB devices (no vendor writes).
     * Safe for unknown brands and intended for user-submitted driver reports.
     */
    fun dumpUsbDescriptors() {
        scope.launch {
            val s = _state.value
            val sessionSummary = if (s.connectionState == ConnectionState.CONNECTED_CONFIG) {
                "CONNECTED_CONFIG FW=${s.firmwareVersion} Profile=${s.activeProfileIndex} (${s.profile.profileName})"
            } else {
                s.connectionState.name
            }
            val dump = UsbDescriptorDumper.collectReadOnlyReport(
                usbManager = usbManager,
                activeDevice = currentDevice,
                activeConn = connection,
                driverId = s.activeDriverId,
                statusSummary = sessionSummary
            )
            updateState { copy(diagnosticsLog = dump) }
        }
    }

    /**
     * Explicit T7 (Fantech / GameSir 0x0F 00 00 3C) vendor-command probe for debugging candidate devices.
     */
    fun probeT7Protocol() {
        scope.launch {
            val sb = StringBuilder()
            val target = currentDevice ?: usbManager.deviceList.values.firstOrNull()
            if (target == null) {
                updateState { copy(diagnosticsLog = "No USB devices attached for protocol probe.") }
                return@launch
            }
            sb.appendLine("=== Active T7 Vendor Probe: 0x%04X:0x%04X ===".format(target.vendorId, target.productId))
            val conn = connection ?: if (usbManager.hasPermission(target)) usbManager.openDevice(target) else null
            if (conn == null) {
                sb.appendLine("Cannot open USB device (permission=${usbManager.hasPermission(target)}).")
            } else if (_state.value.connectionState == ConnectionState.CONNECTED_CONFIG) {
                sb.appendLine("Active Config Session already open: FW=${_state.value.firmwareVersion}, Profile=${_state.value.activeProfileIndex}")
            } else {
                val hidIfs = (0 until target.interfaceCount).map { target.getInterface(it) }
                    .filter { it.interfaceClass == UsbConstants.USB_CLASS_HID }
                for (hidIf in hidIfs) {
                    conn.claimInterface(hidIf, true)
                    var inEp: UsbEndpoint? = null
                    var outEp: UsbEndpoint? = null
                    for (e in 0 until hidIf.endpointCount) {
                        val ep = hidIf.getEndpoint(e)
                        if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep else outEp = ep
                    }
                    sb.appendLine("  Probing HID IF${hidIf.id} (in=${inEp != null}, out=${outEp != null}):")
                    val probes = listOf(
                        "Heartbeat(T4K)" to HidCommands.heartbeat(false),
                        "EnterCfg(0x01)" to HidCommands.enterProfileConfig(),
                        "ReadFW(0x07)" to HidCommands.readFirmwareVersion(),
                        "ReadInfo(0x04)" to HidCommands.readDeviceInfo(1),
                        "ReadProf0(0x04)" to HidCommands.readProfileChunks(1).first(),
                        "ReadCurProf(0x0B)" to HidCommands.readCurrentProfile()
                    )
                    for ((label, pkt) in probes) {
                        val outRes = if (outEp != null) {
                            conn.bulkTransfer(outEp, pkt, pkt.size, 300)
                        } else {
                            conn.controlTransfer(0x21, 0x09, 0x020F, hidIf.id, pkt, pkt.size, 300)
                        }
                        val counts = mutableMapOf<Int, Int>()
                        var reply10 = "none"
                        var otherReply = "none"
                        if (inEp != null) {
                            val rBuf = ByteArray(maxOf(64, inEp.maxPacketSize))
                            repeat(25) {
                                val rLen = conn.bulkTransfer(inEp, rBuf, rBuf.size, 25)
                                if (rLen > 0) {
                                    val first = rBuf[0].toInt() and 0xFF
                                    counts[first] = (counts[first] ?: 0) + 1
                                    if (first == 0x10 && reply10 == "none") {
                                        reply10 = rBuf.copyOf(rLen).joinToString(" ") { "%02X".format(it) }
                                    } else if (first != 0x01 && first != 0x00 && otherReply == "none") {
                                        otherReply = rBuf.copyOf(rLen).joinToString(" ") { "%02X".format(it) }
                                    } else if (first == 0x00 && otherReply == "none") {
                                        otherReply = "00:" + rBuf.copyOf(minOf(16, rLen)).joinToString(" ") { "%02X".format(it) } + "..."
                                    }
                                }
                            }
                        }
                        val countStr = counts.entries.joinToString(",") { "0x%02X=%d".format(it.key, it.value) }
                        sb.appendLine("    $label -> tx=$outRes counts=[$countStr]")
                        if (reply10 != "none") sb.appendLine("      RX10: $reply10")
                        if (otherReply != "none") sb.appendLine("      OTHER: $otherReply")
                    }
                }
                if (conn !== connection) conn.close()
            }
            updateState { copy(diagnosticsLog = sb.toString().trimEnd()) }
        }
    }

    fun sendUdiskScsiCommand(cdb16: ByteArray, dataInLen: Int = 0): ByteArray? {
        val dev = currentDevice ?: return null
        val conn = connection ?: return null
        val mscIf = (0 until dev.interfaceCount)
            .map { dev.getInterface(it) }
            .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE } ?: return null
        if (!conn.claimInterface(mscIf, true)) return null

        var inEp: UsbEndpoint? = null
        var outEp: UsbEndpoint? = null
        for (i in 0 until mscIf.endpointCount) {
            val ep = mscIf.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep else outEp = ep
            }
        }
        if (inEp == null || outEp == null) return null

        val cbw = ByteArray(31)
        val bb = ByteBuffer.wrap(cbw).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0, 0x43425355)
        bb.putInt(4, 0x12345678)
        bb.putInt(8, dataInLen)
        cbw[12] = if (dataInLen > 0) 0x80.toByte() else 0x00
        cbw[14] = 16
        System.arraycopy(cdb16, 0, cbw, 15, minOf(16, cdb16.size))

        if (conn.bulkTransfer(outEp, cbw, cbw.size, 2000) < 0) return null
        val dataBuf = if (dataInLen > 0) ByteArray(dataInLen) else ByteArray(0)
        if (dataInLen > 0) {
            conn.bulkTransfer(inEp, dataBuf, dataBuf.size, 2000)
        }
        val csw = ByteArray(13)
        conn.bulkTransfer(inEp, csw, csw.size, 2000)
        return dataBuf
    }

    fun disconnect() {
        AppLogger.log("USB", "disconnect (state=${_state.value.connectionState} loaded=${lastLoadedProfileIndex})")
        configReaderJob?.cancel()
        gamepadReaderJob?.cancel()
        heartbeatJob?.cancel()
        pendingConfigAck = null
        loadRequestedIndex = null
        loadJob?.cancel()
        loadJob = null
        pendingChunkWaiter = null
        pendingChunkOffset = null
        hasLoadedProfile = false
        saveInProgress = false
        deviceInfoWaiter = null
        // Commit the staged profile to EEPROM before closing, mirroring the
        // desktop app's exit-with-save on quit. Best-effort: on a physical
        // detach the device may already be gone, in which case this fails
        // silently and the previously saved profile remains intact.
        if (connection != null && _state.value.connectionState == ConnectionState.CONNECTED_CONFIG) {
            runCatching {
                activeDriver?.buildExitConfigCommand(save = true)?.let { sendHid(it) }
            }
        }
        claimedInterfaces.forEach { runCatching { connection?.releaseInterface(it) } }
        claimedInterfaces.clear()
        runCatching { connection?.close() }
        connection = null
        configInterface = null
        configInEp = null
        configOutEp = null
        gamepadInEp = null
        currentDevice = null
        activeDriver = null
        updateState {
            copy(
                connectionState = ConnectionState.DISCONNECTED,
                activeDriverId = FantechShooter3Driver.id,
                capabilities = FantechShooter3Driver.capabilities
            )
        }
    }

    private inline fun updateState(transform: ControllerSessionState.() -> ControllerSessionState) {
        _state.value = _state.value.transform()
    }

    @Suppress("DEPRECATION")
    private fun getParcelableDevice(intent: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
}
