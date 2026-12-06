package com.example.dspwificonnector.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dspwificonnector.ChannelState
import com.example.dspwificonnector.DspLimits
import com.example.dspwificonnector.DspProtocol
import com.example.dspwificonnector.DspUiState
import com.example.dspwificonnector.ui.theme.AccentCyan
import com.example.dspwificonnector.ui.theme.AccentCyanContainer
import com.example.dspwificonnector.ui.theme.DarkBackground
import com.example.dspwificonnector.ui.theme.DarkOutline
import com.example.dspwificonnector.ui.theme.DarkSurfaceVariant
import com.example.dspwificonnector.ui.theme.StatusAmber
import com.example.dspwificonnector.ui.theme.StatusGreen
import com.example.dspwificonnector.ui.theme.StatusRed
import com.example.dspwificonnector.ui.theme.StatusRedContainer
import com.example.dspwificonnector.ui.theme.TextPrimary
import com.example.dspwificonnector.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun MainTabContent(
    state: DspUiState,
    isLandscape: Boolean,
    onMainGainChange: (Float) -> Unit,
    onBoosterChange: (Int, Float) -> Unit,
    onLoadPreset: (Int) -> Unit,
    onSelectChannel: (Int) -> Unit,
    onChannelGainChange: (Int, Float) -> Unit,
    onToggleChannelMute: (Int) -> Unit,
    onToggleChannelPhase: (Int) -> Unit,
    onRenameChannel: (Int, String) -> Unit
) {
    val canWrite = state.canWrite
    var renameChannelIdx by remember { mutableStateOf<Int?>(null) }

    renameChannelIdx?.let { chIdx ->
        RenameChannelDialog(
            channelIndex = chIdx,
            initialLabel = state.customLabelFor(chIdx),
            onDismiss = { renameChannelIdx = null },
            onConfirm = { newLabel ->
                onRenameChannel(chIdx, newLabel)
                renameChannelIdx = null
            }
        )
    }

    if (isLandscape) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MasterAndToneCard(
                    state = state,
                    canWrite = canWrite,
                    onMainGainChange = onMainGainChange,
                    onBoosterChange = onBoosterChange
                )
                QuickPresetsCard(
                    state = state,
                    canWrite = canWrite,
                    onLoadPreset = onLoadPreset
                )
            }
            Column(
                modifier = Modifier
                    .weight(1.1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ChannelStripCard(
                    state = state,
                    canWrite = canWrite,
                    onSelectChannel = onSelectChannel,
                    onChannelGainChange = onChannelGainChange,
                    onToggleChannelMute = onToggleChannelMute,
                    onToggleChannelPhase = onToggleChannelPhase,
                    onRequestRename = { renameChannelIdx = it }
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MasterAndToneCard(
                state = state,
                canWrite = canWrite,
                onMainGainChange = onMainGainChange,
                onBoosterChange = onBoosterChange
            )
            QuickPresetsCard(
                state = state,
                canWrite = canWrite,
                onLoadPreset = onLoadPreset
            )
            ChannelStripCard(
                state = state,
                canWrite = canWrite,
                onSelectChannel = onSelectChannel,
                onChannelGainChange = onChannelGainChange,
                onToggleChannelMute = onToggleChannelMute,
                onToggleChannelPhase = onToggleChannelPhase,
                onRequestRename = { renameChannelIdx = it }
            )
        }
    }
}

@Composable
private fun MasterAndToneCard(
    state: DspUiState,
    canWrite: Boolean,
    onMainGainChange: (Float) -> Unit,
    onBoosterChange: (Int, Float) -> Unit
) {
    DspSectionCard(
        title = "Master & Tone",
        trailing = {
            if (state.mainGain.muted) {
                Text(
                    text = "MUTED",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = StatusRed
                )
            }
        }
    ) {
        FineSliderRow(
            label = "Main Volume",
            valueText = String.format(Locale.US, "%+.1f dB", state.mainGain.valueDb),
            value = state.mainGain.valueDb,
            valueRange = DspLimits.MAIN_GAIN_MIN..DspLimits.MAIN_GAIN_MAX,
            step = 0.5f,
            enabled = canWrite,
            onValueChange = onMainGainChange
        )

        HorizontalDivider(color = DarkOutline)

        FineSliderRow(
            label = "Bass",
            valueText = String.format(Locale.US, "%+.1f dB", state.bassDb),
            value = state.bassDb,
            valueRange = DspLimits.BOOSTER_MIN..DspLimits.BOOSTER_MAX,
            step = 0.5f,
            enabled = canWrite,
            onValueChange = { onBoosterChange(DspProtocol.MCU_IDX_BOOSTER_BASS, it) }
        )
        FineSliderRow(
            label = "Mid",
            valueText = String.format(Locale.US, "%+.1f dB", state.midDb),
            value = state.midDb,
            valueRange = DspLimits.BOOSTER_MIN..DspLimits.BOOSTER_MAX,
            step = 0.5f,
            enabled = canWrite,
            onValueChange = { onBoosterChange(DspProtocol.MCU_IDX_BOOSTER_MID, it) }
        )
        FineSliderRow(
            label = "Treble",
            valueText = String.format(Locale.US, "%+.1f dB", state.trebleDb),
            value = state.trebleDb,
            valueRange = DspLimits.BOOSTER_MIN..DspLimits.BOOSTER_MAX,
            step = 0.5f,
            enabled = canWrite,
            onValueChange = { onBoosterChange(DspProtocol.MCU_IDX_BOOSTER_TREBLE, it) }
        )
    }
}

@Composable
private fun QuickPresetsCard(
    state: DspUiState,
    canWrite: Boolean,
    onLoadPreset: (Int) -> Unit
) {
    DspSectionCard(
        title = "Presets (1–6)",
        trailing = {
            val activeSlot = DspLimits.PRESET_INDICES.indexOf(state.presetFlags.currentPreset)
            Text(
                text = if (activeSlot >= 0) "Active: P${activeSlot + 1}" else "Active: Slot ${state.presetFlags.currentPreset}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useTwoRows = maxWidth < 340.dp
            if (useTwoRows) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in 0..1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (col in 0..2) {
                                val idx = row * 3 + col
                                PresetQuickButton(
                                    slotIndex = idx,
                                    pIndex = DspLimits.PRESET_INDICES[idx],
                                    state = state,
                                    canWrite = canWrite,
                                    onLoadPreset = onLoadPreset,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DspLimits.PRESET_INDICES.forEachIndexed { idx, pIndex ->
                        PresetQuickButton(
                            slotIndex = idx,
                            pIndex = pIndex,
                            state = state,
                            canWrite = canWrite,
                            onLoadPreset = onLoadPreset,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetQuickButton(
    slotIndex: Int,
    pIndex: Int,
    state: DspUiState,
    canWrite: Boolean,
    onLoadPreset: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val populated = state.presetFlags.isSlotPopulated(pIndex)
    val isActive = state.presetFlags.currentPreset == pIndex
    val enabled = canWrite && populated

    Button(
        onClick = { onLoadPreset(pIndex) },
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        border = BorderStroke(
            1.dp,
            when {
                isActive -> AccentCyan
                populated -> DarkOutline
                else -> DarkOutline.copy(alpha = 0.35f)
            }
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isActive) AccentCyanContainer else DarkSurfaceVariant,
            contentColor = if (isActive) AccentCyan else TextPrimary,
            disabledContainerColor = DarkSurfaceVariant.copy(alpha = 0.4f),
            disabledContentColor = TextSecondary.copy(alpha = 0.45f)
        ),
        modifier = modifier
            .height(42.dp)
            .alpha(if (populated) 1f else 0.45f)
    ) {
        Text(
            text = "P${slotIndex + 1}",
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
            fontSize = 13.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun ChannelStripCard(
    state: DspUiState,
    canWrite: Boolean,
    onSelectChannel: (Int) -> Unit,
    onChannelGainChange: (Int, Float) -> Unit,
    onToggleChannelMute: (Int) -> Unit,
    onToggleChannelPhase: (Int) -> Unit,
    onRequestRename: (Int) -> Unit
) {
    val selectedIdx = state.selectedChannel.coerceIn(0, DspLimits.CHANNEL_COUNT - 1)
    val selectedChannel = state.channels[selectedIdx]
    val selectedLabel = state.formatChannelLabel(selectedIdx)

    DspSectionCard(
        title = "Channel Strip (CH1–CH6)",
        trailing = {
            Text(
                text = "Hold card to rename",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
    ) {
        // 2x3 grid of selectable channel chips showing Gain, Mute, Phase, Delay (ms & cm)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in 0..1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (col in 0..2) {
                        val ch = state.channels[row * 3 + col]
                        ChannelChip(
                            channel = ch,
                            formattedLabel = state.formatChannelLabel(ch.channelIndex),
                            selected = ch.channelIndex == selectedIdx,
                            onClick = { onSelectChannel(ch.channelIndex) },
                            onLongClick = { onRequestRename(ch.channelIndex) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = DarkOutline)

        // Quick controls for selected channel
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Selected: $selectedLabel",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                IconButton(
                    onClick = { onRequestRename(selectedIdx) },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = EditPencilVector,
                        contentDescription = "Rename $selectedLabel",
                        tint = AccentCyan,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onToggleChannelMute(selectedIdx) },
                    enabled = canWrite,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    border = BorderStroke(
                        1.dp,
                        if (selectedChannel.gain.muted) StatusRed else DarkOutline
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selectedChannel.gain.muted) StatusRedContainer else DarkSurfaceVariant,
                        contentColor = if (selectedChannel.gain.muted) StatusRed else TextPrimary
                    ),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(
                        text = if (selectedChannel.gain.muted) "MUTED" else "Mute",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedButton(
                    onClick = { onToggleChannelPhase(selectedIdx) },
                    enabled = canWrite,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    border = BorderStroke(
                        1.dp,
                        if (selectedChannel.gain.phaseInverted) StatusAmber else DarkOutline
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = DarkSurfaceVariant,
                        contentColor = if (selectedChannel.gain.phaseInverted) StatusAmber else TextPrimary
                    ),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(
                        text = if (selectedChannel.gain.phaseInverted) "180°" else "0°",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        FineSliderRow(
            label = "$selectedLabel Gain",
            valueText = String.format(Locale.US, "%+.1f dB", selectedChannel.gain.valueDb),
            value = selectedChannel.gain.valueDb,
            valueRange = DspLimits.CH_GAIN_MIN..DspLimits.CH_GAIN_MAX,
            step = 0.5f,
            enabled = canWrite,
            onValueChange = { onChannelGainChange(selectedIdx, it) }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelChip(
    channel: ChannelState,
    formattedLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = when {
        selected -> AccentCyan
        channel.gain.muted -> StatusRed.copy(alpha = 0.6f)
        else -> DarkOutline
    }
    val bgColor = if (selected) AccentCyanContainer else DarkSurfaceVariant

    Surface(
        modifier = modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick
        ),
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formattedLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) AccentCyan else TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 4.dp)
                )
                Box(
                    modifier = Modifier
                        .background(
                            color = if (channel.gain.muted) StatusRedContainer else DarkBackground,
                            shape = RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = if (channel.gain.muted) "M" else if (channel.gain.phaseInverted) "180°" else "0°",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            channel.gain.muted -> StatusRed
                            channel.gain.phaseInverted -> StatusAmber
                            else -> StatusGreen
                        }
                    )
                }
            }
            Text(
                text = String.format(Locale.US, "%+.1f dB", channel.gain.valueDb),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = String.format(
                    Locale.US,
                    "%.2fms / %.0fcm",
                    channel.delay.delayMs,
                    channel.delay.delayCm
                ),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RenameChannelDialog(
    channelIndex: Int,
    initialLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var input by remember(channelIndex, initialLabel) { mutableStateOf(initialLabel) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Rename CH${channelIndex + 1}",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.take(DspLimits.CHANNEL_LABEL_MAX_LEN) },
                    label = { Text("Custom Label (max ${DspLimits.CHANNEL_LABEL_MAX_LEN} chars)") },
                    placeholder = { Text("e.g. FR L") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Quick Fill:",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DspLimits.QUICK_CHANNEL_LABELS.forEach { preset ->
                        FilterChip(
                            selected = input.equals(preset, ignoreCase = true),
                            onClick = { input = preset },
                            label = { Text(preset, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentCyanContainer,
                                selectedLabelColor = AccentCyan,
                                containerColor = DarkSurfaceVariant,
                                labelColor = TextPrimary
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(input) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentCyan,
                    contentColor = DarkBackground
                )
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { onConfirm("") }) {
                    Text("Clear", color = StatusAmber)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

private val EditPencilVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "EditPencil",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            stroke = SolidColor(AccentCyan),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4f, 20f)
            lineTo(8.5f, 19f)
            lineTo(19f, 8.5f)
            lineTo(15.5f, 5f)
            lineTo(5f, 15.5f)
            close()
            moveTo(13.5f, 7f)
            lineTo(17f, 10.5f)
        }
    }.build()
}
