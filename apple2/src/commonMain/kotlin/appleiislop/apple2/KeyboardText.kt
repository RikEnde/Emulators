// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

/**
 * Which key code types a character.
 *
 * The Apple II and II Plus keyboards make ASCII `$20-$5A` and, with SHIFT on
 * M, N and P, the codes for `]`, `^` and `@`. They have no lower case, and no
 * keys for `[`, `\` and `_`: lower-case letters are typed as capitals, as if on
 * the real keyboard. The IIe's keyboard makes all of ASCII, lower case too
 * unless CAPS LOCK is down, and has DELETE, TAB and up and down arrows.
 */
object KeyboardText {
    const val RETURN = 0x0D
    const val ESCAPE = 0x1B
    const val LEFT_ARROW = 0x08
    const val RIGHT_ARROW = 0x15

    /** The IIe's other keys. */
    const val UP_ARROW = 0x0B
    const val DOWN_ARROW = 0x0A
    const val TAB = 0x09
    const val DELETE = 0x7F

    /**
     * The key code for [char], or null if the keyboard cannot type it: on the
     * IIe if [iie], where letters stay lower case without [capsLock].
     */
    fun forCharacter(char: Char, iie: Boolean = false, capsLock: Boolean = true): Int? = when (char) {
        '\n', '\r' -> RETURN
        in 'a'..'z' -> if (iie && !capsLock) char.code else char.uppercaseChar().code
        in ' '..'Z', ']', '^' -> char.code
        in ' '..'~' -> if (iie) char.code else null
        else -> null
    }

    fun canType(char: Char, iie: Boolean = false): Boolean = forCharacter(char, iie) != null

    /** CTRL with a letter, or with `@`: codes 0-26. */
    fun control(char: Char): Int? = when (val upper = char.uppercaseChar()) {
        in '@'..'Z' -> upper.code and 0x1F
        else -> null
    }
}
