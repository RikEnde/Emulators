// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UlaTest {
    private val memory = ByteArray(0x10000)
    private val ula = Ula(memory)

    private val white = 0xD7D7D7
    private val red = 0xD70000

    private fun pixel(x: Int, y: Int) = ula.pixels[y * Ula.WIDTH + x]
    private fun screen(x: Int, y: Int) = pixel(Ula.BORDER_WIDTH + x, Ula.BORDER_HEIGHT + y)
    private fun finishFrame() = ula.advance(Ula.CYCLES_PER_FRAME - ula.cycle)

    @Test
    fun aFrameIs69888CyclesAndStartsWithTheInterrupt() {
        assertEquals(69_888, Ula.CYCLES_PER_FRAME)
        assertTrue(ula.interrupt)
        ula.advance(31)
        assertTrue(ula.interrupt)
        ula.advance(1)
        assertFalse(ula.interrupt)
        ula.advance(69_888 - 32 + 5)
        assertEquals(1, ula.frames)
        assertEquals(5, ula.cycle)
        assertTrue(ula.interrupt)
    }

    @Test
    fun theRowsOfTheScreenAreOutOfOrder() {
        assertEquals(0x4000, Ula.screenAddress(0))
        assertEquals(0x4100, Ula.screenAddress(1))
        assertEquals(0x4020, Ula.screenAddress(8))
        assertEquals(0x4800, Ula.screenAddress(64))
        assertEquals(0x57E0, Ula.screenAddress(191))
        assertEquals(192, (0..191).map(Ula::screenAddress).toSet().size)
    }

    @Test
    fun drawsPixelsInTheirColours() {
        memory[Ula.screenAddress(9) + 2] = 0x81.toByte()
        memory[Ula.ATTRIBUTES + 32 + 2] = 0b01_110_001 // BRIGHT, yellow paper, blue ink
        finishFrame()
        assertEquals(0x0000FF, screen(16, 9))
        assertEquals(0xFFFF00, screen(17, 9))
        assertEquals(0x0000FF, screen(23, 9))
        assertEquals(0, screen(24, 9))
        assertEquals(white, pixel(0, 0))
        assertEquals(white, pixel(Ula.WIDTH - 1, Ula.HEIGHT - 1))
    }

    @Test
    fun flashSwapsInkAndPaperEverySixteenFrames() {
        memory[Ula.ATTRIBUTES] = 0b10_111_000.toByte()
        val colours = (0 until 64).map { finishFrame(); screen(0, 0) }
        assertEquals(List(16) { white } + List(16) { 0 } + List(16) { white } + List(16) { 0 }, colours)
    }

    @Test
    fun aBorderChangedPartwayGivesStripes() {
        // The screen's first pixel is 64 lines into the frame.
        ula.advance(64 * 224)
        ula.catchUp()
        ula.border = 2
        finishFrame()
        assertEquals(white, pixel(0, 47))
        assertEquals(white, pixel(47, 48)) // The left border was drawn already.
        assertEquals(red, pixel(48 + 256, 48))
        assertEquals(red, pixel(0, 49))
    }

    @Test
    fun aByteChangedBehindTheBeamShowsInTheNextFrame() {
        memory.fill(0b00_111_000, Ula.ATTRIBUTES, Ula.SCREEN_END)
        ula.advance(64 * 224 + 40) // Column 10 of the first row.
        ula.catchUp()
        memory[Ula.SCREEN + 9] = -1
        memory[Ula.SCREEN + 10] = -1
        finishFrame()
        assertEquals(white, screen(9 * 8, 0))
        assertEquals(0, screen(10 * 8, 0))
        finishFrame()
        assertEquals(0, screen(9 * 8, 0))
    }
}
