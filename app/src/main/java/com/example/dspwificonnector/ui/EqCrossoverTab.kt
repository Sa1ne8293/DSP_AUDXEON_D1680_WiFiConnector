package com.example.dspwificonnector.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dspwificonnector.CrossoverFilterType
import com.example.dspwificonnector.CrossoverState
import com.example.dspwificonnector.DspLimits
import com.example.dspwificonnector.DspUiState
import com.example.dspwificonnector.PeqBandState
import com.example.dspwificonnector.ui.theme.AccentCyan
import com.example.dspwificonnector.ui.theme.AccentCyanContainer
import com.example.dspwificonnector.ui.theme.DarkBackground
import com.example.dspwificonnector.ui.theme.DarkOutline
import com.example.dspwificonnector.ui.theme.DarkSurfaceVariant
import com.example.dspwificonnector.ui.theme.StatusAmber
import com.example.dspwificonnector.ui.theme.StatusGreen
import com.example.dspwificonnector.ui.theme.TextPrimary
import com.example.dspwificonnector.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun EqCrossoverTabContent(
    state: DspUiState,
    isLandscape: Boolean,
    onSelectChannel: (Int) -> Unit,
    onSetLinkPair: (Int, Boolean) -> Unit,
    onUpdateCrossover: (
        channelIndex: Int,
        isHpf: Boolean,
        fcHz: Int?,
        filterType: CrossoverFilterType?,
        bypassed: Boolean?,
        immediate: Boolean
    ) -> Unit,
    onSelectPeqBand: (Int) -> Unit,
    onUpdatePeqBand: (
        channelIndex: Int,
        bandIndex: Int,
        fcHz: Int?,
        gainDb: Float?,
        q: Float?,
        bypassed: Boolean?,
        immediate: Boolean
    ) -> Unit
) {
    val canWrite = state.canWrite
    val chIdx = state.selectedChannel.coerceIn(0, DspLimits.CHANNEL_COUNT - 1)
    val channel = state.channels[chIdx]
    val channelDisplayLabel = state.formatChannelLabel(chIdx)
    val bandIdx = state.selectedPeqBand.coerceIn(0, DspLimits.PEQ_BAND_COUNT - 1)
    val selectedBand = channel.peqBands[bandIdx]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Channel selector + Link Pair toggles
        ChannelAndLinkBar(
            state = state,
            selectedChannel = chIdx,
            linkPair12 = state.linkPair12,
            linkPair34 = state.linkPair34,
            linkPair56 = state.linkPair56,
            onSelectChannel = onSelectChannel,
            onSetLinkPair = onSetLinkPair
        )

        // Calculated frequency response for the currently selected DSP channel.
        DspResponseGraph(channel = channel)

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CrossoverCard(
                    title = "High-Pass Filter (HPF)",
                    crossover = channel.hpf,
                    enabled = canWrite,
                    onUpdate = { fc, type, bypass, immediate ->
                        onUpdateCrossover(chIdx, true, fc, type, bypass, immediate)
                    },
                    modifier = Modifier.weight(1f)
                )
                CrossoverCard(
                    title = "Low-Pass Filter (LPF)",
                    crossover = channel.lpf,
                    enabled = canWrite,
                    onUpdate = { fc, type, bypass, immediate ->
                        onUpdateCrossover(chIdx, false, fc, type, bypass, immediate)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            CrossoverCard(
                title = "High-Pass Filter (HPF)",
                crossover = channel.hpf,
                enabled = canWrite,
                onUpdate = { fc, type, bypass, immediate ->
                    onUpdateCrossover(chIdx, true, fc, type, bypass, immediate)
                }
            )
            CrossoverCard(
                title = "Low-Pass Filter (LPF)",
                crossover = channel.lpf,
                enabled = canWrite,
                onUpdate = { fc, type, bypass, immediate ->
                    onUpdateCrossover(chIdx, false, fc, type, bypass, immediate)
                }
            )
        }

        // 31-Band Parametric EQ
        DspSectionCard(
            title = "31-Band Parametric EQ ($channelDisplayLabel)",
            trailing = {
                Text(
                    text = "Band ${bandIdx + 1} • ${selectedBand.fcHz} Hz",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = TextSecondary
                )
            }
        ) {
            // Horizontally scrollable vertical faders
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                channel.peqBands.forEach { band ->
                    PeqVerticalFader(
                        band = band,
                        selected = band.bandIndex == bandIdx,
                        enabled = canWrite,
                        onSelect = { onSelectPeqBand(band.bandIndex) },
                        onGainChange = { newGain ->
                            onSelectPeqBand(band.bandIndex)
                            onUpdatePeqBand(chIdx, band.bandIndex, null, newGain, null, null, false)
                        }
                    )
                }
            }

            HorizontalDivider(color = DarkOutline)

            // Selected-band fine adjustment
            SelectedPeqBandEditor(
                band = selectedBand,
                enabled = canWrite,
                onUpdate = { fc, gain, q, bypass, immediate ->
                    onUpdatePeqBand(chIdx, bandIdx, fc, gain, q, bypass, immediate)
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChannelAndLinkBar(
    state: DspUiState,
    selectedChannel: Int,
    linkPair12: Boolean,
    linkPair34: Boolean,
    linkPair56: Boolean,
    onSelectChannel: (Int) -> Unit,
    onSetLinkPair: (Int, Boolean) -> Unit
) {
    DspSectionCard(title = "Channel & Link Pair") {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (ch in 0 until DspLimits.CHANNEL_COUNT) {
                val isSelected = ch == selectedChannel
                OutlinedButton(
                    onClick = { onSelectChannel(ch) },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, if (isSelected) AccentCyan else DarkOutline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isSelected) AccentCyanContainer else DarkSurfaceVariant,
                        contentColor = if (isSelected) AccentCyan else TextPrimary
                    ),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text(
                        text = state.formatChannelLabel(ch),
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Link:",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            LinkChip("CH1/2", linkPair12) { onSetLinkPair(0, !linkPair12) }
            LinkChip("CH3/4", linkPair34) { onSetLinkPair(1, !linkPair34) }
            LinkChip("CH5/6", linkPair56) { onSetLinkPair(2, !linkPair56) }
        }
    }
}

@Composable
private fun LinkChip(
    label: String,
    checked: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = checked,
        onClick = onClick,
        label = { Text(label, fontSize = 11.sp) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = AccentCyanContainer,
            selectedLabelColor = AccentCyan,
            containerColor = DarkSurfaceVariant,
            labelColor = TextSecondary
        )
    )
}

@Composable
private fun CrossoverCard(
    title: String,
    crossover: CrossoverState,
    enabled: Boolean,
    onUpdate: (fcHz: Int?, filterType: CrossoverFilterType?, bypassed: Boolean?, immediate: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var dropdownExpanded by remember { mutableStateOf(false) }

    DspSectionCard(
        title = title,
        modifier = modifier,
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (crossover.bypassed) "Bypass" else "Active",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (crossover.bypassed) StatusAmber else StatusGreen,
                    fontWeight = FontWeight.SemiBold
                )
                Switch(
                    checked = !crossover.bypassed,
                    onCheckedChange = { active -> onUpdate(null, null, !active, true) },
                    enabled = enabled
                )
            }
        }
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { dropdownExpanded = true },
                enabled = enabled,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, DarkOutline),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = DarkSurfaceVariant,
                    contentColor = TextPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Slope: ${crossover.filterType.displayName}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(text = "▼", fontSize = 11.sp, color = TextSecondary)
                }
            }
            DropdownMenu(
                expanded = dropdownExpanded,
                onDismissRequest = { dropdownExpanded = false }
            ) {
                CrossoverFilterType.entries.forEach { type ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = type.displayName,
                                fontWeight = if (type == crossover.filterType) FontWeight.Bold else FontWeight.Normal,
                                color = if (type == crossover.filterType) AccentCyan else TextPrimary
                            )
                        },
                        onClick = {
                            dropdownExpanded = false
                            onUpdate(null, type, null, true)
                        }
                    )
                }
            }
        }

        val logPos = freqToLogFraction(
            crossover.fcHz,
            DspLimits.FREQ_MIN,
            DspLimits.CROSSOVER_FREQ_MAX
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Frequency", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(
                text = "${crossover.fcHz} Hz",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = if (enabled) AccentCyan else TextSecondary
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StepButton(
                text = "−",
                enabled = enabled && (crossover.fcHz > DspLimits.FREQ_MIN),
                onClick = {
                    val step = if (crossover.fcHz > 1000) 50 else if (crossover.fcHz > 200) 10 else 5
                    onUpdate(
                        (crossover.fcHz - step).coerceAtLeast(DspLimits.FREQ_MIN),
                        null,
                        null,
                        false
                    )
                }
            )
            Slider(
                value = logPos,
                onValueChange = { frac ->
                    val hz = logFractionToFreq(
                        frac,
                        DspLimits.FREQ_MIN,
                        DspLimits.CROSSOVER_FREQ_MAX
                    )
                    onUpdate(hz, null, null, false)
                },
                enabled = enabled,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = AccentCyan,
                    activeTrackColor = AccentCyan,
                    inactiveTrackColor = DarkSurfaceVariant
                )
            )
            StepButton(
                text = "+",
                enabled = enabled && (crossover.fcHz < DspLimits.CROSSOVER_FREQ_MAX),
                onClick = {
                    val step = if (crossover.fcHz >= 1000) 50 else if (crossover.fcHz >= 200) 10 else 5
                    onUpdate(
                        (crossover.fcHz + step).coerceAtMost(DspLimits.CROSSOVER_FREQ_MAX),
                        null,
                        null,
                        false
                    )
                }
            )
        }
    }
}

@Composable
private fun PeqVerticalFader(
    band: PeqBandState,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onGainChange: (Float) -> Unit
) {
    var trackHeightPx by remember { mutableFloatStateOf(1f) }
    val normalized = ((band.gainDb - DspLimits.PEQ_GAIN_MIN) /
        (DspLimits.PEQ_GAIN_MAX - DspLimits.PEQ_GAIN_MIN)).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .width(46.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentCyanContainer else DarkSurfaceVariant)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) AccentCyan else DarkOutline,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onSelect)
            .padding(vertical = 6.dp, horizontal = 4.dp)
            .alpha(if (band.bypassed) 0.45f else 1f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = String.format(Locale.US, "%+.1f", band.gainDb),
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) AccentCyan else TextPrimary
        )

        Box(
            modifier = Modifier
                .width(24.dp)
                .height(145.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(DarkBackground)
                .onSizeChanged { size ->
                    if (size.height > 0) trackHeightPx = size.height.toFloat()
                }
                .pointerInput(enabled, band.bandIndex) {
                    if (!enabled) return@pointerInput
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val yFraction = 1f - (change.position.y / trackHeightPx).coerceIn(0f, 1f)
                        val rawDb = DspLimits.PEQ_GAIN_MIN +
                            yFraction * (DspLimits.PEQ_GAIN_MAX - DspLimits.PEQ_GAIN_MIN)
                        val quantized = (rawDb * 10f).roundToInt() / 10f
                        onGainChange(quantized)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(DarkOutline)
            )
            val centerRatio = 0.5f
            val thumbYFraction = 1f - normalized
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp)
            ) {
                val fillTop = minOf(centerRatio, thumbYFraction)
                val fillBottom = maxOf(centerRatio, thumbYFraction)
                val fillHeightFraction = (fillBottom - fillTop).coerceAtLeast(0.02f)

                Column(modifier = Modifier.fillMaxSize()) {
                    if (fillTop > 0f) {
                        Box(modifier = Modifier.weight(fillTop))
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(fillHeightFraction)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (band.bypassed) TextSecondary else AccentCyan)
                    )
                    val remaining = (1f - fillTop - fillHeightFraction).coerceAtLeast(0f)
                    if (remaining > 0f) {
                        Box(modifier = Modifier.weight(remaining))
                    }
                }
            }
        }

        Text(
            text = DspLimits.formatFreqLabel(band.fcHz),
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            color = if (selected) AccentCyan else TextSecondary
        )
    }
}

@Composable
private fun SelectedPeqBandEditor(
    band: PeqBandState,
    enabled: Boolean,
    onUpdate: (fcHz: Int?, gainDb: Float?, q: Float?, bypassed: Boolean?, immediate: Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Band ${band.bandIndex + 1} Fine Adjustment",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (band.bypassed) "Bypassed" else "Active",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (band.bypassed) StatusAmber else StatusGreen
                )
                Switch(
                    checked = !band.bypassed,
                    onCheckedChange = { active -> onUpdate(null, null, null, !active, true) },
                    enabled = enabled
                )
            }
        }

        FineSliderRow(
            label = "Gain",
            valueText = String.format(Locale.US, "%+.1f dB", band.gainDb),
            value = band.gainDb,
            valueRange = DspLimits.PEQ_GAIN_MIN..DspLimits.PEQ_GAIN_MAX,
            step = 0.1f,
            enabled = enabled,
            onValueChange = { val rounded = (it * 10f).roundToInt() / 10f; onUpdate(null, rounded, null, null, false) }
        )

        val logPos = freqToLogFraction(band.fcHz, DspLimits.FREQ_MIN, DspLimits.PEQ_FREQ_MAX)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Frequency", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(
                text = "${band.fcHz} Hz",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = if (enabled) AccentCyan else TextSecondary
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StepButton(
                text = "−",
                enabled = enabled && (band.fcHz > DspLimits.FREQ_MIN),
                onClick = {
                    val step = if (band.fcHz > 1000) 25 else if (band.fcHz > 200) 5 else 1
                    onUpdate((band.fcHz - step).coerceAtLeast(DspLimits.FREQ_MIN), null, null, null, false)
                }
            )
            Slider(
                value = logPos,
                onValueChange = { frac ->
                    val hz = logFractionToFreq(frac, DspLimits.FREQ_MIN, DspLimits.PEQ_FREQ_MAX)
                    onUpdate(hz, null, null, null, false)
                },
                enabled = enabled,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = AccentCyan,
                    activeTrackColor = AccentCyan,
                    inactiveTrackColor = DarkSurfaceVariant
                )
            )
            StepButton(
                text = "+",
                enabled = enabled && (band.fcHz < DspLimits.PEQ_FREQ_MAX),
                onClick = {
                    val step = if (band.fcHz >= 1000) 25 else if (band.fcHz >= 200) 5 else 1
                    onUpdate((band.fcHz + step).coerceAtMost(DspLimits.PEQ_FREQ_MAX), null, null, null, false)
                }
            )
        }

        FineSliderRow(
            label = "Q Factor",
            valueText = String.format(Locale.US, "%.2f", band.q),
            value = band.q,
            valueRange = DspLimits.PEQ_Q_MIN..DspLimits.PEQ_Q_MAX,
            step = 0.1f,
            enabled = enabled,
            onValueChange = { val rounded = (it * 100f).roundToInt() / 100f; onUpdate(null, null, rounded, null, false) }
        )
    }
}
