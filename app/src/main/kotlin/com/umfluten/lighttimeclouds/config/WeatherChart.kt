package com.umfluten.lighttimeclouds.config

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.umfluten.lighttimeclouds.R
import com.umfluten.lighttimeclouds.data.WidgetSettings
import com.umfluten.lighttimeclouds.weather.WeatherCondition
import com.umfluten.lighttimeclouds.widget.precipitationColor
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The forecast drawn into the sky it describes: the background is the ring's sky over time, horizon
 * at the bottom. Its height holds three bands: clouds hang from the top and precipitation rises from
 * the horizon, an hour per bar, and between them the wind spreads around the middle as a violin,
 * mean wind filled, gusts outlined. Air and apparent temperature run across it all as two lines.
 * The chart shows [WINDOW] at a time; swiping sideways moves it through the forecast, starting a
 * little before [now], which a line marks. WeatherChartDrawing.kt has the drawing itself.
 * The hour at index [selected] is highlighted; tapping another hands its index to [onSelect].
 * A screen reader gets the chart as a slider over the hours, which says [spokenHour] for the
 * selected one, and the window follows the slider.
 */
@Composable
internal fun WeatherChart(
    rows: List<HourRow>,
    settings: WidgetSettings,
    now: ZonedDateTime,
    formats: UiFormats,
    selected: Int,
    spokenHour: String,
    onSelect: (Int) -> Unit,
) {
    if (rows.isEmpty()) return
    val start = rows.first().time
    val end = rows.last().time.plus(HOUR)
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val thumbColor = MaterialTheme.colorScheme.primary

    val temperatures = rows.flatMap { listOfNotNull(it.temperatureC, it.apparentTemperatureC) }
    val (tMid, tStep) = temperatureScale(temperatures)
    // An even number of millimeters, so the mark at half the scale is a whole one.
    val maxPrecipitation = 2 * ceil(maxOf(MIN_PRECIPITATION_SCALE_MM, rows.maxOf { it.precipitation.precipitationMm }) / 2)
    val halfPrecipitationLabel = stringResource(R.string.weather_amount, (maxPrecipitation / 2).toInt().toString())
    val halfCoverLabel = stringResource(R.string.percent, 50)
    val winds = rows.flatMap { listOfNotNull(it.windSpeedKmh, it.windGustsKmh) }
    val maxWind = maxOf(MIN_WIND_SCALE_KMH, ceil((winds.maxOrNull() ?: 0.0) / 10.0) * 10.0)
    val windScaleLabel = maxWind.toInt().toString()
    val windUnitLabel = stringResource(R.string.weather_speed_unit)
    val sky = remember(start, end, settings) { skySamples(start, end, settings) }

    // The window's left edge in epoch seconds, kept by time so it survives a new forecast; NaN until
    // the user moves it, and the window starts shortly before now.
    var chosenWindowStart by rememberSaveable(settings.place) { mutableDoubleStateOf(Double.NaN) }
    val firstStart = seconds(start)
    val lastStart = maxOf(firstStart, seconds(end) - WINDOW.seconds)
    val defaultStart = seconds(now.toInstant().truncatedTo(ChronoUnit.HOURS)) - LEAD.seconds
    fun windowStart(): Double =
        (if (chosenWindowStart.isNaN()) defaultStart else chosenWindowStart).coerceIn(firstStart, lastStart)

    val gutter = with(LocalDensity.current) { GUTTER.toPx() }
    val rightGutter = with(LocalDensity.current) { RIGHT_GUTTER.toPx() }
    var plotWidth by remember { mutableFloatStateOf(1f) }
    val scrollState = rememberScrollableState { delta ->
        val perPx = WINDOW.seconds / plotWidth
        val from = windowStart()
        val to = (from - delta * perPx).coerceIn(firstStart, lastStart)
        chosenWindowStart = to
        ((from - to) / perPx).toFloat()
    }
    val currentOnSelect by rememberUpdatedState(onSelect)

    // A slider step or a new choice outside the window brings the window to it.
    LaunchedEffect(selected, rows) {
        val hourStart = seconds(rows[selected].time)
        val from = windowStart()
        if (hourStart < from || hourStart + HOUR.seconds > from + WINDOW.seconds) {
            chosenWindowStart = (hourStart + HOUR.seconds / 2.0 - WINDOW.seconds / 2.0).coerceIn(firstStart, lastStart)
        }
    }
    val sliderLabel = stringResource(R.string.weather_chart_hour)

    Spacer(
        Modifier
            .fillMaxWidth()
            .height(CHART_HEIGHT)
            .padding(horizontal = 16.dp)
            .onSizeChanged { plotWidth = (it.width - gutter - rightGutter).coerceAtLeast(1f) }
            .scrollable(scrollState, Orientation.Horizontal)
            .pointerInput(rows, gutter, rightGutter) {
                detectTapGestures { tap ->
                    val outside = tap.x < gutter || tap.x > size.width - rightGutter || tap.y > SKY_HEIGHT.toPx() + AXIS_TICK.toPx()
                    if (outside) return@detectTapGestures
                    val at = windowStart() + (tap.x - gutter) / plotWidth * WINDOW.seconds
                    currentOnSelect(hourIndexAt(rows, Instant.ofEpochMilli((at * 1000).toLong())))
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = sliderLabel
                stateDescription = spokenHour
                // One step per hour: the steps between the first and the last.
                progressBarRangeInfo = ProgressBarRangeInfo(
                    selected.toFloat(),
                    0f..rows.lastIndex.toFloat(),
                    steps = (rows.size - 2).coerceAtLeast(0),
                )
                setProgress { target ->
                    currentOnSelect(target.roundToInt().coerceIn(rows.indices))
                    true
                }
            }
            .drawWithCache {
                val skyBottom = SKY_HEIGHT.toPx()
                // Vertical gradients do not depend on x, so each sample's brushes serve wherever it is drawn.
                val skyBrushes = sky.map { Brush.verticalGradient(it.sky, 0f, skyBottom) }
                // Right axis, a mark every sixth of the sky: half cloud cover, the wind's scale on either
                // side of the middle with its unit there, half the precipitation scale.
                fun label(text: String) = measurer.measure(text, labelStyle)
                val rightLabels = listOf(
                    AxisLabel(label(halfCoverLabel), CLOUD_SHARE / 2f),
                    AxisLabel(label(windScaleLabel), WIND_CENTER - WIND_SHARE),
                    AxisLabel(label(windUnitLabel), WIND_CENTER),
                    AxisLabel(label(windScaleLabel), WIND_CENTER + WIND_SHARE),
                    AxisLabel(label(halfPrecipitationLabel), 1f - PRECIPITATION_SHARE / 2f),
                )
                onDrawBehind {
                    val plot = ChartPlot(gutter, size.width - rightGutter, skyBottom, windowStart(), tMid, tStep)
                    clipRect(plot.left, 0f, plot.right, skyBottom) {
                        drawSky(plot, sky, skyBrushes)
                        drawClouds(plot, rows)
                        drawPrecipitation(plot, rows, maxPrecipitation)
                        drawScaleLines(plot, rightLabels)
                        drawWind(plot, rows, maxWind)
                        drawHourLines(plot, now.zone)
                        drawSelectedHour(plot, rows[selected])
                        drawTemperatures(plot, rows)
                        drawNow(plot, now.toInstant())
                        drawSelectedTemperatures(plot, rows[selected])
                    }
                    drawRightAxis(plot, rightLabels, gridColor)
                    drawTemperatureLabels(plot, ::label)
                    drawTimeAxis(plot, now.zone, formats, gridColor, ::label)
                    drawScrollTrack(plot, firstStart, seconds(end), trackColor, thumbColor)
                }
            },
    )

    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LegendItem(stringResource(R.string.weather_column_air), labelStyle) { drawLegendLine(AIR_COLOR, dashed = false) }
        LegendItem(stringResource(R.string.weather_column_apparent), labelStyle) { drawLegendLine(APPARENT_COLOR, dashed = true) }
        LegendItem(stringResource(R.string.weather_column_clouds), labelStyle) {
            drawRect(cloudColor(0.8f), size = Size(size.width, size.height * 2f / 3f))
        }
        LegendItem(stringResource(R.string.weather_column_precipitation), labelStyle) {
            drawRect(Color(precipitationColor(TYPICAL_RAIN)), topLeft = Offset(0f, size.height / 3f))
        }
        LegendItem(stringResource(R.string.weather_column_wind), labelStyle) {
            val half = size.height / 2f
            val swatch = listOf(0f to half * 0.3f, size.width / 2f to half * 0.8f, size.width to half * 0.3f)
            for (path in violinPaths(swatch, half)) drawPath(path, WIND_COLOR.copy(alpha = WIND_FILL_ALPHA))
            for (path in violinPaths(swatch.map { (x, w) -> x to w + 1.dp.toPx() }, half, closed = false)) {
                drawPath(path, WIND_COLOR, style = Stroke(width = 1.dp.toPx()))
            }
        }
        LegendItem(stringResource(R.string.weather_legend_now), labelStyle) { drawLegendLine(SKY_INK, dashed = false, vertical = true) }
    }
}

/** The index of the hour in [rows] that [instant] falls into, the last one before it if [rows] has a gap there. */
internal fun hourIndexAt(rows: List<HourRow>, instant: Instant): Int =
    rows.indexOfLast { !it.time.isAfter(instant) }.coerceAtLeast(0)

private fun DrawScope.drawLegendLine(color: Color, dashed: Boolean, vertical: Boolean = false) {
    val effect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())) else null
    if (vertical) {
        drawLine(color, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), strokeWidth = 2.dp.toPx())
    } else {
        drawLine(color, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 2.dp.toPx(), pathEffect = effect)
    }
}

/** A legend entry, its [swatch] on a patch of evening sky, as it shows in the chart. */
@Composable
private fun LegendItem(label: String, style: TextStyle, swatch: DrawScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(width = 16.dp, height = 10.dp)) {
            drawRect(LEGEND_SKY)
            swatch()
        }
        Text(label, style = style)
    }
}

/**
 * The temperature axis for [values] as its middle label and the step to the ones above and below,
 * which lie a third of the sky's height apart: the first of [temperatureSteps] that keeps the values
 * [TEMPERATURE_MARGIN] clear of the sky's edges.
 */
internal fun temperatureScale(values: List<Double>): Pair<Double, Double> {
    if (values.isEmpty()) return 5.0 to 5.0
    val low = values.min()
    val high = values.max()
    // The sky is three steps high, the middle label halfway up.
    val reach = 1.5 - 3 * (TEMPERATURE_MARGIN / SKY_HEIGHT)
    return temperatureSteps()
        .map { (step, grid) -> ((low + high) / 2 / grid).roundToInt() * grid to step }
        .first { (middle, step) -> maxOf(high - middle, middle - low) <= reach * step }
}

/**
 * Steps between the temperature labels, each with what the middle label is a multiple of, so that
 * the labels stay easy to read: even numbers or multiples of five.
 */
private fun temperatureSteps(): Sequence<Pair<Double, Double>> =
    sequenceOf(4.0 to 2.0, 5.0 to 5.0, 6.0 to 2.0, 8.0 to 2.0) + generateSequence(10.0) { it + 5.0 }.map { it to 5.0 }

/** How long before the current hour the window starts at first. */
private val LEAD: Duration = Duration.ofHours(2)

private val GUTTER = 36.dp
private val RIGHT_GUTTER = 36.dp
private val TEMPERATURE_MARGIN = 6.dp
private val CHART_HEIGHT = SKY_HEIGHT + AXIS_TICK + 1.dp + AXIS_ROW * 2 + 6.dp + TRACK

/** The wind's scale spans at least this much, so a breeze does not look like a gale. */
private const val MIN_WIND_SCALE_KMH = 40.0

/** The precipitation bars span at least this much, so a drizzle does not fill the panel. */
private const val MIN_PRECIPITATION_SCALE_MM = 2.0

private val LEGEND_SKY = Color(0xFF34507A)
private val TYPICAL_RAIN = WeatherCondition(0.0, 1.0, 0.0, 80.0)
