// SPDX-License-Identifier: BSD-3-Clause

package spectrum.desktop

import spectrum.JoystickMove
import spectrum.Key
import spectrum.KeyStroke
import java.awt.event.KeyEvent

/**
 * Host keyboard to Spectrum keyboard.
 *
 * Letters and digits are themselves, and a symbol types that symbol wherever the
 * Spectrum keeps it. Shift is CAPS SHIFT and Ctrl is SYMBOL SHIFT, for the words
 * on the keys. The keys a Spectrum makes with CAPS SHIFT and a digit are on F1 to
 * F10, which are CAPS SHIFT with 1 to 0; the arrows and Backspace work too.
 */
object KeyMapping {
    /** The Spectrum shift [keyCode] stands for, or null. */
    fun shift(keyCode: Int): Key? = when (keyCode) {
        KeyEvent.VK_SHIFT -> Key.CAPS_SHIFT
        KeyEvent.VK_CONTROL -> Key.SYMBOL_SHIFT
        else -> null
    }

    val CAPS_LOCK = capsShift(Key.DIGIT_2)

    /** What [keyCode] does with a joystick, if there is one. */
    fun joystickMove(keyCode: Int): JoystickMove? = when (keyCode) {
        KeyEvent.VK_UP -> JoystickMove.UP
        KeyEvent.VK_DOWN -> JoystickMove.DOWN
        KeyEvent.VK_LEFT -> JoystickMove.LEFT
        KeyEvent.VK_RIGHT -> JoystickMove.RIGHT
        KeyEvent.VK_SPACE, KeyEvent.VK_ENTER -> JoystickMove.FIRE
        else -> null
    }

    private val fixed: Map<Int, KeyStroke> = buildMap {
        put(KeyEvent.VK_LEFT, capsShift(Key.DIGIT_5))
        put(KeyEvent.VK_DOWN, capsShift(Key.DIGIT_6))
        put(KeyEvent.VK_UP, capsShift(Key.DIGIT_7))
        put(KeyEvent.VK_RIGHT, capsShift(Key.DIGIT_8))
        put(KeyEvent.VK_BACK_SPACE, capsShift(Key.DIGIT_0))
        put(KeyEvent.VK_DELETE, capsShift(Key.DIGIT_0))
        put(KeyEvent.VK_ESCAPE, capsShift(Key.SPACE))
        put(KeyEvent.VK_TAB, KeyStroke.EXTENDED_MODE)
        for (n in 1..10) put(KeyEvent.VK_F1 + n - 1, capsShift(Key.of('0' + n % 10)!!))
        put(KeyEvent.VK_ENTER, KeyStroke(setOf(Key.ENTER), exact = false))
        put(KeyEvent.VK_SPACE, KeyStroke(setOf(Key.SPACE), exact = false))
    }

    /** Dead keys wait for the next key on the host. Here they type at once. */
    private val deadKeys = mapOf(
        KeyEvent.VK_DEAD_CIRCUMFLEX to '^', KeyEvent.VK_DEAD_ACUTE to '\'', KeyEvent.VK_DEAD_DIAERESIS to '"',
        KeyEvent.VK_DEAD_TILDE to '~',
    )

    /**
     * What the host key [keyCode] presses on the Spectrum, having made [char]; empty
     * for nothing. With [alt] (Option or AltGr) the host composes a symbol, so
     * [control] doesn't count.
     */
    fun strokes(keyCode: Int, char: Char, control: Boolean, alt: Boolean): List<KeyStroke> {
        fixed[keyCode]?.let { return listOf(it) }
        deadKeys[keyCode]?.let { return KeyStroke.forCharacter(it) }
        // With Ctrl it is the key that counts, whatever character the host makes of it.
        if (control && !alt) return withShifts(byPosition(keyCode))
        // CAPS SHIFT or CAPS LOCK decides about capitals, not the host's Caps Lock.
        if (char in 'a'..'z' || char in 'A'..'Z') return withShifts(Key.of(char))
        // An accented letter is what follows a dead key: type its letter.
        return KeyStroke.forCharacter(char).ifEmpty { withShifts(byPosition(keyCode)?.takeIf { keyCode >= KeyEvent.VK_A }) }
    }

    /** [key] with whatever shifts the person holds. */
    private fun withShifts(key: Key?) = listOfNotNull(key?.let { KeyStroke(setOf(it), exact = false) })

    /** The key codes of letters and digits are their characters. */
    private fun byPosition(keyCode: Int): Key? =
        if (keyCode in KeyEvent.VK_A..KeyEvent.VK_Z || keyCode in KeyEvent.VK_0..KeyEvent.VK_9) Key.of(keyCode.toChar()) else null

    private fun capsShift(key: Key) = KeyStroke(Key.CAPS_SHIFT, key)
}
