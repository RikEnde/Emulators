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
 * While it draws the screen it reads four bytes every eight cycles. If the CPU
 * wants the memory from $4000 to $7FFF then, or a port of the ULA, the ULA stops
 * the CPU's clock for a while: see [access] and [port].
 *
 * Timing: https://worldofspectrum.org/faq/reference/48kreference.htm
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

    /**
     * Counts the cells that a change now comes too late for. An `OUT` that ends 3
     * to 6 cycles after [SCREEN_START] changes the border from the first cell of
     * the screen on. The screen's own cells are read in pairs, two cycles into
     * each eight, both the pixels and the colours.
     */
    private fun cellsPassed(): Int {
        val since = cycle - PICTURE_START
        if (since <= 0) return 0
        val line = since / CYCLES_PER_LINE
        val x = since % CYCLES_PER_LINE - BORDER_WIDTH / 2
        val inLine = if (line - BORDER_HEIGHT in 0 until SCREEN_HEIGHT && x in 3 until SCREEN_CYCLES + 7) {
            val inPair = x % 8
            val screen = x / 8 * 2 + (if (inPair > 2) 1 else 0) + (if (inPair > 4) 1 else 0)
            BORDER_WIDTH / 8 + minOf(screen, SCREEN_CYCLES / CYCLES_PER_CELL)
        } else {
            // From 17 cycles before the screen, which is where the first cell of the border goes by.
            maxOf(0, (x + BORDER_WIDTH / 2 - 3) / CYCLES_PER_CELL)
        }
        return minOf(CELLS, line * CELLS_PER_LINE + minOf(inLine, CELLS_PER_LINE))
    }

    /** The CPU uses the memory at [address], or only has it on the bus, for [cycles] in one go. */
    fun access(address: Int, cycles: Int) {
        if (isShared(address)) hold()
        advance(cycles)
    }

    /** The CPU has [address] on the bus for [cycles] in which it does something else. The ULA looks at it in each. */
    fun idle(address: Int, cycles: Int) {
        if (isShared(address)) repeat(cycles) { access(address, 1) } else advance(cycles)
    }

    /**
     * The four cycles of an `IN` or `OUT`. The ULA holds up the CPU for its own
     * ports, the even ones. It also takes a port from $4000 to $7FFF for memory.
     */
    fun port(port: Int) {
        access(port, 1)
        if (port and 1 == 0) {
            hold()
            advance(3)
        } else {
            idle(port, 3)
        }
    }

    private fun isShared(address: Int) = address and 0xC000 == SCREEN

    /** Stops the CPU's clock until the ULA doesn't need the memory. */
    private fun hold() {
        val since = cycle - (SCREEN_START - 1)
        if (since !in 0 until SCREEN_HEIGHT * CYCLES_PER_LINE) return
        if (since % CYCLES_PER_LINE < SCREEN_CYCLES) advance(HOLD[since and 7])
    }

    /**
     * What a port reads that nobody answers, at the end of an `IN`: the byte the
     * ULA is reading just then, or $FF if it isn't.
     */
    fun floatingBus(): Int {
        val since = cycle - 1 - SCREEN_START
        if (since !in 0 until SCREEN_HEIGHT * CYCLES_PER_LINE) return 0xFF
        val y = since / CYCLES_PER_LINE
        val x = since % CYCLES_PER_LINE
        if (x >= SCREEN_CYCLES) return 0xFF
        val column = x / 8 * 2
        val address = when (x % 8) {
            2 -> screenAddress(y) + column
            3 -> attributeAddress(y) + column
            4 -> screenAddress(y) + column + 1
            5 -> attributeAddress(y) + column + 1
            else -> return 0xFF
        }
        return memory[address].toInt() and 0xFF
    }

    fun saveState(out: StateWriter) {
        out.int(cycle)
        out.long(frames)
        out.int(border)
    }

    /** For a snapshot: the frame is at [cycle], with this [border], and the memory has changed. */
    internal fun restart(cycle: Int, border: Int) {
        this.cycle = cycle
        this.border = border
        redraw()
    }

    /**
     * Puts back what [saveState] wrote; the memory must be back already. The
     * picture isn't saved but drawn again, so stripes come back a frame later.
     */
    fun restoreState(input: StateReader) {
        cycle = input.int(0 until CYCLES_PER_FRAME)
        frames = input.long()
        border = input.int(0..7)
        redraw()
    }

    private fun redraw() {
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
        val attribute = memory[attributeAddress(y) + column].toInt()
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

        /** When the beam is at the top left of the screen, and of the picture. */
        private const val SCREEN_START = 64 * CYCLES_PER_LINE
        private const val PICTURE_START = SCREEN_START - BORDER_HEIGHT * CYCLES_PER_LINE - BORDER_WIDTH / 2

        /** The part of a line in which the beam draws the screen. */
        private const val SCREEN_CYCLES = 128

        /** How long the CPU has to wait in each of eight cycles, from the one before the screen starts. */
        private val HOLD = intArrayOf(6, 5, 4, 3, 2, 1, 0, 0)

        const val SCREEN = 0x4000
        const val ATTRIBUTES = 0x5800

        /** The end of what the ULA shows, exclusive. */
        const val SCREEN_END = 0x5B00

        /** The first of the 32 bytes of pixel row [y], 0-191. The rows aren't in order: bits 3-5 and 0-2 of y change places. */
        fun screenAddress(y: Int): Int =
            SCREEN or ((y and 0xC0) shl 5) or ((y and 0x07) shl 8) or ((y and 0x38) shl 2)

        private fun attributeAddress(y: Int): Int = ATTRIBUTES + y / 8 * 32

        /** Black, blue, red, magenta, green, cyan, yellow and white; then the same with BRIGHT. */
        val COLOURS = IntArray(16) { n ->
            val level = if (n < 8) 0xD7 else 0xFF
            (if (n and 2 != 0) level shl 16 else 0) or (if (n and 4 != 0) level shl 8 else 0) or (if (n and 1 != 0) level else 0)
        }
    }
}
