package io.github.openshooter3.driver

import io.github.openshooter3.protocol.ControllerProfile
import io.github.openshooter3.protocol.GamepadInputState
import io.github.openshooter3.protocol.HidCommands
import io.github.openshooter3.protocol.HidConstants
import io.github.openshooter3.protocol.HidResponse
import io.github.openshooter3.protocol.ProfileCodec

/**
 * Clean-room USB HID protocol driver for Fantech Shooter III (WGP13S, Model T7, JieLi AC695X).
 */
object FantechShooter3Driver : ControllerDriver {
    override val id: String = "fantech-wgp13s"

    override val capabilities = ControllerCapabilities(
        driverId = id,
        displayName = "Shooter III (WGP13S)",
        brand = "Fantech",
        maxProfiles = 4,
        supportsButtonMapping = true,
        supportsStickDeadzones = true,
        supportsTriggerDeadzones = true,
        supportsQuickTriggers = true,
        supportsMotionGyro = true,
        supportsRumble = true,
        supportsCalibration = true,
        supportsFactoryReset = true,
        supportsFirmwareDfu = true,
        supportsMacros = false
    )

    override fun match(hint: DriverUsbHint): DriverMatchConfidence {
        val isConfigVidPid = hint.vendorId == HidConstants.VID_CONFIG &&
            hint.productId == HidConstants.PID_CONFIG
        val hasFff0 = hint.hidReportDescriptors.any { containsVendorUsagePageFff0(it) }
        if (isConfigVidPid || hasFff0) {
            return DriverMatchConfidence.CONFIG_CAPABLE
        }

        val knownOtherMode =
            (hint.vendorId == HidConstants.VID_DONGLE_ALT1 && hint.productId == HidConstants.PID_DONGLE_ALT1) ||
                (hint.vendorId == HidConstants.VID_DONGLE_ALT2 && hint.productId == HidConstants.PID_DONGLE_ALT2) ||
                hint.vendorId == HidConstants.VID_JIELI_DFU ||
                hint.vendorId == HidConstants.VID_CONFIG ||
                hint.vendorId == HidConstants.VID_DONGLE_ALT1 ||
                (hint.vendorId == 0x05AC && hint.productId == 0x033E) ||
                (hint.vendorId == 0x045E && hint.productId == 0x028E)
        return if (knownOtherMode) {
            DriverMatchConfidence.FALLBACK_OTHER_MODE
        } else {
            DriverMatchConfidence.NONE
        }
    }

    override fun modeGuidance(vendorId: Int, productId: Int): String =
        "Connected in non-config mode (0x%04X:0x%04X). Switch WGP13S to PC XInput mode (0x045E:0x028E) for full configuration, or tap 'Dump USB Info' below."
            .format(vendorId, productId)

    override fun buildEnterConfigCommand(): ByteArray = HidCommands.enterProfileConfig()
    override fun buildExitConfigCommand(save: Boolean): ByteArray = HidCommands.exitProfileConfig(save)
    override fun buildHeartbeatCommand(testMode: Boolean): ByteArray = HidCommands.heartbeat(testMode)
    override fun buildReadFirmwareCommand(): ByteArray = HidCommands.readFirmwareVersion()
    override fun buildReadDeviceInfoCommand(profileIndex: Int): ByteArray = HidCommands.readDeviceInfo(profileIndex)
    override fun buildSwitchProfileCommand(profileIndex: Int): ByteArray = HidCommands.switchProfile(profileIndex)
    override fun buildReadProfileCommands(profileIndex: Int): List<ByteArray> = HidCommands.readProfileChunks(profileIndex)
    override fun buildWriteProfileCommands(profile: ControllerProfile, profileIndex: Int): List<ByteArray> =
        HidCommands.writeProfileChunks(encodeProfile(profile), profileIndex)
    override fun buildVibrationCommand(left: Int, right: Int): ByteArray = HidCommands.vibration(left, right)
    override fun buildCalibrationCommand(state: Int): ByteArray = HidCommands.setCalibrationState(state)

    override fun parseConfigPacket(pkt: ByteArray): HidResponse? =
        if (pkt.isNotEmpty() && pkt[0] == HidConstants.REPORT_ID_IN) HidResponse.parse(pkt) else null

    override fun parseInputReport(pkt: ByteArray): GamepadInputState? =
        GamepadInputState.parseHidReport(pkt)

    fun containsVendorUsagePageFff0(descriptor: ByteArray): Boolean =
        descriptor.size >= 3 && (0..descriptor.size - 3).any { idx ->
            descriptor[idx] == 0x06.toByte() &&
                descriptor[idx + 1] == 0xF0.toByte() &&
                descriptor[idx + 2] == 0xFF.toByte()
        }
}
