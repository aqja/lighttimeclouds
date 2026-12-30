package com.umfluten.lighttimeclouds.config

import org.junit.Assert.assertEquals
import org.junit.Test

class TemperatureScaleTest {
    @Test
    fun `steps of four, six and eight degrees have even labels`() {
        assertEquals(6.0 to 4.0, temperatureScale(listOf(1.0, 11.0)))
        assertEquals(4.0 to 6.0, temperatureScale(listOf(-3.0, 11.0)))
        assertEquals(22.0 to 6.0, temperatureScale(listOf(14.0, 30.0)))
        assertEquals(20.0 to 8.0, temperatureScale(listOf(10.0, 31.0)))
    }

    @Test
    fun `steps of five and ten degrees have labels in multiples of five`() {
        assertEquals(5.0 to 5.0, temperatureScale(listOf(-2.0, 12.0)))
        assertEquals(10.0 to 10.0, temperatureScale(listOf(-2.0, 24.0)))
    }

    @Test
    fun `a calm range keeps the smallest step`() {
        assertEquals(8.0 to 4.0, temperatureScale(listOf(7.0, 9.0)))
    }

    @Test
    fun `without values the axis runs from zero to ten`() {
        assertEquals(5.0 to 5.0, temperatureScale(emptyList()))
    }
}
