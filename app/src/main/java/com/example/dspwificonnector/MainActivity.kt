package com.example.dspwificonnector

import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dspwificonnector.ui.DiagnosticsModalSheet
import com.example.dspwificonnector.ui.EqCrossoverTabContent
import com.example.dspwificonnector.ui.MainTabContent
import com.example.dspwificonnector.ui.PresetsDelayTabContent
import com.example.dspwificonnector.ui.theme.AccentCyan
import com.example.dspwificonnector.ui.theme.AccentCyanContainer
import com.example.dspwificonnector.ui.theme.DSPWiFiConnectorTheme
import com.example.dspwificonnector.ui.theme.DarkBackground
import com.example.dspwificonnector.ui.theme.DarkOutline
import com.example.dspwificonnector.ui.theme.DarkSurface
import com.example.dspwificonnector.ui.theme.DarkSurfaceVariant
import com.example.dspwificonnector.ui.theme.StatusAmber
import com.example.dspwificonnector.ui.theme.StatusAmberContainer
import com.example.dspwificonnector.ui.theme.StatusGreen
import com.example.dspwificonnector.ui.theme.StatusGreenContainer
import com.example.dspwificonnector.ui.theme.StatusRed
import com.example.dspwificonnector.ui.theme.StatusRedContainer
import com.example.dspwificonnector.ui.theme.TextPrimary
import com.example.dspwificonnector.ui.theme.TextSecondary

private enum class DspTab(val label: String, val shortLabel: String, val badge: String) {
    MAIN("Main", "Main", "VOL"),
    EQ_XOVER("EQ & Xover", "EQ/Xover", "EQ"),
    PRESETS_DELAY("Presets & Delay", "Delay", "TA")
}

class MainActivity : ComponentActivity() {

    private lateinit var connectionManager: DspConnectionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        connectionManager = DspConnectionManager(applicationContext)
        connectionManager.connectAndSync()

        setContent {
            DSPWiFiConnectorTheme {
                val uiState by connectionManager.state.collectAsState()
                DspControllerApp(
                    state = uiState,
                    onReconnect = { connectionManager.connectAndSync() },
                    onToggleMasterMute = { connectionManager.toggleMasterMute() },
                    onToggleKeepAlive = { connectionManager.setKeepAliveEnabled(it) },
                    onRefreshNetStatus = { connectionManager.refreshDefaultNetworkStatus() },
                    onCopyLog = {
                        copyTextToClipboard("DSP Hex Log", connectionManager.formatFullLogText(), "Hex log copied to clipboard", "Log is empty")
                    },
                    onClearLog = { connectionManager.clearLogs() },
                    onMainGainChange = { connectionManager.updateMainGainValue(it) },
                    onBoosterChange = { idx, db -> connectionManager.updateBooster(idx, db) },
                    onLoadPreset = { connectionManager.loadPreset(it) },
                    onSavePreset = { idx, name -> connectionManager.savePreset(idx, name) },
                    onSelectChannel = { connectionManager.selectChannel(it) },
                    onChannelGainChange = { ch, db -> connectionManager.updateChannelGain(ch, db) },
                    onToggleChannelMute = { connectionManager.toggleChannelMute(it) },
                    onToggleChannelPhase = { ch -> connectionManager.toggleChannelPhase(ch) },
                    onRenameChannel = { ch, label -> connectionManager.setChannelLabel(ch, label) },
                    onSetLinkPair = { pair, on -> connectionManager.setLinkPair(pair, on) },
                    onUpdateCrossover = { ch, isHpf, fc, type, bypass, imm ->
                        connectionManager.updateCrossover(ch, isHpf, fc, type, bypass, imm)
                    },
                    onSelectPeqBand = { connectionManager.selectPeqBand(it) },
                    onUpdatePeqBand = { ch, band, fc, gain, q, bypass, imm ->
                        connectionManager.updatePeqBand(ch, band, fc, gain, q, bypass, imm)
                    },
                    onUpdateChannelDelay = { ch, ms -> connectionManager.updateChannelDelay(ch, ms) },
                    onExportJson = { connectionManager.exportCurrentTuningJson() },
                    onCopyJson = { json ->
                        copyTextToClipboard("D1680 Tuning JSON", json, "Tuning JSON copied to clipboard", "Nothing to copy")
                    },
                    onApplyImportedTuning = { imported, applyLabels ->
                        connectionManager.applyImportedTuning(imported, applyLabels)
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        connectionManager.release()
        super.onDestroy()
    }

    private fun copyTextToClipboard(
        label: String,
        text: String,
        successMessage: String,
        emptyMessage: String
    ) {
        if (text.isBlank()) {
            Toast.makeText(this, emptyMessage, Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun DspControllerApp(
    state: DspUiState,
    onReconnect: () -> Unit,
    onToggleMasterMute: () -> Unit,
    onToggleKeepAlive: (Boolean) -> Unit,
    onRefreshNetStatus: () -> Unit,
    onCopyLog: () -> Unit,
    onClearLog: () -> Unit,
    onMainGainChange: (Float) -> Unit,
    onBoosterChange: (Int, Float) -> Unit,
    onLoadPreset: (Int) -> Unit,
    onSavePreset: (Int, String) -> Unit,
    onSelectChannel: (Int) -> Unit,
    onChannelGainChange: (Int, Float) -> Unit,
    onToggleChannelMute: (Int) -> Unit,
    onToggleChannelPhase: (Int) -> Unit,
    onRenameChannel: (Int, String) -> Unit,
    onSetLinkPair: (Int, Boolean) -> Unit,
    onUpdateCrossover: (Int, Boolean, Int?, CrossoverFilterType?, Boolean?, Boolean) -> Unit,
    onSelectPeqBand: (Int) -> Unit,
    onUpdatePeqBand: (Int, Int, Int?, Float?, Float?, Boolean?, Boolean) -> Unit,
    onUpdateChannelDelay: (Int, Float) -> Unit,
    onExportJson: () -> String,
    onCopyJson: (String) -> Unit,
    onApplyImportedTuning: (DspTuningJson.ImportedTuning, Boolean) -> Unit
) {
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val selectedTab = DspTab.entries[selectedTabIndex.coerceIn(0, DspTab.entries.lastIndex)]

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = DarkBackground,
        topBar = {
            PersistentTopBar(
                state = state,
                isLandscape = isLandscape,
                onReconnect = onReconnect,
                onToggleMasterMute = onToggleMasterMute,
                onOpenDiagnostics = { showDiagnostics = true }
            )
        },
        bottomBar = {
            if (!isLandscape) {
                NavigationBar(
                    containerColor = DarkSurface,
                    contentColor = TextPrimary
                ) {
                    DspTab.entries.forEachIndexed { idx, tab ->
                        NavigationBarItem(
                            selected = selectedTabIndex == idx,
                            onClick = { selectedTabIndex = idx },
                            icon = {
                                Text(
                                    text = tab.badge,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AccentCyan,
                                selectedTextColor = AccentCyan,
                                indicatorColor = AccentCyanContainer,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isLandscape) {
                NavigationRail(
                    containerColor = DarkSurface,
                    contentColor = TextPrimary,
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    DspTab.entries.forEachIndexed { idx, tab ->
                        NavigationRailItem(
                            selected = selectedTabIndex == idx,
                            onClick = { selectedTabIndex = idx },
                            icon = {
                                Text(
                                    text = tab.badge,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            label = {
                                Text(
                                    text = tab.shortLabel,
                                    fontSize = 11.sp
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = AccentCyan,
                                selectedTextColor = AccentCyan,
                                indicatorColor = AccentCyanContainer,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            )
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when (selectedTab) {
                    DspTab.MAIN -> MainTabContent(
                        state = state,
                        isLandscape = isLandscape,
                        onMainGainChange = onMainGainChange,
                        onBoosterChange = onBoosterChange,
                        onLoadPreset = onLoadPreset,
                        onSelectChannel = onSelectChannel,
                        onChannelGainChange = onChannelGainChange,
                        onToggleChannelMute = onToggleChannelMute,
                        onToggleChannelPhase = onToggleChannelPhase,
                        onRenameChannel = onRenameChannel
                    )

                    DspTab.EQ_XOVER -> EqCrossoverTabContent(
                        state = state,
                        isLandscape = isLandscape,
                        onSelectChannel = onSelectChannel,
                        onSetLinkPair = onSetLinkPair,
                        onUpdateCrossover = onUpdateCrossover,
                        onSelectPeqBand = onSelectPeqBand,
                        onUpdatePeqBand = onUpdatePeqBand
                    )

                    DspTab.PRESETS_DELAY -> PresetsDelayTabContent(
                        state = state,
                        isLandscape = isLandscape,
                        onLoadPreset = onLoadPreset,
                        onSavePreset = onSavePreset,
                        onUpdateChannelDelay = onUpdateChannelDelay,
                        onExportJson = onExportJson,
                        onCopyJson = onCopyJson,
                        onApplyImportedTuning = onApplyImportedTuning
                    )
                }
            }
        }
    }

    if (showDiagnostics) {
        DiagnosticsModalSheet(
            state = state,
            onDismiss = { showDiagnostics = false },
            onToggleKeepAlive = onToggleKeepAlive,
            onRefreshNetStatus = onRefreshNetStatus,
            onCopyLog = onCopyLog,
            onClearLog = onClearLog
        )
    }
}

@Composable
private fun PersistentTopBar(
    state: DspUiState,
    isLandscape: Boolean,
    onReconnect: () -> Unit,
    onToggleMasterMute: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    val statusColor = when {
        state.canWrite -> StatusGreen
        state.isSyncing -> StatusAmber
        else -> StatusRed
    }
    val statusBg = when {
        state.canWrite -> StatusGreenContainer
        state.isSyncing -> StatusAmberContainer
        else -> StatusRedContainer
    }

    Surface(
        color = DarkSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = if (isLandscape) 6.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Brand + Connection Status Pill (inline in landscape for 1280x720 headroom)
                if (isLandscape) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "AUDXEON D1680",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        StatusPillBadge(
                            statusText = state.syncStatusText,
                            isSyncing = state.isSyncing,
                            statusColor = statusColor,
                            statusBg = statusBg
                        )
                    }
                } else {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "AUDXEON D1680",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        StatusPillBadge(
                            statusText = state.syncStatusText,
                            isSyncing = state.isSyncing,
                            statusColor = statusColor,
                            statusBg = statusBg
                        )
                    }
                }

                // Reconnect button
                OutlinedButton(
                    onClick = onReconnect,
                    enabled = !state.isSyncing,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = if (state.isSyncing) 0.4f else 0.9f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = DarkSurfaceVariant,
                        contentColor = AccentCyan
                    ),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text("Reconnect", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                // Master Mute toggle
                OutlinedButton(
                    onClick = onToggleMasterMute,
                    enabled = state.canWrite,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    border = BorderStroke(
                        1.dp,
                        if (state.mainGain.muted) StatusRed else DarkOutline
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (state.mainGain.muted) StatusRedContainer else DarkSurfaceVariant,
                        contentColor = if (state.mainGain.muted) StatusRed else TextPrimary
                    ),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(
                        text = if (state.mainGain.muted) "MUTED" else "Mute",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Diagnostics / Hex Log Sheet Icon Button
                OutlinedButton(
                    onClick = onOpenDiagnostics,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    border = BorderStroke(
                        1.dp,
                        if (state.lastError != null) StatusAmber else DarkOutline
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = DarkSurfaceVariant,
                        contentColor = if (state.lastError != null) StatusAmber else TextPrimary
                    ),
                    modifier = Modifier.height(34.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Log", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        if (state.lastError != null) {
                            Spacer(modifier = Modifier.width(1.dp))
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(StatusAmber)
                            )
                        }
                    }
                }
            }

            if (state.isSyncing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = AccentCyan,
                    trackColor = DarkSurfaceVariant
                )
            } else {
                HorizontalDivider(color = DarkOutline)
            }
        }
    }
}

@Composable
private fun StatusPillBadge(
    statusText: String,
    isSyncing: Boolean,
    statusColor: Color,
    statusBg: Color
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(statusBg)
            .border(1.dp, statusColor.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (isSyncing) {
            CircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                strokeWidth = 1.5.dp,
                color = statusColor
            )
        } else {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(statusColor)
            )
        }
        Text(
            text = statusText,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = statusColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
