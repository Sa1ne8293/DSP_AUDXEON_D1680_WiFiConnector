package com.example.dspwificonnector.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dspwificonnector.ui.theme.AccentCyan
import com.example.dspwificonnector.ui.theme.DarkOutline
import com.example.dspwificonnector.ui.theme.DarkSurface
import com.example.dspwificonnector.ui.theme.DarkSurfaceVariant
import com.example.dspwificonnector.ui.theme.TextPrimary
import com.example.dspwificonnector.ui.theme.TextSecondary
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt

@Composable
fun DspSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkSurface),
        border = BorderStroke(1.dp, DarkOutline)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = AccentCyan
                )
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
fun FineSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = TextPrimary
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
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
                enabled = enabled && value > valueRange.start,
                onClick = {
                    onValueChange((value - step).coerceIn(valueRange.start, valueRange.endInclusive))
                }
            )
            Slider(
                value = value.coerceIn(valueRange.start, valueRange.endInclusive),
                onValueChange = onValueChange,
                valueRange = valueRange,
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
                enabled = enabled && value < valueRange.endInclusive,
                onClick = {
                    onValueChange((value + step).coerceIn(valueRange.start, valueRange.endInclusive))
                }
            )
        }
    }
}

@Composable
fun StepButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (enabled) DarkOutline else DarkOutline.copy(alpha = 0.4f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = DarkSurfaceVariant,
            contentColor = TextPrimary
        ),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        modifier = Modifier
            .height(32.dp)
            .widthIn(min = 34.dp)
    ) {
        Text(text = text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

fun freqToLogFraction(freqHz: Int, minHz: Int, maxHz: Int): Float {
    val clamped = freqHz.coerceIn(minHz, maxHz).toDouble()
    val minLog = ln(minHz.toDouble())
    val maxLog = ln(maxHz.toDouble())
    return ((ln(clamped) - minLog) / (maxLog - minLog)).toFloat().coerceIn(0f, 1f)
}

fun logFractionToFreq(fraction: Float, minHz: Int, maxHz: Int): Int {
    val minLog = ln(minHz.toDouble())
    val maxLog = ln(maxHz.toDouble())
    val hz = exp(minLog + fraction.coerceIn(0f, 1f) * (maxLog - minLog))
    return hz.roundToInt().coerceIn(minHz, maxHz)
}
