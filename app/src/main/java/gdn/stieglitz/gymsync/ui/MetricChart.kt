package gdn.stieglitz.gymsync.ui

import android.text.format.DateUtils
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import gdn.stieglitz.gymsync.R
import gdn.stieglitz.gymsync.data.LedgerCurve
import gdn.stieglitz.gymsync.data.LedgerMetric
import gdn.stieglitz.gymsync.data.MetricKind
import gdn.stieglitz.gymsync.ui.theme.spacing
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** The course of what a machine measured: one value at a time, because the units differ. Nothing without a curve. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MetricCharts(metrics: List<LedgerMetric>) {
    val spacing = MaterialTheme.spacing
    // Heart rate first: every machine can have it, and it is what people look for
    val shown = metrics.filter { m -> metricLabel(m.kind) != null && m.curve?.values.orEmpty().any { it != null } }
        .sortedBy { it.kind != MetricKind.HEART_RATE }
    if (shown.isEmpty()) return
    var kind by rememberSaveable { mutableStateOf(shown.first().kind) }
    val metric = shown.firstOrNull { it.kind == kind } ?: shown.first()
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        if (shown.size > 1) FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            shown.forEach { m ->
                FilterChip(selected = m == metric, onClick = { kind = m.kind }, label = { Text(stringResource(checkNotNull(metricLabel(m.kind)))) },
                    modifier = Modifier.semantics { role = Role.RadioButton })
            }
        }
        key(metric.kind) { MetricChart(metric, checkNotNull(metric.curve)) }
    }
}

@Composable
private fun MetricChart(metric: LedgerMetric, curve: LedgerCurve) {
    val scheme = MaterialTheme.colorScheme
    val values = curve.values
    val axis = remember(curve) { ChartAxis.of(values.filterNotNull(), fromZero = metric.kind != MetricKind.HEART_RATE, minStep = minStep(metric.kind)) }
    val top = remember(curve) { values.indices.filter { values[it] != null }.maxBy { checkNotNull(values[it]) } }
    val low = remember(curve) { values.filterNotNull().min() }
    fun time(i: Int) = elapsed(((i + 0.5) / values.size * curve.seconds).toLong())
    /** The point the user touched */
    var picked by remember(curve) { mutableStateOf<Int?>(null) }

    val average = metric.avg?.let { stringResource(R.string.metric_avg, metricText(metric, it)) }
    // As in the list of values: the machine may have caught a higher one than its log
    val max = metricText(metric, metric.max ?: checkNotNull(values[top]))
    val highest = stringResource(R.string.metric_max, max)
    Text(
        picked?.let { i -> stringResource(R.string.chart_point, time(i), values[i]?.let { metricText(metric, it) } ?: stringResource(R.string.chart_gap)) }
            ?: listOfNotNull(average, highest).joinToString(" · "),
        style = MaterialTheme.typography.titleSmall, color = if (picked != null) scheme.primary else scheme.onSurface,
    )

    val description = listOfNotNull(
        stringResource(R.string.chart_description, stringResource(checkNotNull(metricLabel(metric.kind))), elapsed(curve.seconds)),
        average,
        stringResource(R.string.chart_highest, max, time(top)),
        stringResource(R.string.chart_lowest, metricText(metric, low)),
    ).joinToString(", ")
    val reveal = remember(curve) { Animatable(0f) }
    LaunchedEffect(curve) { reveal.animateTo(1f, Motion.reveal()) }

    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    val yLabels = remember(axis, labelStyle) { axis.ticks.map { it to measurer.measure(metricNumber(metric.kind, it), labelStyle) } }
    val xLabels = remember(curve, labelStyle) { timeTicks(curve.seconds).map { it to measurer.measure(elapsed(it), labelStyle) } }
    val gutter = yLabels.maxOf { it.second.size.width }

    fun PointerInputScope.index(x: Float): Int {
        val left = gutter + LABEL_GAP.toPx()
        return ((x - left) / (size.width - left) * values.size).toInt().coerceIn(0, values.lastIndex)
    }

    Canvas(
        Modifier.fillMaxWidth().height(180.dp).testTag("chart").semantics { contentDescription = description }
            .pointerInput(curve, gutter) {
                detectTapGestures { p ->
                    val i = index(p.x)
                    // A second tap at the same place goes back to the summary
                    picked = if (picked?.let { abs(it - i) <= 2 } == true) null else i
                }
            }
            // Only sideways, so the sheet still scrolls from here
            .pointerInput(curve, gutter) {
                detectHorizontalDragGestures(onDragStart = { picked = index(it.x) }) { change, _ -> change.consume(); picked = index(change.position.x) }
            },
    ) {
        val left = gutter + LABEL_GAP.toPx()
        val labelHeight = yLabels.first().second.size.height
        val plot = Size(size.width - left, size.height - labelHeight * 1.5f - LABEL_GAP.toPx())
        val y0 = labelHeight / 2f
        fun x(i: Int) = left + (i + 0.5f) / values.size * plot.width
        fun y(v: Double) = y0 + ((axis.max - v) / (axis.max - axis.min)).toFloat() * plot.height
        val bottom = y(axis.min)

        yLabels.forEach { (v, text) ->
            drawLine(scheme.outlineVariant, Offset(left, y(v)), Offset(size.width, y(v)), 1.dp.toPx())
            drawText(text, topLeft = Offset(gutter - text.size.width.toFloat(), y(v) - text.size.height / 2f))
        }
        xLabels.forEach { (t, text) ->
            val center = left + t.toFloat() / curve.seconds * plot.width
            drawText(text, topLeft = Offset((center - text.size.width / 2f).coerceIn(left, size.width - text.size.width), size.height - text.size.height))
        }

        clipRect(right = left + plot.width * reveal.value) {
            runs(values).forEach { run ->
                if (run.first == run.last) {
                    drawCircle(scheme.primary, 1.5.dp.toPx(), Offset(x(run.first), y(checkNotNull(values[run.first]))))
                    return@forEach
                }
                val line = Path().apply {
                    run.forEach { i -> val v = y(checkNotNull(values[i])); if (i == run.first) moveTo(x(i), v) else lineTo(x(i), v) }
                }
                val area = Path().apply { addPath(line); lineTo(x(run.last), bottom); lineTo(x(run.first), bottom); close() }
                drawPath(area, Brush.verticalGradient(listOf(scheme.primary.copy(alpha = 0.35f), scheme.primary.copy(alpha = 0.04f)), y0, bottom))
                drawPath(line, scheme.primary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        metric.avg?.takeIf { it in axis.min..axis.max }?.let {
            drawLine(scheme.onSurfaceVariant, Offset(left, y(it)), Offset(size.width, y(it)), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        }
        fun dot(i: Int, v: Double, radius: Float) {
            drawCircle(scheme.surfaceContainerHigh, radius + 2.dp.toPx(), Offset(x(i), y(v)))
            drawCircle(scheme.primary, radius, Offset(x(i), y(v)))
        }
        if (reveal.value == 1f) dot(top, checkNotNull(values[top]), 4.dp.toPx())
        picked?.let { i ->
            drawLine(scheme.primary, Offset(x(i), y0), Offset(x(i), bottom), 1.dp.toPx())
            values[i]?.let { dot(i, it, 5.dp.toPx()) }
        }
    }
}

private val LABEL_GAP = 8.dp

/** Minutes and seconds, with hours if needed. */
private fun elapsed(seconds: Long): String = DateUtils.formatElapsedTime(seconds)

/** Stretches without a gap: the line breaks where nothing was measured. */
internal fun runs(values: List<Double?>): List<IntRange> = buildList {
    var start = -1
    for (i in 0..values.size) {
        val there = values.getOrNull(i) != null
        if (there && start < 0) start = i
        if (!there && start >= 0) { add(start until i); start = -1 }
    }
}

/** At most five labels at round times. */
internal fun timeTicks(seconds: Long): List<Long> {
    val step = listOf(10L, 30, 60, 120, 300, 600, 900, 1800, 3600).firstOrNull { seconds / it <= 4 } ?: (seconds / 4)
    return (0..seconds step step).toList()
}

/** What [metricNumber] can tell apart. */
private fun minStep(kind: MetricKind) = when (kind) {
    MetricKind.SPEED, MetricKind.GRADE, MetricKind.LEVEL -> 0.1
    else -> 1.0
}

/** Vertical axis with round numbers. */
internal class ChartAxis(val min: Double, val max: Double, private val step: Double) {
    val ticks: List<Double> get() = (0..Math.round((max - min) / step).toInt()).map { min + it * step }

    companion object {
        /** [fromZero]: heights can be compared. Heart rate has no meaningful zero. [minStep] keeps rounded labels apart. */
        fun of(values: List<Double>, fromZero: Boolean, minStep: Double): ChartAxis {
            val high = if (fromZero) maxOf(0.0, values.max()) else values.max()
            val low = if (fromZero) minOf(0.0, values.min()) else values.min()
            val raw = (high - low).takeIf { it > 0 }?.div(4) ?: minStep
            val unit = 10.0.pow(floor(log10(raw)))
            val step = listOf(1.0, 2.0, 5.0, 10.0).first { it * unit >= raw * 0.999 }.times(unit).coerceAtLeast(minStep)
            val min = floor(low / step) * step
            return ChartAxis(min, maxOf(ceil(high / step) * step, min + step), step)
        }
    }
}
