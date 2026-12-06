package io.github.openshooter3

import io.github.openshooter3.dfu.DfuResponseAssembler
import io.github.openshooter3.dfu.HidDfuProtocol
import io.github.openshooter3.dfu.JieLiCrypto
import io.github.openshooter3.driver.ControllerRegistry
import io.github.openshooter3.driver.DriverMatchConfidence
import io.github.openshooter3.driver.DriverUsbHint
import io.github.openshooter3.driver.FantechShooter3Driver
import io.github.openshooter3.usb.UsbDescriptorDumper
import io.github.openshooter3.protocol.ControllerProfile
import io.github.openshooter3.protocol.GamepadButton
import io.github.openshooter3.protocol.GamepadInputState
import io.github.openshooter3.protocol.HidCommands
import io.github.openshooter3.protocol.HidConstants
import io.github.openshooter3.protocol.HidResponse
import io.github.openshooter3.protocol.MotionConfig
import io.github.openshooter3.protocol.MotorConfig
import io.github.openshooter3.protocol.ProfileCodec
import io.github.openshooter3.protocol.StickConfig
import io.github.openshooter3.protocol.TriggerConfig
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolUnitTest {
    @Test
    fun profileCodecRoundTripMatchesExact1117ByteOtLayout() {
        val seedBytes = ByteArray(HidConstants.PROFILE_LENGTH)
        seedBytes[500] = 0x5A // Verify untouched RGB/macro bytes are preserved

        val original = ControllerProfile(
            profileName = "FPS Preset",
            motor = MotorConfig(leftVibration = 70, rightVibration = 40),
            leftStick = StickConfig(centerDeadzone = 8, edgeDeadzone = 95, rawDeadzone = true),
            rightStick = StickConfig(centerDeadzone = 12, edgeDeadzone = 100, rawDeadzone = false),
            triggers = TriggerConfig(
                leftCenterDeadzone = 5,
                leftEdgeDeadzone = 90,
                rightCenterDeadzone = 0,
                rightEdgeDeadzone = 80,
                leftQuickTrigger = true,
                rightQuickTrigger = false
            ),
            swapDpadAndLeftStick = true,
            dpadDiagonalLock = true,
            abxySwitch = false,
            keyMappings = ControllerProfile.defaultMappings().toMutableMap().apply {
                this[GamepadButton.FL1] = GamepadButton.CRO
                this[GamepadButton.FR1] = GamepadButton.CIR
                this[GamepadButton.L2] = GamepadButton.L1
            },
            rawBytes = seedBytes
        )

        val encoded = ProfileCodec.encode(original)
        assertEquals(HidConstants.PROFILE_LENGTH, encoded.size)
        // Verify hardware-observed offsets
        assertEquals(70, encoded[34].toInt() and 0xFF)
        assertEquals(40, encoded[35].toInt() and 0xFF)
        assertEquals(GamepadButton.CRO.code, encoded[122 + 3].toInt() and 0xFF) // FL1 at 122
        assertEquals(GamepadButton.CIR.code, encoded[247 + 3].toInt() and 0xFF) // FR1 at 247
        assertEquals(GamepadButton.L1.code, encoded[372 + 5].toInt() and 0xFF)  // L2 at 372
        assertEquals(8, encoded[394 + 2].toInt() and 0xFF)                      // LS center at 394
        assertEquals(0x80 or 95, encoded[394 + 10].toInt() and 0xFF)            // LS raw+edge
        assertEquals(0x5A, encoded[500].toInt() and 0xFF)                       // Preserved RGB byte

        val decoded = ProfileCodec.decode(encoded)
        assertEquals("FPS Preset", decoded.profileName)
        assertEquals(70, decoded.motor.leftVibration)
        assertEquals(40, decoded.motor.rightVibration)
        assertEquals(8, decoded.leftStick.centerDeadzone)
        assertEquals(95, decoded.leftStick.edgeDeadzone)
        assertTrue(decoded.leftStick.rawDeadzone)
        assertEquals(12, decoded.rightStick.centerDeadzone)
        assertEquals(5, decoded.triggers.leftCenterDeadzone)
        assertEquals(90, decoded.triggers.leftEdgeDeadzone)
        assertTrue(decoded.triggers.leftQuickTrigger)
        assertTrue(decoded.swapDpadAndLeftStick)
        assertTrue(decoded.dpadDiagonalLock)
        assertEquals(GamepadButton.CRO, decoded.keyMappings[GamepadButton.FL1])
        assertEquals(GamepadButton.CIR, decoded.keyMappings[GamepadButton.FR1])
        assertEquals(GamepadButton.L1, decoded.keyMappings[GamepadButton.L2])
    }

    @Test
    fun motionGyroSensorCodecMatchesFirmwareBytes41To50() {
        val profile = ControllerProfile(
            motion = MotionConfig(
                activateBehavior = 1, // Press to turn on
                activateButton = GamepadButton.L2,
                mapToRightStick = false, // Steer (LS)
                activeAxis = 0,
                motionAxis = 1, // Yaw only
                invertX = true,
                invertY = false,
                responseLevel = 3,
                antiDeadzone = 15,
                originalData1 = 30,
                targetData1 = 45,
                originalData2 = 220,
                targetData2 = 120
            )
        )
        val encoded = ProfileCodec.encode(profile)
        // Byte 41: bit0=1, bit1=1 (ActivateBehavior=1), bit4=1 (invertX), bit5=1 (Yaw) => 0x33
        assertEquals(0x33, encoded[41].toInt() and 0xFF)
        assertEquals(0, encoded[42].toInt() and 0xFF)
        assertEquals(GamepadButton.L2.code, encoded[43].toInt() and 0xFF)
        assertEquals(3, encoded[44].toInt() and 0xFF)
        assertEquals(15, encoded[45].toInt() and 0xFF)
        assertEquals(1, encoded[50].toInt() and 0xFF) // !mapToRightStick

        val decoded = ProfileCodec.decode(encoded).motion
        assertEquals(1, decoded.activateBehavior)
        assertEquals(GamepadButton.L2, decoded.activateButton)
        assertEquals(false, decoded.mapToRightStick)
        assertEquals(1, decoded.motionAxis)
        assertTrue(decoded.invertX)
        assertTrue(!decoded.invertY)
        assertEquals(3, decoded.responseLevel)
        assertEquals(15, decoded.antiDeadzone)
    }

    @Test
    fun hidReadProfileGenerates21ChunksCovering1117Bytes() {
        val chunks = HidCommands.readProfileChunks(1)
        assertEquals(21, chunks.size)
        val totalLen = chunks.sumOf { it[8].toInt() and 0xFF }
        assertEquals(HidConstants.PROFILE_LENGTH, totalLen)
    }

    @Test
    fun hidResponseParsesLiveFirmwareVersionAndDeviceInfo() {
        val fwPkt = ByteArray(64)
        fwPkt[0] = 0x10
        fwPkt[3] = 0x3C
        fwPkt[4] = 0x08
        fwPkt[5] = '0'.code.toByte()
        fwPkt[7] = '2'.code.toByte()
        fwPkt[9] = '1'.code.toByte()
        fwPkt[11] = '3'.code.toByte()
        val fw = HidResponse.parse(fwPkt) as HidResponse.FirmwareVersion
        assertEquals("2.1.3", fw.version)

        val infoPkt = ByteArray(64)
        infoPkt[0] = 0x10
        infoPkt[3] = 0x3C
        infoPkt[4] = 0x05
        infoPkt[5] = 0x01
        infoPkt[6] = 0x04
        infoPkt[7] = 0x5D
        infoPkt[8] = 0x07
        infoPkt[9] = 0x01
        "4e38b7".toByteArray().copyInto(infoPkt, 10)
        val info = HidResponse.parse(infoPkt) as HidResponse.DeviceInfo
        assertEquals(1, info.currentProfileIndex)
        assertEquals("4e38b7", info.deviceId)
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
        pkt[6] = 0b00001101.toByte()
        val resp = HidResponse.parse(pkt) as HidResponse.CalibrationStatus
        assertTrue(resp.ltDone)
        assertTrue(!resp.rtDone)
        assertTrue(resp.lsDone)
        assertTrue(resp.rsDone)
    }

    @Test
    fun hidInputReportParsesButtonsAndMotionImu() {
        val pkt = ByteArray(64)
        pkt[0] = 0x01
        pkt[1] = 0x80.toByte()
        pkt[2] = 0x7F
        pkt[3] = 0x80.toByte()
        pkt[4] = 0x7F
        pkt[5] = 0x00 // D-Pad Up (hat=0)
        pkt[6] = 0x01 // LB
        pkt[7] = (0x01 or 0x02 or 0x08 or 0x10 or 0x20).toByte() // Home, Snap, L4, R4, Turbo
        pkt[8] = 200.toByte()
        pkt[12] = 0x14
        pkt[13] = 0x00 // gyroX = +20
        pkt[14] = 0xEB.toByte()
        pkt[15] = 0xFF.toByte() // gyroY = -21

        val state = GamepadInputState.parseHidReport(pkt)!!
        assertTrue("Up" in state.buttons)
        assertTrue("LB" in state.buttons)
        assertTrue("Home" in state.buttons)
        assertTrue("Snap" in state.buttons)
        assertTrue("L4" in state.buttons)
        assertTrue("R4" in state.buttons)
        assertTrue("Turbo" in state.buttons)
        assertEquals(200, state.leftTrigger)
        assertEquals(20, state.gyroX)
        assertEquals(-21, state.gyroY)

        val non01 = ByteArray(64)
        non01[0] = 0x00
        assertEquals(null, GamepadInputState.parseHidReport(non01))
    }

    @Test
    fun factoryDefaultResetsAllSettingsAndPreservesRgbFooter() {
        val prevRaw = ByteArray(HidConstants.PROFILE_LENGTH)
        prevRaw[36] = 0x55
        prevRaw[58 + 1] = 0x05 // turbo + map enabled on Up
        prevRaw[122 + 10] = 0x77 // macro byte in FL1
        prevRaw[500] = 0x2A // footer/RGB byte at offset >= 426

        val factory = ProfileCodec.factoryDefault(profileIndex = 2, preserveRgbFrom = prevRaw)
        assertEquals("Profile 2", factory.profileName)
        assertEquals(70, factory.motor.leftVibration)
        assertEquals(70, factory.motor.rightVibration)
        assertEquals(5, factory.leftStick.centerDeadzone)
        assertEquals(100, factory.leftStick.edgeDeadzone)
        assertEquals(5, factory.triggers.leftCenterDeadzone)
        assertEquals(95, factory.triggers.leftEdgeDeadzone)
        assertEquals(0, factory.motion.activateBehavior)
        assertEquals(GamepadButton.NC, factory.motion.activateButton)
        assertEquals(255, factory.motion.originalData2)
        assertEquals(127, factory.motion.targetData2)
        assertEquals(ControllerProfile.defaultMappings(), factory.keyMappings)

        val bytes = factory.rawBytes
        assertEquals(HidConstants.PROFILE_LENGTH, bytes.size)
        assertEquals(1, bytes[32].toInt() and 0xFF) // RaiseWakeUp=false -> 1
        assertEquals(0, bytes[36].toInt()) // Audio zeroed
        assertEquals(0, bytes[58 + 1].toInt() and 0x01) // Turbo cleared
        assertEquals(0, bytes[122 + 10].toInt()) // FL1 macro payload cleared
        assertEquals(0x2A, bytes[500].toInt() and 0xFF) // Footer/RGB preserved

        val decoded = ProfileCodec.decode(bytes)
        assertEquals(factory.profileName, decoded.profileName)
        assertEquals(factory.motor, decoded.motor)
        assertEquals(factory.leftStick, decoded.leftStick)
        assertEquals(factory.triggers, decoded.triggers)
        assertEquals(factory.motion, decoded.motion)
        assertEquals(factory.keyMappings, decoded.keyMappings)
    }

    @Test
    fun registryResolvesFantechByUsagePageAndRejectsUnknownBrands() {
        val fff0Desc = byteArrayOf(0x06, 0xF0.toByte(), 0xFF.toByte(), 0x09, 0x40)
        val resFff0 = ControllerRegistry.resolve(
            DriverUsbHint(vendorId = 0x045E, productId = 0x028E, hidReportDescriptors = listOf(fff0Desc))
        )
        assertEquals(DriverMatchConfidence.CONFIG_CAPABLE, resFff0.confidence)
        assertEquals(FantechShooter3Driver.id, resFff0.driver?.id)

        val resDirect = ControllerRegistry.resolve(
            DriverUsbHint(vendorId = HidConstants.VID_CONFIG, productId = HidConstants.PID_CONFIG)
        )
        assertEquals(DriverMatchConfidence.CONFIG_CAPABLE, resDirect.confidence)

        val resOtherMode = ControllerRegistry.resolve(
            DriverUsbHint(vendorId = 0x05AC, productId = 0x033E)
        )
        assertEquals(DriverMatchConfidence.FALLBACK_OTHER_MODE, resOtherMode.confidence)
        assertEquals(FantechShooter3Driver.id, resOtherMode.driver?.id)

        val resUnknown = ControllerRegistry.resolve(
            DriverUsbHint(vendorId = 0x1234, productId = 0x5678)
        )
        assertEquals(DriverMatchConfidence.NONE, resUnknown.confidence)
        assertEquals(null, resUnknown.driver)
    }

    @Test
    fun usbDescriptorDumperSummarizesUsagePagesAndReportIds() {
        // Real IF1 snippet from WGP13S: UsagePage 0x01, ReportID 0x03, UsagePage 0xFFF0, ReportID 0x10, 0x01, 0x05, 0x0F
        val desc = byteArrayOf(
            0x05, 0x01, 0x09, 0x06, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x03,
            0x75, 0x08, 0x95.toByte(), 0x01, 0x81.toByte(), 0x02, 0x91.toByte(), 0x02,
            0xC0.toByte(),
            0x06, 0xF0.toByte(), 0xFF.toByte(), 0x09, 0x40, 0xA1.toByte(), 0x01,
            0x06, 0x00, 0xFF.toByte(), 0x09, 0x00, 0x85.toByte(), 0x10, 0x81.toByte(), 0x02,
            0x85.toByte(), 0x01, 0x81.toByte(), 0x02,
            0x85.toByte(), 0x05, 0x91.toByte(), 0x02,
            0x85.toByte(), 0x0F, 0x91.toByte(), 0x02,
            0xC0.toByte()
        )
        val summary = UsbDescriptorDumper.summarizeHidReportDescriptor(desc)
        assertTrue(0x0001 in summary.usagePages)
        assertTrue(0xFFF0 in summary.usagePages)
        assertTrue(0xFF00 in summary.usagePages)
        assertEquals(listOf(0x03, 0x10, 0x01, 0x05, 0x0F), summary.reportIds)
        assertTrue(summary.hasInput)
        assertTrue(summary.hasOutput)
        assertTrue(!summary.hasFeature)
    }
}
