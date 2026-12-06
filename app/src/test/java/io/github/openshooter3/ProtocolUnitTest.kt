package io.github.openshooter3

import io.github.openshooter3.dfu.DfuResponseAssembler
import io.github.openshooter3.dfu.HidDfuProtocol
import io.github.openshooter3.dfu.JieLiCrypto
import io.github.openshooter3.protocol.ControllerProfile
import io.github.openshooter3.protocol.GamepadButton
import io.github.openshooter3.protocol.HidCommands
import io.github.openshooter3.protocol.HidConstants
import io.github.openshooter3.protocol.HidResponse
import io.github.openshooter3.protocol.MotorConfig
import io.github.openshooter3.protocol.ProfileCodec
import io.github.openshooter3.protocol.StickConfig
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolUnitTest {
    @Test
    fun profileCodecRoundTripIsExact1117Bytes() {
        val original = ControllerProfile(
            profileName = "FPS Preset",
            motor = MotorConfig(leftVibration = 80, rightVibration = 40),
            leftStick = StickConfig(deadzone = 8, horizontalReverse = true, swapSticks = true),
            rightStick = StickConfig(deadzone = 12, verticalReverse = true),
            keyMappings = ControllerProfile.defaultMappings().toMutableMap().apply {
                this[GamepadButton.FL1] = GamepadButton.CRO
                this[GamepadButton.FR1] = GamepadButton.CIR
            }
        )

        val encoded = ProfileCodec.encode(original)
        assertEquals(HidConstants.PROFILE_LENGTH, encoded.size)

        val decoded = ProfileCodec.decode(encoded)
        assertEquals("FPS Preset", decoded.profileName)
        assertEquals(80, decoded.motor.leftVibration)
        assertEquals(40, decoded.motor.rightVibration)
        assertEquals(8, decoded.leftStick.deadzone)
        assertTrue(decoded.leftStick.horizontalReverse)
        assertTrue(decoded.leftStick.swapSticks)
        assertEquals(12, decoded.rightStick.deadzone)
        assertTrue(decoded.rightStick.verticalReverse)
        assertEquals(GamepadButton.CRO, decoded.keyMappings[GamepadButton.FL1])
        assertEquals(GamepadButton.CIR, decoded.keyMappings[GamepadButton.FR1])
    }

    @Test
    fun hidReadProfileGenerates21ChunksCovering1117Bytes() {
        val chunks = HidCommands.readProfileChunks(1)
        assertEquals(21, chunks.size)
        val totalLen = chunks.sumOf { it[8].toInt() and 0xFF }
        assertEquals(HidConstants.PROFILE_LENGTH, totalLen)
    }

    @Test
    fun jieLiLfsrAndCrc16RoundTrip() {
        val sample = "JSUD_TEST_PAYLOAD_123456".toByteArray()
        val encrypted = JieLiCrypto.crypt(sample, JieLiCrypto.SEED_JSUD_BLOCK)
        val decrypted = JieLiCrypto.crypt(encrypted, JieLiCrypto.SEED_JSUD_BLOCK)
        assertArrayEquals(sample, decrypted)

        val crc = JieLiCrypto.crc16Xmodem("123456789".toByteArray())
        assertEquals(0x31C3, crc)
    }

    @Test
    fun hidDfuTenChunkSplitAndReassemble() {
        val scrambledBlock = HidDfuProtocol.buildHandshakeBlock()
        val hidReports = HidDfuProtocol.toHidOutputReports(scrambledBlock)
        assertEquals(10, hidReports.size)

        val assembler = DfuResponseAssembler()
        var reassembled: ByteArray? = null
        for (pkt in hidReports) {
            assertEquals(64, pkt.size)
            // Simulate device response payload in the trailing 56 bytes
            val simResp = ByteArray(64)
            System.arraycopy(pkt, 8, simResp, 8, 56)
            reassembled = assembler.feedHidReport(simResp)
        }
        assertNotNull(reassembled)
        assertEquals('J'.code.toByte(), reassembled!![0])
        assertEquals('S'.code.toByte(), reassembled[1])
        assertEquals('U'.code.toByte(), reassembled[2])
        assertEquals('D'.code.toByte(), reassembled[3])
    }

    @Test
    fun hidResponseParsesCalibrationBitmask() {
        val pkt = ByteArray(64)
        pkt[0] = HidConstants.REPORT_ID_IN
        pkt[4] = 254.toByte()
        pkt[5] = 1
        pkt[6] = 0b00001101.toByte() // LT, LS, RS done
        val resp = HidResponse.parse(pkt) as HidResponse.CalibrationStatus
        assertTrue(resp.ltDone)
        assertTrue(!resp.rtDone)
        assertTrue(resp.lsDone)
        assertTrue(resp.rsDone)
    }
}
