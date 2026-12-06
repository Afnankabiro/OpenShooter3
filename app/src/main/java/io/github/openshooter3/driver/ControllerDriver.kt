package io.github.openshooter3.driver

import io.github.openshooter3.protocol.ControllerProfile
import io.github.openshooter3.protocol.GamepadInputState
import io.github.openshooter3.protocol.HidResponse
import io.github.openshooter3.protocol.ProfileCodec

/**
 * Declares which hardware configuration features a controller driver exposes in the UI.
 */
data class ControllerCapabilities(
    val driverId: String,
    val displayName: String,
    val brand: String,
    val maxProfiles: Int = 4,
    val supportsButtonMapping: Boolean = true,
    val supportsStickDeadzones: Boolean = true,
    val supportsTriggerDeadzones: Boolean = true,
    val supportsQuickTriggers: Boolean = true,
    val supportsMotionGyro: Boolean = true,
    val supportsRumble: Boolean = true,
    val supportsCalibration: Boolean = true,
    val supportsFactoryReset: Boolean = true,
    val supportsFirmwareDfu: Boolean = true,
    val supportsMacros: Boolean = false
)

enum class DriverMatchConfidence {
    /** Device does not belong to this driver. */
    NONE,
    /** Device matches a known non-config mode (e.g. Switch/DInput/bootloader recovery). */
    FALLBACK_OTHER_MODE,
    /** Device exposes an active configuration interface supported by this driver. */
    CONFIG_CAPABLE
}

data class DriverUsbHint(
    val vendorId: Int,
    val productId: Int,
    val productName: String? = null,
    val interfaceClasses: List<Int> = emptyList(),
    val hidReportDescriptors: List<ByteArray> = emptyList()
)

/**
 * Protocol driver contract for a controller model or firmware family.
 */
interface ControllerDriver {
    val id: String
    val capabilities: ControllerCapabilities

    fun match(hint: DriverUsbHint): DriverMatchConfidence

    fun modeGuidance(vendorId: Int, productId: Int): String? = null

    fun buildEnterConfigCommand(): ByteArray? = null
    fun buildExitConfigCommand(save: Boolean): ByteArray? = null
    fun buildHeartbeatCommand(testMode: Boolean): ByteArray? = null
    fun buildReadFirmwareCommand(): ByteArray? = null
    fun buildReadDeviceInfoCommand(profileIndex: Int): ByteArray? = null
    fun buildSwitchProfileCommand(profileIndex: Int): ByteArray? = null
    fun buildReadProfileCommands(profileIndex: Int): List<ByteArray> = emptyList()
    fun buildWriteProfileCommands(profile: ControllerProfile, profileIndex: Int): List<ByteArray> = emptyList()
    fun buildVibrationCommand(left: Int, right: Int): ByteArray? = null
    fun buildCalibrationCommand(state: Int): ByteArray? = null

    fun parseConfigPacket(pkt: ByteArray): HidResponse? = null
    fun parseInputReport(pkt: ByteArray): GamepadInputState? = null

    fun decodeProfile(bytes: ByteArray): ControllerProfile = ProfileCodec.decode(bytes)
    fun encodeProfile(profile: ControllerProfile): ByteArray = ProfileCodec.encode(profile)
    fun factoryDefaultProfile(profileIndex: Int, preserveRawFrom: ByteArray?): ControllerProfile =
        ProfileCodec.factoryDefault(profileIndex, preserveRawFrom)
}
