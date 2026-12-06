package io.github.openshooter3.dfu

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/**
 * JieLi HID DFU ("JSUD") 512-byte packet framing and 10-chunk 64-byte HID transport.
 */
object HidDfuProtocol {
    const val BLOCK_SIZE = 512
    const val CHUNK_DATA_MAX = 52
    const val HID_REPORT_SIZE = 64

    const val OP_HANDSHAKE = 0x00C0
    const val OP_QUERY_INFO = 0x00C1
    const val OP_VERIFY_COMPLETE = 0x00C2
    const val OP_DATA_CHUNK = 0x00C4
    const val OP_START_ERASE = 0x00C5
    const val OP_RESET = 0x00CA
    const val OP_FINALIZE_CHECK = 0x00CB

    fun buildControlBlock(
        opcode: Int,
        param1: Int = 0,
        param2: Int = 0,
        extraBytes: ByteArray? = null,
        nonce: Int = (System.currentTimeMillis() and 0xFFFFFFFFL).toInt()
    ): ByteArray {
        val block = ByteArray(BLOCK_SIZE)
        val bb = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN)
        val payloadLen = 0x18

        bb.putShort(16, opcode.toShort())
        bb.putInt(20, param1)
        bb.putInt(24, param2)
        if (extraBytes != null) {
            System.arraycopy(extraBytes, 0, block, 24, minOf(extraBytes.size, 16))
        }

        val payloadCrc = JieLiCrypto.crc16Xmodem(block, 16, payloadLen)
        return finalizeBlock(block, payloadLen, payloadCrc, nonce)
    }

    fun buildHandshakeBlock(sdkId: Int = 0x55AA55AA.toInt()): ByteArray {
        val rand = Random.nextBytes(16)
        return buildControlBlock(OP_HANDSHAKE, param1 = sdkId, extraBytes = rand)
    }

    fun buildQueryInfoBlock(toolId: Int = 0x5A5A): ByteArray =
        buildControlBlock(OP_QUERY_INFO, param1 = toolId and 0xFFFF)

    fun buildStartEraseBlock(crcOrAddr: Int, length: Int): ByteArray =
        buildControlBlock(OP_START_ERASE, param1 = crcOrAddr, param2 = length)

    fun buildDataBlock(targetOffset: Int, data: ByteArray, offset: Int, length: Int): ByteArray {
        require(length in 1..256) { "DFU data chunk length must be 1..256" }
        val block = ByteArray(BLOCK_SIZE)
        val bb = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN)
        val payloadLen = length + 0x18

        bb.putShort(16, OP_DATA_CHUNK.toShort())
        bb.putInt(20, targetOffset)
        val dataCrc = JieLiCrypto.crc16Xmodem(data, offset, length)
        bb.putShort(26, dataCrc.toShort())
        bb.putInt(28, length)
        System.arraycopy(data, offset, block, 32, length)

        val payloadCrc = JieLiCrypto.crc16Xmodem(block, 16, payloadLen)
        val nonce = (System.currentTimeMillis() and 0xFFFFFFFFL).toInt()
        return finalizeBlock(block, payloadLen, payloadCrc, nonce)
    }

    fun buildFinalizeCheckBlock(crcOrAddr: Int, length: Int): ByteArray =
        buildControlBlock(OP_FINALIZE_CHECK, param1 = crcOrAddr, param2 = length)

    fun buildVerifyCompleteBlock(): ByteArray = buildControlBlock(OP_VERIFY_COMPLETE)

    fun buildResetBlock(): ByteArray = buildControlBlock(OP_RESET)

    private fun finalizeBlock(
        block: ByteArray,
        payloadLen: Int,
        payloadCrc: Int,
        nonce: Int
    ): ByteArray {
        val bb = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0, 0x4455534A) // "JSUD"
        bb.putShort(6, 1)
        bb.putShort(8, payloadCrc.toShort())
        bb.putShort(10, payloadLen.toShort())
        bb.putInt(12, nonce)
        val hdrCrc = JieLiCrypto.crc16Xmodem(block, 6, 10)
        bb.putShort(4, hdrCrc.toShort())
        return JieLiCrypto.crypt(block, JieLiCrypto.SEED_JSUD_BLOCK)
    }

    /**
     * Splits a 512-byte encrypted JSUD block into 10 x 64-byte HID output reports.
     */
    fun toHidOutputReports(scrambledBlock: ByteArray): List<ByteArray> {
        require(scrambledBlock.size == BLOCK_SIZE)
        val reports = ArrayList<ByteArray>(10)
        for (chunkIdx in 0 until 10) {
            val start = chunkIdx * CHUNK_DATA_MAX
            val len = minOf(CHUNK_DATA_MAX, BLOCK_SIZE - start)
            val pkt = ByteArray(HID_REPORT_SIZE)
            pkt[0] = 0x0F
            pkt[1] = 0x00
            pkt[2] = 0x00
            pkt[3] = 0x3C
            pkt[4] = 0xF0.toByte()
            pkt[5] = 0x00
            pkt[6] = 0x00
            pkt[7] = 0x00
            pkt[8] = 0x4A // 'J'
            pkt[9] = 0x0A // 10 total chunks
            pkt[10] = (chunkIdx + 1).toByte()
            pkt[11] = len.toByte()
            System.arraycopy(scrambledBlock, start, pkt, 12, len)
            reports += pkt
        }
        return reports
    }
}

class DfuResponseAssembler {
    private val buffer = ByteArray(HidDfuProtocol.BLOCK_SIZE)
    private var totalChunks = 0
    private var expectedIdx = 1
    private var writePos = 0

    fun feedHidReport(report: ByteArray): ByteArray? {
        if (report.size < 64) return null
        val tailOffset = report.size - 56
        val magic = report[tailOffset].toInt() and 0xFF
        if (magic != 0x4A && magic != 0x4C) return null

        val total = report[tailOffset + 1].toInt() and 0xFF
        val idx = report[tailOffset + 2].toInt() and 0xFF
        val len = report[tailOffset + 3].toInt() and 0xFF

        if (idx == 1 || total != totalChunks) {
            totalChunks = total
            expectedIdx = 1
            writePos = 0
        }
        if (idx != expectedIdx || len <= 0 || writePos + len > buffer.size) return null

        System.arraycopy(report, tailOffset + 4, buffer, writePos, len)
        writePos += len
        expectedIdx++

        if (idx == totalChunks) {
            val unscrambled = JieLiCrypto.crypt(buffer.copyOf(), JieLiCrypto.SEED_JSUD_BLOCK)
            totalChunks = 0
            expectedIdx = 1
            writePos = 0
            return unscrambled
        }
        return null
    }
}
