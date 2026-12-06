package io.github.openshooter3.driver

data class DriverResolution(
    val driver: ControllerDriver?,
    val confidence: DriverMatchConfidence
)

/**
 * Registry of supported vendor protocol drivers.
 * Future brands and models register here without modifying the USB host transport.
 */
object ControllerRegistry {
    private val drivers: List<ControllerDriver> = listOf(
        FantechShooter3Driver
    )

    val genericDiagnosticCapabilities = ControllerCapabilities(
        driverId = "generic-diagnostic",
        displayName = "Unrecognized USB Controller",
        brand = "Generic",
        maxProfiles = 1,
        supportsButtonMapping = false,
        supportsStickDeadzones = false,
        supportsTriggerDeadzones = false,
        supportsQuickTriggers = false,
        supportsMotionGyro = false,
        supportsRumble = false,
        supportsCalibration = false,
        supportsFactoryReset = false,
        supportsFirmwareDfu = false,
        supportsMacros = false
    )

    fun registeredDrivers(): List<ControllerDriver> = drivers

    fun resolve(hint: DriverUsbHint): DriverResolution {
        var bestDriver: ControllerDriver? = null
        var bestConfidence = DriverMatchConfidence.NONE
        for (driver in drivers) {
            val confidence = driver.match(hint)
            if (confidence.ordinal > bestConfidence.ordinal) {
                bestDriver = driver
                bestConfidence = confidence
                if (confidence == DriverMatchConfidence.CONFIG_CAPABLE) break
            }
        }
        return DriverResolution(bestDriver, bestConfidence)
    }
}
