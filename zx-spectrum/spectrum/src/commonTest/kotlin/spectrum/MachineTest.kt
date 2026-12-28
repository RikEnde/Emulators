// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Short machine code programs in the place of the ROM. */
class MachineTest {
    private fun machine(vararg program: Int) =
        SpectrumMachine(ByteArray(SpectrumMachine.ROM_SIZE) { program.getOrElse(it) { 0 }.toByte() })

    private fun SpectrumMachine.pixel(x: Int, y: Int) = ula.pixels[y * Ula.WIDTH + x]

    @Test
    fun aProgramThatChangesTheBorderMakesStripes() {
        // LD A,2; OUT ($FE),A; LD A,5; OUT ($FE),A; JR to the start
        val machine = machine(0x3E, 2, 0xD3, 0xFE, 0x3E, 5, 0xD3, 0xFE, 0x18, 0xF6)
        repeat(2) { machine.runFrame() }
        assertEquals(setOf(0xD70000, 0x00D7D7), (0 until Ula.HEIGHT).map { machine.pixel(0, it) }.toSet())
    }

    @Test
    fun aProgramThatChangesAnAttributeGivesEachRowItsOwnColour() {
        // LD HL,$5800; INC (HL); JR to the INC, about ten times a line
        val machine = machine(0x21, 0x00, 0x58, 0x34, 0x18, 0xFD)
        repeat(2) { machine.runFrame() }
        val colours = (0 until 8).map { machine.pixel(Ula.BORDER_WIDTH, Ula.BORDER_HEIGHT + it) }
        assertTrue(colours.toSet().size > 1, "All eight rows are $colours")
    }

    @Test
    fun theInterruptComesOnceAFrame() {
        // EI; HALT; INC B; JR to the EI; and at $38: RET
        val program = IntArray(0x39).also {
            intArrayOf(0x31, 0x00, 0x80, 0xED, 0x56, 0xFB, 0x76, 0x04, 0x18, 0xFB).copyInto(it)
            it[0x38] = 0xC9
        }
        val machine = machine(*program)
        machine.runFrame()
        val before = machine.cpu.b
        repeat(10) { machine.runFrame() }
        assertEquals(before + 10, machine.cpu.b)
    }

    @Test
    fun evenPortsReadTheKeyboardAndOddOnesNothing() {
        // LD A,$FB; IN A,($FE); LD B,A; LD A,$FB; IN A,($FF)
        val machine = machine(0x3E, 0xFB, 0xDB, 0xFE, 0x47, 0x3E, 0xFB, 0xDB, 0xFF)
        machine.keyboard.press(Key.W)
        repeat(5) { machine.step() }
        assertEquals(0b10111101, machine.cpu.b)
        assertEquals(0xFF, machine.cpu.a)
    }

    @Test
    fun theRomCantBeChanged() {
        // LD A,$55; LD ($0000),A; LD ($8000),A
        val machine = machine(0x3E, 0x55, 0x32, 0x00, 0x00, 0x32, 0x00, 0x80)
        repeat(3) { machine.step() }
        assertEquals(0x3E, machine.peek(0))
        assertEquals(0x55, machine.peek(0x8000))
    }

    @Test
    fun aFrameStoppedPartwayIsFinishedNextTime() {
        val machine = machine() // NOPs all the way
        assertEquals(false, machine.runFrame(shouldStop = { machine.cpu.pc == 0x100 }))
        assertEquals(0L, machine.ula.frames)
        assertEquals(true, machine.runFrame())
        assertEquals(1L, machine.ula.frames)
        assertEquals(0, machine.ula.cycle)
    }
}
