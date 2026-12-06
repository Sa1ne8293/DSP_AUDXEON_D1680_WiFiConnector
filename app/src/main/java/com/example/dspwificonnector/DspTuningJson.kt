package com.example.dspwificonnector

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Human & AI-readable JSON serializer/deserializer for AUDXEON D1680 tuning snapshots
 * (schema: "d1680_preset_v1"). Uses org.json with zero external runtime dependencies.
 */
object DspTuningJson {
    const val SCHEMA_VERSION = "d1680_preset_v1"
    const val PRO_ID_INT = 20

    data class ImportedTuning(
        val exportedAt: String,
        val channelLabels: List<String>,
        val mainGain: GainState,
        val trebleDb: Float,
        val midDb: Float,
        val bassDb: Float,
        val channels: List<ChannelState>
    )

    fun exportToJson(
        state: DspUiState,
        exportedAt: String = currentIso8601Utc()
    ): String {
        val root = JSONObject().apply {
            put("schema", SCHEMA_VERSION)
            put("proId", PRO_ID_INT)
            put("exportedAt", exportedAt)

            val labelsArray = JSONArray()
            for (ch in 0 until DspLimits.CHANNEL_COUNT) {
                labelsArray.put(state.customLabelFor(ch))
            }
            put("channelLabels", labelsArray)

            put(
                "master",
                JSONObject().apply {
                    put("mainGainDb", round1(state.mainGain.valueDb))
                    put("mainMute", state.mainGain.muted)
                    put("trebleDb", round1(state.trebleDb))
                    put("midDb", round1(state.midDb))
                    put("bassDb", round1(state.bassDb))
                }
            )

            val channelsArray = JSONArray()
            state.channels.forEach { ch ->
                val chObj = JSONObject().apply {
                    put("channel", ch.channelIndex + 1)
                    put("label", state.customLabelFor(ch.channelIndex))
                    put("gainDb", round1(ch.gain.valueDb))
                    put("mute", ch.gain.muted)
                    put("phase", if (ch.gain.phaseInverted) 180 else 0)
                    put("delayMs", round2(ch.delay.delayMs))
                    put("delayBypass", ch.delay.delayBypassed)
                    put("hpf", crossoverToJson(ch.hpf))
                    put("lpf", crossoverToJson(ch.lpf))

                    val peqArray = JSONArray()
                    ch.peqBands.forEach { band ->
                        peqArray.put(
                            JSONObject().apply {
                                put("band", band.bandIndex + 1)
                                put("fc", band.fcHz)
                                put("gainDb", round1(band.gainDb))
                                put("q", round2(band.q))
                                put("type", band.type.toInt() and 0xFF)
                                put("bypass", band.bypassed)
                            }
                        )
                    }
                    put("peq", peqArray)
                }
                channelsArray.put(chObj)
            }
            put("channels", channelsArray)
        }
        return root.toString(2)
    }

    fun importFromJson(
        jsonText: String,
        existingChannels: List<ChannelState> = List(DspLimits.CHANNEL_COUNT) { ChannelState(it) }
    ): Result<ImportedTuning> {
        val trimmed = jsonText.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("JSON text is empty"))
        }

        val root = try {
            JSONObject(trimmed)
        } catch (e: JSONException) {
            return Result.failure(IllegalArgumentException("Invalid JSON syntax: ${e.message}"))
        }

        val schema = root.optString("schema", "")
        if (schema != SCHEMA_VERSION) {
            return Result.failure(
                IllegalArgumentException("Unsupported schema '$schema' (expected '$SCHEMA_VERSION')")
            )
        }

        if (!root.has("proId")) {
            return Result.failure(IllegalArgumentException("Missing required field 'proId'"))
        }
        val proId = root.optInt("proId", -1)
        if (proId != PRO_ID_INT) {
            return Result.failure(
                IllegalArgumentException("Unsupported proId=$proId (expected $PRO_ID_INT)")
            )
        }

        val masterObj = root.optJSONObject("master")
            ?: return Result.failure(IllegalArgumentException("Missing required object 'master'"))

        val mainGainDb = readDoubleStrict(masterObj, "mainGainDb")?.toFloat()
            ?.coerceIn(DspLimits.MAIN_GAIN_MIN, DspLimits.MAIN_GAIN_MAX)
            ?: return Result.failure(IllegalArgumentException("Missing or invalid 'master.mainGainDb'"))
        val mainMute = masterObj.optBoolean("mainMute", false)
        val trebleDb = readDoubleStrict(masterObj, "trebleDb")?.toFloat()
            ?.coerceIn(DspLimits.BOOSTER_MIN, DspLimits.BOOSTER_MAX)
            ?: return Result.failure(IllegalArgumentException("Missing or invalid 'master.trebleDb'"))
        val midDb = readDoubleStrict(masterObj, "midDb")?.toFloat()
            ?.coerceIn(DspLimits.BOOSTER_MIN, DspLimits.BOOSTER_MAX)
            ?: return Result.failure(IllegalArgumentException("Missing or invalid 'master.midDb'"))
        val bassDb = readDoubleStrict(masterObj, "bassDb")?.toFloat()
            ?.coerceIn(DspLimits.BOOSTER_MIN, DspLimits.BOOSTER_MAX)
            ?: return Result.failure(IllegalArgumentException("Missing or invalid 'master.bassDb'"))

        val topLabelsArray = root.optJSONArray("channelLabels")
        val channelsArray = root.optJSONArray("channels")
            ?: return Result.failure(IllegalArgumentException("Missing required array 'channels'"))
        if (channelsArray.length() != DspLimits.CHANNEL_COUNT) {
            return Result.failure(
                IllegalArgumentException(
                    "Expected ${DspLimits.CHANNEL_COUNT} channels, found ${channelsArray.length()}"
                )
            )
        }

        val parsedChannelsByIdx = arrayOfNulls<ChannelState>(DspLimits.CHANNEL_COUNT)
        val parsedLabelsByIdx = MutableList(DspLimits.CHANNEL_COUNT) { idx ->
            topLabelsArray?.optString(idx, "")?.trim()?.take(DspLimits.CHANNEL_LABEL_MAX_LEN).orEmpty()
        }

        for (i in 0 until channelsArray.length()) {
            val chObj = channelsArray.optJSONObject(i)
                ?: return Result.failure(IllegalArgumentException("channels[$i] is not a JSON object"))

            val channelNumber = chObj.optInt("channel", i + 1)
            if (channelNumber !in 1..DspLimits.CHANNEL_COUNT) {
                return Result.failure(
                    IllegalArgumentException("Invalid channel number $channelNumber (must be 1..6)")
                )
            }
            val chIdx = channelNumber - 1
            if (parsedChannelsByIdx[chIdx] != null) {
                return Result.failure(
                    IllegalArgumentException("Duplicate entry for channel $channelNumber")
                )
            }

            if (topLabelsArray == null && chObj.has("label")) {
                parsedLabelsByIdx[chIdx] =
                    chObj.optString("label", "").trim().take(DspLimits.CHANNEL_LABEL_MAX_LEN)
            }

            val gainDb = readDoubleStrict(chObj, "gainDb")?.toFloat()
                ?.coerceIn(DspLimits.CH_GAIN_MIN, DspLimits.CH_GAIN_MAX)
                ?: return Result.failure(
                    IllegalArgumentException("Missing or invalid 'gainDb' on CH$channelNumber")
                )
            val mute = chObj.optBoolean("mute", false)
            val phaseVal = chObj.optInt("phase", 0)
            val phaseInverted = when (phaseVal) {
                0 -> false
                180 -> true
                else -> return Result.failure(
                    IllegalArgumentException("Invalid phase '$phaseVal' on CH$channelNumber (expected 0 or 180)")
                )
            }

            val delayMs = readDoubleStrict(chObj, "delayMs")?.toFloat()
                ?.coerceIn(DspLimits.DELAY_MIN_MS, DspLimits.DELAY_MAX_MS)
                ?: return Result.failure(
                    IllegalArgumentException("Missing or invalid 'delayMs' on CH$channelNumber")
                )
            val delayBypass = chObj.optBoolean("delayBypass", false)

            val hpfObj = chObj.optJSONObject("hpf")
                ?: return Result.failure(IllegalArgumentException("Missing 'hpf' on CH$channelNumber"))
            val hpf = parseCrossover(hpfObj, "CH$channelNumber.hpf")
                .getOrElse { return Result.failure(it) }

            val lpfObj = chObj.optJSONObject("lpf")
                ?: return Result.failure(IllegalArgumentException("Missing 'lpf' on CH$channelNumber"))
            val lpf = parseCrossover(lpfObj, "CH$channelNumber.lpf")
                .getOrElse { return Result.failure(it) }

            val peqArray = chObj.optJSONArray("peq")
                ?: return Result.failure(IllegalArgumentException("Missing 'peq' array on CH$channelNumber"))
            if (peqArray.length() != DspLimits.PEQ_BAND_COUNT) {
                return Result.failure(
                    IllegalArgumentException(
                        "CH$channelNumber.peq must have ${DspLimits.PEQ_BAND_COUNT} bands (found ${peqArray.length()})"
                    )
                )
            }

            val peqBandsByIdx = arrayOfNulls<PeqBandState>(DspLimits.PEQ_BAND_COUNT)
            for (b in 0 until peqArray.length()) {
                val bandObj = peqArray.optJSONObject(b)
                    ?: return Result.failure(
                        IllegalArgumentException("CH$channelNumber.peq[$b] is not an object")
                    )
                val bandNum = bandObj.optInt("band", b + 1)
                if (bandNum !in 1..DspLimits.PEQ_BAND_COUNT) {
                    return Result.failure(
                        IllegalArgumentException("Invalid band number $bandNum on CH$channelNumber (must be 1..31)")
                    )
                }
                val bIdx = bandNum - 1
                if (peqBandsByIdx[bIdx] != null) {
                    return Result.failure(
                        IllegalArgumentException("Duplicate PEQ band $bandNum on CH$channelNumber")
                    )
                }

                val fc = readIntStrict(bandObj, "fc")
                    ?.coerceIn(DspLimits.FREQ_MIN, DspLimits.PEQ_FREQ_MAX)
                    ?: return Result.failure(
                        IllegalArgumentException("Missing/invalid 'fc' on CH$channelNumber band $bandNum")
                    )
                val peqGain = readDoubleStrict(bandObj, "gainDb")?.toFloat()
                    ?.coerceIn(DspLimits.PEQ_GAIN_MIN, DspLimits.PEQ_GAIN_MAX)
                    ?: return Result.failure(
                        IllegalArgumentException("Missing/invalid 'gainDb' on CH$channelNumber band $bandNum")
                    )
                val q = readDoubleStrict(bandObj, "q")?.toFloat()
                    ?.coerceIn(DspLimits.PEQ_Q_MIN, DspLimits.PEQ_Q_MAX)
                    ?: return Result.failure(
                        IllegalArgumentException("Missing/invalid 'q' on CH$channelNumber band $bandNum")
                    )
                val type = bandObj.optInt("type", 0).coerceIn(0, 255).toByte()
                val bypass = bandObj.optBoolean("bypass", false)

                peqBandsByIdx[bIdx] = PeqBandState(
                    bandIndex = bIdx,
                    fcHz = fc,
                    gainDb = peqGain,
                    q = q,
                    type = type,
                    bypassed = bypass
                )
            }

            val existingDelay = existingChannels.getOrNull(chIdx)?.delay
                ?: ChannelDelayState(channelIndex = chIdx)
            val updatedDelay = existingDelay
                .copy(delayMs = delayMs)
                .withDelayBypassed(delayBypass)

            parsedChannelsByIdx[chIdx] = ChannelState(
                channelIndex = chIdx,
                gain = GainState(
                    valueDb = gainDb,
                    muted = mute,
                    phaseInverted = phaseInverted
                ),
                hpf = hpf,
                lpf = lpf,
                peqBands = peqBandsByIdx.requireNoNulls().toList(),
                delay = updatedDelay
            )
        }

        val channels = parsedChannelsByIdx.mapIndexed { idx, ch ->
            ch ?: return Result.failure(IllegalArgumentException("Missing channel ${idx + 1}"))
        }

        return Result.success(
            ImportedTuning(
                exportedAt = root.optString("exportedAt", ""),
                channelLabels = parsedLabelsByIdx,
                mainGain = GainState(
                    valueDb = mainGainDb,
                    muted = mainMute,
                    phaseInverted = existingChannels.firstOrNull()?.gain?.phaseInverted ?: false
                ),
                trebleDb = trebleDb,
                midDb = midDb,
                bassDb = bassDb,
                channels = channels
            )
        )
    }

    private fun crossoverToJson(xover: CrossoverState): JSONObject = JSONObject().apply {
        put("fc", xover.fcHz)
        put("typeHex", "0x%02X".format(Locale.US, xover.rawTypeCode.toInt() and 0xFF))
        put("typeName", xover.filterType.displayName)
        put("bypass", xover.bypassed)
    }

    private fun parseCrossover(obj: JSONObject, path: String): Result<CrossoverState> {
        val fc = readIntStrict(obj, "fc")
            ?.coerceIn(DspLimits.FREQ_MIN, DspLimits.CROSSOVER_FREQ_MAX)
            ?: return Result.failure(IllegalArgumentException("Missing or invalid '$path.fc'"))

        val typeHex = obj.optString("typeHex", "").trim()
        val typeName = obj.optString("typeName", "").trim()

        val resolvedType: CrossoverFilterType = when {
            typeHex.isNotEmpty() -> {
                val parsedInt = parseHexOrDecByte(typeHex)
                    ?: return Result.failure(
                        IllegalArgumentException("Invalid '$path.typeHex': '$typeHex'")
                    )
                CrossoverFilterType.findByCodeOrNull(parsedInt)
                    ?: return Result.failure(
                        IllegalArgumentException("Unknown filter code '$typeHex' in '$path'")
                    )
            }
            typeName.isNotEmpty() -> {
                CrossoverFilterType.findByNameOrNull(typeName)
                    ?: return Result.failure(
                        IllegalArgumentException("Unknown filter typeName '$typeName' in '$path'")
                    )
            }
            else -> return Result.failure(
                IllegalArgumentException("Missing 'typeHex' / 'typeName' in '$path'")
            )
        }

        val bypass = obj.optBoolean("bypass", true)
        return Result.success(
            CrossoverState(
                fcHz = fc,
                filterType = resolvedType,
                rawTypeCode = resolvedType.code,
                bypassed = bypass
            )
        )
    }

    private fun parseHexOrDecByte(raw: String): Byte? {
        return try {
            val cleaned = raw.trim()
            val value = if (cleaned.startsWith("0x", ignoreCase = true)) {
                cleaned.substring(2).toInt(16)
            } else {
                cleaned.toInt(10)
            }
            if (value in 0..255) value.toByte() else null
        } catch (_: NumberFormatException) {
            null
        }
    }

    private fun readDoubleStrict(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return when (val raw = obj.opt(key)) {
            is Number -> raw.toDouble().takeIf { !it.isNaN() && !it.isInfinite() }
            is String -> raw.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
            else -> null
        }
    }

    private fun readIntStrict(obj: JSONObject, key: String): Int? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return when (val raw = obj.opt(key)) {
            is Number -> raw.toInt()
            is String -> raw.toDoubleOrNull()?.roundToInt()
            else -> null
        }
    }

    private fun round1(v: Float): Double = (v * 10.0).roundToInt() / 10.0
    private fun round2(v: Float): Double = (v * 100.0).roundToInt() / 100.0

    fun currentIso8601Utc(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    fun suggestedFileName(date: Date = Date()): String {
        val fmt = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)
        return "d1680_tuning_${fmt.format(date)}.json"
    }
}
