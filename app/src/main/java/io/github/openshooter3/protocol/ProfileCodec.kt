package io.github.openshooter3.protocol

/**
 * 1117-byte binary profile codec for Shooter III (WGP13S).
 */
enum class GamepadButton(val code: Int, val label: String) {
    UP(1, "D-Pad Up"),
    DOWN(2, "D-Pad Down"),
    LEFT(3, "D-Pad Left"),
    RIGHT(4, "D-Pad Right"),
    L1(5, "LB"),
    R1(6, "RB"),
    L3(7, "LSB (L3)"),
    R3(8, "RSB (R3)"),
    CRO(9, "A"),
    CIR(10, "B"),
    SQU(11, "X"),
    TRI(12, "Y"),
    PS(13, "Home"),
    SEL(14, "Select"),
    STA(15, "Start"),
    CAMERA(16, "Capture"),
    FL1(17, "L4 Paddle"),
    FR1(18, "R4 Paddle"),
    L2(19, "LT"),
    R2(20, "RT"),
    LS_UP(21, "LS Up"),
    LS_DOWN(22, "LS Down"),
    LS_LEFT(23, "LS Left"),
    LS_RIGHT(24, "LS Right"),
    RS_UP(25, "RS Up"),
    RS_DOWN(26, "RS Down"),
    RS_LEFT(27, "RS Left"),
    RS_RIGHT(28, "RS Right"),
    FL2(29, "L5 (Unused)"),
    FR2(30, "R5 (Unused)"),
    LEFT_PEDAL(31, "Left Pedal"),
    RIGHT_PEDAL(32, "Right Pedal"),
    NC(255, "Unmapped (NC)");

    companion object {
        fun fromCode(code: Int): GamepadButton? = entries.find { it.code == code }
    }
}

data class StickConfig(
    val deadzone: Int = 5,
    val horizontalReverse: Boolean = false,
    val verticalReverse: Boolean = false,
    val swapSticks: Boolean = false,
    val antiDeadzoneEnabled: Boolean = false,
    val antiDeadzone: Int = 0,
    val linearValue: Int = 0,
    val original1: Int = 0,
    val target1: Int = 0,
    val original2: Int = 0,
    val target2: Int = 0
)

data class MotorConfig(
    val leftVibration: Int = 50,
    val rightVibration: Int = 50
)

data class ControllerProfile(
    val profileName: String = "Profile 1",
    val motor: MotorConfig = MotorConfig(),
    val leftStick: StickConfig = StickConfig(),
    val rightStick: StickConfig = StickConfig(),
    val keyMappings: Map<GamepadButton, GamepadButton> = defaultMappings()
) {
    companion object {
        val MAPPABLE_SLOTS: List<GamepadButton> = listOf(
            GamepadButton.CRO, GamepadButton.CIR, GamepadButton.SQU, GamepadButton.TRI,
            GamepadButton.L1, GamepadButton.R1, GamepadButton.L2, GamepadButton.R2,
            GamepadButton.L3, GamepadButton.R3,
            GamepadButton.FL1, GamepadButton.FR1,
            GamepadButton.UP, GamepadButton.DOWN, GamepadButton.LEFT, GamepadButton.RIGHT,
            GamepadButton.SEL, GamepadButton.STA, GamepadButton.PS, GamepadButton.CAMERA
        )

        val TARGET_OPTIONS: List<GamepadButton> = listOf(
            GamepadButton.CRO, GamepadButton.CIR, GamepadButton.SQU, GamepadButton.TRI,
            GamepadButton.L1, GamepadButton.R1, GamepadButton.L2, GamepadButton.R2,
            GamepadButton.L3, GamepadButton.R3,
            GamepadButton.UP, GamepadButton.DOWN, GamepadButton.LEFT, GamepadButton.RIGHT,
            GamepadButton.SEL, GamepadButton.STA, GamepadButton.PS, GamepadButton.CAMERA,
            GamepadButton.NC
        )

        fun defaultMappings(): Map<GamepadButton, GamepadButton> =
            MAPPABLE_SLOTS.associateWith { it }
    }
}

object ProfileCodec {
    private const val NAME_LEN = 32
    private const val DPLSRS_LEN = 2
    private const val MOTOR_LEN = 6
    private const val AUDIO_LEN = 5
    private const val SENSOR_LEN = 13
    private const val MAPPING_LEN = 14
    private const val STICK_LEN = 16
    private const val WHEEL_LEN = 5

    // Exact 24-button binary sequence expected by the firmware
    private val BINARY_BUTTON_ORDER = listOf(
        GamepadButton.UP, GamepadButton.DOWN, GamepadButton.LEFT, GamepadButton.RIGHT,
        GamepadButton.L1, GamepadButton.R1, GamepadButton.L3, GamepadButton.R3,
        GamepadButton.FL1, GamepadButton.FL2, GamepadButton.FR1, GamepadButton.FR2,
        GamepadButton.L2, GamepadButton.R2,
        GamepadButton.CRO, GamepadButton.CIR, GamepadButton.SQU, GamepadButton.TRI,
        GamepadButton.LEFT_PEDAL, GamepadButton.RIGHT_PEDAL,
        GamepadButton.PS, GamepadButton.SEL, GamepadButton.STA, GamepadButton.CAMERA
    )

    fun decode(bytes: ByteArray): ControllerProfile {
        val padded = if (bytes.size >= HidConstants.PROFILE_LENGTH) {
            bytes
        } else {
            ByteArray(HidConstants.PROFILE_LENGTH).also { System.arraycopy(bytes, 0, it, 0, bytes.size) }
        }

        var cursor = 0
        val nameBytes = padded.copyOfRange(cursor, cursor + NAME_LEN)
        val rawName = nameBytes.toString(Charsets.UTF_8).substringBefore('\u0000').trim()
        cursor += NAME_LEN + DPLSRS_LEN

        val leftVib = decodeVibration(padded[cursor + 1].toInt() and 0xFF)
        val rightVib = decodeVibration(padded[cursor + 2].toInt() and 0xFF)
        cursor += MOTOR_LEN + AUDIO_LEN + SENSOR_LEN

        val mappings = mutableMapOf<GamepadButton, GamepadButton>()
        for (slot in BINARY_BUTTON_ORDER) {
            val mapVal = padded[cursor + 8].toInt() and 0xFF
            val target = if (mapVal > 0) GamepadButton.fromCode(mapVal) ?: slot else slot
            mappings[slot] = target
            cursor += MAPPING_LEN
        }

        val leftStick = decodeStick(padded, cursor, isLeft = true)
        cursor += STICK_LEN
        val rightStick = decodeStick(padded, cursor, isLeft = false)

        return ControllerProfile(
            profileName = rawName.ifEmpty { "Profile 1" },
            motor = MotorConfig(leftVib, rightVib),
            leftStick = leftStick,
            rightStick = rightStick,
            keyMappings = mappings
        )
    }

    fun encode(profile: ControllerProfile): ByteArray {
        val out = ByteArray(HidConstants.PROFILE_LENGTH)
        var cursor = 0

        val nameBytes = profile.profileName.toByteArray(Charsets.UTF_8)
        System.arraycopy(nameBytes, 0, out, cursor, minOf(nameBytes.size, NAME_LEN - 1))
        cursor += NAME_LEN + DPLSRS_LEN

        // Motor section (6 bytes)
        out[cursor + 1] = encodeVibration(profile.motor.leftVibration).toByte()
        out[cursor + 2] = encodeVibration(profile.motor.rightVibration).toByte()
        cursor += MOTOR_LEN + AUDIO_LEN + SENSOR_LEN

        // 24 button mapping blocks (14 bytes each)
        for (slot in BINARY_BUTTON_ORDER) {
            val mapped = profile.keyMappings[slot] ?: slot
            out[cursor] = 1
            out[cursor + 1] = 0b0100 // MappingEnabled (bit 2)
            out[cursor + 7] = 1
            out[cursor + 8] = mapped.code.toByte()
            cursor += MAPPING_LEN
        }

        encodeStick(out, cursor, profile.leftStick, profile.leftStick.swapSticks, isLeft = true)
        cursor += STICK_LEN
        encodeStick(out, cursor, profile.rightStick, profile.leftStick.swapSticks, isLeft = false)
        cursor += STICK_LEN

        // Wheel section defaults
        out[cursor + 3] = 4
        out[cursor + 4] = 4

        return out
    }

    private fun decodeVibration(raw: Int): Int = when (raw) {
        0 -> 50
        101 -> 0
        else -> raw.coerceIn(0, 100)
    }

    private fun encodeVibration(pct: Int): Int = if (pct <= 0) 101 else pct.coerceIn(1, 100)

    private fun decodeStick(buf: ByteArray, offset: Int, isLeft: Boolean): StickConfig {
        return StickConfig(
            deadzone = buf[offset + 2].toInt() and 0xFF,
            horizontalReverse = (buf[offset + 4].toInt() and 0xFF) == 1,
            verticalReverse = (buf[offset + 5].toInt() and 0xFF) == 1,
            swapSticks = isLeft && (buf[offset + 6].toInt() and 0xFF) == 2,
            antiDeadzoneEnabled = (buf[offset + 7].toInt() and 0xFF) == 1,
            antiDeadzone = buf[offset + 8].toInt() and 0xFF,
            linearValue = buf[offset + 11].toInt() and 0xFF,
            original1 = buf[offset + 12].toInt() and 0xFF,
            target1 = buf[offset + 13].toInt() and 0xFF,
            original2 = buf[offset + 14].toInt() and 0xFF,
            target2 = buf[offset + 15].toInt() and 0xFF
        )
    }

    private fun encodeStick(
        buf: ByteArray,
        offset: Int,
        stick: StickConfig,
        swapSticks: Boolean,
        isLeft: Boolean
    ) {
        val dzActive = stick.deadzone != 0
        val anyReverse = swapSticks || stick.horizontalReverse || stick.verticalReverse
        buf[offset + 1] = if (dzActive) 1 else 0
        buf[offset + 2] = stick.deadzone.coerceIn(0, 100).toByte()
        buf[offset + 3] = if (anyReverse) 1 else 0
        buf[offset + 4] = if (stick.horizontalReverse) 1 else 0
        buf[offset + 5] = if (stick.verticalReverse) 1 else 0
        buf[offset + 6] = when {
            swapSticks && isLeft -> 2 // PROFILE_INDEX_RSTICK
            swapSticks && !isLeft -> 1 // PROFILE_INDEX_LSTICK
            else -> 0
        }.toByte()
        buf[offset + 7] = if (stick.antiDeadzoneEnabled) 1 else 0
        buf[offset + 8] = stick.antiDeadzone.coerceIn(0, 100).toByte()
        buf[offset + 9] = 1 // Agile enabled
        buf[offset + 10] = 10
        buf[offset + 11] = stick.linearValue.toByte()
        buf[offset + 12] = stick.original1.toByte()
        buf[offset + 13] = stick.target1.toByte()
        buf[offset + 14] = stick.original2.toByte()
        buf[offset + 15] = stick.target2.toByte()
        buf[offset + 0] = 1
    }
}
