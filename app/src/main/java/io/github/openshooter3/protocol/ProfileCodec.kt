package io.github.openshooter3.protocol

/**
 * Exact 1117-byte binary profile codec matching the Shooter III WGP13S (v2.13) firmware layout.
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
    NC(255, "Unmapped (NC)");

    companion object {
        fun fromCode(code: Int): GamepadButton? = entries.find { it.code == code }
    }
}

data class StickConfig(
    val centerDeadzone: Int = 10,
    val edgeDeadzone: Int = 100,
    val rawDeadzone: Boolean = false
)

data class TriggerConfig(
    val leftCenterDeadzone: Int = 0,
    val leftEdgeDeadzone: Int = 100,
    val rightCenterDeadzone: Int = 0,
    val rightEdgeDeadzone: Int = 100,
    val leftQuickTrigger: Boolean = false,
    val rightQuickTrigger: Boolean = false
)

data class MotorConfig(
    val leftVibration: Int = 70,
    val rightVibration: Int = 70
) {
    companion object {
        val LEVELS = listOf(0, 40, 70, 100)
        fun snapToLevel(value: Int): Int =
            LEVELS.minByOrNull { kotlin.math.abs(it - value.coerceIn(0, 100)) } ?: 70
    }
}

data class MotionConfig(
    val activateBehavior: Int = 0, // 0=Off, 1=Press to turn on, 2=Always On, 3=Press to turn off
    val activateButton: GamepadButton = GamepadButton.NC,
    val mapToRightStick: Boolean = true, // true=Aim (RS), false=Steer (LS)
    val activeAxis: Int = 0, // 0=X+Y, 1=Vertical(Y), 2=Horizontal(X)
    val motionAxis: Int = 0, // 0=Yaw+Roll, 1=Yaw, 2=Roll
    val invertX: Boolean = false,
    val invertY: Boolean = false,
    val responseLevel: Int = 2, // 1=Aggressive, 2=Default, 3=Smooth, 4=Custom
    val antiDeadzone: Int = 0,
    val originalData1: Int = 47,
    val targetData1: Int = 24,
    val originalData2: Int = 255,
    val targetData2: Int = 127
)

data class ControllerProfile(
    val profileName: String = "Profile 1",
    val motor: MotorConfig = MotorConfig(),
    val leftStick: StickConfig = StickConfig(),
    val rightStick: StickConfig = StickConfig(),
    val triggers: TriggerConfig = TriggerConfig(),
    val motion: MotionConfig = MotionConfig(),
    val swapDpadAndLeftStick: Boolean = false,
    val dpadDiagonalLock: Boolean = false,
    val abxySwitch: Boolean = false,
    val keyMappings: Map<GamepadButton, GamepadButton> = defaultMappings(),
    val rawBytes: ByteArray = ByteArray(HidConstants.PROFILE_LENGTH)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ControllerProfile) return false
        return profileName == other.profileName &&
            motor == other.motor &&
            leftStick == other.leftStick &&
            rightStick == other.rightStick &&
            triggers == other.triggers &&
            motion == other.motion &&
            swapDpadAndLeftStick == other.swapDpadAndLeftStick &&
            dpadDiagonalLock == other.dpadDiagonalLock &&
            abxySwitch == other.abxySwitch &&
            keyMappings == other.keyMappings &&
            rawBytes.contentEquals(other.rawBytes)
    }

    override fun hashCode(): Int {
        var result = profileName.hashCode()
        result = 31 * result + motor.hashCode()
        result = 31 * result + leftStick.hashCode()
        result = 31 * result + rightStick.hashCode()
        result = 31 * result + triggers.hashCode()
        result = 31 * result + motion.hashCode()
        result = 31 * result + swapDpadAndLeftStick.hashCode()
        result = 31 * result + dpadDiagonalLock.hashCode()
        result = 31 * result + abxySwitch.hashCode()
        result = 31 * result + keyMappings.hashCode()
        result = 31 * result + rawBytes.contentHashCode()
        return result
    }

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
    private const val MOTOR_LEN = 2
    private const val AUDIO_LEN = 5
    private const val SENSOR_LEN = 10
    private const val RESERVE_LEN = 7
    private const val MAPPING_LEN = 4
    private const val FUNCTION_KEY_LEN = 125
    private const val TRIGGER_LEN = 11
    private const val STICK_LEN = 16

    // Offsets verified against main.js ($e.Values / ot) and live WGP13S v2.13 dump
    private const val OFF_NAME = 0
    private const val OFF_DPLSRS = 32
    private const val OFF_MOTOR = 34
    private const val OFF_SENSOR = 41
    private const val OFF_RESERVE = 51
    private const val OFF_STANDARD_BUTTONS = 58
    private const val OFF_FL1 = 122
    private const val OFF_FR1 = 247
    private const val OFF_L2 = 372
    private const val OFF_R2 = 383
    private const val OFF_LEFT_STICK = 394
    private const val OFF_RIGHT_STICK = 410
    private const val OFF_RGB = 426

    private val STANDARD_BUTTON_ORDER = listOf(
        GamepadButton.UP, GamepadButton.DOWN, GamepadButton.LEFT, GamepadButton.RIGHT,
        GamepadButton.L1, GamepadButton.R1, GamepadButton.L3, GamepadButton.R3,
        GamepadButton.CRO, GamepadButton.CIR, GamepadButton.SQU, GamepadButton.TRI,
        GamepadButton.PS, GamepadButton.SEL, GamepadButton.STA, GamepadButton.CAMERA
    )

    fun decode(bytes: ByteArray): ControllerProfile {
        val raw = if (bytes.size >= HidConstants.PROFILE_LENGTH) {
            bytes.copyOf(HidConstants.PROFILE_LENGTH)
        } else {
            ByteArray(HidConstants.PROFILE_LENGTH).also { System.arraycopy(bytes, 0, it, 0, bytes.size) }
        }

        val name = raw.copyOfRange(OFF_NAME, OFF_NAME + NAME_LEN)
            .toString(Charsets.UTF_8)
            .substringBefore('\u0000')
            .trim()
            .ifEmpty { "Profile 1" }

        val leftVib = MotorConfig.snapToLevel(raw[OFF_MOTOR].toInt() and 0xFF)
        val rightVib = MotorConfig.snapToLevel(raw[OFF_MOTOR + 1].toInt() and 0xFF)

        val swapDpadLs = (raw[OFF_RESERVE].toInt() and 0xFF) == 1 && (raw[OFF_RESERVE + 1].toInt() and 0xFF) == 1
        val qtLeft = (raw[OFF_RESERVE + 2].toInt() and 0xFF) == 1
        val qtRight = (raw[OFF_RESERVE + 3].toInt() and 0xFF) == 1
        val dpadLock = (raw[OFF_RESERVE + 4].toInt() and 0xFF) == 1
        val abxySwitch = (raw[OFF_RESERVE + 5].toInt() and 0xFF) == 1

        val mappings = mutableMapOf<GamepadButton, GamepadButton>()
        STANDARD_BUTTON_ORDER.forEachIndexed { idx, slot ->
            val off = OFF_STANDARD_BUTTONS + idx * MAPPING_LEN
            val flags = raw[off + 1].toInt() and 0xFF
            val mapEn = (flags and 0x04) != 0
            val mapVal = raw[off + 3].toInt() and 0xFF
            mappings[slot] = if (mapEn && mapVal > 0) GamepadButton.fromCode(mapVal) ?: slot else slot
        }

        for ((slot, off) in listOf(GamepadButton.FL1 to OFF_FL1, GamepadButton.FR1 to OFF_FR1)) {
            val flags = raw[off + 1].toInt() and 0xFF
            val mapEn = (flags and 0x04) != 0
            val mapVal = raw[off + 3].toInt() and 0xFF
            mappings[slot] = if (mapEn && mapVal > 0) GamepadButton.fromCode(mapVal) ?: slot else slot
        }

        val l2MapVal = raw[OFF_L2 + 5].toInt() and 0xFF
        mappings[GamepadButton.L2] = if (l2MapVal > 0) GamepadButton.fromCode(l2MapVal) ?: GamepadButton.L2 else GamepadButton.L2
        val r2MapVal = raw[OFF_R2 + 5].toInt() and 0xFF
        mappings[GamepadButton.R2] = if (r2MapVal > 0) GamepadButton.fromCode(r2MapVal) ?: GamepadButton.R2 else GamepadButton.R2

        val l2DeadEn = ((raw[OFF_L2 + 1].toInt() and 0xFF) and 0x02) != 0
        val r2DeadEn = ((raw[OFF_R2 + 1].toInt() and 0xFF) and 0x02) != 0
        val triggers = TriggerConfig(
            leftCenterDeadzone = if (l2DeadEn) (raw[OFF_L2 + 3].toInt() and 0xFF).coerceIn(0, 99) else 0,
            leftEdgeDeadzone = if (l2DeadEn) (raw[OFF_L2 + 4].toInt() and 0xFF).coerceIn(1, 100) else 100,
            rightCenterDeadzone = if (r2DeadEn) (raw[OFF_R2 + 3].toInt() and 0xFF).coerceIn(0, 99) else 0,
            rightEdgeDeadzone = if (r2DeadEn) (raw[OFF_R2 + 4].toInt() and 0xFF).coerceIn(1, 100) else 100,
            leftQuickTrigger = qtLeft,
            rightQuickTrigger = qtRight
        )

        val leftStick = decodeStick(raw, OFF_LEFT_STICK)
        val rightStick = decodeStick(raw, OFF_RIGHT_STICK)
        val motion = decodeMotion(raw, OFF_SENSOR)

        return ControllerProfile(
            profileName = name,
            motor = MotorConfig(leftVib, rightVib),
            leftStick = leftStick,
            rightStick = rightStick,
            triggers = triggers,
            motion = motion,
            swapDpadAndLeftStick = swapDpadLs,
            dpadDiagonalLock = dpadLock,
            abxySwitch = abxySwitch,
            keyMappings = mappings,
            rawBytes = raw
        )
    }

    fun encode(profile: ControllerProfile): ByteArray {
        val out = profile.rawBytes.copyOf(HidConstants.PROFILE_LENGTH)

        // Profile Name (32B zero-padded)
        out.fill(0, OFF_NAME, OFF_NAME + NAME_LEN)
        val nameBytes = profile.profileName.toByteArray(Charsets.UTF_8)
        System.arraycopy(nameBytes, 0, out, OFF_NAME, minOf(nameBytes.size, NAME_LEN - 1))

        // Motor (2B discrete levels: 0, 40, 70, 100)
        out[OFF_MOTOR] = MotorConfig.snapToLevel(profile.motor.leftVibration).toByte()
        out[OFF_MOTOR + 1] = MotorConfig.snapToLevel(profile.motor.rightVibration).toByte()

        // Motion / Gyro Sensor (10B at offset 41..50)
        encodeMotion(out, OFF_SENSOR, profile.motion)

        // Reserve (7B)
        out[OFF_RESERVE] = if (profile.swapDpadAndLeftStick) 1 else 0
        out[OFF_RESERVE + 1] = if (profile.swapDpadAndLeftStick) 1 else 0
        out[OFF_RESERVE + 2] = if (profile.triggers.leftQuickTrigger) 1 else 0
        out[OFF_RESERVE + 3] = if (profile.triggers.rightQuickTrigger) 1 else 0
        out[OFF_RESERVE + 4] = if (profile.dpadDiagonalLock) 1 else 0
        out[OFF_RESERVE + 5] = if (profile.abxySwitch) 1 else 0

        // Standard 16 buttons (4B each)
        STANDARD_BUTTON_ORDER.forEachIndexed { idx, slot ->
            val off = OFF_STANDARD_BUTTONS + idx * MAPPING_LEN
            val mapped = profile.keyMappings[slot] ?: slot
            val mapEn = mapped != slot
            val turboBit = (out[off + 1].toInt() and 0x01)
            out[off] = 1
            out[off + 1] = ((if (mapEn) 0x04 else 0) or turboBit).toByte()
            out[off + 3] = mapped.code.toByte()
        }

        // Back paddles FL1 (L4) & FR1 (R4) (125B each, preserving macro bytes [4..124])
        for ((slot, off) in listOf(GamepadButton.FL1 to OFF_FL1, GamepadButton.FR1 to OFF_FR1)) {
            val mapped = profile.keyMappings[slot] ?: slot
            val turboBit = (out[off + 1].toInt() and 0x01)
            out[off] = 1
            out[off + 1] = (0x04 or turboBit).toByte()
            out[off + 3] = mapped.code.toByte()
        }

        // Triggers L2 & R2 (11B each)
        encodeTrigger(out, OFF_L2, GamepadButton.L2, profile.keyMappings[GamepadButton.L2] ?: GamepadButton.L2,
            profile.triggers.leftCenterDeadzone, profile.triggers.leftEdgeDeadzone)
        encodeTrigger(out, OFF_R2, GamepadButton.R2, profile.keyMappings[GamepadButton.R2] ?: GamepadButton.R2,
            profile.triggers.rightCenterDeadzone, profile.triggers.rightEdgeDeadzone)

        // Sticks (16B each)
        encodeStick(out, OFF_LEFT_STICK, profile.leftStick)
        encodeStick(out, OFF_RIGHT_STICK, profile.rightStick)

        return out
    }

    /**
     * Builds a clean factory-default profile matching Fantech Shooter III (`Rn` in main.js)
     * with zeroed turbo flags, macro payloads, and remappings.
     */
    fun factoryDefault(profileIndex: Int = 1, preserveRgbFrom: ByteArray? = null): ControllerProfile {
        val cleanRaw = ByteArray(HidConstants.PROFILE_LENGTH)
        if (preserveRgbFrom != null && preserveRgbFrom.size >= HidConstants.PROFILE_LENGTH) {
            System.arraycopy(
                preserveRgbFrom,
                OFF_RGB,
                cleanRaw,
                OFF_RGB,
                HidConstants.PROFILE_LENGTH - OFF_RGB
            )
        }
        // Dplsrs (RaiseWakeUp = false -> 1, ReportRate = 0 -> 0) and StandbyTime = 10 min
        cleanRaw[OFF_DPLSRS] = 1
        cleanRaw[OFF_DPLSRS + 1] = 0
        cleanRaw[OFF_RESERVE + 6] = 10
        STANDARD_BUTTON_ORDER.indices.forEach { idx ->
            cleanRaw[OFF_STANDARD_BUTTONS + idx * MAPPING_LEN + 2] = 12
        }
        cleanRaw[OFF_FL1 + 2] = 12
        cleanRaw[OFF_FR1 + 2] = 12
        cleanRaw[OFF_L2 + 2] = 12
        cleanRaw[OFF_R2 + 2] = 12

        val defaultProfile = ControllerProfile(
            profileName = "Profile ${profileIndex.coerceIn(1, 4)}",
            motor = MotorConfig(leftVibration = 70, rightVibration = 70),
            leftStick = StickConfig(centerDeadzone = 5, edgeDeadzone = 100, rawDeadzone = false),
            rightStick = StickConfig(centerDeadzone = 5, edgeDeadzone = 100, rawDeadzone = false),
            triggers = TriggerConfig(
                leftCenterDeadzone = 5,
                leftEdgeDeadzone = 95,
                rightCenterDeadzone = 5,
                rightEdgeDeadzone = 95,
                leftQuickTrigger = false,
                rightQuickTrigger = false
            ),
            motion = MotionConfig(
                originalData1 = 0,
                targetData1 = 0,
                originalData2 = 255,
                targetData2 = 127
            ),
            swapDpadAndLeftStick = false,
            dpadDiagonalLock = false,
            abxySwitch = false,
            keyMappings = ControllerProfile.defaultMappings(),
            rawBytes = cleanRaw
        )
        return defaultProfile.copy(rawBytes = encode(defaultProfile))
    }

    private fun encodeTrigger(
        out: ByteArray,
        off: Int,
        slot: GamepadButton,
        mapped: GamepadButton,
        centerDz: Int,
        edgeDz: Int
    ) {
        val prevFlags = out[off + 1].toInt() and 0xFF
        val linearBit = prevFlags and 0x08
        val turboBit = prevFlags and 0x01
        val mapBit = if (mapped != slot) 0x04 else 0
        out[off] = 1
        out[off + 1] = (linearBit or mapBit or 0x02 or turboBit).toByte()
        out[off + 3] = centerDz.coerceIn(0, 99).toByte()
        out[off + 4] = edgeDz.coerceIn(1, 100).toByte()
        out[off + 5] = mapped.code.toByte()
    }

    private fun decodeStick(buf: ByteArray, off: Int): StickConfig {
        val deadEn = (buf[off + 1].toInt() and 0xFF) != 0
        var center = buf[off + 2].toInt() and 0xFF
        val rawByte = buf[off + 10].toInt() and 0xFF
        val rawDz = (rawByte and 0x80) != 0
        var edge = rawByte and 0x7F
        if (!deadEn || edge < center) {
            center = 10
            edge = 100
        }
        return StickConfig(
            centerDeadzone = center.coerceIn(0, 99),
            edgeDeadzone = edge.coerceIn(1, 100),
            rawDeadzone = rawDz
        )
    }

    private fun encodeStick(buf: ByteArray, off: Int, stick: StickConfig) {
        buf[off] = 1
        buf[off + 1] = 1
        buf[off + 2] = stick.centerDeadzone.coerceIn(0, 99).toByte()
        buf[off + 9] = 1
        val edgeByte = stick.edgeDeadzone.coerceIn(1, 100) or (if (stick.rawDeadzone) 0x80 else 0)
        buf[off + 10] = edgeByte.toByte()
    }

    private fun decodeMotion(buf: ByteArray, off: Int): MotionConfig {
        val b0 = buf[off].toInt() and 0xFF
        val b1 = buf[off + 1].toInt() and 0xFF
        val bit1 = (b0 and (1 shl 1)) != 0
        val bit7 = (b0 and (1 shl 7)) != 0
        val activateBehavior = when {
            b1 == 1 -> 2 // Always On
            bit1 -> 1    // Press to turn on
            bit7 -> 3    // Press to turn off
            else -> 0    // Off
        }
        val activeAxis = if ((b0 and (1 shl 2)) != 0) 1 else 0
        val invertY = (b0 and (1 shl 3)) != 0
        val invertX = (b0 and (1 shl 4)) != 0
        val bit5 = (b0 and (1 shl 5)) != 0
        val bit6 = (b0 and (1 shl 6)) != 0
        val motionAxis = when {
            bit5 && bit6 -> 0
            bit5 -> 1
            else -> 2
        }
        val btnCode = buf[off + 2].toInt() and 0xFF
        val actBtn = if (btnCode > 0) GamepadButton.fromCode(btnCode) ?: GamepadButton.NC else GamepadButton.NC
        val respLevel = (buf[off + 3].toInt() and 0xFF).let { if (it in 1..4) it else 2 }
        val antiDz = (buf[off + 4].toInt() and 0xFF).coerceIn(0, 100)
        var orig1 = buf[off + 5].toInt() and 0xFF
        var targ1 = buf[off + 6].toInt() and 0xFF
        var orig2 = buf[off + 7].toInt() and 0xFF
        var targ2 = buf[off + 8].toInt() and 0xFF
        if (respLevel == 2 && orig1 == 0 && targ1 == 0 && orig2 == 0 && targ2 == 0) {
            orig1 = 47; targ1 = 24; orig2 = 255; targ2 = 127
        }
        val mapToRs = (buf[off + 9].toInt() and 0xFF) != 1

        return MotionConfig(
            activateBehavior = activateBehavior,
            activateButton = actBtn,
            mapToRightStick = mapToRs,
            activeAxis = activeAxis,
            motionAxis = motionAxis,
            invertX = invertX,
            invertY = invertY,
            responseLevel = respLevel,
            antiDeadzone = antiDz,
            originalData1 = orig1,
            targetData1 = targ1,
            originalData2 = orig2,
            targetData2 = targ2
        )
    }

    private fun encodeMotion(buf: ByteArray, off: Int, m: MotionConfig) {
        val bit0 = 1
        val bit1 = if (m.activateBehavior == 1) 1 else 0
        val bit2 = if (m.activeAxis == 1) 1 else 0
        val bit3 = if (m.invertY) 1 else 0
        val bit4 = if (m.invertX) 1 else 0
        val bit5 = if (m.motionAxis == 0 || m.motionAxis == 1) 1 else 0
        val bit6 = if (m.motionAxis == 0 || m.motionAxis == 2) 1 else 0
        val bit7 = if (m.activateBehavior == 3) 1 else 0
        buf[off] = (bit0 or (bit1 shl 1) or (bit2 shl 2) or (bit3 shl 3) or
            (bit4 shl 4) or (bit5 shl 5) or (bit6 shl 6) or (bit7 shl 7)).toByte()
        buf[off + 1] = if (m.activateBehavior == 2) 1 else 0
        buf[off + 2] = m.activateButton.code.toByte()
        buf[off + 3] = m.responseLevel.coerceIn(1, 4).toByte()
        buf[off + 4] = m.antiDeadzone.coerceIn(0, 100).toByte()
        buf[off + 5] = m.originalData1.coerceIn(0, 255).toByte()
        buf[off + 6] = m.targetData1.coerceIn(0, 255).toByte()
        buf[off + 7] = m.originalData2.coerceIn(0, 255).toByte()
        buf[off + 8] = m.targetData2.coerceIn(0, 255).toByte()
        buf[off + 9] = if (!m.mapToRightStick) 1 else 0
    }
}
