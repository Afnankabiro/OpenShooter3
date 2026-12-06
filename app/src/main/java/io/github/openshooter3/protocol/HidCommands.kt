package io.github.openshooter3.protocol

/**
 * USB IDs, HID report builders, and response parsers for the Shooter III (WGP13S) protocol.
 */
object HidConstants {
    const val VID_CONFIG = 0x0284 // 644
    const val PID_CONFIG = 0x028C // 652
    const val VID_DONGLE_ALT1 = 0x2563 // 9571
    const val PID_DONGLE_ALT1 = 0x0575 // 1397
    const val VID_DONGLE_ALT2 = 0x0283 // 643
    const val PID_DONGLE_ALT2 = 0x0001 // 1
    const val VID_JIELI_DFU = 0x4C4A // 19530

    const val REPORT_SIZE = 64
    const val PROFILE_LENGTH = 1117
    const val CHUNK_PAYLOAD_MAX = 55

    const val REPORT_ID_OUT: Byte = 0x0F
    const val REPORT_ID_IN: Byte = 0x10
    const val REPORT_ID_RUMBLE: Byte = 0x05
    const val MAGIC_CMD: Byte = 0x3C // 60
}

object HidCommands {
    private fun paddedReport(vararg prefix: Int): ByteArray {
        val buf = ByteArray(HidConstants.REPORT_SIZE)
        for (i in prefix.indices) {
            if (i < buf.size) buf[i] = (prefix[i] and 0xFF).toByte()
        }
        return buf
    }

    fun enterProfileConfig(): ByteArray = paddedReport(0x0F, 0x00, 0x00, 0x3C, 0x01)

    fun exitProfileConfig(save: Boolean): ByteArray =
        paddedReport(0x0F, 0x00, 0x00, 0x3C, 0x02, if (save) 1 else 0)

    fun readProfileChunks(profileIndex: Int): List<ByteArray> {
        var remaining = HidConstants.PROFILE_LENGTH
        var offset = 0
        val packets = mutableListOf<ByteArray>()
        while (remaining > 0) {
            val len = minOf(HidConstants.CHUNK_PAYLOAD_MAX, remaining)
            packets += paddedReport(
                0x0F, 0x00, 0x00, 0x3C, 0x04,
                profileIndex,
                (offset ushr 8) and 0xFF,
                offset and 0xFF,
                len
            )
            offset += len
            remaining -= len
        }
        return packets
    }

    fun writeProfileChunks(data: ByteArray, profileIndex: Int, startOffset: Int = 0): List<ByteArray> {
        val packets = mutableListOf<ByteArray>()
        var pos = 0
        while (pos < data.size) {
            val len = minOf(HidConstants.CHUNK_PAYLOAD_MAX, data.size - pos)
            val absOffset = startOffset + pos
            val pkt = ByteArray(HidConstants.REPORT_SIZE)
            pkt[0] = 0x0F
            pkt[1] = 0x00
            pkt[2] = 0x00
            pkt[3] = 0x3C
            pkt[4] = 0x03
            pkt[5] = profileIndex.toByte()
            pkt[6] = ((absOffset ushr 8) and 0xFF).toByte()
            pkt[7] = (absOffset and 0xFF).toByte()
            pkt[8] = len.toByte()
            System.arraycopy(data, pos, pkt, 9, len)
            packets += pkt
            pos += len
        }
        return packets
    }

    fun readDeviceInfo(profileIndex: Int = 1): ByteArray =
        paddedReport(0x0F, 0x00, 0x00, 0x3C, 0x04, profileIndex, 4, 93, 7)

    fun setDeviceId(profileIndex: Int, asciiId: String): ByteArray {
        val bytes = asciiId.take(6).padEnd(6, '0').toByteArray(Charsets.US_ASCII)
        val pkt = paddedReport(0x0F, 0x00, 0x00, 0x3C, 0x03, profileIndex, 4, 94, 6)
        System.arraycopy(bytes, 0, pkt, 9, minOf(6, bytes.size))
        return pkt
    }

    fun switchProfile(profileIndex: Int): ByteArray =
        paddedReport(0x0F, 0x00, 0x00, 0x3C, 0x03, 1, 4, 93, 1, profileIndex)

    fun readFirmwareVersion(): ByteArray = paddedReport(0x0F, 0x00, 0x00, 0x3C, 0x07)

    fun readCurrentProfile(): ByteArray = paddedReport(0x0F, 0x00, 0x00, 0x3C, 0x0B)

    fun readRgb(): ByteArray = paddedReport(0x0F, 0x00, 0x00, 0x3C, 0x09)

    fun setLightStatus(enabled: Boolean, mode: Int = 0): ByteArray =
        paddedReport(0x0F, 0x00, 0x00, 0x3C, 0xE0, if (enabled) 1 else 0, mode)

    fun heartbeat(testMode: Boolean = false): ByteArray =
        paddedReport(0x0F, 0x54, 0x34, 0x4B, if (testMode) 1 else 0) // "T4K"

    fun vibration(left: Int, right: Int): ByteArray {
        // HID ReportDesc defines Report ID 0x05 as 31 data bytes + 1 ID byte = 32 bytes
        val buf = ByteArray(32)
        buf[0] = 0x05
        buf[1] = 0x01
        buf[4] = right.coerceIn(0, 255).toByte()
        buf[5] = left.coerceIn(0, 255).toByte()
        return buf
    }

    fun setCalibrationState(state: Int): ByteArray =
        paddedReport(0x0F, 0x00, 0x00, 0x3C, 0xFD, state)

    fun enterUpgradeMode(): ByteArray = paddedReport(0x0F, 0x00, 0x00, 0x3C, 0xFC)

    fun goToUDiskMode(): ByteArray = paddedReport(0x0F, 0x00, 0x00, 0x3C, 0xF2)
}

sealed class HidResponse {
    data class Ack(val command: Int) : HidResponse()
    data class FirmwareVersion(val version: String) : HidResponse()
    data class DeviceInfo(val currentProfileIndex: Int, val deviceId: String) : HidResponse()
    data class ProfileChunk(val profileIndex: Int, val offset: Int, val data: ByteArray, val isComplete: Boolean) : HidResponse()
    data class CalibrationStatus(
        val mode: Int,
        val ltDone: Boolean,
        val rtDone: Boolean,
        val lsDone: Boolean,
        val rsDone: Boolean,
        val sensorDone: Boolean
    ) : HidResponse()
    data class ProfileChanged(val profileIndex: Int, val offset: Int, val length: Int) : HidResponse()
    data class Unknown(val raw: ByteArray) : HidResponse()

    companion object {
        fun parse(pkt: ByteArray): HidResponse {
            if (pkt.size < 9 || pkt[0] != HidConstants.REPORT_ID_IN) {
                return Unknown(pkt)
            }
            val cmd = pkt[4].toInt() and 0xFF
            return when (cmd) {
                5 -> { // ReadProfileAck
                    val offHi = pkt[6].toInt() and 0xFF
                    val offLo = pkt[7].toInt() and 0xFF
                    val len = pkt[8].toInt() and 0xFF
                    val offset = (offHi shl 8) or offLo
                    if (offHi == 4 && offLo == 93 && len == 7) {
                        val profileIdx = (pkt[9].toInt() and 0xFF).let { if (it in 1..4) it else 1 }
                        val idBytes = pkt.copyOfRange(10, minOf(16, pkt.size))
                        val id = idBytes.toString(Charsets.US_ASCII).trim('\u0000', ' ')
                        DeviceInfo(profileIdx, id)
                    } else {
                        val end = minOf(9 + len, pkt.size)
                        val chunk = pkt.copyOfRange(9, end)
                        ProfileChunk(
                            profileIndex = pkt[5].toInt() and 0xFF,
                            offset = offset,
                            data = chunk,
                            isComplete = (offset + len) == HidConstants.PROFILE_LENGTH
                        )
                    }
                }
                8 -> { // ReadFirmwareVersionAck
                    val end = minOf(13, pkt.size)
                    val verBytes = pkt.copyOfRange(5, end)
                    val parts = (0 until verBytes.size step 2).map { i ->
                        val chunk = verBytes.copyOfRange(i, minOf(i + 2, verBytes.size))
                        chunk.toString(Charsets.US_ASCII).trim('\u0000', ' ')
                    }.filter { it.isNotEmpty() }
                    val formatted = if (parts.size > 1) parts.drop(1).joinToString(".") else parts.joinToString(".")
                    FirmwareVersion(formatted.ifEmpty { "Unknown" })
                }
                11 -> { // ProfileChanged
                    val off = ((pkt[6].toInt() and 0xFF) shl 8) or (pkt[7].toInt() and 0xFF)
                    ProfileChanged(pkt[5].toInt() and 0xFF, off, pkt[8].toInt() and 0xFF)
                }
                254 -> { // CalibrationResponse
                    val mask = pkt[6].toInt() and 0xFF
                    CalibrationStatus(
                        mode = pkt[5].toInt() and 0xFF,
                        ltDone = (mask and 0x01) != 0,
                        rtDone = (mask and 0x02) != 0,
                        lsDone = (mask and 0x04) != 0,
                        rsDone = (mask and 0x08) != 0,
                        sensorDone = (mask and 0x10) != 0
                    )
                }
                1, 2, 3, 6, 7, 13 -> Ack(cmd)
                else -> Unknown(pkt)
            }
        }
    }
}

data class GamepadInputState(
    val leftStickX: Float = 0f,
    val leftStickY: Float = 0f,
    val rightStickX: Float = 0f,
    val rightStickY: Float = 0f,
    val leftTrigger: Int = 0,
    val rightTrigger: Int = 0,
    val dpadHat: Int = 0x0F,
    val buttons: Set<String> = emptySet(),
    val gyroX: Int = 0,
    val gyroY: Int = 0,
    val gyroZ: Int = 0,
    val accelX: Int = 0,
    val accelY: Int = 0,
    val accelZ: Int = 0,
    val rawStatusHex: String = "",
    val rawReportHex: String = ""
) {
    companion object {
        fun parseHidReport(buf: ByteArray): GamepadInputState? {
            if (buf.size < 10 || buf[0] != 0x01.toByte()) return null
            fun normX(raw: Int): Float {
                val v = raw - 128
                return if (v == 0) 0f else if (v > 0) v / 127f else v / 128f
            }
            fun normY(raw: Int): Float {
                val v = raw - 127
                return if (v == 0) 0f else if (v > 0) v / 127f else v / 128f
            }
            fun bit(byteIdx: Int, bitIdx: Int): Boolean =
                ((buf[byteIdx].toInt() and 0xFF) and (1 shl bitIdx)) != 0
            fun int16Le(offset: Int): Int {
                if (offset + 1 >= buf.size) return 0
                val lo = buf[offset].toInt() and 0xFF
                val hi = buf[offset + 1].toInt() and 0xFF
                val v = (hi shl 8) or lo
                return if (v >= 0x8000) v - 0x10000 else v
            }

            val hat = buf[5].toInt() and 0x0F
            val pressed = buildSet {
                if (hat in listOf(0, 1, 7)) add("Up")
                if (hat in listOf(1, 2, 3)) add("Right")
                if (hat in listOf(3, 4, 5)) add("Down")
                if (hat in listOf(5, 6, 7)) add("Left")
                if (bit(5, 4)) add("X")
                if (bit(5, 5)) add("A")
                if (bit(5, 6)) add("B")
                if (bit(5, 7)) add("Y")
                if (bit(6, 0)) add("LB")
                if (bit(6, 1)) add("RB")
                if (bit(6, 2)) add("LT")
                if (bit(6, 3)) add("RT")
                if (bit(6, 4)) add("Select")
                if (bit(6, 5)) add("Start")
                if (bit(6, 6)) add("LSB")
                if (bit(6, 7)) add("RSB")
                if (bit(7, 0)) add("Home")
                if (bit(7, 1)) add("Snap")
                if (bit(7, 2)) add("Btn7.2")
                if (bit(7, 3)) add("L4")
                if (bit(7, 4)) add("R4")
                if (bit(7, 5)) add("Turbo")
                if (bit(7, 6)) add("Btn7.6")
                if (bit(7, 7)) add("Btn7.7")
            }

            val statusHex = buf.copyOfRange(5, minOf(12, buf.size))
                .joinToString(" ") { "%02X".format(it) }
            val fullHex = buf.copyOfRange(0, minOf(32, buf.size))
                .joinToString(" ") { "%02X".format(it) }

            return GamepadInputState(
                leftStickX = normX(buf[1].toInt() and 0xFF),
                leftStickY = normY(buf[2].toInt() and 0xFF),
                rightStickX = normX(buf[3].toInt() and 0xFF),
                rightStickY = normY(buf[4].toInt() and 0xFF),
                leftTrigger = buf[8].toInt() and 0xFF,
                rightTrigger = buf[9].toInt() and 0xFF,
                dpadHat = hat,
                buttons = pressed,
                gyroX = int16Le(12),
                gyroY = int16Le(14),
                gyroZ = int16Le(16),
                accelX = int16Le(18),
                accelY = int16Le(20),
                accelZ = int16Le(22),
                rawStatusHex = statusHex,
                rawReportHex = fullHex
            )
        }
    }
}
