// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import slop.cpu.StateReader
import slop.cpu.StateWriter

/**
 * The ULA of the 48K Spectrum: it makes the picture and the interrupt, and holds
 * port $FE.
 *
 * It draws the picture as the beam moves. Before something visible changes, the
 * machine calls [catchUp], which draws up to now with what was there until then;
 * so a program that changes the border or the screen during a frame gets the
 * stripes it would on a television.
 *
 * A frame is 312 lines of 224 CPU cycles and starts with the interrupt. In a
 * line the beam draws the 256 pixels of the screen in 128 cycles, the right
 * border in 24, flies back in 48 and draws the next line's left border in 24.
 *
 * Not modelled yet: the ULA holding up the CPU when both want the memory from
 * $4000 to $7FFF, how far ahead of the beam it reads, and what it leaves on the
 * data bus for ports nobody answers.
 *
 * @param memory the 64 KiB the CPU sees; the screen is at $4000.
 */
class Ula(private val memory: ByteArray) {
    /** The picture as 0xRRGGBB, [WIDTH] by [HEIGHT]: new above the beam, the previous frame's below it. */
    val pixels = IntArray(WIDTH * HEIGHT)

    /** CPU cycles since the frame started. */
    var cycle = 0
        private set

    /** Frames finished. */
    var frames = 0L
        private set

    /** The border's colour, 0-7. Call [catchUp] before changing it. */
    var border = 7

    /** The interrupt line: the ULA pulls it for the first 32 cycles of a frame. */
    val interrupt: Boolean get() = cycle < INTERRUPT_CYCLES

    /** The next cell to draw: 8 pixels wide and one high, 4 cycles each, counted from the top left. */
    private var nextCell = 0

    fun advance(cycles: Int) {
        cycle += cycles
        if (cycle >= CYCLES_PER_FRAME) {
            drawTo(CELLS)
            cycle -= CYCLES_PER_FRAME
            frames++
            nextCell = 0
        }
    }

    /** Draws what the beam has passed. */
    fun catchUp() = drawTo(cellsPassed())

    private fun cellsPassed(): Int {
        val since = cycle - PICTURE_START
        if (since <= 0) return 0
        val inLine = (since % CYCLES_PER_LINE + CYCLES_PER_CELL - 1) / CYCLES_PER_CELL
        return minOf(CELLS, since / CYCLES_PER_LINE * CELLS_PER_LINE + minOf(inLine, CELLS_PER_LINE))
    }

    fun saveState(out: StateWriter) {
        out.int(cycle)
        out.long(frames)
        out.int(border)
    }

    /**
     * Puts back what [saveState] wrote; the memory must be back already. The
     * picture isn't saved but drawn again, so stripes come back a frame later.
     */
    fun restoreState(input: StateReader) {
        cycle = input.int(0 until CYCLES_PER_FRAME)
        frames = input.long()
        border = input.int(0..7)
        nextCell = 0
        drawTo(CELLS)
        nextCell = cellsPassed()
    }

    private fun drawTo(end: Int) {
        while (nextCell < end) drawCell(nextCell++)
    }

    private fun drawCell(cell: Int) {
        val row = cell / CELLS_PER_LINE
        val y = row - BORDER_HEIGHT
        val column = cell % CELLS_PER_LINE - BORDER_WIDTH / 8
        var at = row * WIDTH + cell % CELLS_PER_LINE * 8
        if (y !in 0 until SCREEN_HEIGHT || column !in 0 until 32) {
            pixels.fill(COLOURS[border], at, at + 8)
            return
        }
        val attribute = memory[ATTRIBUTES + y / 8 * 32 + column].toInt()
        var bits = memory[screenAddress(y) + column].toInt()
        // FLASH swaps ink and paper every 16 frames.
        if (attribute and 0x80 != 0 && frames and 16 != 0L) bits = bits.inv()
        val bright = (attribute and 0x40) shr 3
        val ink = COLOURS[bright or (attribute and 7)]
        val paper = COLOURS[bright or ((attribute shr 3) and 7)]
        for (bit in 7 downTo 0) pixels[at++] = if (bits and (1 shl bit) != 0) ink else paper
    }

    companion object {
        const val CYCLES_PER_SECOND = 3_500_000
        const val CYCLES_PER_LINE = 224
        const val LINES_PER_FRAME = 312
        const val CYCLES_PER_FRAME = CYCLES_PER_LINE * LINES_PER_FRAME
        const val INTERRUPT_CYCLES = 32

        const val SCREEN_HEIGHT = 192

        /** The border in the picture. A television shows about this much of it. */
        const val BORDER_WIDTH = 48
        const val BORDER_HEIGHT = 48

        const val WIDTH = 256 + 2 * BORDER_WIDTH
        const val HEIGHT = SCREEN_HEIGHT + 2 * BORDER_HEIGHT

        private const val CYCLES_PER_CELL = 4
        private const val CELLS_PER_LINE = WIDTH / 8
        private const val CELLS = CELLS_PER_LINE * HEIGHT

        /** When the beam is at the top left of the picture; the screen's top left is at 64 lines. */
        private const val PICTURE_START = (64 - BORDER_HEIGHT) * CYCLES_PER_LINE - BORDER_WIDTH / 2

        const val SCREEN = 0x4000
        const val ATTRIBUTES = 0x5800

        /** The end of what the ULA shows, exclusive. */
        const val SCREEN_END = 0x5B00

        /** The first of the 32 bytes of pixel row [y], 0-191. The rows aren't in order: bits 3-5 and 0-2 of y change places. */
        fun screenAddress(y: Int): Int =
            SCREEN or ((y and 0xC0) shl 5) or ((y and 0x07) shl 8) or ((y and 0x38) shl 2)

        /** Black, blue, red, magenta, green, cyan, yellow and white; then the same with BRIGHT. */
        val COLOURS = IntArray(16) { n ->
            val level = if (n < 8) 0xD7 else 0xFF
            (if (n and 2 != 0) level shl 16 else 0) or (if (n and 4 != 0) level shl 8 else 0) or (if (n and 1 != 0) level else 0)
        }
    }
}
