// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

import appleiislop.cpu.StateReader
import appleiislop.cpu.StateWriter

/**
 * The video generator. It free-runs: 262 lines of 65 CPU cycles, of which 192
 * lines of 40 cycles are displayed. In each displayed cycle it fetches one byte
 * of RAM, chosen by the soft switches as they are at that moment, so a program
 * that flips a switch in the middle of a frame changes the picture from there.
 * Each line is drawn once its last byte has been fetched.
 *
 * The picture is [WIDTH] by [HEIGHT] pixels, RGB as `0xRRGGBB`, with the 560 by
 * 384 display at ([LEFT], [TOP]) and a black border round it. A fetched byte
 * covers 14 pixels across, and each scan line is drawn twice.
 *
 * - **Text.** The byte's character comes from the character generator ROM: 8
 *   rows of 7 dots. Codes `$00-$3F` are inverse and `$40-$7F` flash.
 * - **Lo-res.** The byte is two blocks, the low nibble above the high one, each
 *   in one of 16 colours.
 * - **Hi-res.** Seven dots, bit 0 first. The colours are an artefact of NTSC: a
 *   lone dot is violet in an even column and green in an odd one, or blue and
 *   orange if the byte's bit 7 is set, which delays its dots by half a dot.
 *   Dots side by side are white. The picture is drawn that way, by rule, with
 *   no blur: a lit dot beside another is white, a lone dot takes its column's
 *   colour, and a dark dot between two lit ones is filled with their colour.
 *
 * [monochrome] shows the dots as a monochrome monitor would, without colour.
 *
 * The IIe, given its [aux] memory, also fetches a byte from the auxiliary 64
 * KiB in each cycle, and shows it first, half a column to the left:
 *
 * - **80 columns.** With [col80], text has 80 characters of 7 dots across.
 *   The IIe's character generator has lower case, and a second set,
 *   [altCharSet], with inverse lower case in place of flashing characters and,
 *   on the enhanced IIe, MouseText.
 * - **Double lo-res and hi-res.** With [col80] and [doubleRes] (AN3 off),
 *   graphics have 80 blocks or 560 dots across. Double hi-res colours come from
 *   each group of four dots, as the lo-res colours do.
 */
class Video(private val ram: ByteArray, characterRom: ByteArray, private val aux: ByteArray? = null) {
    /** The patterns of the character set or sets, a byte for each row of each code, lit dots set, the leftmost in bit 6. */
    private val font: ByteArray = if (aux == null) {
        require(characterRom.size == 0x800) { "The character generator ROM must be 2 KiB" }
        ByteArray(0x800) { (characterRom[it].toInt() and 0x7F).toByte() }
    } else {
        // The IIe's ROM holds each row with its lit dots clear and the leftmost in bit 0.
        require(characterRom.size >= 0x800) { "The IIe's character generator ROM must be at least 2 KiB" }
        ByteArray(0x800) { reverse7(characterRom[it].toInt().inv() and 0x7F).toByte() }
    }

    /** `$C050/$C051`: graphics or text. */
    var text = true

    /** `$C052/$C053`: with graphics, four lines of text at the bottom. */
    var mixed = false

    /** `$C054/$C055`: the second text or hi-res page. */
    var page2 = false

    /** `$C056/$C057`: lo-res or hi-res graphics. */
    var hires = false

    /** Annunciators 0-3, `$C058-$C05F`. They go to the game I/O socket, and nothing here uses them. */
    val annunciators = BooleanArray(4)

    /** The IIe's 80COL switch: 80-column text, and double graphics with [doubleRes]. */
    var col80 = false

    /** The IIe's ALTCHARSET switch: the second character set. */
    var altCharSet = false

    /** The IIe's 80STORE switch: PAGE2 then picks memory, not the page shown. */
    var store80 = false

    /** The IIe's AN3 is off: double lo-res and hi-res, with [col80]. */
    var doubleRes = false

    /** Show dots in one colour, as a monochrome monitor does. */
    var monochrome = false

    /** The picture, updated as it is drawn. */
    val pixels = IntArray(WIDTH * HEIGHT)

    /** Frames completed: one each time the last displayed line has been drawn. */
    var frames: Long = 0
        private set

    /** The byte the video generator read last. Unused I/O addresses read it: the "floating bus". */
    var busByte = 0
        private set

    /** True during the 70 lines of vertical blanking. */
    val verticalBlank: Boolean get() = line >= DISPLAY_LINES

    private var cycle = 0
    private var line = 0
    private var flashOn = false

    private val kinds = IntArray(COLUMNS)
    private val bytes = IntArray(COLUMNS)
    private val auxBytes = IntArray(COLUMNS)

    /** Double hi-res dots of one line. */
    private val doubleDots = BooleanArray(COLUMNS * 14)

    /** Hi-res dots of one line, and the delay of the byte each came from. */
    private val dots = BooleanArray(COLUMNS * 7)
    private val delayed = BooleanArray(COLUMNS * 7)
    private val rowPixels = IntArray(DISPLAY_WIDTH)

    /** Writes the switches and where the beam is, with the line under way, for [restore]. */
    fun save(out: StateWriter) {
        for (on in listOf(text, mixed, page2, hires, col80, altCharSet, store80, doubleRes, flashOn)) out.boolean(on)
        for (on in annunciators) out.boolean(on)
        out.long(frames)
        out.int(busByte)
        out.int(cycle)
        out.int(line)
        out.ints(kinds)
        out.ints(bytes)
        out.ints(auxBytes)
        out.ints(pixels)
    }

    fun restore(input: StateReader) {
        text = input.boolean()
        mixed = input.boolean()
        page2 = input.boolean()
        hires = input.boolean()
        col80 = input.boolean()
        altCharSet = input.boolean()
        store80 = input.boolean()
        doubleRes = input.boolean()
        flashOn = input.boolean()
        for (i in annunciators.indices) annunciators[i] = input.boolean()
        frames = input.long()
        busByte = input.int(0..0xFF)
        cycle = input.int(0 until Apple2Clock.TICKS_PER_LINE)
        line = input.int(0 until Apple2Clock.LINES_PER_FRAME)
        for (array in listOf(kinds, bytes, auxBytes, pixels)) {
            val saved = input.ints()
            require(saved.size == array.size) { "The save state is damaged" }
            saved.copyInto(array)
        }
    }

    /**
     * Draws the whole screen as memory and the switches have it now into
     * [destination], leaving the beam and [pixels] as they were: for showing
     * the picture when the debugger stops the machine partway through a frame.
     */
    fun drawScreenInto(destination: IntArray) {
        require(destination.size >= pixels.size)
        val saved = StateWriter().also(::save).toByteArray()
        for (row in 0 until DISPLAY_LINES) {
            line = row
            for (column in 0 until COLUMNS) fetch(column)
            draw()
        }
        pixels.copyInto(destination)
        restore(StateReader(saved))
    }

    /** One CPU cycle. */
    fun tick() {
        if (line < DISPLAY_LINES && cycle >= BLANK_CYCLES) fetch(cycle - BLANK_CYCLES)
        if (++cycle < Apple2Clock.TICKS_PER_LINE) return
        cycle = 0
        if (line < DISPLAY_LINES) draw()
        if (++line == Apple2Clock.LINES_PER_FRAME) line = 0
        if (line == DISPLAY_LINES) {
            frames++
            if (frames % FLASH_FRAMES == 0L) flashOn = !flashOn
        }
    }

    private fun fetch(column: Int) {
        val asText = text || (mixed && line >= MIXED_LINE)
        val page2 = page2 && !store80
        val aux = aux
        val double = aux != null && col80 && (asText || doubleRes)
        if (asText || !hires) {
            val address = textAddress(line shr 3, page2) + column
            val code = ram[address].toInt() and 0xFF
            busByte = code
            if (asText) {
                kinds[column] = if (double) TEXT80 else TEXT
                bytes[column] = glyph(code)
                if (double) auxBytes[column] = glyph(aux!![address].toInt() and 0xFF)
            } else {
                kinds[column] = if (double) DOUBLE_LORES else LORES
                bytes[column] = if (line and 4 == 0) code and 0x0F else code shr 4
                if (double) {
                    val auxCode = aux!![address].toInt() and 0xFF
                    val nibble = if (line and 4 == 0) auxCode and 0x0F else auxCode shr 4
                    // Auxiliary blocks are half a colour cycle early: their bits come rotated.
                    auxBytes[column] = (nibble shr 1) or ((nibble and 1) shl 3)
                }
            }
        } else {
            val address = hiresAddress(line, page2) + column
            val data = ram[address].toInt() and 0xFF
            busByte = data
            kinds[column] = if (double) DOUBLE_HIRES else HIRES
            bytes[column] = data
            if (double) auxBytes[column] = aux!![address].toInt() and 0xFF
        }
    }

    /** The row of character [code] on this line, as dots in bits 6 (left) to 0, inverse and flash applied. */
    private fun glyph(code: Int): Int {
        val row = line and 7
        if (aux == null) {
            val pattern = font[code * 8 + row].toInt()
            return if (code < 0x40 || (code < 0x80 && flashOn)) pattern xor 0x7F else pattern
        }
        // The IIe's ROM has the inverse characters at $00-$3F and the normal at $80-$FF.
        // The first set flashes $40-$7F between the two; the second shows the ROM's own.
        val index = if (!altCharSet && code in 0x40..0x7F) (code and 0x3F) or (if (flashOn) 0 else 0x80) else code
        return font[index * 8 + row].toInt()
    }

    private fun draw() {
        for (column in 0 until COLUMNS) {
            val hiresColumn = kinds[column] == HIRES
            for (bit in 0 until 7) {
                dots[column * 7 + bit] = hiresColumn && bytes[column] and (1 shl bit) != 0
                delayed[column * 7 + bit] = hiresColumn && bytes[column] and 0x80 != 0
            }
        }
        rowPixels.fill(BLACK)
        val lit = if (monochrome) PHOSPHOR else WHITE
        for (column in 0 until COLUMNS) {
            val x = column * 14
            val value = bytes[column]
            when (kinds[column]) {
                TEXT -> for (dot in 0 until 7) {
                    if (value and (0x40 shr dot) != 0) {
                        rowPixels[x + dot * 2] = lit
                        rowPixels[x + dot * 2 + 1] = lit
                    }
                }
                TEXT80 -> for (dot in 0 until 7) {
                    if (auxBytes[column] and (0x40 shr dot) != 0) rowPixels[x + dot] = lit
                    if (value and (0x40 shr dot) != 0) rowPixels[x + 7 + dot] = lit
                }
                LORES -> for (i in 0 until 14) rowPixels[x + i] = block(value, x + i)
                DOUBLE_LORES -> for (i in 0 until 7) {
                    rowPixels[x + i] = block(auxBytes[column], x + i)
                    rowPixels[x + 7 + i] = block(value, x + 7 + i)
                }
                HIRES -> for (bit in 0 until 7) drawHiresDot(column * 7 + bit)
            }
        }
        if (kinds.any { it == DOUBLE_HIRES }) drawDoubleHires()
        val first = (TOP + line * 2) * WIDTH + LEFT
        rowPixels.copyInto(pixels, first)
        rowPixels.copyInto(pixels, first + WIDTH)
    }

    /** Lo-res colour [colour] at pixel [x]; on a monochrome monitor the colour shows as its four-dot pattern. */
    private fun block(colour: Int, x: Int): Int = when {
        !monochrome -> PALETTE[colour]
        colour and (1 shl (x and 3)) != 0 -> PHOSPHOR
        else -> BLACK
    }

    /** 560 dots, auxiliary then main byte in each column, each group of four giving a lo-res colour. */
    private fun drawDoubleHires() {
        for (column in 0 until COLUMNS) {
            val double = kinds[column] == DOUBLE_HIRES
            for (bit in 0 until 7) {
                doubleDots[column * 14 + bit] = double && auxBytes[column] and (1 shl bit) != 0
                doubleDots[column * 14 + 7 + bit] = double && bytes[column] and (1 shl bit) != 0
            }
        }
        for (column in 0 until COLUMNS) {
            if (kinds[column] != DOUBLE_HIRES) continue
            for (i in 0 until 14) {
                val x = column * 14 + i
                rowPixels[x] = if (monochrome) {
                    if (doubleDots[x]) PHOSPHOR else BLACK
                } else {
                    val group = x and 3.inv()
                    var colour = 0
                    for (k in 0 until 4) if (doubleDots[group + k]) colour = colour or (1 shl k)
                    PALETTE[colour]
                }
            }
        }
    }

    /** Dot [index] of 280 across the line; a delayed dot is drawn half a dot to the right. */
    private fun drawHiresDot(index: Int) {
        val colour = hiresColour(index)
        val shift = if (delayed[index]) 1 else 0
        val x = index * 2 + shift
        // A delayed dot leaves a gap behind it, which the dot before it runs into.
        if (shift == 1 && index % 7 == 0 && index > 0 && kinds[index / 7 - 1] == HIRES) rowPixels[x - 1] = hiresColour(index - 1)
        rowPixels[x] = colour
        if (x + 1 < DISPLAY_WIDTH) rowPixels[x + 1] = colour
    }

    private fun hiresColour(index: Int): Int {
        val left = index > 0 && dots[index - 1]
        val right = index < dots.size - 1 && dots[index + 1]
        if (monochrome) return if (dots[index]) PHOSPHOR else BLACK
        return when {
            dots[index] && (left || right) -> WHITE
            dots[index] -> artefact(index, delayed[index])
            // A dark dot between two lit ones is too narrow to show: the colour runs through.
            left && right -> artefact(index - 1, delayed[index])
            else -> BLACK
        }
    }

    private fun artefact(index: Int, delay: Boolean): Int = when {
        index and 1 == 0 -> if (delay) BLUE else VIOLET
        else -> if (delay) ORANGE else GREEN
    }

    /**
     * Text page 1 as 24 lines of characters, without their inverse and flash
     * attributes; 80 across on the IIe with [col80].
     */
    fun textLines(secondPage: Boolean = false): List<String> = (0 until 24).map { row ->
        val base = textAddress(row, secondPage)
        val aux = aux
        val codes = if (aux != null && col80) {
            (0 until COLUMNS).flatMap { listOf(aux[base + it], ram[base + it]) }
        } else {
            (0 until COLUMNS).map { ram[base + it] }
        }
        codes.joinToString("") { character(it.toInt() and 0xFF, aux != null, altCharSet).toString() }.trimEnd()
    }

    companion object {
        const val WIDTH = 640
        const val HEIGHT = 480
        const val DISPLAY_WIDTH = 560
        const val DISPLAY_HEIGHT = 384
        const val LEFT = (WIDTH - DISPLAY_WIDTH) / 2
        const val TOP = (HEIGHT - DISPLAY_HEIGHT) / 2

        const val COLUMNS = 40
        const val DISPLAY_LINES = 192

        /** Where the text of mixed mode starts. */
        const val MIXED_LINE = 160

        /** Cycles of horizontal blanking at the start of each line, before the 40 displayed. */
        const val BLANK_CYCLES = Apple2Clock.TICKS_PER_LINE - COLUMNS

        /** Flashing characters change about every quarter of a second. */
        const val FLASH_FRAMES = 16

        private const val TEXT = 0
        private const val LORES = 1
        private const val HIRES = 2
        private const val TEXT80 = 3
        private const val DOUBLE_LORES = 4
        private const val DOUBLE_HIRES = 5

        const val BLACK = 0x000000
        const val WHITE = 0xFFFFFF

        /** A green monitor's phosphor, for [monochrome]. */
        const val PHOSPHOR = 0x33FF66

        /** The 16 lo-res colours, by COLOR= number. */
        val PALETTE = intArrayOf(
            0x000000, 0xDD0033, 0x000099, 0xDD22DD, 0x007722, 0x555555, 0x2222FF, 0x66AAFF,
            0x885500, 0xFF6600, 0xAAAAAA, 0xFF9988, 0x11DD00, 0xFFFF00, 0x44FF99, 0xFFFFFF,
        )

        /** The hi-res colours are four of the lo-res ones. */
        val VIOLET = PALETTE[3]
        val GREEN = PALETTE[12]
        val BLUE = PALETTE[6]
        val ORANGE = PALETTE[9]

        /** The address of text or lo-res row 0-23. */
        fun textAddress(row: Int, page2: Boolean = false): Int =
            (if (page2) 0x0800 else 0x0400) + ((row and 7) shl 7) + (row shr 3) * 40

        /** The address of hi-res line 0-191. */
        fun hiresAddress(line: Int, page2: Boolean = false): Int =
            (if (page2) 0x4000 else 0x2000) + ((line and 7) shl 10) + (((line shr 3) and 7) shl 7) + (line shr 6) * 40

        /**
         * The ASCII character a screen code shows, whether normal, inverse or
         * flashing; with the IIe's character generator, [iie], lower case too,
         * and the second set's inverse lower case with [altCharSet].
         */
        fun character(code: Int, iie: Boolean = false, altCharSet: Boolean = false): Char {
            if (iie && (code >= 0xE0 || altCharSet && code in 0x60..0x7F)) return (code and 0x7F).toChar()
            val ascii = if (code < 0x80) code and 0x3F else code and 0x7F
            return (if (ascii < 0x20) ascii + 0x40 else ascii).toChar()
        }

        /** The seven bits of [bits] in the other order. */
        private fun reverse7(bits: Int): Int {
            var reversed = 0
            for (i in 0 until 7) if (bits and (1 shl i) != 0) reversed = reversed or (0x40 shr i)
            return reversed
        }
    }
}
