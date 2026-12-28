// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/**
 * The words of Spectrum BASIC, which are one byte each in a program, and what
 * turns a line with its words spelled out into that.
 */
object Keywords {
    /** The code of the first word, RND; the others follow it. */
    const val FIRST = 0xA5

    /** The words from [FIRST] to $FF, as the ROM has them. */
    val words = listOf(
        "RND", "INKEY$", "PI", "FN", "POINT", "SCREEN$", "ATTR", "AT", "TAB", "VAL$", "CODE", "VAL", "LEN", "SIN",
        "COS", "TAN", "ASN", "ACS", "ATN", "LN", "EXP", "INT", "SQR", "SGN", "ABS", "PEEK", "IN", "USR", "STR$",
        "CHR$", "NOT", "BIN", "OR", "AND", "<=", ">=", "<>", "LINE", "THEN", "TO", "STEP",
        "DEF FN", "CAT", "FORMAT", "MOVE", "ERASE", "OPEN #", "CLOSE #", "MERGE", "VERIFY", "BEEP", "CIRCLE", "INK",
        "PAPER", "FLASH", "BRIGHT", "INVERSE", "OVER", "OUT", "LPRINT", "LLIST", "STOP", "READ", "DATA", "RESTORE",
        "NEW", "BORDER", "CONTINUE", "DIM", "REM", "FOR", "GO TO", "GO SUB", "INPUT", "LOAD", "LIST", "LET", "PAUSE",
        "NEXT", "POKE", "PRINT", "PLOT", "RUN", "SAVE", "RANDOMIZE", "IF", "CLS", "DRAW", "CLEAR", "RETURN", "COPY",
    )

    private val THEN = code("THEN")
    private val REM = code("REM")

    /** Words that start a statement; the ones before them are functions, operators and the like. */
    private val FIRST_COMMAND = code("DEF FN")

    /** These also come later in a statement, as in PRINT INK 2;"red" and SAVE "a" DATA n(). */
    private val ANYWHERE = listOf("INK", "PAPER", "FLASH", "BRIGHT", "INVERSE", "OVER", "DATA").map(::code).toSet()

    /** What can be written for each code; the longest first, so VAL$ is tried before VAL. */
    private val spellings: List<Pair<String, Int>> =
        (words.map { it to code(it) } + listOf("CONT" to code("CONTINUE"), "RAND" to code("RANDOMIZE"), "RANDOMISE" to code("RANDOMIZE")))
            .sortedByDescending { it.first.length }

    private fun code(word: String) = FIRST + words.indexOf(word)

    /** A line of BASIC as the ROM keeps it, without the ENTER at its end, and the place of the cursor in it. */
    class Line(val codes: List<Int>, val cursor: Int)

    /**
     * Makes one code of each word in [line], in capitals or not, except in strings
     * and after REM. The spaces around a word go, as the ROM shows it with spaces.
     * It is never longer than it was, and a line that has been through this stays
     * as it is.
     *
     * A command only counts at the start of a statement, so `list` can be a
     * variable, but one can't be called `to` or `code`.
     */
    fun shorten(line: Line): Line {
        val from = line.codes
        val out = ArrayList<Int>(from.size)
        var cursor = -1
        var at = 0
        // A command can come here: at the start, and after a colon or THEN.
        var statementStart = true
        // A number, string or bracket ended here, so letters that follow it directly are a word: 1TO10.
        var valueEnded = false

        fun copy(count: Int = 1) = repeat(minOf(count, from.size - at)) {
            if (at == line.cursor) cursor = out.size
            out += from[at++]
        }

        fun skipTo(end: Int) {
            if (line.cursor in at until end) cursor = out.size
            at = end
        }

        while (at < from.size && isSpaceOrDigit(from[at])) copy()
        while (at < from.size) {
            val code = from[at]
            val match = match(from, at, statementStart, valueEnded)
            if (match != null) {
                while (out.isNotEmpty() && out.last() == SPACE) out.removeAt(out.size - 1)
                if (cursor > out.size) cursor = out.size
                out += match.code
                skipTo(match.end)
            } else if (code == QUOTE) {
                copy()
                while (at < from.size && from[at] != QUOTE) copy()
            } else if (isDigit(code) || code == '.'.code) {
                copy(numberLength(from, at) - 1)
            } else if (isLetter(code)) {
                while (at + 1 < from.size && isLetterOrDigit(from[at + 1])) copy()
            }
            if (match == null) copy()

            val written = match?.code ?: code
            if (written == REM) {
                if (match != null && at < from.size && from[at] == SPACE) skipTo(at + 1)
                copy(from.size)
            } else if (match != null) {
                while (at < from.size && from[at] == SPACE) skipTo(at + 1)
            }
            if (written != SPACE) statementStart = written == ':'.code || written == THEN
            valueEnded = match == null && (isDigit(code) || code == '.'.code || code == QUOTE || code == ')'.code)
        }
        return Line(out, if (cursor < 0) out.size else cursor)
    }

    private class Match(val code: Int, val end: Int)

    /** The word at [start], if there is one that can come there. */
    private fun match(line: List<Int>, start: Int, statementStart: Boolean, valueEnded: Boolean): Match? {
        for ((spelling, code) in spellings) {
            if (code >= FIRST_COMMAND && !statementStart && code !in ANYWHERE) continue
            var at = start
            val fits = spelling.all { char ->
                // GO TO can be GOTO, and OPEN # can be OPEN#.
                if (char == ' ') {
                    while (at < line.size && line[at] == SPACE) at++
                    true
                } else {
                    at < line.size && upper(line[at++]) == char.code
                }
            }
            if (!fits) continue
            // PRINTER isn't PRINT. GOTO10 is GO TO 10, but LINE1 is a variable.
            val next = line.getOrNull(at)
            val wordEnds = next == null || !spelling.last().isLetter() ||
                !isLetter(next) && (!isDigit(next) || statementStart || valueEnded)
            if (wordEnds) return Match(code, at)
        }
        return null
    }

    /** How long the number at [start] is; 1E5 is one, but in 1TO 5 it is only the 1. */
    private fun numberLength(line: List<Int>, start: Int): Int {
        fun digits(from: Int): Int {
            var at = from
            while (at < line.size && (isDigit(line[at]) || line[at] == '.'.code)) at++
            return at
        }
        val end = digits(start)
        if (end >= line.size || upper(line[end]) != 'E'.code) return end - start
        val sign = line.getOrNull(end + 1)
        val exponent = if (sign == '+'.code || sign == '-'.code) end + 2 else end + 1
        val exponentEnd = digits(exponent)
        return (if (exponentEnd > exponent) exponentEnd else end) - start
    }

    private fun upper(code: Int) = if (code in 'a'.code..'z'.code) code - 0x20 else code
    private fun isLetter(code: Int) = upper(code) in 'A'.code..'Z'.code
    private fun isDigit(code: Int) = code in '0'.code..'9'.code
    private fun isLetterOrDigit(code: Int) = isLetter(code) || isDigit(code)
    private fun isSpaceOrDigit(code: Int) = code == SPACE || isDigit(code)

    private const val SPACE = 0x20
    private const val QUOTE = 0x22
}
