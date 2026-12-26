// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

import appleiislop.cpu.StateReader
import appleiislop.cpu.StateWriter

/**
 * The keyboard, as the computer sees it: the encoder puts a 7-bit ASCII code in
 * a latch and sets the strobe. A program reads both at `$C000` (the strobe is
 * bit 7), and clears the strobe by touching `$C010`. A key pressed before the
 * last one was read replaces it; there is no buffer.
 *
 * The Apple II and II Plus keyboards make upper case only; the IIe's makes
 * lower case too, unless CAPS LOCK is down, and tells the program at `$C010`
 * whether a key is still held. Which host key makes which code is the front
 * end's business; see [KeyboardText].
 */
class Keyboard {
    /** The last key's ASCII code, 0-127. */
    var latch: Int = 0
        private set

    /** Set by a key press, cleared when the program accesses `$C010`. */
    var strobe: Boolean = false
        private set

    /** The IIe's CAPS LOCK key is down, as it usually was, so letters type as capitals. */
    var capsLock: Boolean = true

    /** A key is held down: the IIe reads this in bit 7 of `$C010`. */
    var keyDown: Boolean = false

    /** A key goes down: [ascii] is latched and the strobe set. */
    fun press(ascii: Int) {
        latch = ascii and 0x7F
        strobe = true
    }

    fun save(out: StateWriter) {
        out.int(latch)
        out.boolean(strobe)
        out.boolean(capsLock)
    }

    /** Puts back what [save] wrote. Keys held then are not held now. */
    fun restore(input: StateReader) {
        latch = input.int(0..0x7F)
        strobe = input.boolean()
        capsLock = input.boolean()
        keyDown = false
    }

    /** What `$C000` reads. */
    fun read(): Int = latch or (if (strobe) 0x80 else 0)

    fun clearStrobe() {
        strobe = false
    }
}
