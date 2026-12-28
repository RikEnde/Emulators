// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/**
 * The keys that are down, as the ULA sees them: eight half rows of five keys,
 * each selected by a low address line while port $FE is read. Pressing three
 * keys at the corners of a rectangle also reads as the fourth on a real
 * Spectrum; that isn't modelled.
 */
class KeyboardMatrix {
    /** Bit [Key.bit] of `lines[Key.line]` is 1 while the key is down. */
    private val lines = IntArray(8)

    fun press(key: Key) { lines[key.line] = lines[key.line] or (1 shl key.bit) }

    fun release(key: Key) { lines[key.line] = lines[key.line] and (1 shl key.bit).inv() }

    fun releaseAll() = lines.fill(0)

    fun isPressed(key: Key): Boolean = lines[key.line] and (1 shl key.bit) != 0

    /** Bits 0-4 of port $FE with [high] on address lines A8 to A15: 0 for a key that is down in any selected half row. */
    fun read(high: Int): Int {
        var down = 0
        for (line in lines.indices) if (high and (1 shl line) == 0) down = down or lines[line]
        return down.inv() and 0x1F
    }
}
