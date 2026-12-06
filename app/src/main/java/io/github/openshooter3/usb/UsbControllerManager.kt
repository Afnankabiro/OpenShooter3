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
    CONNECTED_CONFIG,
    CONNECTED_UDISK_DFU
}

data class ControllerSessionState(
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val deviceName: String = "No Controller Detected",
    val firmwareVersion: String = "--",
    val activeProfileIndex: Int = 1,
    val profile: ControllerProfile = ControllerProfile(),
    val inputState: GamepadInputState = GamepadInputState(),
    val calibrationStatus: HidResponse.CalibrationStatus? = null,
    val dfuProgress: Int? = null,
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
    private var configInterface: UsbInterface? = null
    private var configInEp: UsbEndpoint? = null
    private var configOutEp: UsbEndpoint? = null
    private var gamepadInterface: UsbInterface? = null
    private var gamepadInEp: UsbEndpoint? = null
    private var currentDevice: UsbDevice? = null

    private var readerJob: Job? = null
    private var heartbeatJob: Job? = null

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
                        updateState { copy(statusLog = "USB permission denied") }
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> scanAndConnect()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val dev = getParcelableDevice(intent)
                    if (dev?.deviceId == currentDevice?.deviceId) {
                        disconnect()
                    }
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
            context.registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(usbReceiver, filter)
        }
        scanAndConnect()
    }

    fun unregister() {
        runCatching { context.unregisterReceiver(usbReceiver) }
        disconnect()
    }

    fun scanAndConnect() {
        val devices = usbManager.deviceList.values
        val target = devices.firstOrNull { isSupportedUsbDevice(it) }
        if (target == null) {
            updateState {
                copy(
                    connectionState = ConnectionState.DISCONNECTED,
                    deviceName = "No Controller Detected",
                    statusLog = "Connect Shooter III (0x0284:0x028C) via USB-OTG"
                )
            }
            return
        }

        if (usbManager.hasPermission(target)) {
            openDevice(target)
        } else {
            updateState {
                copy(
                    connectionState = ConnectionState.PERMISSION_REQUIRED,
                    deviceName = target.productName ?: "Shooter III",
                    statusLog = "Requesting USB permission..."
                )
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            val pi = PendingIntent.getBroadcast(context, 0, Intent(ACTION_USB_PERMISSION), flags)
            usbManager.requestPermission(target, pi)
        }
    }

    private fun isSupportedUsbDevice(dev: UsbDevice): Boolean {
        val vid = dev.vendorId
        val pid = dev.productId
        return (vid == HidConstants.VID_CONFIG && pid == HidConstants.PID_CONFIG) ||
            (vid == HidConstants.VID_DONGLE_ALT1 && pid == HidConstants.PID_DONGLE_ALT1) ||
            (vid == HidConstants.VID_DONGLE_ALT2 && pid == HidConstants.PID_DONGLE_ALT2) ||
            (vid == HidConstants.VID_JIELI_DFU)
    }

    private fun openDevice(device: UsbDevice) {
        disconnect()
        val conn = usbManager.openDevice(device)
        if (conn == null) {
            updateState { copy(statusLog = "Failed to open USB device") }
            return
        }

        currentDevice = device
        connection = conn

        // Check for USB Mass Storage (UDisk DFU mode)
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
            return
        }

        // Locate HID interfaces: claim vendor-specific HID interfaces for config & gamepad
        val hidInterfaces = (0 until device.interfaceCount)
            .map { device.getInterface(it) }
            .filter { it.interfaceClass == UsbConstants.USB_CLASS_HID }

        for (iface in hidInterfaces) {
            if (!conn.claimInterface(iface, true)) continue
            var inEp: UsbEndpoint? = null
            var outEp: UsbEndpoint? = null
            for (i in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(i)
                if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep
                if (ep.direction == UsbConstants.USB_DIR_OUT) outEp = ep
            }
            if (configInterface == null && outEp != null) {
                configInterface = iface
                configInEp = inEp
                configOutEp = outEp
            } else if (configInterface == null && inEp != null && iface.id == hidInterfaces.last().id) {
                configInterface = iface
                configInEp = inEp
            } else if (gamepadInterface == null && inEp != null) {
                gamepadInterface = iface
                gamepadInEp = inEp
            }
        }

        if (configInterface == null && hidInterfaces.isNotEmpty()) {
            val fallback = hidInterfaces.first()
            conn.claimInterface(fallback, true)
            configInterface = fallback
            for (i in 0 until fallback.endpointCount) {
                val ep = fallback.getEndpoint(i)
                if (ep.direction == UsbConstants.USB_DIR_IN) configInEp = ep
                if (ep.direction == UsbConstants.USB_DIR_OUT) configOutEp = ep
            }
        }

        updateState {
            copy(
                connectionState = ConnectionState.CONNECTED_CONFIG,
                deviceName = device.productName ?: "Shooter III WGP13S",
                statusLog = "Connected — initializing session"
            )
        }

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
        readerJob?.cancel()
        readerJob = scope.launch {
            val buf = ByteArray(HidConstants.REPORT_SIZE)
            while (isActive) {
                val ep = configInEp ?: break
                val read = connection?.bulkTransfer(ep, buf, buf.size, 100) ?: -1
                if (read > 0) {
                    val pkt = buf.copyOf(read)
                    val dfuBlock = dfuAssembler.feedHidReport(pkt)
                    if (dfuBlock != null) {
                        dfuResponseWaiter?.invoke(dfuBlock)
                    } else if (pkt[0] == HidConstants.REPORT_ID_IN) {
                        handleConfigResponse(HidResponse.parse(pkt))
                    } else {
                        GamepadInputState.parseHidReport(pkt)?.let { gp ->
                            updateState { copy(inputState = gp) }
                        }
                    }
                }
                val gpEp = gamepadInEp
                if (gpEp != null) {
                    val gpRead = connection?.bulkTransfer(gpEp, buf, buf.size, 20) ?: -1
                    if (gpRead > 0) {
                        GamepadInputState.parseHidReport(buf.copyOf(gpRead))?.let { gp ->
                            updateState { copy(inputState = gp) }
                        }
                    }
                }
            }
        }
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                sendHid(HidCommands.heartbeat(testMode = false))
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
        // Fallback: HID Class SET_REPORT (Output report type = 0x02)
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

    /**
     * Wraps a 16-byte JieLi SCSI CDB in USB Mass Storage Bulk-Only Transport (CBW).
     */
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
        bb.putInt(0, 0x43425355) // "USBC"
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
        readerJob?.cancel()
        heartbeatJob?.cancel()
        configInterface?.let { runCatching { connection?.releaseInterface(it) } }
        gamepadInterface?.let { runCatching { connection?.releaseInterface(it) } }
        runCatching { connection?.close() }
        connection = null
        configInterface = null
        configInEp = null
        configOutEp = null
        gamepadInterface = null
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
