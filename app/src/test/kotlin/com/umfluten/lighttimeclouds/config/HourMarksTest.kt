package com.umfluten.lighttimeclouds.config

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

class HourMarksTest {

    private fun marks(start: String, hours: Long, zone: String) =
        Instant.parse(start).let { hourMarks(it, it.plus(Duration.ofHours(hours)), ZoneId.of(zone)).toList() }

    @Test
    fun `the marks are full hours on the clock of the place, also with a half-hour offset`() {
        for (zone in listOf("Europe/Berlin", "Asia/Kolkata", "Asia/Kathmandu")) {
            val marks = marks("2026-11-06T10:20:00Z", 24, zone)
            assertEquals(zone, setOf(0), marks.map { it.minute }.toSet())
            assertEquals(zone, (0..23).toSet(), marks.map { it.hour }.toSet())
        }
        assertEquals(LocalTime.of(15, 0), marks("2026-11-06T10:20:00Z", 1, "Asia/Kolkata").first().toLocalTime())
    }

    @Test
    fun `a clock change skips or repeats an hour`() {
        assertEquals(listOf(0, 1, 3, 4), marks("2026-03-28T23:00:00Z", 3, "Europe/Berlin").map { it.hour })
        assertEquals(listOf(0, 1, 2, 2, 3), marks("2026-10-24T22:00:00Z", 4, "Europe/Berlin").map { it.hour })
    }
}
