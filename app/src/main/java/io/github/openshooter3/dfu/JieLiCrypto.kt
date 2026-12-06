package io.github.openshooter3.dfu

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Clean-room implementation of JieLi CRC-16/XMODEM, LFSR framing cipher, and .ufw container parser.
 */
object JieLiCrypto {
    const val SEED_DEFAULT_NO_KEY = 0xFFFF
    const val SEED_JSUD_BLOCK = 0x1011

    fun crc16Xmodem(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var crc = 0
        for (i in offset until (offset + length)) {
            crc = crc xor ((data[i].toInt() and 0xFF) shl 8)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) {
                    ((crc shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return crc
    }

    fun crypt(data: ByteArray, seed: Int): ByteArray {
        if (data.isEmpty()) return ByteArray(0)
        val out = data.copyOf()
        var cx = seed and 0xFFFF
        out[0] = (out[0].toInt() xor (cx and 0xFF)).toByte()
        for (i in 1 until out.size) {
            val al = (cx ushr 8) and 0xFF
            val cl = cx and 0xFF
            val bl = ((al ushr 7) xor 0x10) and 0xFF
            val dl = (((((bl and 1) shl 3) xor al) shl 1) or (cl ushr 7)) and 0xFF
            val newCl = (((((bl and 1) shl 4) xor cl) shl 1) or (bl and 1)) and 0xFF
            out[i] = (out[i].toInt() xor newCl).toByte()
            cx = (dl shl 8) or newCl
        }
        return out
    }
}

data class UfwEntry(
    val type: Int,
    val crc16: Int,
    val offset: Int,
    val length: Int,
    val name: String
)

data class UfwImage(
    val seed: Int,
    val headerCrc16: Int,
    val dataCrc16: Int,
    val fileSize: Int,
    val version: Int,
    val pid: String,
    val entries: List<UfwEntry>,
    val rawBytes: ByteArray
) {
    companion object {
        private const val HEADER_SIZE = 64
        private const val ENTRY_SIZE = 80

        fun parse(raw: ByteArray, candidateSeeds: List<Int> = listOf(JieLiCrypto.SEED_DEFAULT_NO_KEY)): UfwImage? {
            if (raw.size < 512) return null
            for (seed in candidateSeeds) {
                val hdr = JieLiCrypto.crypt(raw.copyOfRange(0, HEADER_SIZE), seed)
                val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
                val hdrCrc = bb.getShort(0).toInt() and 0xFFFF
                val calcCrc = JieLiCrypto.crc16Xmodem(hdr, 2, HEADER_SIZE - 2)
                if (hdrCrc != calcCrc) continue

                val dataCrc = bb.getShort(2).toInt() and 0xFFFF
                val fileSize = bb.getInt(4)
                val fileCount = bb.getShort(8).toInt() and 0xFFFF
                val version = bb.getShort(10).toInt() and 0xFFFF
                if (fileSize > raw.size || fileCount > 64) continue

                val pid = hdr.copyOfRange(16, 32).toString(Charsets.US_ASCII).substringBefore('\u0000').trim()
                val entries = mutableListOf<UfwEntry>()
                for (i in 0 until fileCount) {
                    val start = HEADER_SIZE + i * ENTRY_SIZE
                    if (start + ENTRY_SIZE > raw.size) break
                    val ent = JieLiCrypto.crypt(raw.copyOfRange(start, start + ENTRY_SIZE), seed)
                    val eb = ByteBuffer.wrap(ent).order(ByteOrder.LITTLE_ENDIAN)
                    val type = ent[0].toInt() and 0xFF
                    val ecrc = eb.getShort(2).toInt() and 0xFFFF
                    val eoff = eb.getInt(4)
                    val elen = eb.getInt(8)
                    val ename = ent.copyOfRange(16, 32).toString(Charsets.US_ASCII).substringBefore('\u0000').trim()
                    entries += UfwEntry(type, ecrc, eoff, elen, ename)
                }
                return UfwImage(seed, hdrCrc, dataCrc, fileSize, version, pid, entries, raw)
            }
            return null
        }
    }
}
