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
import io.github.openshooter3.dfu.HidDfuProtocol
import io.github.openshooter3.dfu.UfwImage
import io.github.openshooter3.protocol.ControllerProfile
import io.github.openshooter3.protocol.GamepadInputState
import io.github.openshooter3.protocol.HidCommands
import io.github.openshooter3.protocol.HidConstants
import io.github.openshooter3.protocol.HidResponse
import io.github.openshooter3.protocol.ProfileCodec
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
import kotlinx.coroutines.withContext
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
    val statusLog: String = "Connect Shooter III via USB-OTG"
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

    private var configReaderJob: Job? = null
    private var gamepadReaderJob: Job? = null
    private var heartbeatJob: Job? = null
    @Volatile
    private var testModeActive: Boolean = false

    private val profileBuffer = ByteArray(HidConstants.PROFILE_LENGTH)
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
                isConfigMode = dev.vendorId == HidConstants.VID_CONFIG && dev.productId == HidConstants.PID_CONFIG,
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
        val target = devices.firstOrNull { it.vendorId == HidConstants.VID_CONFIG && it.productId == HidConstants.PID_CONFIG }
            ?: devices.firstOrNull { isKnownRelatedUsbDevice(it) }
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

    private fun isKnownRelatedUsbDevice(dev: UsbDevice): Boolean {
        val vid = dev.vendorId
        val pid = dev.productId
        return (vid == HidConstants.VID_CONFIG && pid == HidConstants.PID_CONFIG) ||
            (vid == HidConstants.VID_DONGLE_ALT1 && pid == HidConstants.PID_DONGLE_ALT1) ||
            (vid == HidConstants.VID_DONGLE_ALT2 && pid == HidConstants.PID_DONGLE_ALT2) ||
            (vid == HidConstants.VID_JIELI_DFU) ||
            vid == 0x045E || // Microsoft / XInput
            vid == 0x057E || // Switch Pro
            vid == 0x054C || // PS4/DS
            vid == HidConstants.VID_CONFIG ||
            vid == HidConstants.VID_DONGLE_ALT1
    }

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

        val isConfigVidPid = device.vendorId == HidConstants.VID_CONFIG && device.productId == HidConstants.PID_CONFIG
        val hidInterfaces = (0 until device.interfaceCount)
            .map { device.getInterface(it) }
            .filter { it.interfaceClass == UsbConstants.USB_CLASS_HID }

        var detectedFff0Config = false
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

            // Inspect HID Report Descriptor for vendor Usage Page 0xFFF0 (06 F0 FF)
            val descBuf = ByteArray(1024)
            val descLen = conn.controlTransfer(0x81, 0x06, 0x2200, iface.id, descBuf, descBuf.size, 300)
            val hasVendorConfigPage = descLen > 3 && (0 until descLen - 2).any { idx ->
                descBuf[idx] == 0x06.toByte() &&
                    descBuf[idx + 1] == 0xF0.toByte() &&
                    descBuf[idx + 2] == 0xFF.toByte()
            }

            if (hasVendorConfigPage || (configInterface == null && outEp != null)) {
                if (hasVendorConfigPage) detectedFff0Config = true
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

        if (!isConfigVidPid && !detectedFff0Config) {
            updateState {
                copy(
                    connectionState = ConnectionState.CONNECTED_GAMEPAD_OTHER_MODE,
                    deviceName = "${runCatching { device.productName }.getOrNull() ?: "Gamepad"} (0x%04X:0x%04X)".format(device.vendorId, device.productId),
                    statusLog = "Connected in Gamepad/HID mode (0x%04X:0x%04X). Switch to XInput mode (0x045E:0x028E) for full config, or tap Probe HID.".format(device.vendorId, device.productId)
                )
            }
            refreshDeviceLists()
            return
        }

        updateState {
            copy(
                connectionState = ConnectionState.CONNECTED_CONFIG,
                deviceName = "${runCatching { device.productName }.getOrNull() ?: "Shooter III WGP13S"} (0x%04X:0x%04X)".format(device.vendorId, device.productId),
                statusLog = "Connected (UsagePage 0xFFF0) — reading controller..."
            )
        }
        refreshDeviceLists()

        startReadLoops()
        startHeartbeat()
        scope.launch {
            sendHid(HidCommands.enterProfileConfig())
            delay(60)
            sendHid(HidCommands.readFirmwareVersion())
            delay(60)
            sendHid(HidCommands.readDeviceInfo(1))
            delay(60)
            loadProfile(_state.value.activeProfileIndex)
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
                val imuWindow = ArrayDeque<IntArray>(6)
                while (isActive) {
                    val read = connection?.bulkTransfer(ep, buf, buf.size, 150) ?: -1
                    if (read > 0) {
                        val pkt = buf.copyOf(read)
                        val dfuBlock = dfuAssembler.feedHidReport(pkt)
                        if (dfuBlock != null) {
                            dfuResponseWaiter?.invoke(dfuBlock)
                        } else if (pkt[0] == HidConstants.REPORT_ID_IN) {
                            handleConfigResponse(HidResponse.parse(pkt))
                        } else if (pkt[0] == 0x01.toByte()) {
                            GamepadInputState.parseHidReport(pkt)?.let { gp ->
                                if (imuWindow.size >= 6) imuWindow.removeFirst()
                                imuWindow.addLast(intArrayOf(gp.gyroX, gp.gyroY, gp.gyroZ, gp.accelX, gp.accelY, gp.accelZ))
                                val now = System.nanoTime()
                                val btnChanged = gp.buttons != prevButtons || gp.dpadHat != prevHat ||
                                    gp.leftTrigger != prevLt || gp.rightTrigger != prevRt
                                if (btnChanged || (now - lastEmitNs) >= 20_000_000L) {
                                    lastEmitNs = now
                                    prevButtons = gp.buttons
                                    prevHat = gp.dpadHat
                                    prevLt = gp.leftTrigger
                                    prevRt = gp.rightTrigger
                                    val n = imuWindow.size.coerceAtLeast(1)
                                    val smoothed = gp.copy(
                                        gyroX = imuWindow.sumOf { it[0] } / n,
                                        gyroY = imuWindow.sumOf { it[1] } / n,
                                        gyroZ = imuWindow.sumOf { it[2] } / n,
                                        accelX = imuWindow.sumOf { it[3] } / n,
                                        accelY = imuWindow.sumOf { it[4] } / n,
                                        accelZ = imuWindow.sumOf { it[5] } / n
                                    )
                                    updateState { copy(inputState = smoothed) }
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
                        GamepadInputState.parseHidReport(buf.copyOf(read))?.let { gp ->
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
            scope.launch { sendHid(HidCommands.heartbeat(testMode = enabled)) }
        }
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                sendHid(HidCommands.heartbeat(testMode = testModeActive))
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
                updateState { copy(activeProfileIndex = resp.currentProfileIndex) }
            }
            is HidResponse.ProfileChunk -> {
                if (resp.offset + resp.data.size <= profileBuffer.size) {
                    System.arraycopy(resp.data, 0, profileBuffer, resp.offset, resp.data.size)
                }
                if (resp.isComplete) {
                    val decoded = ProfileCodec.decode(profileBuffer)
                    updateState {
                        copy(
                            profile = decoded,
                            statusLog = "Loaded ${decoded.profileName} (Profile $activeProfileIndex)"
                        )
                    }
                }
            }
            is HidResponse.CalibrationStatus -> {
                updateState { copy(calibrationStatus = resp) }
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
        scope.launch {
            updateState { copy(activeProfileIndex = profileIndex, statusLog = "Reading Profile $profileIndex...") }
            sendHid(HidCommands.switchProfile(profileIndex))
            delay(40)
            for (cmd in HidCommands.readProfileChunks(profileIndex)) {
                sendHid(cmd)
                delay(18)
            }
        }
    }

    fun saveProfile(profile: ControllerProfile) {
        scope.launch {
            val idx = _state.value.activeProfileIndex
            updateState { copy(profile = profile, statusLog = "Writing Profile $idx...") }
            val bytes = ProfileCodec.encode(profile)
            for (pkt in HidCommands.writeProfileChunks(bytes, idx)) {
                sendHid(pkt)
                delay(18)
            }
            sendHid(HidCommands.exitProfileConfig(save = true))
            delay(40)
            sendHid(HidCommands.enterProfileConfig())
            updateState { copy(statusLog = "Saved Profile $idx to controller") }
        }
    }

    fun testVibration(left: Int, right: Int) {
        scope.launch {
            sendHid(HidCommands.vibration(left, right))
        }
    }

    fun setCalibration(state: Int) {
        scope.launch {
            sendHid(HidCommands.setCalibrationState(state))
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

    fun probeDiagnostics() {
        scope.launch {
            val sb = StringBuilder()
            val devices = usbManager.deviceList.values
            if (devices.isEmpty()) {
                sb.appendLine("No USB devices attached.")
            }
            val target = currentDevice ?: devices.firstOrNull()
            if (target != null) {
                val mfg = runCatching { target.manufacturerName }.getOrNull() ?: "?"
                val prod = runCatching { target.productName }.getOrNull() ?: "?"
                val ver = runCatching { target.version }.getOrNull() ?: "?"
                val ser = runCatching { if (usbManager.hasPermission(target)) target.serialNumber else "(no perm)" }.getOrNull() ?: "?"
                sb.appendLine("Device: $prod ($mfg) VID=0x%04X PID=0x%04X ver=$ver serial=$ser".format(target.vendorId, target.productId))
                sb.appendLine("Class=${target.deviceClass}/${target.deviceSubclass}/${target.deviceProtocol} Interfaces=${target.interfaceCount}")

                val conn = connection ?: if (usbManager.hasPermission(target)) usbManager.openDevice(target) else null
                if (conn == null) {
                    sb.appendLine("Cannot open USB device (permission=${usbManager.hasPermission(target)}).")
                } else {
                    for (i in 0 until target.interfaceCount) {
                        val iface = target.getInterface(i)
                        val claimed = conn.claimInterface(iface, true)
                        sb.appendLine("  IF$i: class=${iface.interfaceClass} sub=${iface.interfaceSubclass} proto=${iface.interfaceProtocol} claimed=$claimed")
                        for (e in 0 until iface.endpointCount) {
                            val ep = iface.getEndpoint(e)
                            val dir = if (ep.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT"
                            sb.appendLine("    EP$e: $dir addr=0x%02X type=${ep.type} maxPkt=${ep.maxPacketSize} interval=${ep.interval}".format(ep.address))
                        }

                        if (iface.interfaceClass == UsbConstants.USB_CLASS_HID) {
                            val descBuf = ByteArray(1024)
                            val descLen = conn.controlTransfer(0x81, 0x06, 0x2200, iface.id, descBuf, descBuf.size, 500)
                            if (descLen > 0) {
                                val desc = descBuf.copyOf(descLen)
                                sb.appendLine("    HID ReportDesc ($descLen B):")
                                desc.toList().chunked(24).forEach { chunk ->
                                    sb.appendLine("      " + chunk.joinToString(" ") { "%02X".format(it) })
                                }
                            } else {
                                sb.appendLine("    HID ReportDesc failed (ret=$descLen)")
                            }
                        }
                    }

                    if (_state.value.connectionState == ConnectionState.CONNECTED_CONFIG) {
                        sb.appendLine("  Active Config Session: FW=${_state.value.firmwareVersion}, Profile=${_state.value.activeProfileIndex} (${_state.value.profile.profileName})")
                    } else {
                        // Probe safe read-only commands on all HID interfaces
                        val hidIfs = (0 until target.interfaceCount).map { target.getInterface(it) }
                            .filter { it.interfaceClass == UsbConstants.USB_CLASS_HID }
                        for (hidIf in hidIfs) {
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
                    }

                    if (conn !== connection) {
                        conn.close()
                    }
                }
            }

            sb.appendLine("InputDevices: ${_state.value.detectedInputDevices.joinToString { "${it.name}(0x%04X:0x%04X)".format(it.vendorId, it.productId) }}")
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
        configReaderJob?.cancel()
        gamepadReaderJob?.cancel()
        heartbeatJob?.cancel()
        claimedInterfaces.forEach { runCatching { connection?.releaseInterface(it) } }
        claimedInterfaces.clear()
        runCatching { connection?.close() }
        connection = null
        configInterface = null
        configInEp = null
        configOutEp = null
        gamepadInEp = null
        currentDevice = null
        updateState { copy(connectionState = ConnectionState.DISCONNECTED) }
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
