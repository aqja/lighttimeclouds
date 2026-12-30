package com.umfluten.lighttimeclouds.astro

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Sun events of one solar day, in chronological order. */
enum class SolarEventType {
    SOLAR_MIDNIGHT,
    ASTRONOMICAL_DAWN,
    NAUTICAL_DAWN,
    CIVIL_DAWN,
    SUNRISE,
    SUNRISE_END,
    GOLDEN_HOUR_END,
    SOLAR_NOON,
    GOLDEN_HOUR_START,
    SUNSET_START,
    SUNSET,
    CIVIL_DUSK,
    NAUTICAL_DUSK,
    ASTRONOMICAL_DUSK,
}

/** [instant] is null when the event does not occur that day (polar day/night, white nights). */
data class SolarEvent(val type: SolarEventType, val instant: Instant?)

object SolarDay {

    /**
     * All sun events of the solar day containing [now]: from the most recent solar midnight up to
     * and including the next one (so [SolarEventType.SOLAR_MIDNIGHT] appears first and last).
     * The list therefore switches over at solar midnight, not at civil midnight.
     */
    fun eventsAround(now: Instant, zone: ZoneId, latitude: Double, longitude: Double): List<SolarEvent> {
        fun timesFor(date: LocalDate) =
            SunMoonCalculator.sunTimes(date.atTime(12, 0).atZone(zone).toInstant(), latitude, longitude)

        val date = now.atZone(zone).toLocalDate()
        val times = listOf(date.minusDays(1), date, date.plusDays(1)).map(::timesFor)
            .last { !it.solarMidnight.isAfter(now) }

        return listOf(
            SolarEvent(SolarEventType.SOLAR_MIDNIGHT, times.solarMidnight),
            SolarEvent(SolarEventType.ASTRONOMICAL_DAWN, times.astronomicalDawn),
            SolarEvent(SolarEventType.NAUTICAL_DAWN, times.nauticalDawn),
            SolarEvent(SolarEventType.CIVIL_DAWN, times.civilDawn),
            SolarEvent(SolarEventType.SUNRISE, times.sunrise),
            SolarEvent(SolarEventType.SUNRISE_END, times.sunriseEnd),
            SolarEvent(SolarEventType.GOLDEN_HOUR_END, times.goldenHourEnd),
            SolarEvent(SolarEventType.SOLAR_NOON, times.solarNoon),
            SolarEvent(SolarEventType.GOLDEN_HOUR_START, times.goldenHourStart),
            SolarEvent(SolarEventType.SUNSET_START, times.sunsetStart),
            SolarEvent(SolarEventType.SUNSET, times.sunset),
            SolarEvent(SolarEventType.CIVIL_DUSK, times.civilDusk),
            SolarEvent(SolarEventType.NAUTICAL_DUSK, times.nauticalDusk),
            SolarEvent(SolarEventType.ASTRONOMICAL_DUSK, times.astronomicalDusk),
            SolarEvent(SolarEventType.SOLAR_MIDNIGHT, times.nextSolarMidnight),
        )
    }

    /** Moonrise and moonset on the calendar day [date] in [zone]; null where the day has none. */
    fun moonTimesOn(date: LocalDate, zone: ZoneId, latitude: Double, longitude: Double): SunMoonCalculator.MoonTimes {
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        // With a clock change the day lasts 23 or 25 hours: search 24 from its start and 24 up to its end.
        val searches = listOf(start, end.minus(Duration.ofDays(1))).distinct()
            .map { SunMoonCalculator.moonTimes(it, latitude, longitude) }
        fun within(instants: List<Instant?>) = instants.filterNotNull().filter { !it.isBefore(start) && it.isBefore(end) }.minOrNull()
        return SunMoonCalculator.MoonTimes(within(searches.map { it.rise }), within(searches.map { it.set }))
    }
}
