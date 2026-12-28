// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/**
 * [keys] going down together. If [exact], they are the only ones: a shift the
 * person is holding is let go meanwhile, as on a Mac Shift+2 is `@`, which a
 * Spectrum types with SYMBOL SHIFT instead.
 */
data class KeyStroke(val keys: Set<Key>, val exact: Boolean = true) {
    constructor(vararg keys: Key) : this(keys.toSet())

    companion object {
        /** Both shifts: the next key gives the word above it, or with a shift the one below. */
        val EXTENDED_MODE = KeyStroke(Key.CAPS_SHIFT, Key.SYMBOL_SHIFT)

        /** The symbols in red on the keys, typed with SYMBOL SHIFT. */
        private val symbols = mapOf(
            '!' to '1', '@' to '2', '#' to '3', '$' to '4', '%' to '5',
            '&' to '6', '\'' to '7', '(' to '8', ')' to '9', '_' to '0',
            '<' to 'R', '>' to 'T', ';' to 'O', '"' to 'P', '^' to 'H', '-' to 'J', '+' to 'K', '=' to 'L',
            ':' to 'Z', '£' to 'X', '?' to 'C', '/' to 'V', '*' to 'B', ',' to 'N', '.' to 'M',
        )

        /** The symbols below the keys, typed in extended mode with SYMBOL SHIFT. */
        private val extendedSymbols = mapOf(
            '[' to 'Y', ']' to 'U', '~' to 'A', '|' to 'S', '\\' to 'D', '{' to 'F', '}' to 'G', '©' to 'P',
        )

        /** Every character [forCharacter] knows. */
        val characters: Set<Char> =
            (('a'..'z') + ('A'..'Z') + ('0'..'9') + ' ' + '\n').toSet() + symbols.keys + extendedSymbols.keys

        /**
         * What types [char], one stroke or two after each other; empty if the
         * Spectrum doesn't have it. The ROM turns a letter into a keyword where
         * it expects one: at the start of a line `p` is PRINT.
         */
        fun forCharacter(char: Char): List<KeyStroke> {
            Key.of(char)?.let { return listOf(if (char in 'A'..'Z') KeyStroke(Key.CAPS_SHIFT, it) else KeyStroke(it)) }
            symbols[char]?.let { return listOf(withSymbolShift(it)) }
            extendedSymbols[char]?.let { return listOf(EXTENDED_MODE, withSymbolShift(it)) }
            return when (char) {
                ' ' -> listOf(KeyStroke(Key.SPACE))
                '\n' -> listOf(KeyStroke(Key.ENTER))
                else -> emptyList()
            }
        }

        private fun withSymbolShift(key: Char) = KeyStroke(Key.SYMBOL_SHIFT, Key.of(key)!!)
    }
}
