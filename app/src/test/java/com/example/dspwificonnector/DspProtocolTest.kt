package com.example.dspwificonnector

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class DspProtocolTest {

    @Test
    fun `discovery packet matches verified 12-byte sequence`() {
        val packet = DspProtocol.buildDiscoveryPacket()
        val expected = byteArrayOf(
            0x55,
            0xFF.toByte(),
            0xFF.toByte(),
            0x03,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00
        )
        assertArrayEquals(expected, packet)
    }

    @Test
    fun `keep alive packet uses ProId and Addr`() {
        val packet = DspProtocol.buildKeepAlivePacket(proId = 0x14, addr = 0x00)
        val expected = byteArrayOf(
            0x55,
            0x14,
            0x00,
            0x02,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00
        )
        assertArrayEquals(expected, packet)
    }

    @Test
    fun `parseDiscoveryReply verifies ProId 0x14 and fields`() {
        val payload = ByteArray(20)
        payload[0] = 0x14 // ProId = 20
        payload[1] = 0x00 // Addr = 0
        payload[4] = 2
        payload[5] = 4
        payload[6] = 0x0A
        payload[7] = 0x00 // v2.4.10
        payload[8] = 0xEA.toByte()
        payload[9] = 0x07 // 2026
        payload[10] = 12
        payload[11] = 6
        DspProtocol.writeInt32LE(payload, 12, 0x11223344)
        DspProtocol.writeInt32LE(payload, 16, 0x55667788)

        val frame = DspProtocol.buildFrame(0x14, 0x00, DspProtocol.FUN_ID_DISCOVERY, payload)
        val info = DspProtocol.parseDiscoveryReply(frame).getOrThrow()

        assertEquals(0x14.toByte(), info.proId)
        assertEquals(0x00.toByte(), info.addr)
        assertEquals("v2.4.10", info.firmwareVersion)
        assertEquals("2026-12-06", info.firmwareDate)
        assertEquals("11223344-55667788", info.devSn)
    }

    @Test
    fun `main gain and channel gain serialize and parse accurately`() {
        val mainInput = GainState(valueDb = -12.5f, muted = true, phaseInverted = true)
        val mainSetPacket = DspProtocol.buildMainGainSetPacket(mainInput)
        val mainFrame = DspProtocol.parseAndVerifyFrame(mainSetPacket).getOrThrow()
        assertEquals(DspProtocol.FUN_ID_MCU_SET, mainFrame.funId)

        // Simulate FunId=18 reply carrying identical payload
        val mainGetReply = DspProtocol.buildFrame(0x14, 0x00, DspProtocol.FUN_ID_MCU_GET, mainFrame.payload)
        val mainGetFrame = DspProtocol.parseAndVerifyFrame(mainGetReply).getOrThrow()
        val parsedMain = DspProtocol.parseGainModuleReply(
            mainGetFrame,
            DspProtocol.FUN_ID_MCU_GET,
            DspProtocol.MCU_IDX_MAIN_GAIN,
            DspLimits.MAIN_GAIN_MIN,
            DspLimits.MAIN_GAIN_MAX
        ).getOrThrow()
        assertEquals(-12.5f, parsedMain.valueDb, 0.001f)
        assertTrue(parsedMain.muted)
        assertTrue(parsedMain.phaseInverted)

        val chInput = GainState(valueDb = 6.25f, muted = false, phaseInverted = true)
        val chSetPacket = DspProtocol.buildChannelGainSetPacket(channelIndex = 4, gain = chInput)
        val chSetFrame = DspProtocol.parseAndVerifyFrame(chSetPacket).getOrThrow()
        assertEquals(DspProtocol.FUN_ID_AUDIO_SET, chSetFrame.funId)
        assertEquals(DspProtocol.AUDIO_IDX_GAIN_BASE + 4, DspProtocol.readInt16LE(chSetFrame.payload, 0).toInt())

        val chGetReply = DspProtocol.buildFrame(0x14, 0x00, DspProtocol.FUN_ID_AUDIO_GET, chSetFrame.payload)
        val chGetFrame = DspProtocol.parseAndVerifyFrame(chGetReply).getOrThrow()
        val parsedCh = DspProtocol.parseGainModuleReply(
            chGetFrame,
            DspProtocol.FUN_ID_AUDIO_GET,
            DspProtocol.AUDIO_IDX_GAIN_BASE + 4,
            DspLimits.CH_GAIN_MIN,
            DspLimits.CH_GAIN_MAX
        ).getOrThrow()
        assertEquals(6.25f, parsedCh.valueDb, 0.001f)
        assertFalse(parsedCh.muted)
        assertTrue(parsedCh.phaseInverted)
    }

    @Test
    fun `booster serialize and parse roundtrip`() {
        val setPkt = DspProtocol.buildBoosterSetPacket(DspProtocol.MCU_IDX_BOOSTER_BASS, 3.5f)
        val setFrame = DspProtocol.parseAndVerifyFrame(setPkt).getOrThrow()
        assertEquals(DspProtocol.MCU_IDX_BOOSTER_BASS, DspProtocol.readInt16LE(setFrame.payload, 0).toInt())

        val getReply = DspProtocol.buildFrame(0x14, 0x00, DspProtocol.FUN_ID_MCU_GET, setFrame.payload)
        val getFrame = DspProtocol.parseAndVerifyFrame(getReply).getOrThrow()
        val parsed = DspProtocol.parseBoosterReply(getFrame, DspProtocol.MCU_IDX_BOOSTER_BASS).getOrThrow()
        assertEquals(3.5f, parsed, 0.001f)
    }

    @Test
    fun `hpf and lpf serialize and parse all crossover filter codes`() {
        CrossoverFilterType.entries.forEach { filterType ->
            val xover = CrossoverState(
                fcHz = 1200,
                filterType = filterType,
                rawTypeCode = filterType.code,
                bypassed = false
            )
            val lpfSet = DspProtocol.buildCrossoverSetPacket(channelIndex = 2, isHpf = false, crossover = xover)
            val setFrame = DspProtocol.parseAndVerifyFrame(lpfSet).getOrThrow()
            val expectedIdx = DspProtocol.MCU_IDX_LPF_BASE + 2
            assertEquals(expectedIdx, DspProtocol.readInt16LE(setFrame.payload, 0).toInt())

            val getReply = DspProtocol.buildFrame(0x14, 0x00, DspProtocol.FUN_ID_MCU_GET, setFrame.payload)
            val getFrame = DspProtocol.parseAndVerifyFrame(getReply).getOrThrow()
            val parsed = DspProtocol.parseCrossoverReply(getFrame, expectedIdx).getOrThrow()
            assertEquals(1200, parsed.fcHz)
            assertEquals(filterType, parsed.filterType)
            assertEquals(filterType.code, parsed.rawTypeCode)
            assertFalse(parsed.bypassed)
        }
    }

    @Test
    fun `single PEQ index mapping and batch PEQ roundtrip`() {
        assertEquals(14, DspProtocol.peqModuleIndex(0, 0))
        assertEquals(44, DspProtocol.peqModuleIndex(0, 30))
        assertEquals(45, DspProtocol.peqModuleIndex(1, 0))
        assertEquals(199, DspProtocol.peqModuleIndex(5, 30))

        val singleBand = PeqBandState(bandIndex = 10, fcHz = 250, gainDb = -3.2f, q = 2.5f, type = 0, bypassed = true)
        val singlePkt = DspProtocol.buildSinglePeqSetPacket(channelIndex = 3, band = singleBand)
        val singleFrame = DspProtocol.parseAndVerifyFrame(singlePkt).getOrThrow()
        assertEquals(DspProtocol.FUN_ID_AUDIO_SET, singleFrame.funId)
        assertEquals(DspProtocol.peqModuleIndex(3, 10), DspProtocol.readInt16LE(singleFrame.payload, 0).toInt())
        assertEquals(250, DspProtocol.readInt32LE(singleFrame.payload, 4))
        assertEquals(-3.2f, DspProtocol.readFloat32LE(singleFrame.payload, 8), 0.001f)
        assertEquals(2.5f, DspProtocol.readFloat32LE(singleFrame.payload, 12), 0.001f)
        assertEquals(1, singleFrame.payload[17].toInt() and 0xFF)

        val bands = DspLimits.STANDARD_31_BAND_FREQS.mapIndexed { idx, freq ->
            PeqBandState(
                bandIndex = idx,
                fcHz = freq,
                gainDb = if (idx == 5) 4.5f else -1.0f,
                q = 1.8f,
                type = 0,
                bypassed = idx == 0
            )
        }
        val batchSetPkt = DspProtocol.buildPeqBatchSetPacket(channelIndex = 1, bands = bands)
        val batchSetFrame = DspProtocol.parseAndVerifyFrame(batchSetPkt).getOrThrow()
        assertEquals(DspProtocol.FUN_ID_PEQ_BATCH_SET, batchSetFrame.funId)
        assertEquals(500, batchSetFrame.payload.size) // 4 + 31 * 16

        val batchGetReply = DspProtocol.buildFrame(0x14, 0x00, DspProtocol.FUN_ID_PEQ_BATCH_GET, batchSetFrame.payload)
        val batchGetFrame = DspProtocol.parseAndVerifyFrame(batchGetReply).getOrThrow()
        val parsedBands = DspProtocol.parsePeqBatchReply(batchGetFrame, expectedChannel = 1).getOrThrow()
        assertEquals(31, parsedBands.size)
        assertEquals(4.5f, parsedBands[5].gainDb, 0.001f)
        assertTrue(parsedBands[0].bypassed)
        assertFalse(parsedBands[5].bypassed)
        assertEquals(1.8f, parsedBands[5].q, 0.001f)
    }

    @Test
    fun `delays batch serialize and parse preserves ms and trailing flags`() {
        val delays = List(6) { ch ->
            ChannelDelayState(channelIndex = ch, delayMs = ch * 1.25f, trailingFlags = 0x01020304 + ch)
        }
        val setPkt = DspProtocol.buildDelaysSetPacket(delays)
        val setFrame = DspProtocol.parseAndVerifyFrame(setPkt).getOrThrow()
        assertEquals(DspProtocol.FUN_ID_DELAYS_SET, setFrame.funId)
        assertEquals(52, setFrame.payload.size) // 4 + 6 * 8

        val getReply = DspProtocol.buildFrame(0x14, 0x00, DspProtocol.FUN_ID_DELAYS_GET, setFrame.payload)
        val getFrame = DspProtocol.parseAndVerifyFrame(getReply).getOrThrow()
        val parsed = DspProtocol.parseDelaysReply(getFrame).getOrThrow()
        assertEquals(6, parsed.size)
        for (ch in 0 until 6) {
            assertEquals(ch * 1.25f, parsed[ch].delayMs, 0.001f)
            assertEquals(0x01020304 + ch, parsed[ch].trailingFlags)
        }
    }

    @Test
    fun `preset flags parse, preset load, and preset save zero-pad name`() {
        val flagsPayload = ByteArray(12)
        DspProtocol.writeInt32LE(flagsPayload, 0, 2) // bootPreset = 2
        DspProtocol.writeInt32LE(flagsPayload, 4, 0b00101100) // pIndex 2, 3, 5 populated
        DspProtocol.writeInt32LE(flagsPayload, 8, 3) // currPreset = 3
        val flagsFrame = DspProtocol.parseAndVerifyFrame(
            DspProtocol.buildFrame(0x14, 0x00, DspProtocol.FUN_ID_PRESET_FLAGS_GET, flagsPayload)
        ).getOrThrow()

        val flags = DspProtocol.parsePresetFlagsReply(flagsFrame).getOrThrow()
        assertEquals(2, flags.bootPreset)
        assertEquals(3, flags.currentPreset)
        assertTrue(flags.isSlotPopulated(2))
        assertTrue(flags.isSlotPopulated(3))
        assertFalse(flags.isSlotPopulated(4))
        assertTrue(flags.isSlotPopulated(5))
        assertFalse(flags.isSlotPopulated(6))

        val loadPkt = DspProtocol.buildPresetLoadPacket(pIndex = 5)
        val loadFrame = DspProtocol.parseAndVerifyFrame(loadPkt).getOrThrow()
        assertEquals(DspProtocol.FUN_ID_PRESET_LOAD, loadFrame.funId)
        assertEquals(5, DspProtocol.readInt32LE(loadFrame.payload, 0))

        val savePkt = DspProtocol.buildPresetSavePacket(pIndex = 4, name = "SQ_Daily_Driver_Tuning_LongName")
        val saveFrame = DspProtocol.parseAndVerifyFrame(savePkt).getOrThrow()
        assertEquals(DspProtocol.FUN_ID_PRESET_SAVE, saveFrame.funId)
        assertEquals(24, saveFrame.payload.size)
        assertEquals(4, DspProtocol.readInt32LE(saveFrame.payload, 0))
        val savedName = String(saveFrame.payload, 4, 20, StandardCharsets.UTF_8)
        assertEquals("SQ_Daily_Driver_Tuni", savedName)
    }

    @Test
    fun `corrupted checksum is rejected`() {
        val pkt = DspProtocol.buildMainGainSetPacket(GainState(-5.0f, muted = false, phaseInverted = false))
        pkt[pkt.lastIndex] = (pkt[pkt.lastIndex].toInt() xor 0xFF).toByte()
        assertTrue(DspProtocol.parseAndVerifyFrame(pkt).isFailure)
    }
}
