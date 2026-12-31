package com.umfluten.lighttimeclouds.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The expected strings and points were computed independently (PROJ, the mgrs, openlocationcode and
 * maidenhead packages) or follow the way OsmAnd writes its coordinate formats.
 */
class CoordinateTextTest {

    private fun assertPoint(lat: Double, lon: Double, text: String, tolerance: Double = 2e-4, oIsEast: Boolean? = null) {
        val point = SharedLocation.parse(text, oIsEast)
        assertNotNull("not recognized: $text", point)
        assertEquals("latitude of $text", lat, point!!.latitude, tolerance)
        assertEquals("longitude of $text", lon, point.longitude, tolerance)
    }

    private fun assertRejected(vararg texts: String) =
        texts.forEach { assertNull("accepted: $it", SharedLocation.parse(it)) }

    @Test
    fun `decimal degrees`() {
        listOf(
            "52.52, 13.405", "52.52 13.405", "52.52;13.405", "52.52 / 13.405", "52.52000° N, 13.40500° E",
            "N 52.52 E 13.405", "52.52N 13.405E", "E 13.405, N 52.52", "+52.52, +13.405",
        ).forEach { assertPoint(52.52, 13.405, it) }
        assertPoint(-34.604, -58.382, "34.604° S, 58.382° W")
        assertPoint(-34.604, -58.382, "-34.604, -58.382")
        assertPoint(52.0, 13.0, "52, 13")
    }

    @Test
    fun `decimal commas`() {
        listOf("52,52; 13,405", "52,52 13,405", "52,52, 13,405", "52,52° N, 13,405° E")
            .forEach { assertPoint(52.52, 13.405, it) }
        assertPoint(52.0, 13.0, "52,13")
    }

    @Test
    fun `degrees and minutes`() {
        listOf(
            "52°31.200' N, 13°24.300' E", "52° 31.200′ N 13° 24.300′ E", "N 52° 31.200 E 013° 24.300",
            "52 31.200, 13 24.300", "52 31.200 13 24.300", "52:31.200, 13:24.300", "52 31,200 13 24,300",
        ).forEach { assertPoint(52.52, 13.405, it) }
        assertPoint(-0.18, -78.468, "-0 10.800, -78 28.080")
    }

    @Test
    fun `degrees, minutes and seconds`() {
        listOf(
            "52°31'12.0″ N, 13°24'18.0″ E", "52°31'12\"N 13°24'18\"E", "52°31’12’’ N, 13°24’18’’ E",
            "52 31 12.0, 13 24 18.0", "52 31 12 13 24 18", "52:31:12.0, 13:24:18.0", "\u200e52°31'12.0″ N, 13°24'18.0″ E\u200e",
        ).forEach { assertPoint(52.52, 13.405, it) }
        assertPoint(-35.281, 149.13, "35°16'51.6″ S, 149°07'48.0″ E")
    }

    @Test
    fun `the letter O depends on the language`() {
        assertPoint(52.52, 13.405, "52.52 N, 13.405 O", oIsEast = true)
        assertPoint(38.895, -77.036, "38.895 N, 77.036 O", oIsEast = false)
        assertNull(SharedLocation.parse("52.52 N, 13.405 O"))
    }

    @Test
    fun `UTM`() {
        assertPoint(52.52, 13.405, "33U 391779 5820072")
        assertPoint(52.52, 13.405, "UTM 33 U 391779E 5820072N")
        assertPoint(51.507, -0.128, "30U 699304 5710118")
        assertPoint(35.69, 139.692, "54S 381650 3950354")
        assertPoint(-34.604, -58.382, "21H 373281 6170002")
        assertPoint(-0.18, -78.468, "17M 781839 9980085")
        assertPoint(64.147, -21.943, "27W 454119 7113734")
        assertPoint(38.895, -77.036, "18S 323430 4307095")
    }

    @Test
    fun `UTM with the hemisphere instead of the latitude band`() {
        assertPoint(52.52, 13.405, "33N 391779 5820072")
        assertPoint(-35.281, 149.13, "55S 693714 6093714")
        assertPoint(-34.604, -58.382, "21S 373281 6170002")
    }

    @Test
    fun `MGRS`() {
        assertPoint(52.52, 13.405, "33UUU9177920072")
        assertPoint(52.52, 13.405, "33U UU 91779 20072")
        assertPoint(52.52, 13.405, "33u uu 917 200", tolerance = 1e-3)
        assertPoint(51.507, -0.128, "30UXC9930410118")
        assertPoint(35.69, 139.692, "54SUE8165050354")
        assertPoint(-34.604, -58.382, "21HUB7328170002")
        assertPoint(-35.281, 149.13, "55H FA 93714 93714")
        assertPoint(-0.18, -78.468, "17MQV8183980085")
        assertPoint(64.147, -21.943, "27WVM5411913734")
        assertPoint(38.895, -77.036, "18SUJ2343007095")
    }

    @Test
    fun `Plus Codes`() {
        assertPoint(52.52, 13.405, "9F4MGCC4+22")
        assertPoint(-34.604, -58.382, "48q39jw9+c6")
        assertPoint(35.69, 139.692, "8Q7XMMRR+2R Tokyo")
        assertPoint(52.52, 13.405, "9F4MGC00+", tolerance = 0.03)
    }

    @Test
    fun `short Plus Codes are told apart from nonsense`() {
        assertNull(SharedLocation.parse("GCC4+22 Berlin"))
        assertTrue(SharedLocation.isShortPlusCode("GCC4+22 Berlin"))
        assertFalse(SharedLocation.isShortPlusCode("9F4MGCC4+22"))
        assertFalse(SharedLocation.isShortPlusCode("Berlin"))
    }

    @Test
    fun `Maidenhead locators`() {
        assertPoint(52.52, 13.405, "JO62qm84", tolerance = 3e-3)
        assertPoint(52.52, 13.405, "JO62QM 84", tolerance = 3e-3)
        assertPoint(-34.604, -58.382, "GF05tj", tolerance = 0.05)
        // With the ten characters OsmAnd writes.
        assertPoint(52.52, 13.405, "JO62QM 84OT", tolerance = 2e-4)
    }

    @Test
    fun `Swiss grids`() {
        assertPoint(46.948, 7.447, "600 637.02, 199 657.31")
        assertPoint(46.948, 7.447, "600637 199657")
        assertPoint(46.948, 7.447, "600'637, 199'657")
        assertPoint(46.948, 7.447, "2 600 637.02, 1 199 657.31")
        assertPoint(46.948, 7.447, "2600637 / 1199657")
        assertPoint(46.948, 7.447, "1 199 657, 2 600 637")
    }

    @Test
    fun `not coordinates`() {
        assertRejected(
            "", "Berlin", "52.52", "52.52, 13.405, 35", "91, 13", "52, 181", "52 61, 13 24", "52.5 31, 13 24",
            "52 31, 13", "N 52 S 13", "52 N -13 E", "33U 391779", "33I 391779 5820072", "99U 391779 5820072",
            "33UUU917792007", "9F4MGCC4+2", "JO62", "123456 7890123", "Pariser Platz 1, 10117 Berlin",
        )
    }

    @Test
    fun `half typed and stray input does not fail`() {
        val written = listOf(
            "N 52°31'12.0\" E 13°24'18.0\"", "33U 391779 5820072", "33U UU 91779 20072", "9F4MGCC4+22 Berlin",
            "JO62QM 84OT", "2 600 637.02, 1 199 657.31", "geo:52.521,13.409?q=52.521,13.409(Berlin)",
        )
        written.forEach { text ->
            for (end in 0..text.length) SharedLocation.parse(text.take(end))
            for (start in 0..text.length) SharedLocation.parse(text.drop(start))
        }
        val signs = listOf("°", "'", "\"", ":", ";", ",", "/", "+", "-", ".", "N", "E", "O", "1", " ", "\n")
        signs.forEach { a -> signs.forEach { b -> signs.forEach { c -> SharedLocation.parse(a + b + c, oIsEast = true) } } }
    }

    @Test
    fun `OsmAnd's shared text brings its name`() {
        val location = SharedLocation.parse(
            "Brandenburger Tor\nPariser Platz, Berlin\nLocation: geo:52.51628,13.37771?z=17\n" +
                "https://osmand.net/map?pin=52.51628,13.37771#17/52.51628/13.37771",
        )
        assertEquals("Brandenburger Tor", location!!.name)
        assertEquals(52.51628, location.latitude, 1e-9)

        val unnamed = SharedLocation.parse(
            "Location: geo:52.51628,13.37771?z=17\nhttps://osmand.net/map?pin=52.51628,13.37771#17/52.51628/13.37771",
        )
        assertNull(unnamed!!.name)
    }

    @Test
    fun `coordinates on a line of their own inside a text`() {
        assertPoint(52.52, 13.405, "Treffpunkt\n33U 391779 5820072\nbis gleich")
    }
}
