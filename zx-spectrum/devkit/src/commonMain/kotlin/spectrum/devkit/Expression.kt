// SPDX-License-Identifier: BSD-3-Clause

package spectrum.devkit

/**
 * Works out an expression in an assembler operand: `table+2*count`, `<message`,
 * `$5800`, `%1010`, `'A'` or `$+3`. Whole numbers only, of 32 bits.
 *
 * Operators, loosest first: `|`; `^`; `&`; `<<` `>>`; `+` `-`; `*` `/`; then
 * unary `-`, `+` and `~` (not). Numbers are decimal, hex after `$` or `#`, or
 * binary after `%`. `'A'` or `"A"` is the code of a character. `$` on its own is
 * the address of the statement. Brackets group.
 *
 * `<` and `>` at the start take the low and high byte of everything after them.
 *
 * Names come from [lookup], which also gives `$`. One it doesn't know yet, such
 * as a label further on, counts as 0 and is in [unknown].
 */
internal class Expression(private val text: String, private val lookup: (String) -> Int?) {
    private var at = 0

    /** The names that aren't known; with any the value is a guess. */
    val unknown = mutableListOf<String>()

    val value: Int = whole().also {
        skipSpaces()
        if (at < text.length) fail("Unexpected '${text.substring(at)}'")
    }

    private fun whole(): Int = when {
        takes("<") && !text.startsWith("<", at) -> or() and 0xFF
        takes(">") && !text.startsWith(">", at) -> (or() shr 8) and 0xFF
        else -> or()
    }

    private fun or(): Int {
        var value = xor()
        while (takes("|")) value = value or xor()
        return value
    }

    private fun xor(): Int {
        var value = and()
        while (takes("^")) value = value xor and()
        return value
    }

    private fun and(): Int {
        var value = shift()
        while (takes("&")) value = value and shift()
        return value
    }

    private fun shift(): Int {
        var value = sum()
        while (true) {
            value = when {
                takes("<<") -> value shl sum()
                takes(">>") -> value shr sum()
                else -> return value
            }
        }
    }

    private fun sum(): Int {
        var value = product()
        while (true) {
            value = when {
                takes("+") -> value + product()
                takes("-") -> value - product()
                else -> return value
            }
        }
    }

    private fun product(): Int {
        var value = unary()
        while (true) {
            value = when {
                takes("*") -> value * unary()
                takes("/") -> {
                    val by = unary()
                    // A label further on is 0 for now: that isn't a mistake.
                    if (by == 0 && unknown.isEmpty()) fail("Division by zero")
                    if (by == 0) 0 else value / by
                }
                else -> return value
            }
        }
    }

    private fun unary(): Int = when {
        takes("-") -> -unary()
        takes("+") -> unary()
        takes("~") -> unary().inv()
        else -> primary()
    }

    private fun primary(): Int {
        skipSpaces()
        val char = text.getOrNull(at) ?: fail("Missing a number")
        return when {
            char == '(' -> {
                at++
                whole().also { if (!takes(")")) fail("Missing ')'") }
            }
            char == '$' && !isHex(text.getOrNull(at + 1)) -> {
                at++
                lookup("$") ?: fail(NO_ORG)
            }
            char == '$' || char == '#' -> digits(16, "hex", ::isHex)
            char == '%' -> digits(2, "binary") { it == '0' || it == '1' }
            char.isAsciiDigit() -> {
                at--
                digits(10, "decimal") { it?.isAsciiDigit() == true }
            }
            char == '\'' || char == '"' -> {
                val character = text.getOrNull(at + 1)
                if (character == null || text.getOrNull(at + 2) != char) fail("A character is one letter between quotes, as in 'A'")
                at += 3
                Characters.codes(character.toString()).single()
            }
            isNameStart(char) -> {
                val start = at
                while (at < text.length && isNameChar(text[at])) at++
                val name = text.substring(start, at)
                lookup(name) ?: 0.also { unknown += name }
            }
            else -> fail("Unexpected '${text.substring(at)}'")
        }
    }

    /** The digits after the character at [at]. */
    private fun digits(radix: Int, what: String, isDigit: (Char?) -> Boolean): Int {
        val start = ++at
        while (isDigit(text.getOrNull(at))) at++
        val digits = text.substring(start, at)
        if (digits.isEmpty()) fail("Missing $what digits after ${text[start - 1]}")
        if (at < text.length && isNameChar(text[at])) fail("$digits${text[at]} isn't a $what number")
        return digits.toLongOrNull(radix)?.takeIf { it <= 0xFFFFFFFFL }?.toInt() ?: fail("$digits is too big")
    }

    private fun takes(symbol: String): Boolean {
        skipSpaces()
        if (!text.startsWith(symbol, at)) return false
        at += symbol.length
        return true
    }

    private fun skipSpaces() {
        while (at < text.length && text[at].isWhitespace()) at++
    }

    private fun fail(message: String): Nothing = throw IllegalArgumentException(message)

    companion object {
        const val NO_ORG = "Say first where the code goes, as in ORG \$8000"

        private fun Char.isAsciiDigit() = this in '0'..'9'
        private fun isHex(char: Char?) = char != null && (char in '0'..'9' || char.lowercaseChar() in 'a'..'f')
        fun isNameStart(char: Char) = char in 'A'..'Z' || char in 'a'..'z' || char == '_'
        fun isNameChar(char: Char) = isNameStart(char) || char.isAsciiDigit()
    }
}
