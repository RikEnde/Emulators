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
        // An OUT that ends in cycle 14339 to 14342 changes it from the screen's first byte on.
        // That is hidden by the screen itself, so this looks 32 lines higher up too.
        for (cycle in 14_338..14_343) {
            for (y in listOf(16, 48)) {
                val ula = Ula(memory)
                ula.advance(cycle + (y - 48) * 224)
                ula.catchUp()
                ula.border = 2
                ula.advance(Ula.CYCLES_PER_FRAME - ula.cycle)
                val row = ula.pixels.slice(y * Ula.WIDTH until (y + 1) * Ula.WIDTH)
                val first = if (y == 16) row.indexOf(red) else row.subList(0, 48).indexOf(red).let { if (it < 0) 48 else it }
                val expected = when {
                    cycle == 14_338 -> 40
                    cycle == 14_343 && y == 16 -> 56
                    else -> 48
                }
                assertEquals(expected, first, "cycle $cycle, row $y")
                assertEquals(red, row[48 + 256])
                assertEquals(white, ula.pixels[y * Ula.WIDTH - 1])
            }
        }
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

    /** The table in the comp.sys.sinclair FAQ. */
    @Test
    fun theCpuWaitsForTheSharedMemory() {
        fun wait(cycle: Int, address: Int): Int {
            val ula = Ula(memory)
            ula.advance(cycle)
            ula.access(address, 3)
            return ula.cycle - cycle - 3
        }
        val expected = mapOf(
            14_334 to 0, 14_335 to 6, 14_336 to 5, 14_337 to 4, 14_338 to 3, 14_339 to 2, 14_340 to 1, 14_341 to 0, 14_342 to 0,
            14_343 to 6, 14_462 to 0, 14_463 to 0, 14_558 to 0, 14_559 to 6, 14_335 + 191 * 224 to 6, 14_335 + 192 * 224 to 0,
        )
        for ((cycle, delay) in expected) {
            assertEquals(delay, wait(cycle, 0x4000), "cycle $cycle")
            assertEquals(delay, wait(cycle, 0x7FFF), "cycle $cycle")
            for (address in listOf(0x3FFF, 0x8000, 0xC000)) assertEquals(0, wait(cycle, address))
        }
    }

    @Test
    fun theCpuWaitsForPorts() {
        fun time(port: Int, cycle: Int): Int {
            val ula = Ula(memory)
            ula.advance(cycle)
            ula.port(port)
            return ula.cycle - cycle
        }
        // N:4, whenever it is.
        assertEquals(4, time(0x00FF, 14_335))
        // N:1, C:3: the wait comes a cycle later, for 14336.
        assertEquals(1 + 5 + 3, time(0x00FE, 14_335))
        // C:1, C:3: after the first wait, for 14335, the next cycle is 14342.
        assertEquals(6 + 1 + 0 + 3, time(0x40FE, 14_335))
        // C:1 four times: 14335 waits till 14341, 14342 doesn't wait, 14343 does.
        assertEquals(6 + 1 + 1 + 6 + 1 + 1, time(0x40FF, 14_335))
        assertEquals(4, time(0x40FF, 100))
    }

    @Test
    fun aPortNobodyAnswersReadsWhatTheUlaReads() {
        for (column in 0 until 32) {
            memory[Ula.screenAddress(1) + column] = (column + 1).toByte()
            memory[Ula.ATTRIBUTES + column] = (column + 0x41).toByte()
        }
        fun read(cycle: Int): Int {
            val ula = Ula(memory)
            ula.advance(cycle + 1)
            return ula.floatingBus()
        }
        val line = 14_336 + 224
        assertEquals(listOf(0xFF, 0xFF, 1, 0x41, 2, 0x42, 0xFF, 0xFF, 0xFF, 0xFF, 3, 0x43), (0 until 12).map { read(line + it) })
        assertEquals(listOf(31, 0x5F, 32, 0x60, 0xFF), (122 until 127).map { read(line + it) })
        assertEquals(0xFF, read(line + 130))
        assertEquals(0xFF, read(0))
    }
}
