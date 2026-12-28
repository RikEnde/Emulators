// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/**
 * The Spectrum's 40 keys. [line] is the address line, A8 to A15, that selects a
 * key's half row, counted from 0; [bit] is the bit of port $FE it pulls low.
 */
enum class Key(val line: Int, val bit: Int) {
    CAPS_SHIFT(0, 0), Z(0, 1), X(0, 2), C(0, 3), V(0, 4),
    A(1, 0), S(1, 1), D(1, 2), F(1, 3), G(1, 4),
    Q(2, 0), W(2, 1), E(2, 2), R(2, 3), T(2, 4),
    DIGIT_1(3, 0), DIGIT_2(3, 1), DIGIT_3(3, 2), DIGIT_4(3, 3), DIGIT_5(3, 4),
    DIGIT_0(4, 0), DIGIT_9(4, 1), DIGIT_8(4, 2), DIGIT_7(4, 3), DIGIT_6(4, 4),
    P(5, 0), O(5, 1), I(5, 2), U(5, 3), Y(5, 4),
    ENTER(6, 0), L(6, 1), K(6, 2), J(6, 3), H(6, 4),
    SPACE(7, 0), SYMBOL_SHIFT(7, 1), M(7, 2), N(7, 3), B(7, 4),
    ;

    val isShift: Boolean get() = this == CAPS_SHIFT || this == SYMBOL_SHIFT

    companion object {
        private val letters = ('A'..'Z').map { valueOf(it.toString()) }
        private val digits = (0..9).map { valueOf("DIGIT_$it") }

        /** The key with letter or digit [char] on it, or null. */
        fun of(char: Char): Key? = when (char) {
            in 'A'..'Z' -> letters[char - 'A']
            in 'a'..'z' -> letters[char - 'a']
            in '0'..'9' -> digits[char - '0']
            else -> null
        }
    }
}
