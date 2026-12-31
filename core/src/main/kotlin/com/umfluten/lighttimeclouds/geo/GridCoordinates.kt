package com.umfluten.lighttimeclouds.geo

import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * Universal Transverse Mercator on WGS 84, inverted with Krüger's series (to third order, good to
 * millimeters).
 */
internal object Utm {
    /** Latitude bands of 8° from 80° S northwards; the last one, X, is 12° high. */
    const val BANDS = "CDEFGHJKLMNPQRSTUVWX"

    private const val EQUATORIAL_RADIUS_M = 6_378_137.0
    private const val FLATTENING = 1 / 298.257223563
    private const val SCALE = 0.9996
    private const val FALSE_EASTING_M = 500_000.0
    private const val FALSE_NORTHING_SOUTH_M = 10_000_000.0

    /** How far a point may lie outside its band and still be taken as written, for points on a band's edge. */
    private const val BAND_TOLERANCE_DEG = 0.5

    fun bandSouthEdge(band: Char): Double = -80.0 + 8.0 * BANDS.indexOf(band)

    private fun bandNorthEdge(band: Char): Double = if (band == 'X') 84.0 else bandSouthEdge(band) + 8.0

    /**
     * A point as written with a [letter] after the zone. That is the latitude band (as OsmAnd and
     * MGRS write it), but others write N or S for the hemisphere: where the northing does not lie
     * in the band N or S, the letter is read that way.
     */
    fun toPoint(zone: Int, letter: Char, easting: Double, northing: Double): SharedLocation? {
        if (zone !in 1..60 || letter !in BANDS || easting !in 100_000.0..<900_000.0 || northing !in 0.0..10_000_000.0) return null
        val asBand = toPoint(zone, southern = letter < 'N', easting, northing)
        val inBand = asBand != null &&
            asBand.latitude >= bandSouthEdge(letter) - BAND_TOLERANCE_DEG &&
            asBand.latitude <= bandNorthEdge(letter) + BAND_TOLERANCE_DEG
        return when {
            inBand -> asBand
            letter == 'N' -> asBand
            letter == 'S' -> toPoint(zone, southern = true, easting, northing)
            else -> null
        }
    }

    fun toPoint(zone: Int, southern: Boolean, easting: Double, northing: Double): SharedLocation? {
        val n = FLATTENING / (2 - FLATTENING)
        val radius = EQUATORIAL_RADIUS_M / (1 + n) * (1 + n * n / 4 + n.pow(4) / 64)
        val beta = doubleArrayOf(n / 2 - 2 * n * n / 3 + 37 * n.pow(3) / 96, n * n / 48 + n.pow(3) / 15, 17 * n.pow(3) / 480)
        val delta = doubleArrayOf(2 * n - 2 * n * n / 3 - 2 * n.pow(3), 7 * n * n / 3 - 8 * n.pow(3) / 5, 56 * n.pow(3) / 15)

        val xi = (northing - if (southern) FALSE_NORTHING_SOUTH_M else 0.0) / (SCALE * radius)
        val eta = (easting - FALSE_EASTING_M) / (SCALE * radius)
        var xiPrime = xi
        var etaPrime = eta
        beta.forEachIndexed { index, coefficient ->
            val j = 2.0 * (index + 1)
            xiPrime -= coefficient * sin(j * xi) * cosh(j * eta)
            etaPrime -= coefficient * cos(j * xi) * sinh(j * eta)
        }
        val chi = asin(sin(xiPrime) / cosh(etaPrime))
        var phi = chi
        delta.forEachIndexed { index, coefficient -> phi += coefficient * sin(2.0 * (index + 1) * chi) }

        val centralMeridian = zone * 6 - 183
        val latitude = Math.toDegrees(phi)
        val longitude = centralMeridian + Math.toDegrees(atan(sinh(etaPrime) / cos(xiPrime)))
        if (latitude !in -90.0..90.0) return null
        return SharedLocation(latitude, (longitude + 540.0) % 360.0 - 180.0)
    }
}

/**
 * Military Grid Reference System between 80° S and 84° N: UTM zone, latitude band, two letters
 * naming a 100 km square, then easting and northing within it with up to five digits each. The
 * polar areas, which use another projection, are not covered.
 */
internal object Mgrs {
    private val COLUMNS = listOf("ABCDEFGH", "JKLMNPQR", "STUVWXYZ")
    private const val ROWS = "ABCDEFGHJKLMNPQRSTUV"
    private const val SQUARE_M = 100_000
    private const val ROW_CYCLE_M = 2_000_000

    fun toPoint(zone: Int, band: Char, column: Char, row: Char, eastingDigits: String, northingDigits: String): SharedLocation? {
        if (zone !in 1..60 || band !in Utm.BANDS || eastingDigits.length != northingDigits.length || eastingDigits.length > 5) return null
        val columnIndex = COLUMNS[(zone - 1) % 3].indexOf(column)
        // In even zones the rows start five letters further on.
        val rowIndex = ROWS.indexOf(row).takeIf { it >= 0 }?.let { (it - if (zone % 2 == 0) 5 else 0).mod(ROWS.length) }
        if (columnIndex < 0 || rowIndex == null) return null

        // The digits name a cell of this size; take its middle.
        val cell = SQUARE_M / 10.0.pow(eastingDigits.length)
        fun within(digits: String) = (digits.toLongOrNull() ?: 0L) * cell + if (cell > 1) cell / 2 else 0.0
        val easting = (columnIndex + 1) * SQUARE_M + within(eastingDigits)
        var northing = rowIndex * SQUARE_M + within(northingDigits)

        // Row letters repeat every 2000 km: take the first repetition that reaches the band.
        val southern = band < 'N'
        val bandSouth = Utm.bandSouthEdge(band)
        repeat(6) {
            val point = Utm.toPoint(zone, southern, easting, northing)
            if (point != null && point.latitude >= bandSouth - 0.5) {
                val height = if (band == 'X') 12.0 else 8.0
                return point.takeIf { it.latitude <= bandSouth + height + 0.5 }
            }
            northing += ROW_CYCLE_M
        }
        return null
    }
}

/**
 * The Swiss grids CH1903 (LV03) and CH1903+ (LV95), converted with swisstopo's approximate
 * formulas, which are good to about a meter.
 */
internal object SwissGrid {
    private val LV95_EAST = 2_480_000.0..2_840_000.0
    private val LV95_NORTH = 1_070_000.0..1_300_000.0
    private val LV03_EAST = 480_000.0..840_000.0
    private val LV03_NORTH = 70_000.0..300_000.0

    /** The point for two numbers in either order, their ranges telling easting and northing and the grid apart. */
    fun toPoint(first: Double, second: Double): SharedLocation? =
        ordered(first, second) ?: ordered(second, first)

    private fun ordered(easting: Double, northing: Double): SharedLocation? {
        val (y, x) = when {
            easting in LV95_EAST && northing in LV95_NORTH -> (easting - 2_600_000) / 1e6 to (northing - 1_200_000) / 1e6
            easting in LV03_EAST && northing in LV03_NORTH -> (easting - 600_000) / 1e6 to (northing - 200_000) / 1e6
            else -> return null
        }
        val longitude = 2.6779094 + 4.728982 * y + 0.791484 * y * x + 0.1306 * y * x * x - 0.0436 * y * y * y
        val latitude = 16.9023892 + 3.238272 * x - 0.270978 * y * y - 0.002528 * x * x - 0.0447 * y * y * x - 0.0140 * x * x * x
        // Both come out in units of 10000 arc seconds.
        return SharedLocation(latitude * 100 / 36, longitude * 100 / 36)
    }
}

/** Open Location Code ("Plus Codes"), full codes only: short ones need a town to make sense of. */
internal object PlusCode {
    private const val DIGITS = "23456789CFGHJMPQRVWX"
    private const val PAIR_LENGTH = 10
    private const val GRID_ROWS = 5
    private const val GRID_COLUMNS = 4

    /** The middle of the area [code] stands for, e.g. "9F4MGCC2+22" or the shorter "9F4MGC00+". */
    fun toPoint(code: String): SharedLocation? {
        val upper = code.uppercase()
        if (upper.indexOf('+') != 8 || upper.length == 10) return null
        val digits = upper.replace("+", "").trimEnd('0')
        if (digits.length < 2 || (digits.length < PAIR_LENGTH && digits.length % 2 != 0)) return null
        val values = digits.map { DIGITS.indexOf(it) }
        // The first pair spans 180° of latitude and 360° of longitude.
        if (values.any { it < 0 } || values[0] > 8 || values[1] > 17) return null

        var latitude = -90.0
        var longitude = -180.0
        var height = 400.0
        var width = 400.0
        values.take(PAIR_LENGTH).chunked(2).forEach { (lat, lon) ->
            height /= 20
            width /= 20
            latitude += lat * height
            longitude += lon * width
        }
        values.drop(PAIR_LENGTH).forEach { value ->
            height /= GRID_ROWS
            width /= GRID_COLUMNS
            latitude += value / GRID_COLUMNS * height
            longitude += value % GRID_COLUMNS * width
        }
        return SharedLocation(latitude + height / 2, longitude + width / 2)
    }
}

/**
 * Maidenhead locators as radio amateurs use them: pairs of letters and digits, each narrowing the
 * cell, longitude before latitude.
 */
internal object Maidenhead {
    /** The middle of the cell [locator] (2 to 5 pairs, without spaces) stands for. */
    fun toPoint(locator: String): SharedLocation? {
        val pairs = locator.uppercase().chunked(2)
        if (pairs.size !in 2..5 || locator.length % 2 != 0) return null
        var longitude = -180.0
        var latitude = -90.0
        var width = 360.0
        var height = 180.0
        pairs.forEachIndexed { index, pair ->
            // Fields A–R, then squares 0–9 and subsquares A–X in turn.
            val (first, cells) = when {
                index == 0 -> 'A' to 18
                index % 2 == 1 -> '0' to 10
                else -> 'A' to 24
            }
            val lon = pair[0] - first
            val lat = pair[1] - first
            if (lon !in 0..<cells || lat !in 0..<cells) return null
            width /= cells
            height /= cells
            longitude += lon * width
            latitude += lat * height
        }
        return SharedLocation(latitude + height / 2, longitude + width / 2)
    }
}
