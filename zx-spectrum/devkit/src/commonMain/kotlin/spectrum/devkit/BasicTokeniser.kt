// SPDX-License-Identifier: BSD-3-Clause

package spectrum.devkit

import spectrum.Keywords

/**
 * Turns BASIC in a text file into the program the Spectrum keeps in memory.
 *
 * [Keywords] finds the words, by the same rules as when they are typed in full.
 * A program also has the value of each number behind its digits, in five bytes,
 * so it needn't be worked out every time.
 *
 * A line without a number gets the next multiple of ten or more after the last
 * one. The syntax isn't checked: the Spectrum does that when the line runs.
 */
object BasicTokeniser {
    const val MAX_LINE = 9999

    /** The code that goes between the digits of a number and its value. */
    private const val NUMBER = 0x0E
    private const val ENTER = 0x0D
    private const val QUOTE = '"'.code
    private const val SPACE = ' '.code

    private val REM = code("REM")
    private val BIN = code("BIN")
    private val DEF_FN = code("DEF FN")

    private fun code(word: String) = Keywords.FIRST + Keywords.words.indexOf(word)

    /** A tokenised [program], and the number of its [first] line. */
    class Program(val program: ByteArray, val first: Int)

    /** @throws SourceError for a line that can't be in a program. */
    fun tokenise(source: String): Program {
        val out = ArrayList<Byte>()
        var first = 0
        var last = 0
        for ((index, text) in source.lines().withIndex()) {
            val line = text.trim()
            if (line.isEmpty()) continue
            try {
                val digits = line.takeWhile { it in '0'..'9' }
                val number = if (digits.isEmpty()) last + 10 else digits.toIntOrNull() ?: Int.MAX_VALUE
                require(number in 1..MAX_LINE) { "Line numbers go from 1 to $MAX_LINE" }
                require(number > last) { "Line $number comes after line $last" }
                val body = line.drop(digits.length).trim()
                require(body.isNotEmpty()) { "Line $number is empty" }
                val codes = withValues(Keywords.shorten(Keywords.Line(Characters.codes(body), 0)).codes) + ENTER
                // The number of a line is the only one with its high byte first.
                for (byte in listOf(number shr 8, number, codes.size, codes.size shr 8) + codes) out += byte.toByte()
                if (first == 0) first = number
                last = number
            } catch (e: IllegalArgumentException) {
                throw SourceError(index + 1, e.message ?: "Syntax error")
            }
        }
        if (first == 0) throw SourceError(1, "There is no program")
        return Program(out.toByteArray(), first)
    }

    /** Puts the value behind every number in [line]. */
    private fun withValues(line: List<Int>): List<Int> {
        val out = ArrayList<Int>(line.size + 16)
        var at = 0
        fun isDigit(at: Int) = line.getOrNull(at) in '0'.code..'9'.code
        fun isLetter(at: Int) = line.getOrNull(at).let { it in 'a'.code..'z'.code || it in 'A'.code..'Z'.code }
        fun copyWhile(condition: (Int) -> Boolean) {
            while (at < line.size && condition(at)) out += line[at++]
        }
        while (at < line.size) {
            val code = line[at]
            when {
                code == REM -> copyWhile { true }
                code == QUOTE -> {
                    out += line[at++]
                    copyWhile { line[it] != QUOTE }
                    if (at < line.size) out += line[at++]
                }
                code == BIN -> {
                    out += line[at++]
                    copyWhile { line[it] == SPACE }
                    val start = at
                    copyWhile { line[it] == '0'.code || line[it] == '1'.code }
                    val digits = text(line, start, at)
                    val number = if (digits.isEmpty()) 0 else digits.toIntOrNull(2) ?: Int.MAX_VALUE
                    require(number <= 0xFFFF) { "BIN $digits is too big" }
                    out += NUMBER
                    out += checkNotNull(value(number.toDouble()))
                }
                code == DEF_FN -> {
                    // Behind each parameter is room for its value while the function runs.
                    copyWhile { line[it] != '('.code && line[it] != '='.code }
                    while (at < line.size && line[at] != ')'.code && line[at] != '='.code) {
                        val name = isLetter(at)
                        out += line[at++]
                        if (!name) continue
                        copyWhile { line[it] == '$'.code }
                        out += NUMBER
                        repeat(5) { out += 0 }
                    }
                }
                isLetter(at) -> copyWhile { isLetter(it) || isDigit(it) }
                isDigit(at) || code == '.'.code && isDigit(at + 1) -> {
                    val start = at
                    copyWhile { isDigit(it) }
                    if (line.getOrNull(at) == '.'.code) {
                        out += line[at++]
                        copyWhile { isDigit(it) }
                    }
                    if (line.getOrNull(at) == 'e'.code || line.getOrNull(at) == 'E'.code) {
                        val signed = line.getOrNull(at + 1) == '+'.code || line.getOrNull(at + 1) == '-'.code
                        if (isDigit(if (signed) at + 2 else at + 1)) {
                            repeat(if (signed) 2 else 1) { out += line[at++] }
                            copyWhile { isDigit(it) }
                        }
                    }
                    val digits = text(line, start, at)
                    out += NUMBER
                    out += value(digits.toDouble()) ?: throw IllegalArgumentException("$digits is too big")
                }
                else -> out += line[at++]
            }
        }
        return out
    }

    private fun text(line: List<Int>, start: Int, end: Int) = line.subList(start, end).joinToString("") { it.toChar().toString() }

    /**
     * The five bytes of [number], which isn't negative: 0, 0, a whole number up to
     * 65535 low byte first, and 0; or else an exponent and four bytes of
     * mantissa. The first bit of a mantissa is always 1, so a 0 for the sign
     * takes its place. Null if it is too big.
     */
    internal fun value(number: Double): List<Int>? {
        if (number <= 0xFFFF && number == number.toInt().toDouble()) return listOf(0, 0, number.toInt() and 0xFF, number.toInt() shr 8, 0)
        var mantissa = number
        var exponent = 0x80
        while (mantissa >= 1 && exponent <= 0xFF) {
            mantissa /= 2
            exponent++
        }
        while (mantissa < 0.5 && exponent > 0) {
            mantissa *= 2
            exponent--
        }
        var bits = (mantissa * (1L shl 32) + 0.5).toLong()
        if (bits == 1L shl 32) {
            bits = bits shr 1
            exponent++
        }
        if (exponent > 0xFF) return null
        if (exponent <= 0) return listOf(0, 0, 0, 0, 0)
        return listOf(exponent, (bits shr 24).toInt() and 0x7F) + listOf(16, 8, 0).map { (bits shr it).toInt() and 0xFF }
    }
}
