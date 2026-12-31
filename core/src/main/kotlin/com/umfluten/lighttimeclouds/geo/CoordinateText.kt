package com.umfluten.lighttimeclouds.geo

/**
 * A string that is nothing but one pair of coordinates, in the notations map apps copy: decimal
 * degrees, degrees and minutes, degrees, minutes and seconds, UTM, MGRS, Plus Codes, Maidenhead
 * locators and the Swiss grids.
 */
internal object CoordinateText {

    /**
     * The point [text] stands for, or null if it is not one of these notations as a whole.
     * The letter O means east in German ("Ost") but west in Spanish and French ("Oeste", "Ouest");
     * [oIsEast] says which, and with null it is not accepted.
     */
    fun parse(text: String, oIsEast: Boolean? = null): SharedLocation? {
        val clean = normalize(text)
        if (clean.isEmpty() || clean.length > MAX_LENGTH) return null
        val upper = clean.uppercase()
        return plusCode(upper) ?: maidenhead(upper) ?: mgrs(upper) ?: utm(upper) ?: swiss(upper) ?: degrees(upper, oIsEast)
    }

    /** A Plus Code shortened to the part after its area, such as "GCC2+22 Berlin". */
    fun isShortPlusCode(text: String): Boolean = SHORT_PLUS_CODE.matches(normalize(text).uppercase())

    /** One spelling for the look-alike signs, without the invisible direction marks some apps add. */
    private fun normalize(text: String): String = buildString {
        for (char in text) {
            when {
                char.category == CharCategory.FORMAT -> Unit
                char.isWhitespace() || char == '\u00a0' || char == '\u202f' || char == '\u2007' -> append(' ')
                char in "′’‘´`" -> append('\'')
                char in "″”“" -> append('"')
                char in "º˚" -> append('°')
                char == '−' || char == '–' -> append('-')
                else -> append(char)
            }
        }
    }.replace("''", "\"").trim().removeSuffix(".").trim()

    private fun plusCode(text: String): SharedLocation? =
        PLUS_CODE.matchEntire(text)?.let { PlusCode.toPoint(it.groupValues[1]) }

    private fun maidenhead(text: String): SharedLocation? =
        if (MAIDENHEAD.matches(text)) Maidenhead.toPoint(text.replace(" ", "")) else null

    private fun mgrs(text: String): SharedLocation? {
        val (zone, band, column, row, rest) = MGRS.matchEntire(text)?.destructured ?: return null
        val parts = rest.trim().split(' ').filter { it.isNotEmpty() }
        val (easting, northing) = when {
            parts.size == 2 -> parts[0] to parts[1]
            parts.size == 1 && parts[0].length % 2 == 0 -> parts[0].take(parts[0].length / 2) to parts[0].drop(parts[0].length / 2)
            else -> return null
        }
        return Mgrs.toPoint(zone.toInt(), band[0], column[0], row[0], easting, northing)
    }

    private fun utm(text: String): SharedLocation? {
        val (zone, letter, easting, northing) = UTM.matchEntire(text)?.destructured ?: return null
        return Utm.toPoint(zone.toInt(), letter[0], easting.toDouble(), northing.toDouble())
    }

    private fun swiss(text: String): SharedLocation? {
        val (first, second) = SWISS.matchEntire(text)?.destructured ?: return null
        fun number(written: String) = written.replace(" ", "").replace("'", "").toDouble()
        return SwissGrid.toPoint(number(first), number(second))
    }

    /** Two angles of one to three numbers each: degrees, minutes, seconds; latitude first unless N, S, E, W say otherwise. */
    private fun degrees(text: String, oIsEast: Boolean?): SharedLocation? {
        val tokens = TOKEN.findAll(withDecimalPoints(text)).map { it.value }.toList()
        // Anything between the tokens other than spaces means this is something else.
        if (tokens.joinToString("") != withDecimalPoints(text).replace(" ", "")) return null

        val numbers = tokens.filter { it.last().isDigit() }
        val letters = tokens.filter { it.length == 1 && it[0] in "NSEWO" }
        val halves: Pair<List<String>, List<String>> = if (letters.isNotEmpty()) {
            if (letters.size != 2) return null
            // "N 52 E 13" or "52 N 13 E": cut before or after a letter.
            val cut = if (tokens.first() in letters) {
                tokens.indexOfLast { it in letters }
            } else {
                tokens.indexOfFirst { it in letters } + 1
            }
            tokens.take(cut) to tokens.drop(cut)
        } else {
            val separator = listOf(";", ",", "/").firstOrNull { it in tokens }
            if (separator != null) {
                if (tokens.count { it == separator } != 1) return null
                val cut = tokens.indexOf(separator)
                tokens.take(cut) to tokens.drop(cut + 1)
            } else {
                if (numbers.isEmpty() || numbers.size % 2 != 0) return null
                val cut = tokens.indexOf(numbers[numbers.size / 2 - 1]) + 1
                // The signs after the first angle's last number still belong to it.
                val end = tokens.drop(cut).takeWhile { it in SIGNS }.size + cut
                tokens.take(end) to tokens.drop(end)
            }
        }

        val first = angle(halves.first, oIsEast) ?: return null
        val second = angle(halves.second, oIsEast) ?: return null
        if (first.parts != second.parts) return null
        val (latitude, longitude) = when {
            first.axis == null && second.axis == null -> first to second
            first.axis == Axis.LATITUDE && second.axis == Axis.LONGITUDE -> first to second
            first.axis == Axis.LONGITUDE && second.axis == Axis.LATITUDE -> second to first
            else -> return null
        }
        if (latitude.degrees !in -90.0..90.0 || longitude.degrees !in -180.0..180.0) return null
        return SharedLocation(latitude.degrees, longitude.degrees)
    }

    private enum class Axis { LATITUDE, LONGITUDE }

    private class Angle(val degrees: Double, val parts: Int, val axis: Axis?)

    private fun angle(tokens: List<String>, oIsEast: Boolean?): Angle? {
        val numbers = tokens.filter { it.last().isDigit() }
        if (numbers.size !in 1..3) return null
        val letter = tokens.singleOrNull { it.length == 1 && it[0] in "NSEWO" }?.first()
        val east = when (letter) {
            'E' -> true
            'W' -> false
            'O' -> oIsEast ?: return null
            else -> null
        }
        val signed = numbers[0][0] == '+' || numbers[0][0] == '-'
        // Only the first number may carry a sign, and not beside a letter; only the last one decimals.
        if (signed && letter != null) return null
        if (numbers.drop(1).any { it[0] == '+' || it[0] == '-' }) return null
        if (numbers.dropLast(1).any { '.' in it }) return null
        val values = numbers.map { it.trimStart('+', '-').toDouble() }
        if (values.drop(1).any { it >= 60 }) return null

        var degrees = values.foldRight(0.0) { value, smaller -> value + smaller / 60 }
        if (numbers[0][0] == '-' || letter == 'S' || east == false) degrees = -degrees
        val axis = when {
            letter == 'N' || letter == 'S' -> Axis.LATITUDE
            east != null -> Axis.LONGITUDE
            else -> null
        }
        return Angle(degrees, numbers.size, axis)
    }

    /**
     * [text] with decimal commas turned into points. A comma between two digits is a decimal comma
     * if there is no point and something else still separates the two coordinates, so that "52,13"
     * stays a pair.
     */
    private fun withDecimalPoints(text: String): String {
        if ('.' in text || !DECIMAL_COMMA.containsMatchIn(text)) return text
        val separated = ' ' in text || ';' in text
        return if (separated) text.replace(DECIMAL_COMMA, ".") else text
    }

    private const val MAX_LENGTH = 100
    private val SIGNS = listOf("°", "'", "\"", ":")
    private val TOKEN = Regex("""[+-]?\d+(?:\.\d+)?|[NSEWO°'":;,/]""")
    private val DECIMAL_COMMA = Regex("""(?<=\d),(?=\d)""")

    private const val PLUS_DIGITS = "23456789CFGHJMPQRVWX"
    private val PLUS_CODE = Regex("""([${PLUS_DIGITS}0]{8}\+[$PLUS_DIGITS]*)(?:[ ,].*)?""")
    private val SHORT_PLUS_CODE = Regex("""[$PLUS_DIGITS]{4}(?:[$PLUS_DIGITS]{2})?\+[$PLUS_DIGITS]{2,3}(?:[ ,].*)?""")
    private val MAIDENHEAD = Regex("""[A-R]{2} ?\d{2} ?[A-X]{2}(?: ?\d{2}(?: ?[A-X]{2})?)?""")
    private val MGRS = Regex("""(\d{1,2}) ?([C-HJ-NP-X]) ?([A-HJ-NP-Z])([A-HJ-NP-V])((?: ?\d{1,5}){1,2})""")
    private val UTM = Regex(
        """(?:UTM )?(\d{1,2}) ?([C-HJ-NP-X])[ ,;]+(\d{6}(?:\.\d+)?)(?: ?M)?(?: ?E)?[ ,;]+(\d{1,8}(?:\.\d+)?)(?: ?M)?(?: ?N)?""",
    )

    /** A number with or without thousands separators, as the Swiss grids are written: "2 600 000.5" or "600'000". */
    private const val GRID_NUMBER = """(\d{1,3}(?:[ ']\d{3})+(?:\.\d+)?|\d{5,7}(?:\.\d+)?)"""
    private val SWISS = Regex("""$GRID_NUMBER(?: ?[,;/] ?| )$GRID_NUMBER""")
}
