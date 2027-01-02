package com.umfluten.lighttimeclouds.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import androidx.core.graphics.createBitmap
import com.umfluten.lighttimeclouds.data.DisplayMode
import com.umfluten.lighttimeclouds.data.MoonStyle
import com.umfluten.lighttimeclouds.data.TemperaturePosition
import com.umfluten.lighttimeclouds.data.WidgetSettings
import com.umfluten.lighttimeclouds.weather.TemperatureKind
import com.umfluten.lighttimeclouds.weather.WeatherForecast
import java.time.Instant
import java.time.ZonedDateTime

/** Renders the whole clock face (rings, sun marks, ticks, moon, hands) into a square [Bitmap]. */
object ClockFaceRenderer {

    /**
     * Draws the clock for [now], which defaults to the current time in the time zone of the widget's
     * place. With [WidgetSettings.showWeather] the dial makes room for the weather ring (and the
     * hourly temperatures, if enabled), which show [weather] where it covers the shown time span
     * (nothing while there is no forecast yet). With [WidgetSettings.showNextAlarm], [nextAlarm] is
     * marked if it falls into the shown time span. [dark] says the widget sits on a dark background,
     * per [WidgetSettings.colorMode].
     */
    fun render(
        context: Context,
        sizePx: Int,
        settings: WidgetSettings,
        weather: WeatherForecast? = null,
        now: ZonedDateTime = ZonedDateTime.now(settings.place.zone),
        nextAlarm: Instant? = null,
        dark: Boolean = chromeIsDark(context, settings.colorMode),
    ): Bitmap {
        val size = sizePx.coerceAtLeast(1)
        val bitmap = createBitmap(size, size)
        val temperatureKind = temperatureKindFor(settings)
        val temperaturesOutside = outsideTemperatureKind(settings) != null
        val radius = dialRadius(size, settings)
        val layout = when {
            temperatureKind != null && !temperaturesOutside -> LAYOUT_TEMPERATURE
            settings.showWeather -> LAYOUT_WEATHER
            else -> LAYOUT_PLAIN
        }
        fun dialOn(canvas: Canvas) = Dial(
            context, canvas, cx = size / 2f, cy = size / 2f, radius, ringBandsFor(settings), layout, settings, now,
            dark, chromeColor(context, dark),
        )
        val canvas = Canvas(bitmap)
        if (settings.backgroundOpacity > 0) {
            // Under everything, out to the outside temperatures if there are any.
            val backgroundRadius = if (temperaturesOutside) size / 2f else radius
            canvas.drawCircle(size / 2f, size / 2f, backgroundRadius, backgroundPaint(context, dark, settings.backgroundOpacity))
        }

        with(dialOn(canvas)) {
            withRingEndFade {
                drawDayNightRing()
                if (settings.showSolarMarks || settings.showSunriseSunsetMarks) drawSolarMarks()
                drawSkyPathsInRing()
            }
            if (settings.showSunInRing || settings.showMoonInRing) drawSkyBodies()
            if (settings.showWeather && weather != null) drawWeatherRing(weather)
        }
        // Ticks, numerals, temperatures, moon and hands go onto a layer of their own, to lay a halo under them.
        val chrome = createBitmap(size, size)
        with(dialOn(Canvas(chrome))) {
            drawTicksAndNumerals()
            if (settings.showNextAlarm && nextAlarm != null) drawAlarmTick(nextAlarm)
            if (temperatureKind != null && weather != null) {
                drawTemperatures(
                    weather,
                    temperatureKind,
                    placement = if (temperaturesOutside) {
                        val fullRadius = fullDialRadius(size)
                        TemperaturePlacement.Outside(radius + fullRadius * OUTSIDE_TEMPERATURE_GAP, fullRadius * OUTSIDE_TEMPERATURE_SIZE)
                    } else {
                        TemperaturePlacement.Between(radius * layout.temperatureRadius, radius * layout.temperatureSize)
                    },
                )
            }
            if (settings.showMoon) drawMoon()
            drawHands()
            drawCenterPin()
        }
        canvas.drawWithHalo(chrome, dark, blur = radius * HALO_BLUR)
        chrome.recycle()
        return bitmap
    }
}

/**
 * Draws [layer] on a soft halo in the opposite tone, the blurred outline of what it shows: as
 * launchers shade their labels, so numerals, ticks and hands also read where the wallpaper behind
 * them is as light as they are ([dark] background, light chrome) or as dark (the other way round).
 */
private fun Canvas.drawWithHalo(layer: Bitmap, dark: Boolean, blur: Float) {
    val offset = IntArray(2)
    val halo = layer.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) }, offset)
    val haloPaint = Paint().apply { color = if (dark) HALO_ON_DARK else HALO_ON_LIGHT }
    // Blurred, a thin stroke keeps little of its opacity; drawn again, the halo gains it back.
    repeat(HALO_PASSES) { drawBitmap(halo, offset[0].toFloat(), offset[1].toFloat(), haloPaint) }
    halo.recycle()
    drawBitmap(layer, 0f, 0f, null)
}

/**
 * The round area behind the dial at [opacity] percent: dark under the light chrome on a [dark]
 * background, light under the dark chrome; from Android 12 on in the wallpaper's neutral tones,
 * like the system's own surfaces.
 */
private fun backgroundPaint(context: Context, dark: Boolean, opacity: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getColor(if (dark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_50)
    } else if (dark) {
        Color.rgb(28, 28, 32)
    } else {
        Color.rgb(242, 242, 245)
    }
    alpha = opacity * 255 / WidgetSettings.MAX_BACKGROUND_OPACITY
}

/** Blur radius of the halo, as a fraction of the dial radius. */
private const val HALO_BLUR = 0.02f

/** How often the halo is drawn over itself. */
private const val HALO_PASSES = 3

/** Halo under the light chrome on a dark background, and under the dark chrome on a light one. */
private val HALO_ON_DARK = Color.argb(200, 0, 0, 0)
private val HALO_ON_LIGHT = Color.argb(220, 255, 255, 255)

/** Radius (px) of a dial filling a clock [size] px wide. */
private fun fullDialRadius(size: Int): Float = size / 2f * 0.96f

/** The temperature on the scale around the rings; null if there is none there. */
private fun outsideTemperatureKind(settings: WidgetSettings): TemperatureKind? =
    temperatureKindFor(settings)?.takeIf { settings.temperaturePosition == TemperaturePosition.OUTSIDE }

/** Radius (px) of the dial on a clock [size] px wide; everything but an outside temperature scale is drawn within it. */
internal fun dialRadius(size: Int, settings: WidgetSettings): Float {
    val fullRadius = fullDialRadius(size)
    val kind = outsideTemperatureKind(settings) ?: return fullRadius
    val paint = temperaturePaint(fullRadius * OUTSIDE_TEMPERATURE_SIZE, kind)
    val gap = fullRadius * OUTSIDE_TEMPERATURE_GAP
    return size / 2f - gap - 2f * TEMPERATURE_ANGLES.maxOf { labelExtent(paint, OUTSIDE_TEMPERATURE_WIDEST, it) }
}

private fun Dial.drawTicksAndNumerals() {
    val tickPaint = hourTickPaint(chromeColor)
    val textPaint = numeralPaint(chromeColor)
    val tickOuter = radius * layout.tickOuter
    val tickInner = radius * layout.hourTickInner
    val numeralRadius = radius * layout.numeralRadius
    val bounds = Rect()

    val labels: List<Pair<Double, String>> = when (settings.displayMode) {
        DisplayMode.TWELVE_HOUR -> (1..12).map { h -> (h * 30.0) to h.toString() }
        DisplayMode.TWENTY_FOUR_HOUR -> (0 until 24 step 2).map { h -> (h * 15.0) to h.toString() }
    }

    for ((angleDeg, label) in labels) {
        drawRadialLine(angleDeg, tickInner, tickOuter, tickPaint)
        textPaint.getTextBounds(label, 0, label.length, bounds)
        val (x, y) = pointOnDial(numeralRadius, angleDeg)
        canvas.drawText(label, x, y + bounds.height() / 2f, textPaint)
    }

    if (settings.showMinuteTicks) {
        drawMinuteTicks()
    }
    if (settings.showOddHourTicks && settings.displayMode == DisplayMode.TWENTY_FOUR_HOUR) {
        drawOddHourTicks()
    }
}

/**
 * Ticks at the odd hours of the 24-hour dial, between the numbered even ones: as long as an hour
 * tick and as thin as a minute tick, so they mark the hour without competing with the numbered
 * ones. The minute ticks lie 3° to either side.
 */
private fun Dial.drawOddHourTicks() {
    val paint = thinTickPaint()
    val outer = radius * layout.tickOuter
    val inner = radius * layout.hourTickInner
    for (hour in 1 until 24 step 2) drawRadialLine(hour * 15.0, inner, outer, paint)
}

private fun Dial.numeralPaint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color
    textSize = radius * layout.numeralSize
    textAlign = Paint.Align.CENTER
}

/**
 * How close to the center (px) the numerals reach at [angleDeg], taking each as wide as two
 * digits; something reaching only up to here stays clear of them.
 */
internal fun Dial.numeralsInnerEdge(angleDeg: Double): Float =
    radius * layout.numeralRadius - labelExtent(numeralPaint(Color.BLACK), "00", angleDeg)

/** Signal red, clearly apart from the chrome on light and dark backgrounds; the same as the highest rain warning. */
private const val ALARM_COLOR = SkyPalette.SIGNAL_RED

/** Stroke of the hour ticks; the alarm tick uses the same, only in [ALARM_COLOR]. */
private fun Dial.hourTickPaint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color
    strokeWidth = radius * 0.02f
    strokeCap = Paint.Cap.ROUND
}

/** A tick identical to an hour tick except for its red color, at [alarm] if it lies in the shown time span. */
private fun Dial.drawAlarmTick(alarm: Instant) {
    val angle = visibleAngleFor(alarm, settings, now) ?: return
    drawRadialLine(angle, radius * layout.hourTickInner, radius * layout.tickOuter, hourTickPaint(ALARM_COLOR))
}

/** Stroke of the minute ticks and the odd-hour ticks of the 24-hour dial. */
private fun Dial.thinTickPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = chromeColor
    strokeWidth = radius * 0.01f
    strokeCap = Paint.Cap.ROUND
}

/** 60 short ticks for the minute hand; every fifth is skipped since hour ticks (both modes) sit on multiples of 30°. */
private fun Dial.drawMinuteTicks() {
    val paint = thinTickPaint()
    val outer = radius * layout.tickOuter
    val inner = radius * layout.minuteTickInner
    for (minute in 0 until 60) {
        if (minute % 5 == 0) continue
        drawScreenRadialLine(minute * 6.0, inner, outer, paint)
    }
}

private fun Dial.drawHands() {
    val handTime = now.withSecond(0)
    val hourAngle = dialAngle(handTime, settings.displayMode)
    val minuteAngle = now.minute * 6.0

    val hourPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = chromeColor
        strokeWidth = radius * 0.035f
        strokeCap = Paint.Cap.ROUND
    }
    val minutePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = chromeColor
        strokeWidth = radius * 0.022f
        strokeCap = Paint.Cap.ROUND
    }

    drawRadialLine(hourAngle, 0f, radius * layout.hourHand, hourPaint)
    if (settings.showMoon && settings.moonStyle == MoonStyle.ON_HOUR_HAND) {
        drawMoonOnHourHand(handTime)
    }
    drawScreenRadialLine(minuteAngle, 0f, radius * layout.minuteHand, minutePaint)
}

private fun Dial.drawCenterPin() {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = chromeColor; style = Paint.Style.FILL }
    canvas.drawCircle(cx, cy, radius * 0.03f, paint)
}
