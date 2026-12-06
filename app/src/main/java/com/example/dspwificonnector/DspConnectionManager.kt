package com.example.dspwificonnector

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class LogDirection {
    TX,
    RX,
    NET,
    ERR
}

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val direction: LogDirection,
    val message: String,
) {
    fun formatLine(): String = "[$timestamp] [${direction.name.padEnd(3)}] $message"
}

/**
 * Manages Android 14 Wi-Fi network binding (keeping mobile data active),
 * read-before-write state synchronization, debounced sequential UDP write queue,
 * and idle 6-second Keep-Alive for the AUDXEON D1680 (ProId = 0x14).
 */
class DspConnectionManager(context: Context) {

    private data class QueuedCommand(
        val label: String,
        val expectedFunIds: Set<Byte>,
        val buildPacket: (proId: Byte, addr: Byte) -> ByteArray,
        val onSuccess: (suspend (DspProtocol.DspFrame) -> Unit)? = null
    )

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val connectivityManager =
        appContext.getSystemService(ConnectivityManager::class.java)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val socketMutex = Mutex()
    private val syncMutex = Mutex()
    private val logIdGen = AtomicLong(0L)
    private val pendingQueueCount = AtomicInteger(0)
    private val timeFormatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val writeChannel = Channel<QueuedCommand>(Channel.UNLIMITED)
    private val debounceJobs = ConcurrentHashMap<String, Job>()

    private val _state = MutableStateFlow(
        DspUiState(channelLabels = loadChannelLabelsFromPrefs())
    )
    val state: StateFlow<DspUiState> = _state.asStateFlow()

    @Volatile
    private var boundNetwork: Network? = null

    @Volatile
    private var udpSocket: DatagramSocket? = null

    @Volatile
    private var wifiCallbackRegistered = false

    @Volatile
    private var defaultNetCallbackRegistered = false

    @Volatile
    private var pendingNetworkDeferred: CompletableDeferred<Network?>? = null

    @Volatile
    private var lastActivityMs: Long = 0L

    private var keepAliveJob: Job? = null
    private var connectSyncJob: Job? = null

    private val wifiNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scope.launch {
                val previous = boundNetwork
                boundNetwork = network
                if (previous != null && previous != network) {
                    socketMutex.withLock {
                        closeSocketLocked()
                    }
                }
                _state.update {
                    it.copy(
                        isWifiBound = true,
                        lastError = null
                    )
                }
                appendLog(
                    LogDirection.NET,
                    "Wi-Fi network available & ready for socket binding ($network)"
                )
                pendingNetworkDeferred?.complete(network)
                refreshDefaultNetworkStatus()
            }
        }

        override fun onLost(network: Network) {
            scope.launch {
                if (boundNetwork == network) {
                    boundNetwork = null
                    stopKeepAliveInternal(logStop = false)
                    cancelPendingDebounces()
                    drainWriteQueue()
                    socketMutex.withLock {
                        closeSocketLocked()
                    }
                    _state.update {
                        it.copy(
                            isWifiBound = false,
                            isDspOnline = false,
                            isSyncing = false,
                            isSynced = false,
                            isKeepAliveEnabled = false,
                            syncStatusText = "Wi-Fi Lost"
                        )
                    }
                    appendLog(LogDirection.NET, "Wi-Fi network lost ($network); socket closed")
                    refreshDefaultNetworkStatus()
                }
            }
        }

        override fun onUnavailable() {
            scope.launch {
                appendLog(LogDirection.ERR, "Requested Wi-Fi network unavailable")
                pendingNetworkDeferred?.complete(null)
            }
        }
    }

    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refreshDefaultNetworkStatus()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            refreshDefaultNetworkStatus()
        }

        override fun onLost(network: Network) {
            refreshDefaultNetworkStatus()
        }
    }

    init {
        registerDefaultNetworkObserver()
        refreshDefaultNetworkStatus()
        startWriteQueueWorker()
    }

    fun connectAndSync() {
        if (connectSyncJob?.isActive == true) return
        connectSyncJob = scope.launch {
            syncMutex.withLock {
                stopKeepAliveInternal(logStop = false)
                cancelPendingDebounces()
                drainWriteQueue()

                _state.update {
                    it.copy(
                        isSyncing = true,
                        isSynced = false,
                        syncStatusText = "Binding Wi-Fi...",
                        lastError = null
                    )
                }

                val network = ensureWifiNetworkBound()
                if (network == null) {
                    val msg =
                        "Timed out waiting for no-internet Wi-Fi. Connect phone Wi-Fi to the DSP hotspot first."
                    _state.update {
                        it.copy(
                            isWifiBound = false,
                            isDspOnline = false,
                            isSyncing = false,
                            isSynced = false,
                            syncStatusText = "Wi-Fi Not Bound",
                            lastError = msg
                        )
                    }
                    appendLog(LogDirection.ERR, msg)
                    return@withLock
                }

                // Step 1: Discovery (FunId = 3) -> verify ProId == 0x14
                _state.update { it.copy(syncStatusText = "Discovery handshake...") }
                val discoveryResult = sendDiscoveryAndVerifyProId(network)
                if (discoveryResult.isFailure) {
                    val msg = discoveryResult.exceptionOrNull()?.message ?: "Discovery failed"
                    _state.update {
                        it.copy(
                            isDspOnline = false,
                            isSyncing = false,
                            isSynced = false,
                            syncStatusText = "Handshake Failed",
                            lastError = msg
                        )
                    }
                    return@withLock
                }

                val discoveryInfo = discoveryResult.getOrThrow()
                _state.update {
                    it.copy(
                        isDspOnline = true,
                        discoveryInfo = discoveryInfo
                    )
                }

                // Steps 2 & 3: Sequential State Sync before enabling write controls
                val synced = syncAllDspModules(network, discoveryInfo.proId, discoveryInfo.addr)
                if (synced) {
                    _state.update {
                        it.copy(
                            isDspOnline = true,
                            isSyncing = false,
                            isSynced = true,
                            syncStatusText = "Synced (ProId ${discoveryInfo.proIdHex})",
                            lastError = null
                        )
                    }
                    appendLog(
                        LogDirection.NET,
                        "Initial state sync complete. Write controls unlocked."
                    )
                    // Step 4: Start 6s Keep-Alive when queue is idle
                    startKeepAliveInternal()
                } else {
                    _state.update {
                        it.copy(
                            isSyncing = false,
                            isSynced = false,
                            syncStatusText = "Sync Incomplete (Read-Only)"
                        )
                    }
                }
                refreshDefaultNetworkStatus()
            }
        }
    }

    // --- UI State Selection & Toggles ---

    fun selectChannel(channelIndex: Int) {
        if (channelIndex !in 0 until DspLimits.CHANNEL_COUNT) return
        _state.update { it.copy(selectedChannel = channelIndex) }
    }

    fun selectPeqBand(bandIndex: Int) {
        if (bandIndex !in 0 until DspLimits.PEQ_BAND_COUNT) return
        _state.update { it.copy(selectedPeqBand = bandIndex) }
    }

    fun setLinkPair(pairIndex: Int, enabled: Boolean) {
        _state.update { current ->
            when (pairIndex) {
                0 -> current.copy(linkPair12 = enabled)
                1 -> current.copy(linkPair34 = enabled)
                2 -> current.copy(linkPair56 = enabled)
                else -> current
            }
        }
    }

    fun setChannelLabel(channelIndex: Int, rawLabel: String) {
        if (channelIndex !in 0 until DspLimits.CHANNEL_COUNT) return
        val cleaned = rawLabel.trim().take(DspLimits.CHANNEL_LABEL_MAX_LEN)
        prefs.edit().putString("$PREF_KEY_CHANNEL_LABEL_PREFIX$channelIndex", cleaned).apply()
        _state.update { current ->
            val updated = current.channelLabels.toMutableList()
            while (updated.size < DspLimits.CHANNEL_COUNT) updated.add("")
            updated[channelIndex] = cleaned
            current.copy(channelLabels = updated)
        }
    }

    fun exportCurrentTuningJson(): String = DspTuningJson.exportToJson(_state.value)

    fun applyImportedTuning(
        imported: DspTuningJson.ImportedTuning,
        applyLabels: Boolean
    ) {
        if (!_state.value.canWrite) return
        cancelPendingDebounces()

        val updatedLabels = if (applyLabels) {
            val editor = prefs.edit()
            val normalized = List(DspLimits.CHANNEL_COUNT) { idx ->
                val clean = imported.channelLabels.getOrNull(idx)
                    ?.trim()
                    ?.take(DspLimits.CHANNEL_LABEL_MAX_LEN)
                    .orEmpty()
                editor.putString("$PREF_KEY_CHANNEL_LABEL_PREFIX$idx", clean)
                clean
            }
            editor.apply()
            normalized
        } else {
            _state.value.channelLabels
        }

        _state.update { current ->
            current.copy(
                mainGain = imported.mainGain,
                trebleDb = imported.trebleDb,
                midDb = imported.midDb,
                bassDb = imported.bassDb,
                channels = imported.channels,
                channelLabels = updatedLabels,
                syncStatusText = "Applying Tuning...",
                lastError = null
            )
        }

        appendLog(
            LogDirection.NET,
            "Applying imported JSON tuning sequentially (no preset slot overwritten)..."
        )

        // 1. Main Gain (MCU idx 3)
        enqueueImmediate("Import: Main Gain") { proId, addr ->
            DspProtocol.buildMainGainSetPacket(imported.mainGain, proId = proId, addr = addr)
        }

        // 2. Boosters (Treble 17, Mid 18, Bass 19)
        enqueueImmediate("Import: Treble Booster") { proId, addr ->
            DspProtocol.buildBoosterSetPacket(
                DspProtocol.MCU_IDX_BOOSTER_TREBLE,
                imported.trebleDb,
                proId = proId,
                addr = addr
            )
        }
        enqueueImmediate("Import: Mid Booster") { proId, addr ->
            DspProtocol.buildBoosterSetPacket(
                DspProtocol.MCU_IDX_BOOSTER_MID,
                imported.midDb,
                proId = proId,
                addr = addr
            )
        }
        enqueueImmediate("Import: Bass Booster") { proId, addr ->
            DspProtocol.buildBoosterSetPacket(
                DspProtocol.MCU_IDX_BOOSTER_BASS,
                imported.bassDb,
                proId = proId,
                addr = addr
            )
        }

        // 3. Per-channel Gain, HPF, LPF, and 31-band PEQ Batch (FunId=15)
        imported.channels.forEach { ch ->
            val chNum = ch.channelIndex + 1
            enqueueImmediate("Import: CH$chNum Gain") { proId, addr ->
                DspProtocol.buildChannelGainSetPacket(
                    ch.channelIndex,
                    ch.gain,
                    proId = proId,
                    addr = addr
                )
            }
            enqueueImmediate("Import: CH$chNum HPF") { proId, addr ->
                DspProtocol.buildCrossoverSetPacket(
                    ch.channelIndex,
                    isHpf = true,
                    crossover = ch.hpf,
                    proId = proId,
                    addr = addr
                )
            }
            enqueueImmediate("Import: CH$chNum LPF") { proId, addr ->
                DspProtocol.buildCrossoverSetPacket(
                    ch.channelIndex,
                    isHpf = false,
                    crossover = ch.lpf,
                    proId = proId,
                    addr = addr
                )
            }
            enqueueImmediate("Import: CH$chNum PEQ Batch (31B)") { proId, addr ->
                DspProtocol.buildPeqBatchSetPacket(
                    ch.channelIndex,
                    ch.peqBands,
                    proId = proId,
                    addr = addr
                )
            }
        }

        // 4. Delays Batch (FunId=21)
        val allDelays = imported.channels.map { it.delay }
        enqueueImmediate(
            label = "Import: Delays Batch (FunId=21)",
            onSuccess = {
                val info = _state.value.discoveryInfo
                _state.update {
                    it.copy(
                        syncStatusText = if (info != null) "Synced (ProId ${info.proIdHex})" else "Synced"
                    )
                }
                appendLog(
                    LogDirection.NET,
                    "Imported tuning applied to live DSP. Tap Save on a preset slot to store permanently."
                )
            }
        ) { proId, addr ->
            DspProtocol.buildDelaysSetPacket(allDelays, proId = proId, addr = addr)
        }
    }

    private fun loadChannelLabelsFromPrefs(): List<String> {
        return List(DspLimits.CHANNEL_COUNT) { idx ->
            prefs.getString("$PREF_KEY_CHANNEL_LABEL_PREFIX$idx", "")
                ?.trim()
                ?.take(DspLimits.CHANNEL_LABEL_MAX_LEN)
                .orEmpty()
        }
    }

    // --- Write Controls (guarded by isSynced) ---

    fun updateMainGainValue(valueDb: Float) {
        if (!_state.value.canWrite) return
        val clamped = valueDb.coerceIn(DspLimits.MAIN_GAIN_MIN, DspLimits.MAIN_GAIN_MAX)
        _state.update { it.copy(mainGain = it.mainGain.copy(valueDb = clamped)) }
        enqueueDebounced("main_gain", "Main Gain Set") { proId, addr ->
            DspProtocol.buildMainGainSetPacket(_state.value.mainGain, proId = proId, addr = addr)
        }
    }

    fun toggleMasterMute() {
        if (!_state.value.canWrite) return
        cancelDebounce("main_gain")
        _state.update {
            val next = it.mainGain.copy(muted = !it.mainGain.muted)
            it.copy(mainGain = next)
        }
        enqueueImmediate("Main Mute Toggle") { proId, addr ->
            DspProtocol.buildMainGainSetPacket(_state.value.mainGain, proId = proId, addr = addr)
        }
    }

    fun updateBooster(mdIndex: Int, valueDb: Float) {
        if (!_state.value.canWrite) return
        val clamped = valueDb.coerceIn(DspLimits.BOOSTER_MIN, DspLimits.BOOSTER_MAX)
        _state.update { current ->
            when (mdIndex) {
                DspProtocol.MCU_IDX_BOOSTER_TREBLE -> current.copy(trebleDb = clamped)
                DspProtocol.MCU_IDX_BOOSTER_MID -> current.copy(midDb = clamped)
                DspProtocol.MCU_IDX_BOOSTER_BASS -> current.copy(bassDb = clamped)
                else -> current
            }
        }
        enqueueDebounced("booster_$mdIndex", "Booster($mdIndex) Set") { proId, addr ->
            val currentVal = when (mdIndex) {
                DspProtocol.MCU_IDX_BOOSTER_TREBLE -> _state.value.trebleDb
                DspProtocol.MCU_IDX_BOOSTER_MID -> _state.value.midDb
                else -> _state.value.bassDb
            }
            DspProtocol.buildBoosterSetPacket(mdIndex, currentVal, proId = proId, addr = addr)
        }
    }

    fun updateChannelGain(channelIndex: Int, valueDb: Float) {
        if (!_state.value.canWrite || channelIndex !in 0 until DspLimits.CHANNEL_COUNT) return
        val clamped = valueDb.coerceIn(DspLimits.CH_GAIN_MIN, DspLimits.CH_GAIN_MAX)
        val partner = _state.value.pairedChannelOf(channelIndex)

        _state.update { current ->
            val updated = current.channels.map { ch ->
                if (ch.channelIndex == channelIndex || ch.channelIndex == partner) {
                    ch.copy(gain = ch.gain.copy(valueDb = clamped))
                } else {
                    ch
                }
            }
            current.copy(channels = updated)
        }

        enqueueDebounced("ch_gain_$channelIndex", "CH${channelIndex + 1} Gain Set") { proId, addr ->
            DspProtocol.buildChannelGainSetPacket(
                channelIndex,
                _state.value.channels[channelIndex].gain,
                proId = proId,
                addr = addr
            )
        }
        if (partner != null) {
            enqueueDebounced("ch_gain_$partner", "CH${partner + 1} Gain Set (Linked)") { proId, addr ->
                DspProtocol.buildChannelGainSetPacket(
                    partner,
                    _state.value.channels[partner].gain,
                    proId = proId,
                    addr = addr
                )
            }
        }
    }

    fun toggleChannelMute(channelIndex: Int) {
        if (!_state.value.canWrite || channelIndex !in 0 until DspLimits.CHANNEL_COUNT) return
        val partner = _state.value.pairedChannelOf(channelIndex)
        val targetMuted = !_state.value.channels[channelIndex].gain.muted

        cancelDebounce("ch_gain_$channelIndex")
        if (partner != null) cancelDebounce("ch_gain_$partner")

        _state.update { current ->
            val updated = current.channels.map { ch ->
                if (ch.channelIndex == channelIndex || ch.channelIndex == partner) {
                    ch.copy(gain = ch.gain.copy(muted = targetMuted))
                } else {
                    ch
                }
            }
            current.copy(channels = updated)
        }

        enqueueImmediate("CH${channelIndex + 1} Mute") { proId, addr ->
            DspProtocol.buildChannelGainSetPacket(
                channelIndex,
                _state.value.channels[channelIndex].gain,
                proId = proId,
                addr = addr
            )
        }
        if (partner != null) {
            enqueueImmediate("CH${partner + 1} Mute (Linked)") { proId, addr ->
                DspProtocol.buildChannelGainSetPacket(
                    partner,
                    _state.value.channels[partner].gain,
                    proId = proId,
                    addr = addr
                )
            }
        }
    }

    fun toggleChannelPhase(channelIndex: Int) {
        if (!_state.value.canWrite || channelIndex !in 0 until DspLimits.CHANNEL_COUNT) return
        val partner = _state.value.pairedChannelOf(channelIndex)
        val targetPhase = !_state.value.channels[channelIndex].gain.phaseInverted

        cancelDebounce("ch_gain_$channelIndex")
        if (partner != null) cancelDebounce("ch_gain_$partner")

        _state.update { current ->
            val updated = current.channels.map { ch ->
                if (ch.channelIndex == channelIndex || ch.channelIndex == partner) {
                    ch.copy(gain = ch.gain.copy(phaseInverted = targetPhase))
                } else {
                    ch
                }
            }
            current.copy(channels = updated)
        }

        enqueueImmediate("CH${channelIndex + 1} Phase") { proId, addr ->
            DspProtocol.buildChannelGainSetPacket(
                channelIndex,
                _state.value.channels[channelIndex].gain,
                proId = proId,
                addr = addr
            )
        }
        if (partner != null) {
            enqueueImmediate("CH${partner + 1} Phase (Linked)") { proId, addr ->
                DspProtocol.buildChannelGainSetPacket(
                    partner,
                    _state.value.channels[partner].gain,
                    proId = proId,
                    addr = addr
                )
            }
        }
    }

    fun updateCrossover(
        channelIndex: Int,
        isHpf: Boolean,
        fcHz: Int? = null,
        filterType: CrossoverFilterType? = null,
        bypassed: Boolean? = null,
        immediate: Boolean = false
    ) {
        if (!_state.value.canWrite || channelIndex !in 0 until DspLimits.CHANNEL_COUNT) return
        val partner = _state.value.pairedChannelOf(channelIndex)
        val currentXover = if (isHpf) {
            _state.value.channels[channelIndex].hpf
        } else {
            _state.value.channels[channelIndex].lpf
        }
        val nextXover = currentXover.copy(
            fcHz = (fcHz ?: currentXover.fcHz).coerceIn(
                DspLimits.FREQ_MIN,
                DspLimits.CROSSOVER_FREQ_MAX
            ),
            filterType = filterType ?: currentXover.filterType,
            rawTypeCode = (filterType ?: currentXover.filterType).code,
            bypassed = bypassed ?: currentXover.bypassed
        )

        _state.update { current ->
            val updated = current.channels.map { ch ->
                if (ch.channelIndex == channelIndex || ch.channelIndex == partner) {
                    if (isHpf) ch.copy(hpf = nextXover) else ch.copy(lpf = nextXover)
                } else {
                    ch
                }
            }
            current.copy(channels = updated)
        }

        val kind = if (isHpf) "HPF" else "LPF"
        val key = "${kind}_$channelIndex"
        if (immediate) {
            cancelDebounce(key)
            enqueueImmediate("CH${channelIndex + 1} $kind Set") { proId, addr ->
                val xover = if (isHpf) {
                    _state.value.channels[channelIndex].hpf
                } else {
                    _state.value.channels[channelIndex].lpf
                }
                DspProtocol.buildCrossoverSetPacket(channelIndex, isHpf, xover, proId = proId, addr = addr)
            }
            if (partner != null) {
                cancelDebounce("${kind}_$partner")
                enqueueImmediate("CH${partner + 1} $kind Set (Linked)") { proId, addr ->
                    val xover = if (isHpf) {
                        _state.value.channels[partner].hpf
                    } else {
                        _state.value.channels[partner].lpf
                    }
                    DspProtocol.buildCrossoverSetPacket(partner, isHpf, xover, proId = proId, addr = addr)
                }
            }
        } else {
            enqueueDebounced(key, "CH${channelIndex + 1} $kind Set") { proId, addr ->
                val xover = if (isHpf) {
                    _state.value.channels[channelIndex].hpf
                } else {
                    _state.value.channels[channelIndex].lpf
                }
                DspProtocol.buildCrossoverSetPacket(channelIndex, isHpf, xover, proId = proId, addr = addr)
            }
            if (partner != null) {
                enqueueDebounced("${kind}_$partner", "CH${partner + 1} $kind Set (Linked)") { proId, addr ->
                    val xover = if (isHpf) {
                        _state.value.channels[partner].hpf
                    } else {
                        _state.value.channels[partner].lpf
                    }
                    DspProtocol.buildCrossoverSetPacket(partner, isHpf, xover, proId = proId, addr = addr)
                }
            }
        }
    }

    fun updatePeqBand(
        channelIndex: Int,
        bandIndex: Int,
        fcHz: Int? = null,
        gainDb: Float? = null,
        q: Float? = null,
        bypassed: Boolean? = null,
        immediate: Boolean = false
    ) {
        if (!_state.value.canWrite ||
            channelIndex !in 0 until DspLimits.CHANNEL_COUNT ||
            bandIndex !in 0 until DspLimits.PEQ_BAND_COUNT
        ) return

        val partner = _state.value.pairedChannelOf(channelIndex)
        val currentBand = _state.value.channels[channelIndex].peqBands[bandIndex]
        val nextBand = currentBand.copy(
            fcHz = (fcHz ?: currentBand.fcHz).coerceIn(DspLimits.FREQ_MIN, DspLimits.PEQ_FREQ_MAX),
            gainDb = (gainDb ?: currentBand.gainDb).coerceIn(
                DspLimits.PEQ_GAIN_MIN,
                DspLimits.PEQ_GAIN_MAX
            ),
            q = (q ?: currentBand.q).coerceIn(DspLimits.PEQ_Q_MIN, DspLimits.PEQ_Q_MAX),
            bypassed = bypassed ?: currentBand.bypassed
        )

        _state.update { current ->
            val updated = current.channels.map { ch ->
                if (ch.channelIndex == channelIndex || ch.channelIndex == partner) {
                    val nextBands = ch.peqBands.toMutableList()
                    nextBands[bandIndex] = nextBand
                    ch.copy(peqBands = nextBands)
                } else {
                    ch
                }
            }
            current.copy(channels = updated)
        }

        val key = "peq_${channelIndex}_$bandIndex"
        if (immediate) {
            cancelDebounce(key)
            enqueueImmediate("CH${channelIndex + 1} PEQ B${bandIndex + 1}") { proId, addr ->
                DspProtocol.buildSinglePeqSetPacket(
                    channelIndex,
                    _state.value.channels[channelIndex].peqBands[bandIndex],
                    proId = proId,
                    addr = addr
                )
            }
            if (partner != null) {
                cancelDebounce("peq_${partner}_$bandIndex")
                enqueueImmediate("CH${partner + 1} PEQ B${bandIndex + 1} (Linked)") { proId, addr ->
                    DspProtocol.buildSinglePeqSetPacket(
                        partner,
                        _state.value.channels[partner].peqBands[bandIndex],
                        proId = proId,
                        addr = addr
                    )
                }
            }
        } else {
            enqueueDebounced(key, "CH${channelIndex + 1} PEQ B${bandIndex + 1}") { proId, addr ->
                DspProtocol.buildSinglePeqSetPacket(
                    channelIndex,
                    _state.value.channels[channelIndex].peqBands[bandIndex],
                    proId = proId,
                    addr = addr
                )
            }
            if (partner != null) {
                enqueueDebounced("peq_${partner}_$bandIndex", "CH${partner + 1} PEQ B${bandIndex + 1} (Linked)") { proId, addr ->
                    DspProtocol.buildSinglePeqSetPacket(
                        partner,
                        _state.value.channels[partner].peqBands[bandIndex],
                        proId = proId,
                        addr = addr
                    )
                }
            }
        }
    }

    fun updateChannelDelay(channelIndex: Int, delayMs: Float) {
        if (!_state.value.canWrite || channelIndex !in 0 until DspLimits.CHANNEL_COUNT) return
        val clamped = delayMs.coerceIn(DspLimits.DELAY_MIN_MS, DspLimits.DELAY_MAX_MS)
        _state.update { current ->
            val updated = current.channels.map { ch ->
                if (ch.channelIndex == channelIndex) {
                    ch.copy(delay = ch.delay.copy(delayMs = clamped))
                } else {
                    ch
                }
            }
            current.copy(channels = updated)
        }

        enqueueDebounced("delays", "Delays Batch Set") { proId, addr ->
            val delays = _state.value.channels.map { it.delay }
            DspProtocol.buildDelaysSetPacket(delays, proId = proId, addr = addr)
        }
    }

    fun loadPreset(pIndex: Int) {
        if (!_state.value.canWrite) return
        if (!_state.value.presetFlags.isSlotPopulated(pIndex)) {
            appendLog(LogDirection.ERR, "Preset slot pIndex=$pIndex is empty")
            return
        }
        cancelPendingDebounces()
        enqueueImmediate(
            label = "Preset Load ($pIndex)",
            expectedFunIds = setOf(DspProtocol.FUN_ID_ACK, DspProtocol.FUN_ID_PRESET_LOAD),
            buildPacket = { proId, addr -> DspProtocol.buildPresetLoadPacket(pIndex, proId, addr) },
            onSuccess = {
                // Re-sync all DSP parameters (Preset Flags, Main Gain, Boosters, Channel Gains,
                // HPF, LPF, PEQs, Delays, and DelayMode) so the UI reflects hardware state.
                val network = boundNetwork
                val info = _state.value.discoveryInfo
                if (network != null && info != null) {
                    _state.update {
                        it.copy(
                            isSyncing = true,
                            isSynced = false,
                            syncStatusText = "Loading Preset..."
                        )
                    }
                    delay(150L)
                    appendLog(
                        LogDirection.NET,
                        "Preset $pIndex loaded — re-syncing Main Gain, Boosters, Gains, HPF/LPF, PEQs, Delays & DelayMode"
                    )
                    val ok = syncAllDspModules(network, info.proId, info.addr)
                    _state.update {
                        it.copy(
                            isSyncing = false,
                            isSynced = ok,
                            syncStatusText = if (ok) "Synced (ProId ${info.proIdHex})" else "Sync Failed"
                        )
                    }
                }
            }
        )
    }

    fun savePreset(pIndex: Int, name: String) {
        if (!_state.value.canWrite) return
        val trimmed = name.trim().ifEmpty { "Preset ${pIndex - 1}" }
        enqueueImmediate(
            label = "Preset Save ($pIndex: $trimmed)",
            expectedFunIds = setOf(DspProtocol.FUN_ID_ACK, DspProtocol.FUN_ID_PRESET_SAVE),
            buildPacket = { proId, addr ->
                DspProtocol.buildPresetSavePacket(pIndex, trimmed, proId, addr)
            },
            onSuccess = {
                val network = boundNetwork
                val info = _state.value.discoveryInfo
                if (network != null && info != null) {
                    val flagsRes = sendAndReceiveWithRetry(
                        network = network,
                        txBytes = DspProtocol.buildPresetFlagsGetPacket(info.proId, info.addr),
                        label = "Preset Flags Refresh",
                        expectedFunIds = setOf(DspProtocol.FUN_ID_PRESET_FLAGS_GET)
                    )
                    flagsRes.onSuccess { frame ->
                        DspProtocol.parsePresetFlagsReply(frame).onSuccess { flags ->
                            _state.update { it.copy(presetFlags = flags) }
                        }
                    }
                }
            }
        )
    }

    fun setKeepAliveEnabled(enabled: Boolean) {
        if (enabled) {
            if (_state.value.isWifiBound && _state.value.discoveryInfo != null) {
                startKeepAliveInternal()
            } else {
                appendLog(LogDirection.ERR, "Cannot start Keep-Alive: DSP not connected.")
                _state.update { it.copy(isKeepAliveEnabled = false) }
            }
        } else {
            stopKeepAliveInternal(logStop = true)
        }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }

    fun formatFullLogText(): String = _state.value.logs.joinToString("\n") { it.formatLine() }

    fun refreshDefaultNetworkStatus() {
        val active = connectivityManager.activeNetwork
        val caps = active?.let { connectivityManager.getNetworkCapabilities(it) }

        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val isValidated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

        val description = when {
            active == null || caps == null -> "No active default network"
            isCellular && hasInternet -> {
                if (isValidated) "Mobile Data Active (Cellular + Internet)"
                else "Cellular Default (Validating Internet)"
            }
            isWifi && hasInternet -> "Default Net: Wi-Fi + Internet"
            hasInternet -> "Default Net: Internet Available"
            else -> "Default Net: No Internet Capability"
        }

        _state.update {
            it.copy(
                isMobileInternetAvailable = isCellular && hasInternet,
                activeDefaultNetworkInfo = description
            )
        }
    }

    fun release() {
        connectSyncJob?.cancel()
        stopKeepAliveInternal(logStop = false)
        cancelPendingDebounces()
        writeChannel.close()
        pendingNetworkDeferred?.cancel()
        pendingNetworkDeferred = null

        if (wifiCallbackRegistered) {
            try {
                connectivityManager.unregisterNetworkCallback(wifiNetworkCallback)
            } catch (_: IllegalArgumentException) {
            }
            wifiCallbackRegistered = false
        }
        if (defaultNetCallbackRegistered) {
            try {
                connectivityManager.unregisterNetworkCallback(defaultNetworkCallback)
            } catch (_: IllegalArgumentException) {
            }
            defaultNetCallbackRegistered = false
        }

        val socketToClose = udpSocket
        udpSocket = null
        boundNetwork = null
        try {
            socketToClose?.close()
        } catch (_: Exception) {
        }
        scope.cancel()
    }

    // --- Internal Network & Sync Helpers ---

    private suspend fun ensureWifiNetworkBound(): Network? {
        boundNetwork?.let { return it }

        val deferred = CompletableDeferred<Network?>()
        pendingNetworkDeferred = deferred

        if (!wifiCallbackRegistered) {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            appendLog(
                LogDirection.NET,
                "Requesting TRANSPORT_WIFI (without NET_CAPABILITY_INTERNET) via ConnectivityManager"
            )
            try {
                connectivityManager.requestNetwork(request, wifiNetworkCallback)
                wifiCallbackRegistered = true
            } catch (e: SecurityException) {
                appendLog(LogDirection.ERR, "Missing network permission: ${e.message}")
                pendingNetworkDeferred = null
                return null
            } catch (e: Exception) {
                appendLog(LogDirection.ERR, "requestNetwork failed: ${e.message}")
                pendingNetworkDeferred = null
                return null
            }
        }

        val network = withTimeoutOrNull(WIFI_REQUEST_TIMEOUT_MS) {
            deferred.await()
        }
        if (pendingNetworkDeferred === deferred) {
            pendingNetworkDeferred = null
        }
        return network ?: boundNetwork
    }

    private suspend fun sendDiscoveryAndVerifyProId(
        network: Network
    ): Result<DspProtocol.DspDiscoveryInfo> {
        val tx = DspProtocol.buildDiscoveryPacket()
        val frameResult = sendAndReceiveWithRetry(
            network = network,
            txBytes = tx,
            label = "Discovery",
            expectedFunIds = setOf(DspProtocol.FUN_ID_DISCOVERY)
        )
        if (frameResult.isFailure) {
            return Result.failure(frameResult.exceptionOrNull()!!)
        }

        val frame = frameResult.getOrThrow()
        val rawReply = reconstructRawFrame(frame)
        val parsed = DspProtocol.parseDiscoveryReply(rawReply)
        if (parsed.isFailure) {
            val err = parsed.exceptionOrNull()!!
            appendLog(LogDirection.ERR, "Discovery parse failed: ${err.message}")
            return Result.failure(err)
        }

        val info = parsed.getOrThrow()
        if (info.proId != DspProtocol.EXPECTED_PRO_ID) {
            val errMsg =
                "Unsupported DSP ProId ${info.proIdHex} (expected 0x14 / 20 for AUDXEON D1680)"
            appendLog(LogDirection.ERR, errMsg)
            return Result.failure(IllegalStateException(errMsg))
        }

        appendLog(
            LogDirection.NET,
            "Discovery verified: ProId=${info.proIdHex}, Addr=${info.addrHex}, " +
                "FW=${info.firmwareVersion} (${info.firmwareDate}), SN=${info.devSn}"
        )
        return Result.success(info)
    }

    private suspend fun syncAllDspModules(
        network: Network,
        proId: Byte,
        addr: Byte
    ): Boolean {
        val totalSteps = 29
        var step = 0

        fun updateProgress(label: String) {
            step++
            _state.update { it.copy(syncStatusText = "Syncing $label ($step/$totalSteps)") }
        }

        // 2. Preset Info Get (FunId = 7)
        updateProgress("Presets")
        val presetRes = sendAndReceiveWithRetry(
            network,
            DspProtocol.buildPresetFlagsGetPacket(proId, addr),
            "Preset Flags Get",
            setOf(DspProtocol.FUN_ID_PRESET_FLAGS_GET)
        )
        val presetFlags = presetRes.getOrNull()?.let { DspProtocol.parsePresetFlagsReply(it).getOrNull() }
        if (presetFlags == null) {
            return failSync("Failed to read Preset Flags (FunId=7)")
        }

        // 3a. Main Gain (FunId = 18, idx 3)
        updateProgress("Main Gain")
        val mainGainRes = sendAndReceiveWithRetry(
            network,
            DspProtocol.buildMcuModuleGetPacket(DspProtocol.MCU_IDX_MAIN_GAIN, proId = proId, addr = addr),
            "Main Gain Get",
            setOf(DspProtocol.FUN_ID_MCU_GET)
        )
        val mainGain = mainGainRes.getOrNull()?.let {
            DspProtocol.parseGainModuleReply(
                it,
                DspProtocol.FUN_ID_MCU_GET,
                DspProtocol.MCU_IDX_MAIN_GAIN,
                DspLimits.MAIN_GAIN_MIN,
                DspLimits.MAIN_GAIN_MAX
            ).getOrNull()
        } ?: return failSync("Failed to read Main Gain (MCU idx 3)")

        // 3b. Boosters (FunId = 18, idx 17..19)
        updateProgress("Treble Booster")
        val trebleDb = readBooster(network, DspProtocol.MCU_IDX_BOOSTER_TREBLE, "Treble", proId, addr)
            ?: return failSync("Failed to read Treble Booster (MCU idx 17)")
        updateProgress("Mid Booster")
        val midDb = readBooster(network, DspProtocol.MCU_IDX_BOOSTER_MID, "Mid", proId, addr)
            ?: return failSync("Failed to read Mid Booster (MCU idx 18)")
        updateProgress("Bass Booster")
        val bassDb = readBooster(network, DspProtocol.MCU_IDX_BOOSTER_BASS, "Bass", proId, addr)
            ?: return failSync("Failed to read Bass Booster (MCU idx 19)")

        // 3c. Channel Gains (FunId = 5, idx 1..6)
        val chGains = mutableListOf<GainState>()
        for (ch in 0 until DspLimits.CHANNEL_COUNT) {
            updateProgress("CH${ch + 1} Gain")
            val mdIdx = DspProtocol.AUDIO_IDX_GAIN_BASE + ch
            val res = sendAndReceiveWithRetry(
                network,
                DspProtocol.buildAudioModuleGetPacket(mdIdx, proId = proId, addr = addr),
                "CH${ch + 1} Gain Get",
                setOf(DspProtocol.FUN_ID_AUDIO_GET)
            )
            val parsed = res.getOrNull()?.let {
                DspProtocol.parseGainModuleReply(
                    it,
                    DspProtocol.FUN_ID_AUDIO_GET,
                    mdIdx,
                    DspLimits.CH_GAIN_MIN,
                    DspLimits.CH_GAIN_MAX
                ).getOrNull()
            } ?: return failSync("Failed to read CH${ch + 1} Gain (Audio idx $mdIdx)")
            chGains.add(parsed)
        }

        // 3d. HPF (FunId = 18, idx 4..9)
        val chHpfs = mutableListOf<CrossoverState>()
        for (ch in 0 until DspLimits.CHANNEL_COUNT) {
            updateProgress("CH${ch + 1} HPF")
            val mdIdx = DspProtocol.MCU_IDX_HPF_BASE + ch
            val res = sendAndReceiveWithRetry(
                network,
                DspProtocol.buildMcuModuleGetPacket(mdIdx, proId = proId, addr = addr),
                "CH${ch + 1} HPF Get",
                setOf(DspProtocol.FUN_ID_MCU_GET)
            )
            val parsed = res.getOrNull()?.let {
                DspProtocol.parseCrossoverReply(it, mdIdx).getOrNull()
            } ?: return failSync("Failed to read CH${ch + 1} HPF (MCU idx $mdIdx)")
            chHpfs.add(parsed)
        }

        // 3e. LPF (FunId = 18, idx 10..15)
        val chLpfs = mutableListOf<CrossoverState>()
        for (ch in 0 until DspLimits.CHANNEL_COUNT) {
            updateProgress("CH${ch + 1} LPF")
            val mdIdx = DspProtocol.MCU_IDX_LPF_BASE + ch
            val res = sendAndReceiveWithRetry(
                network,
                DspProtocol.buildMcuModuleGetPacket(mdIdx, proId = proId, addr = addr),
                "CH${ch + 1} LPF Get",
                setOf(DspProtocol.FUN_ID_MCU_GET)
            )
            val parsed = res.getOrNull()?.let {
                DspProtocol.parseCrossoverReply(it, mdIdx).getOrNull()
            } ?: return failSync("Failed to read CH${ch + 1} LPF (MCU idx $mdIdx)")
            chLpfs.add(parsed)
        }

        // 3f. Channel PEQs (FunId = 14, ch 0..5)
        val chPeqs = mutableListOf<List<PeqBandState>>()
        for (ch in 0 until DspLimits.CHANNEL_COUNT) {
            updateProgress("CH${ch + 1} PEQ")
            val res = sendAndReceiveWithRetry(
                network,
                DspProtocol.buildPeqBatchGetPacket(ch, proId = proId, addr = addr),
                "CH${ch + 1} PEQ Batch Get",
                setOf(DspProtocol.FUN_ID_PEQ_BATCH_GET)
            )
            val parsed = res.getOrNull()?.let {
                DspProtocol.parsePeqBatchReply(it, ch).getOrNull()
            } ?: return failSync("Failed to read CH${ch + 1} PEQ Batch (FunId=14)")
            chPeqs.add(parsed)
        }

        // 3g. Delays (FunId = 20)
        updateProgress("Delays")
        val delaysRes = sendAndReceiveWithRetry(
            network,
            DspProtocol.buildDelaysGetPacket(proId = proId, addr = addr),
            "Delays Get",
            setOf(DspProtocol.FUN_ID_DELAYS_GET)
        )
        val delays = delaysRes.getOrNull()?.let {
            DspProtocol.parseDelaysReply(it).getOrNull()
        } ?: return failSync("Failed to read Delays (FunId=20)")

        // 3h. DelayMode (FunId = 5, idx 13)
        updateProgress("DelayMode")
        val delayModeRes = sendAndReceiveWithRetry(
            network,
            DspProtocol.buildAudioModuleGetPacket(DspProtocol.AUDIO_IDX_DELAY_MODE, proId = proId, addr = addr),
            "DelayMode Get",
            setOf(DspProtocol.FUN_ID_AUDIO_GET)
        )
        val delayMode = delayModeRes.getOrNull()?.let {
            DspProtocol.parseDelayModeReply(it).getOrNull()
        } ?: return failSync("Failed to read DelayMode (Audio idx 13)")

        val syncedChannels = List(DspLimits.CHANNEL_COUNT) { ch ->
            ChannelState(
                channelIndex = ch,
                gain = chGains[ch],
                hpf = chHpfs[ch],
                lpf = chLpfs[ch],
                peqBands = chPeqs[ch],
                delay = delays[ch]
            )
        }

        _state.update {
            it.copy(
                presetFlags = presetFlags,
                mainGain = mainGain,
                trebleDb = trebleDb,
                midDb = midDb,
                bassDb = bassDb,
                channels = syncedChannels,
                delayMode = delayMode
            )
        }
        return true
    }

    private suspend fun readBooster(
        network: Network,
        mdIndex: Int,
        name: String,
        proId: Byte,
        addr: Byte
    ): Float? {
        val res = sendAndReceiveWithRetry(
            network,
            DspProtocol.buildMcuModuleGetPacket(mdIndex, proId = proId, addr = addr),
            "$name Booster Get",
            setOf(DspProtocol.FUN_ID_MCU_GET)
        )
        return res.getOrNull()?.let { DspProtocol.parseBoosterReply(it, mdIndex).getOrNull() }
    }

    private fun failSync(reason: String): Boolean {
        appendLog(LogDirection.ERR, reason)
        _state.update { it.copy(lastError = reason) }
        return false
    }

    private suspend fun sendAndReceiveWithRetry(
        network: Network,
        txBytes: ByteArray,
        label: String,
        expectedFunIds: Set<Byte>
    ): Result<DspProtocol.DspFrame> {
        return socketMutex.withLock {
            var lastFailure: Throwable = IllegalStateException("$label failed")
            for (attempt in 0..1) {
                try {
                    val socket = getOrCreateBoundSocketLocked(network)
                    val targetAddress = InetAddress.getByName(DspProtocol.DSP_IP)
                    val txHex = DspProtocol.toHexString(txBytes)
                    val retryTag = if (attempt == 1) " [RETRY]" else ""

                    appendLog(
                        LogDirection.TX,
                        "$label$retryTag -> ${DspProtocol.DSP_IP}:${DspProtocol.DSP_SEND_PORT} | $txHex"
                    )

                    val datagramOut = DatagramPacket(
                        txBytes,
                        txBytes.size,
                        targetAddress,
                        DspProtocol.DSP_SEND_PORT
                    )
                    socket.send(datagramOut)
                    lastActivityMs = System.currentTimeMillis()

                    val rxBuffer = ByteArray(1024)
                    val datagramIn = DatagramPacket(rxBuffer, rxBuffer.size)
                    socket.receive(datagramIn)
                    lastActivityMs = System.currentTimeMillis()

                    val rxBytes = datagramIn.data.copyOfRange(
                        datagramIn.offset,
                        datagramIn.offset + datagramIn.length
                    )
                    val rxHex = DspProtocol.toHexString(rxBytes)
                    appendLog(
                        LogDirection.RX,
                        "$label (${rxBytes.size}B) | $rxHex"
                    )

                    val frameRes = DspProtocol.parseAndVerifyFrame(rxBytes)
                    if (frameRes.isFailure) {
                        lastFailure = frameRes.exceptionOrNull()!!
                        appendLog(LogDirection.ERR, "$label frame/checksum error: ${lastFailure.message}")
                        continue
                    }

                    val frame = frameRes.getOrThrow()
                    if (frame.funId !in expectedFunIds) {
                        lastFailure = IllegalStateException(
                            "Unexpected FunId 0x%02X for $label".format(
                                Locale.US,
                                frame.funId.toInt() and 0xFF
                            )
                        )
                        appendLog(LogDirection.ERR, lastFailure.message ?: "Unexpected FunId")
                        continue
                    }

                    return@withLock Result.success(frame)
                } catch (_: SocketTimeoutException) {
                    lastFailure = SocketTimeoutException(
                        "$label RX timeout (${SOCKET_TIMEOUT_MS}ms)"
                    )
                    appendLog(
                        LogDirection.ERR,
                        "$label RX timeout (${SOCKET_TIMEOUT_MS}ms)" +
                            if (attempt == 0) " — retrying" else ""
                    )
                } catch (e: Exception) {
                    lastFailure = e
                    appendLog(LogDirection.ERR, "$label UDP error: ${e.message ?: e::class.simpleName}")
                    closeSocketLocked()
                }
            }
            Result.failure(lastFailure)
        }
    }

    // --- Sequential Write Queue & 150ms Debounce ---

    private fun startWriteQueueWorker() {
        scope.launch {
            for (cmd in writeChannel) {
                try {
                    val network = boundNetwork
                    val info = _state.value.discoveryInfo
                    if (network == null || info == null) {
                        continue
                    }
                    val packet = cmd.buildPacket(info.proId, info.addr)
                    val res = sendAndReceiveWithRetry(
                        network = network,
                        txBytes = packet,
                        label = cmd.label,
                        expectedFunIds = cmd.expectedFunIds
                    )
                    res.onSuccess { frame ->
                        _state.update { it.copy(isDspOnline = true, lastError = null) }
                        cmd.onSuccess?.invoke(frame)
                    }.onFailure { err ->
                        _state.update { it.copy(lastError = err.message) }
                    }
                } finally {
                    pendingQueueCount.decrementAndGet()
                }
            }
        }
    }

    private fun enqueueDebounced(
        key: String,
        label: String,
        expectedFunIds: Set<Byte> = setOf(
            DspProtocol.FUN_ID_ACK,
            DspProtocol.FUN_ID_AUDIO_SET,
            DspProtocol.FUN_ID_MCU_SET,
            DspProtocol.FUN_ID_PEQ_BATCH_SET,
            DspProtocol.FUN_ID_DELAYS_SET
        ),
        buildPacket: (proId: Byte, addr: Byte) -> ByteArray
    ) {
        debounceJobs[key]?.cancel()
        debounceJobs[key] = scope.launch {
            delay(SLIDER_DEBOUNCE_MS)
            enqueueImmediate(label = label, expectedFunIds = expectedFunIds, buildPacket = buildPacket)
        }
    }

    private fun enqueueImmediate(
        label: String,
        expectedFunIds: Set<Byte> = setOf(
            DspProtocol.FUN_ID_ACK,
            DspProtocol.FUN_ID_AUDIO_SET,
            DspProtocol.FUN_ID_MCU_SET,
            DspProtocol.FUN_ID_PEQ_BATCH_SET,
            DspProtocol.FUN_ID_DELAYS_SET
        ),
        onSuccess: (suspend (DspProtocol.DspFrame) -> Unit)? = null,
        buildPacket: (proId: Byte, addr: Byte) -> ByteArray
    ) {
        pendingQueueCount.incrementAndGet()
        val offered = writeChannel.trySend(
            QueuedCommand(
                label = label,
                expectedFunIds = expectedFunIds,
                buildPacket = buildPacket,
                onSuccess = onSuccess
            )
        )
        if (!offered.isSuccess) {
            pendingQueueCount.decrementAndGet()
        }
    }

    private fun cancelDebounce(key: String) {
        debounceJobs.remove(key)?.cancel()
    }

    private fun cancelPendingDebounces() {
        debounceJobs.values.forEach { it.cancel() }
        debounceJobs.clear()
    }

    private fun drainWriteQueue() {
        while (writeChannel.tryReceive().getOrNull() != null) {
            pendingQueueCount.decrementAndGet()
        }
    }

    // --- Idle 6s Keep-Alive ---

    private fun startKeepAliveInternal() {
        if (keepAliveJob?.isActive == true) return
        _state.update { it.copy(isKeepAliveEnabled = true) }
        appendLog(LogDirection.NET, "Keep-Alive Ping started (6s idle interval)")
        keepAliveJob = scope.launch {
            while (isActive) {
                delay(KEEP_ALIVE_INTERVAL_MS)
                val current = _state.value
                val network = boundNetwork
                val info = current.discoveryInfo
                if (network == null || info == null) continue

                val isQueueIdle = pendingQueueCount.get() == 0 && !current.isSyncing
                val idleElapsed = System.currentTimeMillis() - lastActivityMs
                if (isQueueIdle && idleElapsed >= KEEP_ALIVE_INTERVAL_MS - 250L) {
                    val res = sendAndReceiveWithRetry(
                        network = network,
                        txBytes = DspProtocol.buildKeepAlivePacket(info.proId, info.addr),
                        label = "Keep-Alive",
                        expectedFunIds = setOf(DspProtocol.FUN_ID_KEEP_ALIVE, DspProtocol.FUN_ID_ACK)
                    )
                    res.onSuccess {
                        _state.update { it.copy(isDspOnline = true) }
                    }.onFailure { err ->
                        _state.update {
                            it.copy(
                                isDspOnline = false,
                                lastError = err.message
                            )
                        }
                    }
                }
            }
        }
    }

    private fun stopKeepAliveInternal(logStop: Boolean) {
        keepAliveJob?.cancel()
        keepAliveJob = null
        val wasEnabled = _state.value.isKeepAliveEnabled
        _state.update { it.copy(isKeepAliveEnabled = false) }
        if (logStop && wasEnabled) {
            appendLog(LogDirection.NET, "Keep-Alive Ping disabled")
        }
    }

    private fun getOrCreateBoundSocketLocked(network: Network): DatagramSocket {
        val existing = udpSocket
        if (existing != null && !existing.isClosed) {
            return existing
        }

        val socket = DatagramSocket(null).apply {
            reuseAddress = true
            soTimeout = SOCKET_TIMEOUT_MS
            bind(InetSocketAddress(DspProtocol.APP_RECEIVE_PORT))
        }
        network.bindSocket(socket)
        udpSocket = socket
        appendLog(
            LogDirection.NET,
            "DatagramSocket bound to local port ${DspProtocol.APP_RECEIVE_PORT} & Wi-Fi network $network"
        )
        return socket
    }

    private fun closeSocketLocked() {
        val current = udpSocket
        udpSocket = null
        if (current != null && !current.isClosed) {
            try {
                current.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun registerDefaultNetworkObserver() {
        try {
            connectivityManager.registerDefaultNetworkCallback(defaultNetworkCallback)
            defaultNetCallbackRegistered = true
        } catch (_: Exception) {
            defaultNetCallbackRegistered = false
        }
    }

    private fun reconstructRawFrame(frame: DspProtocol.DspFrame): ByteArray {
        val out = ByteArray(12 + frame.payload.size)
        out[0] = DspProtocol.FRAME_HEAD
        out[1] = frame.proId
        out[2] = frame.addr
        out[3] = frame.funId
        DspProtocol.writeInt32LE(out, 4, frame.lenWords)
        if (frame.payload.isNotEmpty()) {
            frame.payload.copyInto(out, destinationOffset = 8)
        }
        DspProtocol.writeInt32LE(out, 8 + frame.payload.size, frame.checksum)
        return out
    }

    private fun appendLog(direction: LogDirection, message: String) {
        val ts = synchronized(timeFormatter) {
            timeFormatter.format(Date())
        }
        val entry = LogEntry(
            id = logIdGen.incrementAndGet(),
            timestamp = ts,
            direction = direction,
            message = message
        )
        _state.update { current ->
            val updated = (current.logs + entry).takeLast(MAX_LOG_ENTRIES)
            current.copy(logs = updated)
        }
    }

    companion object {
        private const val PREFS_NAME = "d1680_dsp_prefs"
        private const val PREF_KEY_CHANNEL_LABEL_PREFIX = "channel_label_"
        private const val SOCKET_TIMEOUT_MS = 3000
        private const val WIFI_REQUEST_TIMEOUT_MS = 8000L
        private const val KEEP_ALIVE_INTERVAL_MS = 6000L
        private const val SLIDER_DEBOUNCE_MS = 150L
        private const val MAX_LOG_ENTRIES = 500
    }
}
