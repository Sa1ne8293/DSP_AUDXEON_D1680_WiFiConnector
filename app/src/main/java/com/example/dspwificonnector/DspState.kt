package com.example.dspwificonnector

import java.util.Locale

enum class CrossoverFilterType(
    val code: Byte,
    val family: String,
    val slopeDb: Int
) {
    BUTTERWORTH_6(0x00, "Butterworth", 6),
    BUTTERWORTH_12(0x02, "Butterworth", 12),
    BUTTERWORTH_18(0x05, "Butterworth", 18),
    BUTTERWORTH_24(0x07, "Butterworth", 24),
    BUTTERWORTH_36(0x0A, "Butterworth", 36),
    BUTTERWORTH_48(0x0D, "Butterworth", 48),

    BESSEL_12(0x03, "Bessel", 12),
    BESSEL_24(0x08, "Bessel", 24),
    BESSEL_36(0x0B, "Bessel", 36),
    BESSEL_48(0x0E, "Bessel", 48),

    LINKWITZ_12(0x04, "Linkwitz", 12),
    LINKWITZ_24(0x09, "Linkwitz", 24),
    LINKWITZ_36(0x0C, "Linkwitz", 36),
    LINKWITZ_48(0x0F, "Linkwitz", 48);

    val displayName: String
        get() = "$family ${slopeDb}dB"

    companion object {
        fun fromCode(code: Byte): CrossoverFilterType {
            return entries.firstOrNull { it.code == code } ?: BUTTERWORTH_12
        }

        fun findByCodeOrNull(code: Byte): CrossoverFilterType? {
            return entries.firstOrNull { it.code == code }
        }

        fun findByNameOrNull(name: String): CrossoverFilterType? {
            val normalized = name.trim().lowercase(Locale.US)
            return entries.firstOrNull { it.displayName.lowercase(Locale.US) == normalized }
        }
    }
}

data class GainState(
    val valueDb: Float = 0f,
    val muted: Boolean = false,
    val phaseInverted: Boolean = false
)

data class CrossoverState(
    val fcHz: Int = 80,
    val filterType: CrossoverFilterType = CrossoverFilterType.BUTTERWORTH_12,
    val rawTypeCode: Byte = CrossoverFilterType.BUTTERWORTH_12.code,
    val bypassed: Boolean = true
)

data class PeqBandState(
    val bandIndex: Int,
    val fcHz: Int,
    val gainDb: Float = 0f,
    val q: Float = 1.41f,
    val type: Byte = 0,
    val bypassed: Boolean = false
)

data class ChannelDelayState(
    val channelIndex: Int,
    val delayMs: Float = 0f,
    val trailingFlags: Int = 0
) {
    val delayCm: Float
        get() = delayMs * DspLimits.SPEED_OF_SOUND_CM_PER_MS

    val delayBypassed: Boolean
        get() = (trailingFlags and 0xFF) != 0

    fun withDelayBypassed(bypassed: Boolean): ChannelDelayState {
        val cleared = trailingFlags and 0xFF.inv()
        val updated = if (bypassed) cleared or 1 else cleared
        return copy(trailingFlags = updated)
    }
}

data class DelayModeState(
    val mode: Int = 0,
    val px: Short = 0,
    val py: Short = 0
)

data class ChannelState(
    val channelIndex: Int,
    val gain: GainState = GainState(),
    val hpf: CrossoverState = CrossoverState(fcHz = 80, bypassed = true),
    val lpf: CrossoverState = CrossoverState(fcHz = 12000, bypassed = true),
    val peqBands: List<PeqBandState> = defaultPeqBands(),
    val delay: ChannelDelayState = ChannelDelayState(channelIndex = channelIndex)
) {
    val label: String
        get() = "CH${channelIndex + 1}"

    companion object {
        fun defaultPeqBands(): List<PeqBandState> =
            DspLimits.STANDARD_31_BAND_FREQS.mapIndexed { index, freq ->
                PeqBandState(bandIndex = index, fcHz = freq)
            }
    }
}

data class PresetFlags(
    val bootPreset: Int = 0,
    val populatedMask: Int = 0,
    val currentPreset: Int = -1
) {
    fun isSlotPopulated(pIndex: Int): Boolean {
        if (pIndex !in 0..31) return false
        return ((populatedMask ushr pIndex) and 1) != 0
    }
}

data class DspUiState(
    val isWifiBound: Boolean = false,
    val isDspOnline: Boolean = false,
    val isSyncing: Boolean = false,
    val isSynced: Boolean = false,
    val syncStatusText: String = "Not connected",
    val isKeepAliveEnabled: Boolean = false,
    val isMobileInternetAvailable: Boolean = false,
    val activeDefaultNetworkInfo: String = "Checking...",
    val discoveryInfo: DspProtocol.DspDiscoveryInfo? = null,
    val presetFlags: PresetFlags = PresetFlags(),
    val mainGain: GainState = GainState(),
    val trebleDb: Float = 0f,
    val midDb: Float = 0f,
    val bassDb: Float = 0f,
    val channels: List<ChannelState> = List(DspLimits.CHANNEL_COUNT) { ChannelState(it) },
    val channelLabels: List<String> = List(DspLimits.CHANNEL_COUNT) { "" },
    val delayMode: DelayModeState = DelayModeState(),
    val selectedChannel: Int = 0,
    val selectedPeqBand: Int = 0,
    val linkPair12: Boolean = false,
    val linkPair34: Boolean = false,
    val linkPair56: Boolean = false,
    val lastError: String? = null,
    val logs: List<LogEntry> = emptyList()
) {
    val canWrite: Boolean
        get() = isWifiBound && isDspOnline && isSynced && !isSyncing

    fun customLabelFor(channelIndex: Int): String =
        channelLabels.getOrNull(channelIndex)?.trim().orEmpty()

    fun formatChannelLabel(channelIndex: Int): String =
        DspLimits.formatChannelLabel(channelIndex, customLabelFor(channelIndex))

    fun pairedChannelOf(channelIndex: Int): Int? = when (channelIndex) {
        0 -> if (linkPair12) 1 else null
        1 -> if (linkPair12) 0 else null
        2 -> if (linkPair34) 3 else null
        3 -> if (linkPair34) 2 else null
        4 -> if (linkPair56) 5 else null
        5 -> if (linkPair56) 4 else null
        else -> null
    }
}

object DspLimits {
    const val CHANNEL_COUNT = 6
    const val PEQ_BAND_COUNT = 31
    const val CHANNEL_LABEL_MAX_LEN = 12

    const val MAIN_GAIN_MIN = -60f
    const val MAIN_GAIN_MAX = 6f

    const val CH_GAIN_MIN = -60f
    const val CH_GAIN_MAX = 15f

    const val BOOSTER_MIN = -6f
    const val BOOSTER_MAX = 6f

    const val PEQ_GAIN_MIN = -6f
    const val PEQ_GAIN_MAX = 6f

    const val PEQ_Q_MIN = 0.27f
    const val PEQ_Q_MAX = 15f

    const val FREQ_MIN = 20
    const val CROSSOVER_FREQ_MAX = 22000
    const val PEQ_FREQ_MAX = 20000

    const val DELAY_MIN_MS = 0f
    const val DELAY_MAX_MS = 10f
    const val SPEED_OF_SOUND_CM_PER_MS = 34.0f // 340 m/s = 34.0 cm/ms

    // User Presets 1..6 map to pIndex 2..7
    val PRESET_INDICES = listOf(2, 3, 4, 5, 6, 7)

    val QUICK_CHANNEL_LABELS = listOf(
        "FR L", "FR R", "RR L", "RR R", "TW L",
        "TW R", "MID L", "MID R", "SUB L", "SUB R"
    )

    val STANDARD_31_BAND_FREQS = listOf(
        20, 25, 32, 40, 50, 63, 80, 100, 125, 160,
        200, 250, 315, 400, 500, 630, 800, 1000, 1250, 1600,
        2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000, 12500, 16000, 20000
    )

    fun formatChannelLabel(channelIndex: Int, customLabel: String?): String {
        val base = "CH${channelIndex + 1}"
        val trimmed = customLabel?.trim().orEmpty()
        return if (trimmed.isEmpty()) base else "$base ($trimmed)"
    }

    fun formatFreqLabel(hz: Int): String = when {
        hz >= 1000 && hz % 1000 == 0 -> "${hz / 1000}k"
        hz >= 1000 -> String.format(Locale.US, "%.1fk", hz / 1000f)
        else -> "$hz"
    }
}
