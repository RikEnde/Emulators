// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/**
 * What is printed on and around a key of the 48K Spectrum, which is also what
 * its ROM makes of it.
 *
 * @param keyword on a letter: what it gives where the ROM expects a keyword. Above
 *   a digit: what it does with CAPS SHIFT.
 * @param symbol in red on the key: with SYMBOL SHIFT.
 * @param above in green above a letter: in extended mode. Above a digit: the
 *   colour it gives in extended mode.
 * @param below in red below the key: in extended mode with SYMBOL SHIFT.
 */
class KeyLegend(val key: Key, val keyword: String, val symbol: String, val above: String, val below: String) {
    /** The letter or digit itself, or the word on one of the four other keys. */
    val main: String = key.name.removePrefix("DIGIT_").replace('_', ' ')

    companion object {
        /** The four rows of ten keys, as they are on the keyboard. */
        val rows: List<List<KeyLegend>> = listOf(
            listOf(
                KeyLegend(Key.DIGIT_1, "EDIT", "!", "BLUE", "DEF FN"),
                KeyLegend(Key.DIGIT_2, "CAPS LOCK", "@", "RED", "FN"),
                KeyLegend(Key.DIGIT_3, "TRUE VIDEO", "#", "MAGENTA", "LINE"),
                KeyLegend(Key.DIGIT_4, "INV. VIDEO", "$", "GREEN", "OPEN #"),
                KeyLegend(Key.DIGIT_5, "←", "%", "CYAN", "CLOSE #"),
                KeyLegend(Key.DIGIT_6, "↓", "&", "YELLOW", "MOVE"),
                KeyLegend(Key.DIGIT_7, "↑", "'", "WHITE", "ERASE"),
                KeyLegend(Key.DIGIT_8, "→", "(", "", "POINT"),
                KeyLegend(Key.DIGIT_9, "GRAPHICS", ")", "", "CAT"),
                KeyLegend(Key.DIGIT_0, "DELETE", "_", "BLACK", "FORMAT"),
            ),
            listOf(
                KeyLegend(Key.Q, "PLOT", "<=", "SIN", "ASN"),
                KeyLegend(Key.W, "DRAW", "<>", "COS", "ACS"),
                KeyLegend(Key.E, "REM", ">=", "TAN", "ATN"),
                KeyLegend(Key.R, "RUN", "<", "INT", "VERIFY"),
                KeyLegend(Key.T, "RAND", ">", "RND", "MERGE"),
                KeyLegend(Key.Y, "RETURN", "AND", "STR$", "["),
                KeyLegend(Key.U, "IF", "OR", "CHR$", "]"),
                KeyLegend(Key.I, "INPUT", "AT", "CODE", "IN"),
                KeyLegend(Key.O, "POKE", ";", "PEEK", "OUT"),
                KeyLegend(Key.P, "PRINT", "\"", "TAB", "©"),
            ),
            listOf(
                KeyLegend(Key.A, "NEW", "STOP", "READ", "~"),
                KeyLegend(Key.S, "SAVE", "NOT", "RESTORE", "|"),
                KeyLegend(Key.D, "DIM", "STEP", "DATA", "\\"),
                KeyLegend(Key.F, "FOR", "TO", "SGN", "{"),
                KeyLegend(Key.G, "GO TO", "THEN", "ABS", "}"),
                KeyLegend(Key.H, "GO SUB", "↑", "SQR", "CIRCLE"),
                KeyLegend(Key.J, "LOAD", "-", "VAL", "VAL$"),
                KeyLegend(Key.K, "LIST", "+", "LEN", "SCREEN$"),
                KeyLegend(Key.L, "LET", "=", "USR", "ATTR"),
                KeyLegend(Key.ENTER, "", "", "", ""),
            ),
            listOf(
                KeyLegend(Key.CAPS_SHIFT, "", "", "", ""),
                KeyLegend(Key.Z, "COPY", ":", "LN", "BEEP"),
                KeyLegend(Key.X, "CLEAR", "£", "EXP", "INK"),
                KeyLegend(Key.C, "CONT", "?", "LPRINT", "PAPER"),
                KeyLegend(Key.V, "CLS", "/", "LLIST", "FLASH"),
                KeyLegend(Key.B, "BORDER", "*", "BIN", "BRIGHT"),
                KeyLegend(Key.N, "NEXT", ",", "INKEY$", "OVER"),
                KeyLegend(Key.M, "PAUSE", ".", "PI", "INVERSE"),
                KeyLegend(Key.SYMBOL_SHIFT, "", "", "", ""),
                KeyLegend(Key.SPACE, "BREAK", "", "", ""),
            ),
        )
    }
}
