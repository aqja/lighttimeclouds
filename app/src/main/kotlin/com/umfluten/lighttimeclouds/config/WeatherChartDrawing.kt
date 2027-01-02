package com.umfluten.lighttimeclouds.config

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import com.umfluten.lighttimeclouds.data.WidgetSettings
import com.umfluten.lighttimeclouds.widget.SkyPalette
import com.umfluten.lighttimeclouds.widget.formatTemperature
import com.umfluten.lighttimeclouds.widget.moonFractionFor
import com.umfluten.lighttimeclouds.widget.precipitationColor
import com.umfluten.lighttimeclouds.widget.skyColorsAt
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Where times and temperatures lie in the chart while its window starts at [from] (epoch seconds):
 * between [left] and [right], the sky from the top down to [skyBottom], the temperature axis labeled
 * at [tMid] and [tStep] above and below.
 */
internal class ChartPlot(
    val left: Float,
    val right: Float,
    val skyBottom: Float,
    val from: Double,
    private val tMid: Double,
    private val tStep: Double,
) {
    private val perPx = WINDOW.seconds / (right - left)
    private val visible = Instant.ofEpochSecond(from.toLong() - SKY_SAMPLE.seconds)..
        Instant.ofEpochSecond((from + WINDOW.seconds).toLong() + HOUR.seconds)

    val windowStart: Instant = Instant.ofEpochMilli((from * 1000).toLong())
    val windowEnd: Instant = Instant.ofEpochMilli(((from + WINDOW.seconds) * 1000).toLong())
    val temperatureMarks: List<Double> = listOf(tMid - tStep, tMid, tMid + tStep)

    /** Whether a bar from [time] on, an hour wide at most, can show in the window. */
    fun shows(time: Instant): Boolean = time in visible

    fun x(instant: Instant): Float = (left + (seconds(instant) - from) / perPx).toFloat()

    /** [x] on a whole pixel, so neighboring translucent bars neither overlap nor leave gaps. */
    fun edge(instant: Instant): Float = x(instant).roundToInt().toFloat()

    /** A step of the axis is a third of the sky, so its labels share the right axis' lines. */
    fun y(celsius: Double): Float = (skyBottom * (0.5 - (celsius - tMid) / tStep / 3)).toFloat()
}

/** The sky's [samples], each with its vertical gradient of [brushes]. */
internal fun DrawScope.drawSky(plot: ChartPlot, samples: List<SkySample>, brushes: List<Brush>) {
    samples.forEachIndexed { i, sample ->
        if (!plot.shows(sample.time)) return@forEachIndexed
        val x0 = plot.edge(sample.time)
        val x1 = plot.edge(sample.time.plus(SKY_SAMPLE))
        drawRect(brushes[i], Offset(x0, 0f), Size(x1 - x0, plot.skyBottom))
    }
}

/** Clouds hang from the top, an hour per bar: the more cover, the deeper and darker. */
internal fun DrawScope.drawClouds(plot: ChartPlot, rows: List<HourRow>) {
    for (row in rows) {
        if (!plot.shows(row.time)) continue
        val cover = (row.cloudCoverPercent / 100.0).coerceIn(0.0, 1.0).toFloat()
        if (cover < 0.01f) continue
        val x0 = plot.edge(row.time)
        val x1 = plot.edge(row.time.plus(HOUR))
        val depth = plot.skyBottom * CLOUD_SHARE * cover
        val color = cloudColor(cover)
        drawRect(color, Offset(x0, 0f), Size(x1 - x0, depth))
        // A firmer lower edge, like the precipitation's upper one.
        drawLine(color.copy(alpha = 1f), Offset(x0, depth), Offset(x1, depth), strokeWidth = 1.5.dp.toPx())
    }
}

/** Precipitation rises from the horizon, an hour per bar, a full one being [maxPrecipitation] (mm). */
internal fun DrawScope.drawPrecipitation(plot: ChartPlot, rows: List<HourRow>, maxPrecipitation: Double) {
    for (row in rows) {
        val condition = row.precipitation
        if (!plot.shows(row.time) || !condition.hasPrecipitation) continue
        val x0 = plot.edge(row.time)
        val x1 = plot.edge(row.time.plus(HOUR))
        // A mere chance of precipitation still gets a sliver, so it shows like on the ring.
        val fraction = maxOf(condition.precipitationMm / maxPrecipitation, 0.04).coerceAtMost(1.0).toFloat()
        val barTop = plot.skyBottom * (1f - PRECIPITATION_SHARE * fraction)
        val color = Color(precipitationColor(condition))
        drawRect(color, Offset(x0, barTop), Size(x1 - x0, plot.skyBottom - barTop))
        // A firmer top edge, so even an unlikely shower stands out from a blue sky.
        drawLine(color.copy(alpha = maxOf(color.alpha, 0.7f)), Offset(x0, barTop), Offset(x1, barTop), strokeWidth = 1.5.dp.toPx())
    }
}

/** The lines of the axes' marks, the only horizontal ones. */
internal fun DrawScope.drawScaleLines(plot: ChartPlot, labels: List<AxisLabel>) {
    val dashes = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
    for (label in labels) {
        val y = plot.skyBottom * label.share
        drawLine(SKY_INK.copy(alpha = 0.3f), Offset(plot.left, y), Offset(plot.right, y), strokeWidth = 1f, pathEffect = dashes)
    }
}

/** The wind around the middle: mean wind filled, gusts outlined, scaled to [maxWind] (km/h). */
internal fun DrawScope.drawWind(plot: ChartPlot, rows: List<HourRow>, maxWind: Double) {
    if (rows.isEmpty()) return
    val center = plot.skyBottom * WIND_CENTER
    val reach = plot.skyBottom * WIND_SHARE
    val start = plot.x(rows.first().time)
    val end = plot.x(rows.last().time.plus(HOUR))
    fun halfWidth(kmh: Double?): Float? = kmh?.let { (it / maxWind).toFloat() * reach }
    val meanWind = rows.map { plot.x(it.time) to halfWidth(it.windSpeedKmh) }
    // A gust is the strongest of its hour, so it stands in the middle of it.
    val gusts = rows.map { plot.x(it.time.plus(HALF_HOUR)) to halfWidth(it.windGustsKmh) }
    for (path in violinPaths(reachingEdges(gusts, start, end), center, closed = false)) {
        drawPath(path, HALO, style = Stroke(width = 2.5.dp.toPx()))
        drawPath(path, WIND_COLOR, style = Stroke(width = 1.dp.toPx()))
    }
    for (path in violinPaths(reachingEdges(meanWind, start, end), center)) {
        drawPath(path, WIND_COLOR.copy(alpha = WIND_FILL_ALPHA))
    }
}

/** Every six hours a faint line, at midnight a stronger one. */
internal fun DrawScope.drawHourLines(plot: ChartPlot, zone: ZoneId) {
    for (hour in hourMarks(plot.windowStart, plot.windowEnd, zone)) {
        if (hour.hour % 6 != 0) continue
        val midnight = hour.hour == 0
        val x = plot.x(hour.toInstant())
        drawLine(
            SKY_INK.copy(alpha = if (midnight) 0.45f else 0.15f),
            Offset(x, 0f), Offset(x, plot.skyBottom),
            strokeWidth = if (midnight) 1.5f else 1f,
        )
    }
}

internal fun DrawScope.drawSelectedHour(plot: ChartPlot, row: HourRow) {
    val start = plot.x(row.time)
    val end = plot.x(row.time.plus(HOUR))
    drawRect(SKY_INK.copy(alpha = SELECTED_HOUR_ALPHA), Offset(start, 0f), Size(end - start, plot.skyBottom))
    // Edges on a halo, so the hour also stands out where the sky is bright.
    for (x in listOf(start, end)) {
        drawLine(HALO, Offset(x, 0f), Offset(x, plot.skyBottom), strokeWidth = 2.5.dp.toPx())
        drawLine(SKY_INK.copy(alpha = 0.8f), Offset(x, 0f), Offset(x, plot.skyBottom), strokeWidth = 1.dp.toPx())
    }
}

internal fun DrawScope.drawTemperatures(plot: ChartPlot, rows: List<HourRow>) {
    temperatureLine(plot, rows.map { it.time to it.apparentTemperatureC }, APPARENT_COLOR, dashed = true)
    temperatureLine(plot, rows.map { it.time to it.temperatureC }, AIR_COLOR, dashed = false)
}

internal fun DrawScope.drawNow(plot: ChartPlot, now: Instant) {
    val x = plot.x(now)
    drawLine(HALO, Offset(x, 0f), Offset(x, plot.skyBottom), strokeWidth = 4.dp.toPx())
    drawLine(SKY_INK, Offset(x, 0f), Offset(x, plot.skyBottom), strokeWidth = 2.dp.toPx())
}

/** Dots on the temperature lines at the selected hour. */
internal fun DrawScope.drawSelectedTemperatures(plot: ChartPlot, row: HourRow) {
    for ((value, color) in listOf(row.apparentTemperatureC to APPARENT_COLOR, row.temperatureC to AIR_COLOR)) {
        if (value == null) continue
        val point = Offset(plot.x(row.time), plot.y(value))
        drawCircle(HALO, SELECTED_POINT.toPx() + 1.5.dp.toPx(), point)
        drawCircle(color, SELECTED_POINT.toPx(), point)
    }
}

internal fun DrawScope.drawRightAxis(plot: ChartPlot, labels: List<AxisLabel>, color: Color) {
    val tickEnd = plot.right + RIGHT_TICK.toPx()
    for (label in labels) {
        val y = plot.skyBottom * label.share
        drawLine(color, Offset(plot.right, y), Offset(tickEnd, y), strokeWidth = 1.5f)
        drawText(label.layout, topLeft = Offset(tickEnd + 2.dp.toPx(), y - label.layout.size.height / 2f))
    }
}

/** Temperature labels in the gutter, which stays in place. */
internal fun DrawScope.drawTemperatureLabels(plot: ChartPlot, layout: (String) -> TextLayoutResult) {
    for (celsius in plot.temperatureMarks) {
        val label = layout(formatTemperature(celsius))
        drawText(label, topLeft = Offset(plot.left - label.size.width - 4.dp.toPx(), plot.y(celsius) - label.size.height / 2f))
    }
}

/** Time axis: a tick per hour, longer every three; times every six hours, then the days. */
internal fun DrawScope.drawTimeAxis(
    plot: ChartPlot,
    zone: ZoneId,
    formats: UiFormats,
    tickColor: Color,
    layout: (String) -> TextLayoutResult,
) {
    val hourLabelsTop = plot.skyBottom + AXIS_TICK.toPx() + 1.dp.toPx()
    val dayLabelsTop = hourLabelsTop + AXIS_ROW.toPx()
    clipRect(plot.left, plot.skyBottom, plot.right, size.height) {
        for (hour in hourMarks(plot.windowStart, plot.windowEnd, zone)) {
            val x = plot.x(hour.toInstant())
            val length = if (hour.hour % 3 == 0) AXIS_TICK.toPx() else AXIS_TICK.toPx() / 2f
            drawLine(tickColor, Offset(x, plot.skyBottom), Offset(x, plot.skyBottom + length), strokeWidth = 1.5f)
            if (hour.hour % 6 != 0) continue
            val label = layout(formats.timeOfDay(hour))
            val labelLeft = x - label.size.width / 2f
            if (labelLeft >= plot.left && labelLeft + label.size.width <= plot.right) {
                drawText(label, topLeft = Offset(labelLeft, hourLabelsTop))
            }
        }

        // The day's name in the middle of its visible part, so it follows along while swiping.
        var midnight = plot.windowStart.atZone(zone).toLocalDate().atStartOfDay(zone)
        while (midnight.toInstant().isBefore(plot.windowEnd)) {
            val next = midnight.plusDays(1)
            val x0 = plot.x(maxOf(midnight.toInstant(), plot.windowStart))
            val x1 = plot.x(minOf(next.toInstant(), plot.windowEnd))
            val room = x1 - x0 - 8.dp.toPx()
            val label = listOf(formats.date(midnight), formats.weekday(midnight)).map(layout).firstOrNull { it.size.width <= room }
            if (label != null) {
                val center = ((x0 + x1) / 2f).coerceIn(x0 + label.size.width / 2f, x1 - label.size.width / 2f)
                drawText(label, topLeft = Offset(center - label.size.width / 2f, dayLabelsTop))
            }
            midnight = next
        }
    }
}

/** Where the window lies in the whole forecast, from [start] to [end] (epoch seconds). */
internal fun DrawScope.drawScrollTrack(plot: ChartPlot, start: Double, end: Double, trackColor: Color, thumbColor: Color) {
    val top = size.height - TRACK.toPx()
    val width = plot.right - plot.left
    val span = end - start
    val radius = CornerRadius(TRACK.toPx() / 2f)
    drawRoundRect(trackColor, Offset(plot.left, top), Size(width, TRACK.toPx()), radius)
    val thumbStart = ((plot.from - start) / span * width).toFloat()
    val thumbWidth = (minOf(1.0, WINDOW.seconds / span) * width).toFloat()
    drawRoundRect(thumbColor, Offset(plot.left + thumbStart, top), Size(thumbWidth, TRACK.toPx()), radius)
}

/**
 * The full hours by the clock of [zone] from the one [start] falls into up to [end]. Counted on
 * that clock, since in zones with a half-hour offset they are not the full hours of UTC.
 */
internal fun hourMarks(start: Instant, end: Instant, zone: ZoneId): Sequence<ZonedDateTime> =
    generateSequence(start.atZone(zone).truncatedTo(ChronoUnit.HOURS)) { it.plusHours(1) }.takeWhile { !it.toInstant().isAfter(end) }

/** The sky from [time] for [SKY_SAMPLE], its colors top first. */
internal class SkySample(val time: Instant, val sky: List<Color>)

internal fun skySamples(start: Instant, end: Instant, settings: WidgetSettings): List<SkySample> {
    // The moon's phase hardly changes over the forecast.
    val moonFraction = moonFractionFor(settings, start)
    return generateSequence(start) { it.plus(SKY_SAMPLE) }.takeWhile { it.isBefore(end) }.map { t ->
        SkySample(t, skyColorsAt(t.plus(SKY_SAMPLE.dividedBy(2)), settings, moonFraction).map(::Color).reversed())
    }.toList()
}

/** Clouds of [cover] (0–1): nearly white and see-through when few, dark grey and nearly opaque when overcast. */
internal fun cloudColor(cover: Float): Color =
    lerp(CLOUD_FEW, CLOUD_OVERCAST, cover).copy(alpha = CLOUD_MIN_ALPHA + (CLOUD_MAX_ALPHA - CLOUD_MIN_ALPHA) * cover)

/** A label on the right axis, centered at [share] of the sky's height. */
internal class AxisLabel(val layout: TextLayoutResult, val share: Float)

/**
 * [points] of x and value, held level out to [left] and [right], so a series drawn between its hours
 * spans the whole chart like the hourly bars do.
 */
internal fun reachingEdges(points: List<Pair<Float, Float?>>, left: Float, right: Float): List<Pair<Float, Float?>> {
    if (points.isEmpty()) return points
    val head = if (points.first().first > left) listOf(left to points.first().second) else emptyList()
    val tail = if (points.last().first < right) listOf(right to points.last().second) else emptyList()
    return head + points + tail
}

/**
 * Outlines symmetric around [center]: through [points] of x and half width (null where a value is
 * missing, which breaks the outline), smoothed as a Catmull-Rom spline that never crosses [center].
 * [closed] joins the upper and lower curve at both ends to a shape to fill; otherwise they stay two
 * separate lines.
 */
internal fun violinPaths(points: List<Pair<Float, Float?>>, center: Float, closed: Boolean = true): List<Path> {
    val runs = mutableListOf<MutableList<Offset>>()
    var run: MutableList<Offset>? = null
    for ((x, half) in points) {
        if (half == null) {
            run = null
            continue
        }
        if (run == null) run = mutableListOf<Offset>().also(runs::add)
        run += Offset(x, half)
    }
    return runs.map { pts ->
        Path().apply {
            moveTo(pts.first().x, center - pts.first().y)
            smoothThrough(pts) { center - it }
            if (closed) lineTo(pts.last().x, center + pts.last().y) else moveTo(pts.last().x, center + pts.last().y)
            smoothThrough(pts.asReversed()) { center + it }
            if (closed) close()
        }
    }
}

/** Continues the path from the first of [pts] through the rest, y given by [y] of each half width. */
private fun Path.smoothThrough(pts: List<Offset>, y: (Float) -> Float) {
    for (i in 0 until pts.lastIndex) {
        val p0 = pts[maxOf(i - 1, 0)]
        val p1 = pts[i]
        val p2 = pts[i + 1]
        val p3 = pts[minOf(i + 2, pts.lastIndex)]
        // Control widths kept at zero or more, so the outline never swings across the middle.
        val w1 = maxOf(0f, p1.y + (p2.y - p0.y) / 6f)
        val w2 = maxOf(0f, p2.y - (p3.y - p1.y) / 6f)
        cubicTo(p1.x + (p2.x - p0.x) / 6f, y(w1), p2.x - (p3.x - p1.x) / 6f, y(w2), p2.x, y(p2.y))
    }
}

/** Polyline through the hourly values, broken where a value is missing, on a dark halo so it reads on any sky. */
private fun DrawScope.temperatureLine(
    plot: ChartPlot,
    points: List<Pair<Instant, Double?>>,
    color: Color,
    dashed: Boolean,
) {
    val path = Path()
    var penDown = false
    for ((time, value) in points) {
        if (value == null) {
            penDown = false
            continue
        }
        if (penDown) path.lineTo(plot.x(time), plot.y(value)) else path.moveTo(plot.x(time), plot.y(value))
        penDown = true
    }
    val effect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())) else null
    drawPath(path, HALO, style = Stroke(width = 4.dp.toPx(), pathEffect = effect, cap = StrokeCap.Round))
    drawPath(path, color, style = Stroke(width = 2.dp.toPx(), pathEffect = effect, cap = StrokeCap.Round))
}

internal fun seconds(instant: Instant): Double = instant.epochSecond + instant.nano / 1e9

private val HALF_HOUR: Duration = Duration.ofMinutes(30)

/** The span the chart's width shows. */
internal val WINDOW: Duration = Duration.ofHours(24)

private val RIGHT_TICK = 3.dp
internal val SKY_HEIGHT = 210.dp
internal val AXIS_TICK = 5.dp
internal val AXIS_ROW = 16.dp
internal val TRACK = 3.dp
private val SKY_SAMPLE: Duration = Duration.ofMinutes(5)
private val SELECTED_POINT = 4.dp
private const val SELECTED_HOUR_ALPHA = 0.22f

/** The share of the sky's height a full precipitation bar takes. */
internal const val PRECIPITATION_SHARE = 1f / 3f

/** Where the wind's middle lies, as a share of the sky's height from the top, and how far it reaches either way. */
internal const val WIND_CENTER = 0.5f
internal const val WIND_SHARE = 1f / 6f
internal val WIND_COLOR = Color.White
internal const val WIND_FILL_ALPHA = 0.3f

/** Lines and marks on the sky, light on its dark halo. */
internal val SKY_INK = Color.White
private val HALO = Color.Black.copy(alpha = 0.35f)
internal val AIR_COLOR = Color(SkyPalette.GLOW_GOLD)
internal val APPARENT_COLOR = Color(SkyPalette.HORIZON_GOLD)

/** The share of the sky's height clouds of full cover take. */
internal const val CLOUD_SHARE = 1f / 3f
private val CLOUD_FEW = Color(SkyPalette.CLOUD_WHITE)
private val CLOUD_OVERCAST = Color(SkyPalette.CLOUD_GREY)
private const val CLOUD_MIN_ALPHA = 0.5f
private const val CLOUD_MAX_ALPHA = 0.8f
