package com.example.dspwificonnector

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DspTuningJsonTest {

    @Test
    fun `channel label helper formats blank and custom labels`() {
        assertEquals("CH1", DspLimits.formatChannelLabel(0, ""))
        assertEquals("CH1", DspLimits.formatChannelLabel(0, "   "))
        assertEquals("CH1", DspLimits.formatChannelLabel(0, null))
        assertEquals("CH1 (FR L)", DspLimits.formatChannelLabel(0, "FR L"))
        assertEquals("CH6 (SUB R)", DspLimits.formatChannelLabel(5, " SUB R "))
    }

    @Test
    fun `export and import roundtrip preserves master, channels, crossovers, PEQ, delays, and labels`() {
        val customChannels = List(DspLimits.CHANNEL_COUNT) { ch ->
            val peqs = ChannelState.defaultPeqBands().map { band ->
                if (ch == 0 && band.bandIndex == 4) {
                    band.copy(fcHz = 52, gainDb = 3.5f, q = 2.4f, type = 1, bypassed = true)
                } else {
                    band
                }
            }
            ChannelState(
                channelIndex = ch,
                gain = GainState(
                    valueDb = -3.5f + ch,
                    muted = ch == 5,
                    phaseInverted = ch % 2 == 1
                ),
                hpf = CrossoverState(
                    fcHz = 80 + ch * 10,
                    filterType = CrossoverFilterType.LINKWITZ_24,
                    rawTypeCode = CrossoverFilterType.LINKWITZ_24.code,
                    bypassed = ch == 5
                ),
                lpf = CrossoverState(
                    fcHz = 12000 - ch * 500,
                    filterType = CrossoverFilterType.BUTTERWORTH_18,
                    rawTypeCode = CrossoverFilterType.BUTTERWORTH_18.code,
                    bypassed = ch != 5
                ),
                peqBands = peqs,
                delay = ChannelDelayState(
                    channelIndex = ch,
                    delayMs = ch * 0.75f,
                    trailingFlags = if (ch == 2) 1 else 0
                )
            )
        }

        val state = DspUiState(
            mainGain = GainState(valueDb = -10.5f, muted = true, phaseInverted = false),
            trebleDb = 2.5f,
            midDb = -1.0f,
            bassDb = 4.0f,
            channels = customChannels,
            channelLabels = listOf("FR L", "FR R", "TW L", "TW R", "RR L", "SUB")
        )

        val json = DspTuningJson.exportToJson(state, exportedAt = "2026-12-06T14:00:00Z")
        val imported = DspTuningJson.importFromJson(json, customChannels).getOrThrow()

        assertEquals("2026-12-06T14:00:00Z", imported.exportedAt)
        assertEquals(listOf("FR L", "FR R", "TW L", "TW R", "RR L", "SUB"), imported.channelLabels)
        assertEquals(-10.5f, imported.mainGain.valueDb, 0.05f)
        assertTrue(imported.mainGain.muted)
        assertEquals(2.5f, imported.trebleDb, 0.05f)
        assertEquals(-1.0f, imported.midDb, 0.05f)
        assertEquals(4.0f, imported.bassDb, 0.05f)

        val ch0 = imported.channels[0]
        assertEquals(-3.5f, ch0.gain.valueDb, 0.05f)
        assertFalse(ch0.gain.muted)
        assertFalse(ch0.gain.phaseInverted)
        assertEquals(80, ch0.hpf.fcHz)
        assertEquals(CrossoverFilterType.LINKWITZ_24, ch0.hpf.filterType)
        assertFalse(ch0.hpf.bypassed)
        assertEquals(52, ch0.peqBands[4].fcHz)
        assertEquals(3.5f, ch0.peqBands[4].gainDb, 0.05f)
        assertEquals(2.4f, ch0.peqBands[4].q, 0.01f)
        assertEquals(1.toByte(), ch0.peqBands[4].type)
        assertTrue(ch0.peqBands[4].bypassed)

        val ch2 = imported.channels[2]
        assertTrue(ch2.delay.delayBypassed)
        assertEquals(1.5f, ch2.delay.delayMs, 0.01f)

        val ch5 = imported.channels[5]
        assertTrue(ch5.gain.muted)
        assertTrue(ch5.gain.phaseInverted)
        assertEquals(CrossoverFilterType.BUTTERWORTH_18, ch5.lpf.filterType)
        assertFalse(ch5.lpf.bypassed)
    }

    @Test
    fun `importFromJson clamps out-of-range hardware parameters`() {
        val baseState = DspUiState()
        val json = DspTuningJson.exportToJson(baseState, exportedAt = "2026-12-06T14:00:00Z")
        val root = JSONObject(json)

        val master = root.getJSONObject("master")
        master.put("mainGainDb", 25.0) // > +6
        master.put("trebleDb", -15.0) // < -6
        master.put("midDb", 12.0) // > +6
        master.put("bassDb", -99.0) // < -6

        val ch0 = root.getJSONArray("channels").getJSONObject(0)
        ch0.put("gainDb", 40.0) // > +15
        ch0.put("delayMs", 25.5) // > 10
        ch0.getJSONObject("hpf").put("fc", 5) // < 20
        ch0.getJSONObject("lpf").put("fc", 40000) // > 22000
        val band0 = ch0.getJSONArray("peq").getJSONObject(0)
        band0.put("fc", 30000) // > 20000
        band0.put("gainDb", -18.0) // < -6
        band0.put("q", 0.05) // < 0.27

        val ch1 = root.getJSONArray("channels").getJSONObject(1)
        ch1.put("gainDb", -90.0) // < -60
        ch1.put("delayMs", -2.0) // < 0
        ch1.getJSONArray("peq").getJSONObject(0).put("q", 35.0) // > 15

        val imported = DspTuningJson.importFromJson(root.toString()).getOrThrow()

        assertEquals(DspLimits.MAIN_GAIN_MAX, imported.mainGain.valueDb, 0.001f)
        assertEquals(DspLimits.BOOSTER_MIN, imported.trebleDb, 0.001f)
        assertEquals(DspLimits.BOOSTER_MAX, imported.midDb, 0.001f)
        assertEquals(DspLimits.BOOSTER_MIN, imported.bassDb, 0.001f)

        val parsed0 = imported.channels[0]
        assertEquals(DspLimits.CH_GAIN_MAX, parsed0.gain.valueDb, 0.001f)
        assertEquals(DspLimits.DELAY_MAX_MS, parsed0.delay.delayMs, 0.001f)
        assertEquals(DspLimits.FREQ_MIN, parsed0.hpf.fcHz)
        assertEquals(DspLimits.CROSSOVER_FREQ_MAX, parsed0.lpf.fcHz)
        assertEquals(DspLimits.PEQ_FREQ_MAX, parsed0.peqBands[0].fcHz)
        assertEquals(DspLimits.PEQ_GAIN_MIN, parsed0.peqBands[0].gainDb, 0.001f)
        assertEquals(DspLimits.PEQ_Q_MIN, parsed0.peqBands[0].q, 0.001f)

        val parsed1 = imported.channels[1]
        assertEquals(DspLimits.CH_GAIN_MIN, parsed1.gain.valueDb, 0.001f)
        assertEquals(DspLimits.DELAY_MIN_MS, parsed1.delay.delayMs, 0.001f)
        assertEquals(DspLimits.PEQ_Q_MAX, parsed1.peqBands[0].q, 0.001f)
    }

    @Test
    fun `importFromJson rejects invalid schema, wrong proId, malformed syntax, and bad band count`() {
        assertTrue(DspTuningJson.importFromJson("").isFailure)
        assertTrue(DspTuningJson.importFromJson("{not-json").isFailure)

        val valid = JSONObject(DspTuningJson.exportToJson(DspUiState()))

        val badSchema = JSONObject(valid.toString()).put("schema", "wrong_schema")
        assertTrue(DspTuningJson.importFromJson(badSchema.toString()).isFailure)

        val badProId = JSONObject(valid.toString()).put("proId", 99)
        assertTrue(DspTuningJson.importFromJson(badProId.toString()).isFailure)

        val badChannels = JSONObject(valid.toString())
        badChannels.getJSONArray("channels").remove(5)
        assertTrue(DspTuningJson.importFromJson(badChannels.toString()).isFailure)

        val badPeqCount = JSONObject(valid.toString())
        badPeqCount.getJSONArray("channels").getJSONObject(0).getJSONArray("peq").remove(30)
        assertTrue(DspTuningJson.importFromJson(badPeqCount.toString()).isFailure)
    }
}
