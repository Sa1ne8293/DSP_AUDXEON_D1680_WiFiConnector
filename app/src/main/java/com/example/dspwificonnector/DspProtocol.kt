package com.example.dspwificonnector

import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Verified AUDXEON D1680 (ProId = 0x14 / 20, 6-channel) UDP protocol serializers and parsers.
 *
 * All multi-byte integers (short, int) and float32 values are Little-Endian.
 */
object DspProtocol {
    const val DSP_IP = "192.168.10.1"
    const val DSP_SEND_PORT = 1030
    const val APP_RECEIVE_PORT = 1050

    const val FRAME_HEAD: Byte = 0x55
    const val EXPECTED_PRO_ID: Byte = 0x14 // 20
    const val DEFAULT_ADDR: Byte = 0x00
    const val DISCOVERY_PRO_ID: Byte = -1 // 0xFF
    const val DISCOVERY_ADDR: Byte = -1 // 0xFF

    // Verified FunId constants
    const val FUN_ID_ACK: Byte = 1
    const val FUN_ID_KEEP_ALIVE: Byte = 2
    const val FUN_ID_DISCOVERY: Byte = 3
    const val FUN_ID_AUDIO_GET: Byte = 5
    const val FUN_ID_AUDIO_SET: Byte = 6
    const val FUN_ID_PRESET_FLAGS_GET: Byte = 7
    const val FUN_ID_PRESET_SAVE: Byte = 10
    const val FUN_ID_PRESET_LOAD: Byte = 11
    const val FUN_ID_PEQ_BATCH_GET: Byte = 14
    const val FUN_ID_PEQ_BATCH_SET: Byte = 15
    const val FUN_ID_MCU_GET: Byte = 18
    const val FUN_ID_MCU_SET: Byte = 19
    const val FUN_ID_DELAYS_GET: Byte = 20
    const val FUN_ID_DELAYS_SET: Byte = 21

    // Verified ProId = 20 Audio module indices (FunId 5/6)
    const val AUDIO_IDX_GAIN_BASE = 1 // 1..6 -> Out0..Out5
    const val AUDIO_IDX_DELAY_MODE = 13
    const val AUDIO_IDX_PEQ_BASE = 14 // 14..199 (31 bands * 6 channels)

    // Verified ProId = 20 MCU module indices (FunId 18/19)
    const val MCU_IDX_MAIN_GAIN = 3
    const val MCU_IDX_HPF_BASE = 4 // 4..9 -> Out0..Out5
    const val MCU_IDX_LPF_BASE = 10 // 10..15 -> Out0..Out5
    const val MCU_IDX_BOOSTER_TREBLE = 17
    const val MCU_IDX_BOOSTER_MID = 18
    const val MCU_IDX_BOOSTER_BASS = 19

    private const val HEADER_SIZE = 8
    private const val CHECKSUM_SIZE = 4
    private const val MIN_FRAME_SIZE = HEADER_SIZE + CHECKSUM_SIZE
    private const val MIN_DISCOVERY_REPLY_SIZE = 32
    private const val PRESET_NAME_MAX_BYTES = 20
    private const val PEQ_ENTRY_SIZE = 16
    private const val DELAY_ENTRY_SIZE = 8

    data class DspFrame(
        val proId: Byte,
        val addr: Byte,
        val funId: Byte,
        val lenWords: Int,
        val payload: ByteArray,
        val checksum: Int
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is DspFrame) return false
            return proId == other.proId &&
                addr == other.addr &&
                funId == other.funId &&
                lenWords == other.lenWords &&
                payload.contentEquals(other.payload) &&
                checksum == other.checksum
        }

        override fun hashCode(): Int {
            var result = proId.toInt()
            result = 31 * result + addr.toInt()
            result = 31 * result + funId.toInt()
            result = 31 * result + lenWords
            result = 31 * result + payload.contentHashCode()
            result = 31 * result + checksum
            return result
        }
    }

    data class DspDiscoveryInfo(
        val proId: Byte,
        val addr: Byte,
        val firmwareVersion: String,
        val firmwareDate: String,
        val snPart1: Int,
        val snPart2: Int,
        val devSn: String
    ) {
        val proIdHex: String
            get() = "0x%02X".format(Locale.US, proId.toInt() and 0xFF)

        val addrHex: String
            get() = "0x%02X".format(Locale.US, addr.toInt() and 0xFF)
    }

    fun peqModuleIndex(channelIndex: Int, bandIndex: Int): Int {
        require(channelIndex in 0 until DspLimits.CHANNEL_COUNT) {
            "channelIndex out of range: $channelIndex"
        }
        require(bandIndex in 0 until DspLimits.PEQ_BAND_COUNT) {
            "bandIndex out of range: $bandIndex"
        }
        return AUDIO_IDX_PEQ_BASE + channelIndex * DspLimits.PEQ_BAND_COUNT + bandIndex
    }

    // --- Packet Builders ---

    fun buildDiscoveryPacket(): ByteArray =
        buildFrame(
            proId = DISCOVERY_PRO_ID,
            addr = DISCOVERY_ADDR,
            funId = FUN_ID_DISCOVERY
        )

    fun buildKeepAlivePacket(
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray =
        buildFrame(
            proId = proId,
            addr = addr,
            funId = FUN_ID_KEEP_ALIVE
        )

    fun buildPresetFlagsGetPacket(
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray =
        buildFrame(
            proId = proId,
            addr = addr,
            funId = FUN_ID_PRESET_FLAGS_GET
        )

    fun buildPresetLoadPacket(
        pIndex: Int,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        val payload = ByteArray(4)
        writeInt32LE(payload, 0, pIndex)
        return buildFrame(proId, addr, FUN_ID_PRESET_LOAD, payload)
    }

    fun buildPresetSavePacket(
        pIndex: Int,
        name: String,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        val payload = ByteArray(4 + PRESET_NAME_MAX_BYTES)
        writeInt32LE(payload, 0, pIndex)
        val utf8 = name.toByteArray(StandardCharsets.UTF_8)
        val copyLen = minOf(utf8.size, PRESET_NAME_MAX_BYTES)
        utf8.copyInto(payload, destinationOffset = 4, startIndex = 0, endIndex = copyLen)
        return buildFrame(proId, addr, FUN_ID_PRESET_SAVE, payload)
    }

    fun buildAudioModuleGetPacket(
        mdIndex: Int,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        val payload = ByteArray(4)
        writeModuleHeader(payload, 0, mdIndex, presetId)
        return buildFrame(proId, addr, FUN_ID_AUDIO_GET, payload)
    }

    fun buildMcuModuleGetPacket(
        mdIndex: Int,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        val payload = ByteArray(4)
        writeModuleHeader(payload, 0, mdIndex, presetId)
        return buildFrame(proId, addr, FUN_ID_MCU_GET, payload)
    }

    fun buildChannelGainSetPacket(
        channelIndex: Int,
        gain: GainState,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        require(channelIndex in 0 until DspLimits.CHANNEL_COUNT)
        val payload = ByteArray(12)
        writeModuleHeader(payload, 0, AUDIO_IDX_GAIN_BASE + channelIndex, presetId)
        writeFloat32LE(
            payload,
            4,
            gain.valueDb.coerceIn(DspLimits.CH_GAIN_MIN, DspLimits.CH_GAIN_MAX)
        )
        payload[8] = if (gain.muted) 1 else 0
        payload[9] = if (gain.phaseInverted) 1 else 0
        return buildFrame(proId, addr, FUN_ID_AUDIO_SET, payload)
    }

    fun buildMainGainSetPacket(
        gain: GainState,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        val payload = ByteArray(12)
        writeModuleHeader(payload, 0, MCU_IDX_MAIN_GAIN, presetId)
        writeFloat32LE(
            payload,
            4,
            gain.valueDb.coerceIn(DspLimits.MAIN_GAIN_MIN, DspLimits.MAIN_GAIN_MAX)
        )
        payload[8] = if (gain.muted) 1 else 0
        payload[9] = if (gain.phaseInverted) 1 else 0
        return buildFrame(proId, addr, FUN_ID_MCU_SET, payload)
    }

    fun buildBoosterSetPacket(
        mdIndex: Int,
        valueDb: Float,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        require(
            mdIndex == MCU_IDX_BOOSTER_TREBLE ||
                mdIndex == MCU_IDX_BOOSTER_MID ||
                mdIndex == MCU_IDX_BOOSTER_BASS
        ) { "Invalid booster mdindex: $mdIndex" }
        val payload = ByteArray(8)
        writeModuleHeader(payload, 0, mdIndex, presetId)
        writeFloat32LE(
            payload,
            4,
            valueDb.coerceIn(DspLimits.BOOSTER_MIN, DspLimits.BOOSTER_MAX)
        )
        return buildFrame(proId, addr, FUN_ID_MCU_SET, payload)
    }

    fun buildCrossoverSetPacket(
        channelIndex: Int,
        isHpf: Boolean,
        crossover: CrossoverState,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        require(channelIndex in 0 until DspLimits.CHANNEL_COUNT)
        val mdIndex = (if (isHpf) MCU_IDX_HPF_BASE else MCU_IDX_LPF_BASE) + channelIndex
        val payload = ByteArray(12)
        writeModuleHeader(payload, 0, mdIndex, presetId)
        writeInt32LE(
            payload,
            4,
            crossover.fcHz.coerceIn(DspLimits.FREQ_MIN, DspLimits.CROSSOVER_FREQ_MAX)
        )
        payload[8] = crossover.filterType.code
        payload[9] = if (crossover.bypassed) 1 else 0
        return buildFrame(proId, addr, FUN_ID_MCU_SET, payload)
    }

    fun buildSinglePeqSetPacket(
        channelIndex: Int,
        band: PeqBandState,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        val mdIndex = peqModuleIndex(channelIndex, band.bandIndex)
        val payload = ByteArray(20)
        writeModuleHeader(payload, 0, mdIndex, presetId)
        writePeqEntry(payload, 4, band)
        return buildFrame(proId, addr, FUN_ID_AUDIO_SET, payload)
    }

    fun buildPeqBatchGetPacket(
        channelIndex: Int,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        require(channelIndex in 0 until DspLimits.CHANNEL_COUNT)
        val payload = ByteArray(4)
        payload[0] = (presetId and 0xFF).toByte()
        payload[1] = channelIndex.toByte()
        payload[2] = DspLimits.PEQ_BAND_COUNT.toByte()
        payload[3] = 0
        return buildFrame(proId, addr, FUN_ID_PEQ_BATCH_GET, payload)
    }

    fun buildPeqBatchSetPacket(
        channelIndex: Int,
        bands: List<PeqBandState>,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        require(channelIndex in 0 until DspLimits.CHANNEL_COUNT)
        require(bands.size == DspLimits.PEQ_BAND_COUNT)
        val payload = ByteArray(4 + DspLimits.PEQ_BAND_COUNT * PEQ_ENTRY_SIZE)
        payload[0] = (presetId and 0xFF).toByte()
        payload[1] = channelIndex.toByte()
        payload[2] = DspLimits.PEQ_BAND_COUNT.toByte()
        payload[3] = 0
        bands.forEachIndexed { idx, band ->
            writePeqEntry(payload, 4 + idx * PEQ_ENTRY_SIZE, band)
        }
        return buildFrame(proId, addr, FUN_ID_PEQ_BATCH_SET, payload)
    }

    fun buildDelaysGetPacket(
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        val payload = ByteArray(4)
        payload[0] = (presetId and 0xFF).toByte()
        payload[1] = DspLimits.CHANNEL_COUNT.toByte()
        payload[2] = 0
        payload[3] = 0
        return buildFrame(proId, addr, FUN_ID_DELAYS_GET, payload)
    }

    fun buildDelaysSetPacket(
        delays: List<ChannelDelayState>,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        require(delays.size == DspLimits.CHANNEL_COUNT)
        val payload = ByteArray(4 + DspLimits.CHANNEL_COUNT * DELAY_ENTRY_SIZE)
        payload[0] = (presetId and 0xFF).toByte()
        payload[1] = DspLimits.CHANNEL_COUNT.toByte()
        payload[2] = 0
        payload[3] = 0
        delays.forEachIndexed { idx, delay ->
            val offset = 4 + idx * DELAY_ENTRY_SIZE
            writeFloat32LE(
                payload,
                offset,
                delay.delayMs.coerceIn(DspLimits.DELAY_MIN_MS, DspLimits.DELAY_MAX_MS)
            )
            writeInt32LE(payload, offset + 4, delay.trailingFlags)
        }
        return buildFrame(proId, addr, FUN_ID_DELAYS_SET, payload)
    }

    fun buildDelayModeSetPacket(
        delayMode: DelayModeState,
        presetId: Int = 0,
        proId: Byte = EXPECTED_PRO_ID,
        addr: Byte = DEFAULT_ADDR
    ): ByteArray {
        val payload = ByteArray(12)
        writeModuleHeader(payload, 0, AUDIO_IDX_DELAY_MODE, presetId)
        writeInt32LE(payload, 4, delayMode.mode)
        writeInt16LE(payload, 8, delayMode.px)
        writeInt16LE(payload, 10, delayMode.py)
        return buildFrame(proId, addr, FUN_ID_AUDIO_SET, payload)
    }

    // --- Core Framing & Checksum ---

    fun buildFrame(
        proId: Byte,
        addr: Byte,
        funId: Byte,
        payload: ByteArray = ByteArray(0)
    ): ByteArray {
        require(payload.size % 4 == 0) {
            "Payload byte length (${payload.size}) must be a multiple of 4"
        }
        val lenWords = payload.size / 4
        val frame = ByteArray(MIN_FRAME_SIZE + payload.size)
        frame[0] = FRAME_HEAD
        frame[1] = proId
        frame[2] = addr
        frame[3] = funId
        writeInt32LE(frame, 4, lenWords)
        if (payload.isNotEmpty()) {
            payload.copyInto(frame, destinationOffset = HEADER_SIZE)
        }
        val checksum = computeChecksum(lenWords, payload, 0)
        writeInt32LE(frame, HEADER_SIZE + payload.size, checksum)
        return frame
    }

    fun computeChecksum(lenWords: Int, buffer: ByteArray, payloadOffset: Int = 0): Int {
        require(lenWords >= 0) { "lenWords must be >= 0 (was $lenWords)" }
        val payloadBytes = lenWords * 4
        require(buffer.size >= payloadOffset + payloadBytes) {
            "Buffer too small for $lenWords payload words"
        }
        var sum = lenWords
        for (i in 0 until lenWords) {
            sum += readInt32LE(buffer, payloadOffset + i * 4)
        }
        return sum.inv() + 1
    }

    fun parseAndVerifyFrame(bytes: ByteArray): Result<DspFrame> {
        if (bytes.size < MIN_FRAME_SIZE) {
            return Result.failure(
                IllegalArgumentException("Frame too short: ${bytes.size} bytes (min $MIN_FRAME_SIZE)")
            )
        }
        if (bytes[0] != FRAME_HEAD) {
            return Result.failure(
                IllegalArgumentException(
                    "Invalid head byte: 0x%02X (expected 0x55)".format(Locale.US, bytes[0].toInt() and 0xFF)
                )
            )
        }
        val lenWords = readInt32LE(bytes, 4)
        if (lenWords < 0) {
            return Result.failure(
                IllegalArgumentException("Negative payload word length: $lenWords")
            )
        }
        val expectedSize = MIN_FRAME_SIZE + lenWords * 4
        if (bytes.size != expectedSize) {
            return Result.failure(
                IllegalArgumentException(
                    "Frame length mismatch: got ${bytes.size} bytes, expected $expectedSize (len=$lenWords)"
                )
            )
        }

        val payloadByteLen = lenWords * 4
        val payload = bytes.copyOfRange(HEADER_SIZE, HEADER_SIZE + payloadByteLen)
        val receivedChecksum = readInt32LE(bytes, HEADER_SIZE + payloadByteLen)
        val expectedChecksum = computeChecksum(lenWords, payload, 0)

        if (receivedChecksum != expectedChecksum) {
            return Result.failure(
                IllegalArgumentException(
                    "Checksum mismatch: got 0x%08X, expected 0x%08X".format(
                        Locale.US,
                        receivedChecksum,
                        expectedChecksum
                    )
                )
            )
        }

        return Result.success(
            DspFrame(
                proId = bytes[1],
                addr = bytes[2],
                funId = bytes[3],
                lenWords = lenWords,
                payload = payload,
                checksum = receivedChecksum
            )
        )
    }

    // --- Reply Parsers ---

    fun parseDiscoveryReply(bytes: ByteArray): Result<DspDiscoveryInfo> {
        val frameResult = parseAndVerifyFrame(bytes)
        if (frameResult.isFailure) return Result.failure(frameResult.exceptionOrNull()!!)
        val frame = frameResult.getOrThrow()

        if (frame.funId != FUN_ID_DISCOVERY) {
            return Result.failure(
                IllegalArgumentException(
                    "Unexpected FunId: 0x%02X (expected 0x03)".format(Locale.US, frame.funId.toInt() and 0xFF)
                )
            )
        }
        if (bytes.size < MIN_DISCOVERY_REPLY_SIZE) {
            return Result.failure(
                IllegalArgumentException(
                    "Discovery reply too short: ${bytes.size} bytes (expected >= $MIN_DISCOVERY_REPLY_SIZE)"
                )
            )
        }

        val proId = bytes[8]
        val addr = bytes[9]

        val v1 = bytes[12].toInt() and 0xFF
        val v2 = bytes[13].toInt() and 0xFF
        val v3 = readUInt16LE(bytes, 14)
        val firmwareVersion = "v$v1.$v2.$v3"

        val year = readUInt16LE(bytes, 16)
        val month = bytes[18].toInt() and 0xFF
        val day = bytes[19].toInt() and 0xFF
        val firmwareDate = "%04d-%02d-%02d".format(Locale.US, year, month, day)

        val snPart1 = readInt32LE(bytes, 20)
        val snPart2 = readInt32LE(bytes, 24)
        val devSn = "%08X-%08X".format(Locale.US, snPart1, snPart2)

        return Result.success(
            DspDiscoveryInfo(
                proId = proId,
                addr = addr,
                firmwareVersion = firmwareVersion,
                firmwareDate = firmwareDate,
                snPart1 = snPart1,
                snPart2 = snPart2,
                devSn = devSn
            )
        )
    }

    fun parsePresetFlagsReply(frame: DspFrame): Result<PresetFlags> {
        if (frame.funId != FUN_ID_PRESET_FLAGS_GET) {
            return Result.failure(IllegalArgumentException("Unexpected FunId ${frame.funId} for PresetFlags"))
        }
        if (frame.payload.size < 12) {
            return Result.failure(IllegalArgumentException("PresetFlags payload too short: ${frame.payload.size}"))
        }
        val bootPreset = readInt32LE(frame.payload, 0)
        val populatedMask = readInt32LE(frame.payload, 4)
        val currentPreset = readInt32LE(frame.payload, 8)
        return Result.success(
            PresetFlags(
                bootPreset = bootPreset,
                populatedMask = populatedMask,
                currentPreset = currentPreset
            )
        )
    }

    fun parseGainModuleReply(
        frame: DspFrame,
        expectedFunId: Byte,
        expectedMdIndex: Int,
        minDb: Float,
        maxDb: Float
    ): Result<GainState> {
        if (frame.funId != expectedFunId) {
            return Result.failure(IllegalArgumentException("Unexpected FunId ${frame.funId} (expected $expectedFunId)"))
        }
        if (frame.payload.size < 12) {
            return Result.failure(IllegalArgumentException("Gain payload too short: ${frame.payload.size}"))
        }
        val mdIndex = readInt16LE(frame.payload, 0).toInt()
        if (mdIndex != expectedMdIndex) {
            return Result.failure(IllegalArgumentException("Gain mdindex mismatch: $mdIndex != $expectedMdIndex"))
        }
        val rawFloat = readFloat32LE(frame.payload, 4)
        val valueDb = if (rawFloat.isNaN() || rawFloat.isInfinite()) 0f else rawFloat.coerceIn(minDb, maxDb)
        val muted = (frame.payload[8].toInt() and 0xFF) != 0
        val phaseInverted = (frame.payload[9].toInt() and 0xFF) != 0
        return Result.success(
            GainState(
                valueDb = valueDb,
                muted = muted,
                phaseInverted = phaseInverted
            )
        )
    }

    fun parseBoosterReply(frame: DspFrame, expectedMdIndex: Int): Result<Float> {
        if (frame.funId != FUN_ID_MCU_GET) {
            return Result.failure(IllegalArgumentException("Unexpected FunId ${frame.funId} for Booster"))
        }
        if (frame.payload.size < 8) {
            return Result.failure(IllegalArgumentException("Booster payload too short: ${frame.payload.size}"))
        }
        val mdIndex = readInt16LE(frame.payload, 0).toInt()
        if (mdIndex != expectedMdIndex) {
            return Result.failure(IllegalArgumentException("Booster mdindex mismatch: $mdIndex != $expectedMdIndex"))
        }
        val rawFloat = readFloat32LE(frame.payload, 4)
        val valueDb = if (rawFloat.isNaN() || rawFloat.isInfinite()) 0f else {
            rawFloat.coerceIn(DspLimits.BOOSTER_MIN, DspLimits.BOOSTER_MAX)
        }
        return Result.success(valueDb)
    }

    fun parseCrossoverReply(frame: DspFrame, expectedMdIndex: Int): Result<CrossoverState> {
        if (frame.funId != FUN_ID_MCU_GET) {
            return Result.failure(IllegalArgumentException("Unexpected FunId ${frame.funId} for Crossover"))
        }
        if (frame.payload.size < 12) {
            return Result.failure(IllegalArgumentException("Crossover payload too short: ${frame.payload.size}"))
        }
        val mdIndex = readInt16LE(frame.payload, 0).toInt()
        if (mdIndex != expectedMdIndex) {
            return Result.failure(IllegalArgumentException("Crossover mdindex mismatch: $mdIndex != $expectedMdIndex"))
        }
        val fcHz = readInt32LE(frame.payload, 4).coerceIn(DspLimits.FREQ_MIN, DspLimits.CROSSOVER_FREQ_MAX)
        val typeCode = frame.payload[8]
        val bypassed = (frame.payload[9].toInt() and 0xFF) != 0
        return Result.success(
            CrossoverState(
                fcHz = fcHz,
                filterType = CrossoverFilterType.fromCode(typeCode),
                rawTypeCode = typeCode,
                bypassed = bypassed
            )
        )
    }

    fun parsePeqBatchReply(frame: DspFrame, expectedChannel: Int): Result<List<PeqBandState>> {
        if (frame.funId != FUN_ID_PEQ_BATCH_GET) {
            return Result.failure(IllegalArgumentException("Unexpected FunId ${frame.funId} for PEQ Batch"))
        }
        val expectedBytes = 4 + DspLimits.PEQ_BAND_COUNT * PEQ_ENTRY_SIZE
        if (frame.payload.size < expectedBytes) {
            return Result.failure(
                IllegalArgumentException("PEQ Batch payload too short: ${frame.payload.size} (expected $expectedBytes)")
            )
        }
        val chnId = frame.payload[1].toInt() and 0xFF
        if (chnId != expectedChannel) {
            return Result.failure(IllegalArgumentException("PEQ Batch ChnId mismatch: $chnId != $expectedChannel"))
        }
        val bands = List(DspLimits.PEQ_BAND_COUNT) { idx ->
            val offset = 4 + idx * PEQ_ENTRY_SIZE
            val fc = readInt32LE(frame.payload, offset).coerceIn(DspLimits.FREQ_MIN, DspLimits.PEQ_FREQ_MAX)
            val rawGain = readFloat32LE(frame.payload, offset + 4)
            val gainDb = if (rawGain.isNaN() || rawGain.isInfinite()) 0f else {
                rawGain.coerceIn(DspLimits.PEQ_GAIN_MIN, DspLimits.PEQ_GAIN_MAX)
            }
            val rawQ = readFloat32LE(frame.payload, offset + 8)
            val q = if (rawQ.isNaN() || rawQ.isInfinite()) 1.41f else {
                rawQ.coerceIn(DspLimits.PEQ_Q_MIN, DspLimits.PEQ_Q_MAX)
            }
            val type = frame.payload[offset + 12]
            val bypassed = (frame.payload[offset + 13].toInt() and 0xFF) != 0
            PeqBandState(
                bandIndex = idx,
                fcHz = fc,
                gainDb = gainDb,
                q = q,
                type = type,
                bypassed = bypassed
            )
        }
        return Result.success(bands)
    }

    fun parseDelaysReply(frame: DspFrame): Result<List<ChannelDelayState>> {
        if (frame.funId != FUN_ID_DELAYS_GET) {
            return Result.failure(IllegalArgumentException("Unexpected FunId ${frame.funId} for Delays"))
        }
        val expectedBytes = 4 + DspLimits.CHANNEL_COUNT * DELAY_ENTRY_SIZE
        if (frame.payload.size < expectedBytes) {
            return Result.failure(
                IllegalArgumentException("Delays payload too short: ${frame.payload.size} (expected $expectedBytes)")
            )
        }
        val delays = List(DspLimits.CHANNEL_COUNT) { ch ->
            val offset = 4 + ch * DELAY_ENTRY_SIZE
            val rawMs = readFloat32LE(frame.payload, offset)
            val delayMs = if (rawMs.isNaN() || rawMs.isInfinite()) 0f else {
                rawMs.coerceIn(DspLimits.DELAY_MIN_MS, DspLimits.DELAY_MAX_MS)
            }
            val trailingFlags = readInt32LE(frame.payload, offset + 4)
            ChannelDelayState(
                channelIndex = ch,
                delayMs = delayMs,
                trailingFlags = trailingFlags
            )
        }
        return Result.success(delays)
    }

    fun parseDelayModeReply(frame: DspFrame): Result<DelayModeState> {
        if (frame.funId != FUN_ID_AUDIO_GET) {
            return Result.failure(IllegalArgumentException("Unexpected FunId ${frame.funId} for DelayMode"))
        }
        if (frame.payload.size < 12) {
            return Result.failure(IllegalArgumentException("DelayMode payload too short: ${frame.payload.size}"))
        }
        val mdIndex = readInt16LE(frame.payload, 0).toInt()
        if (mdIndex != AUDIO_IDX_DELAY_MODE) {
            return Result.failure(IllegalArgumentException("DelayMode mdindex mismatch: $mdIndex"))
        }
        val mode = readInt32LE(frame.payload, 4)
        val px = readInt16LE(frame.payload, 8)
        val py = readInt16LE(frame.payload, 10)
        return Result.success(DelayModeState(mode = mode, px = px, py = py))
    }

    // --- Little-Endian Codec Helpers ---

    private fun writeModuleHeader(buffer: ByteArray, offset: Int, mdIndex: Int, presetId: Int) {
        writeInt16LE(buffer, offset, mdIndex.toShort())
        buffer[offset + 2] = (presetId and 0xFF).toByte()
        buffer[offset + 3] = 0
    }

    private fun writePeqEntry(buffer: ByteArray, offset: Int, band: PeqBandState) {
        writeInt32LE(buffer, offset, band.fcHz.coerceIn(DspLimits.FREQ_MIN, DspLimits.PEQ_FREQ_MAX))
        writeFloat32LE(
            buffer,
            offset + 4,
            band.gainDb.coerceIn(DspLimits.PEQ_GAIN_MIN, DspLimits.PEQ_GAIN_MAX)
        )
        writeFloat32LE(
            buffer,
            offset + 8,
            band.q.coerceIn(DspLimits.PEQ_Q_MIN, DspLimits.PEQ_Q_MAX)
        )
        buffer[offset + 12] = band.type
        buffer[offset + 13] = if (band.bypassed) 1 else 0
        buffer[offset + 14] = 0
        buffer[offset + 15] = 0
    }

    fun readInt16LE(buffer: ByteArray, offset: Int): Short {
        val value = (buffer[offset].toInt() and 0xFF) or
            ((buffer[offset + 1].toInt() and 0xFF) shl 8)
        return value.toShort()
    }

    fun writeInt16LE(buffer: ByteArray, offset: Int, value: Short) {
        val v = value.toInt()
        buffer[offset] = (v and 0xFF).toByte()
        buffer[offset + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    fun readUInt16LE(buffer: ByteArray, offset: Int): Int {
        return (buffer[offset].toInt() and 0xFF) or
            ((buffer[offset + 1].toInt() and 0xFF) shl 8)
    }

    fun readInt32LE(buffer: ByteArray, offset: Int): Int {
        return (buffer[offset].toInt() and 0xFF) or
            ((buffer[offset + 1].toInt() and 0xFF) shl 8) or
            ((buffer[offset + 2].toInt() and 0xFF) shl 16) or
            ((buffer[offset + 3].toInt() and 0xFF) shl 24)
    }

    fun writeInt32LE(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buffer[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buffer[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    fun readFloat32LE(buffer: ByteArray, offset: Int): Float {
        return java.lang.Float.intBitsToFloat(readInt32LE(buffer, offset))
    }

    fun writeFloat32LE(buffer: ByteArray, offset: Int, value: Float) {
        writeInt32LE(buffer, offset, java.lang.Float.floatToRawIntBits(value))
    }

    fun toHexString(bytes: ByteArray): String {
        return bytes.joinToString(" ") { "%02X".format(Locale.US, it.toInt() and 0xFF) }
    }
}
