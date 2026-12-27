package com.example.dspwificonnector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dspwificonnector.ChannelState
import com.example.dspwificonnector.CrossoverState
import com.example.dspwificonnector.PeqBandState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private val PeqCurveColor = Color(0xFF4DA3FF)
private val HpfCurveColor = Color(0xFF35C98B)
private val LpfCurveColor = Color(0xFFE7A34B)
private val CombinedCurveColor = Color(0xFFE6EDF3)
private val GraphGridColor = Color(0xFF303B49)

/** A calculated (not microphone-measured) response plot for one DSP output channel. */
@Composable
fun DspResponseGraph(channel: ChannelState, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Frequency Response", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GraphLegend("31-band PEQ", PeqCurveColor)
            GraphLegend("HPF", HpfCurveColor)
            GraphLegend("LPF", LpfCurveColor)
            GraphLegend("Combined", CombinedCurveColor)
        }
        Canvas(Modifier.fillMaxWidth().height(205.dp)) {
            val left = 35.dp.toPx()
            val right = size.width - 7.dp.toPx()
            val top = 8.dp.toPx()
            val bottom = size.height - 23.dp.toPx()
            val plotWidth = right - left
            val plotHeight = bottom - top
            val minDb = -36.0
            val maxDb = 18.0
            val minLog = log10(20.0)
            val maxLog = log10(20000.0)
            fun xFor(hz: Double): Float = left +
                ((log10(hz.coerceIn(20.0, 20000.0)) - minLog) / (maxLog - minLog)).toFloat() * plotWidth
            fun yFor(db: Double): Float = bottom -
                (((db.coerceIn(minDb, maxDb) - minDb) / (maxDb - minDb)).toFloat() * plotHeight)

            val dbTicks = listOf(18, 12, 6, 0, -6, -12, -18, -24, -30, -36)
            dbTicks.forEach { db ->
                val y = yFor(db.toDouble())
                drawLine(GraphGridColor, Offset(left, y), Offset(right, y), 0.7.dp.toPx())
                drawContext.canvas.nativeCanvas.drawText(
                    if (db > 0) "+$db" else db.toString(), 1.dp.toPx(), y + 3.dp.toPx(),
                    android.graphics.Paint().apply {
                        color = android.graphics.Color.LTGRAY
                        textSize = 9.sp.toPx()
                        isAntiAlias = true
                    }
                )
            }
            val freqTicks = listOf(20.0, 50.0, 100.0, 500.0, 1000.0, 5000.0, 10000.0, 20000.0)
            freqTicks.forEach { hz ->
                val x = xFor(hz)
                drawLine(GraphGridColor, Offset(x, top), Offset(x, bottom), 0.7.dp.toPx())
                val label = if (hz >= 1000.0) "${(hz / 1000).toInt()}k" else hz.toInt().toString()
                drawContext.canvas.nativeCanvas.drawText(
                    label, x - 7.dp.toPx(), size.height - 4.dp.toPx(),
                    android.graphics.Paint().apply {
                        color = android.graphics.Color.LTGRAY
                        textSize = 9.sp.toPx()
                        isAntiAlias = true
                    }
                )
            }

            // Log-spaced samples provide smooth curves over the full audio band.
            val frequencies = (0..480).map { i -> 20.0 * 1000.0.pow(i / 480.0) }
            val peq = frequencies.map { peqResponseDb(channel.peqBands, it) }
            val hpf = frequencies.map { crossoverResponseDb(channel.hpf, it, highPass = true) }
            val lpf = frequencies.map { crossoverResponseDb(channel.lpf, it, highPass = false) }
            fun drawCurve(values: List<Double>, color: Color, strokeWidth: Float) {
                val path = Path()
                values.forEachIndexed { index, value ->
                    val point = Offset(xFor(frequencies[index]), yFor(value))
                    if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                drawPath(path, color, style = Stroke(strokeWidth, cap = StrokeCap.Round))
            }
            drawCurve(peq, PeqCurveColor, 2.dp.toPx())
            drawCurve(hpf, HpfCurveColor, 2.dp.toPx())
            drawCurve(lpf, LpfCurveColor, 2.dp.toPx())
            drawCurve(frequencies.indices.map { (peq[it] + hpf[it] + lpf[it]).coerceIn(minDb, maxDb) }, CombinedCurveColor, 2.5.dp.toPx())
        }
        Text(
            "Calculated response estimate. HPF/LPF use slope-based approximations; this is not a measured acoustic response.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun GraphLegend(label: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.padding(top = 6.dp).width(14.dp).height(2.dp)) {
            drawLine(color, Offset.Zero, Offset(size.width, 0f), 2.dp.toPx())
        }
        Text(label, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Sum of RBJ peaking-biquad magnitudes, one section for each active PEQ band. */
private fun peqResponseDb(bands: List<PeqBandState>, frequency: Double): Double {
    val sampleRate = 48000.0
    var totalDb = 0.0
    bands.forEach { band ->
        if (band.bypassed || band.gainDb == 0f) return@forEach
        val a = 10.0.pow(band.gainDb / 40.0)
        val w0 = 2.0 * PI * band.fcHz.coerceIn(20, 20000) / sampleRate
        val alpha = sin(w0) / (2.0 * band.q.coerceAtLeast(0.27f))
        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cos(w0)
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cos(w0)
        val a2 = 1.0 - alpha / a
        val w = 2.0 * PI * frequency / sampleRate
        val nr = b0 + b1 * cos(w) + b2 * cos(2.0 * w)
        val ni = -b1 * sin(w) - b2 * sin(2.0 * w)
        val dr = a0 + a1 * cos(w) + a2 * cos(2.0 * w)
        val di = -a1 * sin(w) - a2 * sin(2.0 * w)
        val numerator = nr * nr + ni * ni
        val denominator = (dr * dr + di * di).coerceAtLeast(1e-20)
        totalDb += 10.0 * log10((numerator / denominator).coerceAtLeast(1e-20))
    }
    return totalDb
}

/** Smooth Butterworth-style magnitude approximation derived from the configured slope. */
private fun crossoverResponseDb(crossover: CrossoverState, frequency: Double, highPass: Boolean): Double {
    if (crossover.bypassed) return 0.0
    val order = (crossover.filterType.slopeDb / 6.0).coerceAtLeast(1.0)
    val ratio = if (highPass) crossover.fcHz / frequency else frequency / crossover.fcHz.toDouble()
    val magnitude = 1.0 / sqrt(1.0 + ratio.pow(2.0 * order))
    return 20.0 * log10(magnitude.coerceAtLeast(1e-9))
}
