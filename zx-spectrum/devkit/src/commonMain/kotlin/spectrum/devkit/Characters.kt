// SPDX-License-Identifier: BSD-3-Clause

package spectrum.devkit

/**
 * The Spectrum's character codes. They are ASCII's, except that it has a pound
 * sign, an arrow up and a copyright sign for `` ` ``, `^` and DEL. From $80 on
 * come the block graphics.
 */
object Characters {
    /** From $80: bit 0 is the top right quarter, then top left, bottom right and bottom left. */
    private const val BLOCKS = "\u00A0▝▘▀▗▐▚▜▖▞▌▛▄▟▙█"

    /** The code of [char], or null if the Spectrum doesn't have it. */
    fun code(char: Char): Int? = when (char) {
        '£', '`' -> 0x60
        '↑' -> 0x5E
        '©' -> 0x7F
        in ' '..'~' -> char.code
        else -> BLOCKS.indexOf(char).takeIf { it >= 0 }?.plus(0x80)
    }

    /**
     * The codes of [text].
     * @throws IllegalArgumentException for a character that the Spectrum doesn't have.
     */
    fun codes(text: String): List<Int> =
        text.map { code(it) ?: throw IllegalArgumentException("The Spectrum has no character '$it'") }
}
