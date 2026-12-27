// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 64 KiB of RAM, and a count of the cycles the CPU reports. */
class Z80TestBus : Z80Bus {
    val memory = IntArray(0x10000)
    var cycles = 0L

    /** What an interrupting device puts on the data bus. */
    var vector = 0xFF

    fun poke(address: Int, vararg bytes: Int) = bytes.forEachIndexed { n, byte -> memory[address + n] = byte }

    override fun fetch(address: Int, refresh: Int) = memory[address].also { cycles += 4 }
    override fun read(address: Int) = memory[address].also { cycles += 3 }
    override fun write(address: Int, value: Int) {
        memory[address] = value
        cycles += 3
    }
    override fun input(port: Int) = 0xFF.also { cycles += 4 }
    override fun output(port: Int, value: Int) { cycles += 4 }
    override fun idle(address: Int, cycles: Int) { this.cycles += cycles }
    override fun acknowledgeInterrupt(refresh: Int) = vector.also { cycles += 6 }
}

/** What the recorded results don't cover: more than one instruction, and interrupts. */
class Z80Test {
    private val bus = Z80TestBus()
    private val cpu = Z80(bus)

    private fun start(pc: Int = 0x1000, mode: Int = 1, enabled: Boolean = true, i: Int = 0) =
        cpu.loadState(Z80State(pc = pc, sp = 0x8000, interruptMode = mode, iff1 = enabled, iff2 = enabled, i = i))

    private fun word(address: Int) = bus.memory[address] or (bus.memory[address + 1] shl 8)

    @Test fun runsAProgram() {
        // LD B,10; XOR A; loop: ADD A,B; DJNZ loop; LD ($2000),A; HALT
        bus.poke(0, 0x06, 10, 0xAF, 0x80, 0x10, 0xFD, 0x32, 0x00, 0x20, 0x76)
        cpu.reset()
        while (!cpu.halted) cpu.step()
        assertEquals(55, bus.memory[0x2000])
        assertEquals(10, cpu.pc)
        assertEquals(3L + 7 + 4 + 10 * 4 + 9 * 13 + 8 + 13 + 4, cpu.totalCycles)
        assertEquals(cpu.totalCycles, bus.cycles)
    }

    @Test fun resetStartsAtZeroWithInterruptsOff() {
        start(mode = 2, i = 0x40)
        cpu.requestNmi()
        assertEquals(3, cpu.reset())
        val state = cpu.state()
        assertEquals(listOf(0, 0, 0, 0), listOf(state.pc, state.i, state.r, state.interruptMode))
        assertFalse(state.iff1 || state.iff2)
        cpu.step()
        assertEquals(Z80Step.INSTRUCTION, cpu.lastStep)
    }

    @Test fun mode1InterruptCallsRoutineAt38() {
        start()
        cpu.interruptLine = true
        assertEquals(13, cpu.step())
        assertEquals(Z80Step.INTERRUPT, cpu.lastStep)
        assertEquals(0x38, cpu.pc)
        assertEquals(0x1000, word(0x7FFE))
        assertFalse(cpu.iff1 || cpu.iff2)
        assertEquals(1, cpu.r)
        cpu.step()
        assertEquals(Z80Step.INSTRUCTION, cpu.lastStep, "The line is still active, but interrupts are off")
        assertEquals(cpu.totalCycles, bus.cycles)
    }

    @Test fun mode2InterruptLooksTheRoutineUp() {
        start(mode = 2, i = 0x40)
        bus.vector = 0x12
        bus.poke(0x4012, 0x34, 0x56)
        cpu.interruptLine = true
        assertEquals(19, cpu.step())
        assertEquals(0x5634, cpu.pc)
        assertEquals(0x1000, word(0x7FFE))
    }

    @Test fun mode0InterruptRunsTheDevicesInstruction() {
        start(mode = 0)
        bus.vector = 0xD7 // RST $10
        cpu.interruptLine = true
        assertEquals(13, cpu.step())
        assertEquals(0x10, cpu.pc)
        assertEquals(0x1000, word(0x7FFE))
    }

    @Test fun interruptWaitsUntilOneInstructionAfterEi() {
        start(enabled = false)
        bus.poke(0x1000, 0xFB, 0x00) // EI; NOP
        cpu.interruptLine = true
        cpu.step()
        cpu.step()
        assertEquals(Z80Step.INSTRUCTION, cpu.lastStep)
        assertEquals(0x1002, cpu.pc)
        cpu.step()
        assertEquals(Z80Step.INTERRUPT, cpu.lastStep)
    }

    @Test fun nmiKeepsIff2ForRetn() {
        start()
        bus.poke(0x66, 0xED, 0x45) // RETN
        cpu.interruptLine = true
        cpu.requestNmi()
        assertEquals(11, cpu.step(), "NMI goes before INT")
        assertEquals(Z80Step.NMI, cpu.lastStep)
        assertEquals(0x66, cpu.pc)
        assertTrue(!cpu.iff1 && cpu.iff2)
        cpu.step()
        assertEquals(0x1000, cpu.pc)
        assertTrue(cpu.iff1)
    }

    @Test fun haltIdlesUntilAnInterruptAndReturnsAfterIt() {
        start()
        bus.poke(0x1000, 0x76)
        cpu.step()
        repeat(3) { assertEquals(4, cpu.step()) }
        assertEquals(Z80Step.HALTED, cpu.lastStep)
        assertTrue(cpu.halted)
        assertEquals(4, cpu.r, "Memory is still refreshed")
        cpu.interruptLine = true
        cpu.step()
        assertFalse(cpu.halted)
        assertEquals(0x1001, word(0x7FFE))
    }

    @Test fun interruptAfterLoadingIffClearsParity() {
        for (opcode in listOf(0x57, 0x5F)) { // LD A,I; LD A,R
            bus.poke(0x1000, 0xED, opcode)
            start()
            cpu.step()
            assertTrue(cpu.f and Z80Flag.PARITY != 0)
            cpu.interruptLine = true
            cpu.step()
            assertTrue(cpu.f and Z80Flag.PARITY == 0)
            cpu.interruptLine = false
        }
    }

    @Test fun lastOfSeveralPrefixesCountsAndNoInterruptComesBetween() {
        start()
        bus.poke(0x1000, 0xFD, 0xDD, 0xFD, 0x21, 0x34, 0x12) // LD IY,$1234 after two more prefixes
        cpu.step()
        assertEquals(0x1002, cpu.pc)
        cpu.interruptLine = true
        cpu.requestNmi()
        while (cpu.pc < 0x1006) {
            cpu.step()
            assertEquals(Z80Step.INSTRUCTION, cpu.lastStep)
        }
        assertEquals(0x1234, cpu.iy)
        assertEquals(0, cpu.ix)
        assertEquals(4L + 4 + 14, cpu.totalCycles)
        cpu.step()
        assertEquals(Z80Step.NMI, cpu.lastStep)
    }

    @Test fun edCancelsAPrefix() {
        start()
        bus.poke(0x1000, 0xDD, 0xED, 0x6A) // ADC HL,HL, not ADC IX,IX
        cpu.loadState(cpu.state().copy(af = 0, hl = 0x1111, ix = 0x2222))
        cpu.step()
        assertEquals(0x2222, cpu.state().hl)
        assertEquals(0x2222, cpu.ix)
    }

    @Test fun repeatedCopyLetsInterruptsIn() {
        start()
        bus.poke(0x1000, 0xED, 0xB0) // LDIR
        bus.poke(0x3000, 1, 2, 3)
        cpu.loadState(cpu.state().copy(hl = 0x3000, de = 0x4000, bc = 3))
        assertEquals(21, cpu.step())
        cpu.interruptLine = true
        cpu.step()
        assertEquals(Z80Step.INTERRUPT, cpu.lastStep)
        assertEquals(0x1000, word(0x7FFE))
        cpu.interruptLine = false
        cpu.loadState(cpu.state().copy(pc = 0x1000))
        assertEquals(21, cpu.step())
        assertEquals(16, cpu.step())
        assertEquals(listOf(1, 2, 3), bus.memory.slice(0x4000..0x4002))
        assertEquals(0x1002, cpu.pc)
    }

    @Test fun aCpuCarriesOnFromItsState() {
        // Stopped between a prefix and its instruction, with an NMI waiting.
        start()
        bus.poke(0x1000, 0xDD, 0xDD, 0x23, 0xFB, 0xED, 0xA0, 0x18, 0xFA) // INC IX; EI; LDI; JR
        cpu.step()
        cpu.requestNmi()
        cpu.interruptLine = true
        val out = StateWriter()
        cpu.saveState(out)
        val copyBus = Z80TestBus().also { bus.memory.copyInto(it.memory) }
        val copy = Z80(copyBus)
        val input = StateReader(out.toByteArray())
        copy.restoreState(input)
        assertTrue(input.atEnd)
        repeat(50) {
            assertEquals(cpu.state(), copy.state())
            assertEquals(cpu.totalCycles, copy.totalCycles)
            assertEquals(cpu.lastStep, copy.lastStep)
            assertEquals(cpu.step(), copy.step())
        }
        assertEquals(1, copy.ix)
        assertFailsWith<IllegalArgumentException> { copy.restoreState(StateReader(ByteArray(10))) }
    }

    @Test fun stateShowsItsFlags() {
        val state = Z80State(af = 0x12C5, pc = 0x1234)
        assertEquals("SZyhxPnC", state.flags)
        assertEquals("PC=1234 AF=12C5 BC=0000 DE=0000 HL=0000 IX=0000 IY=0000 SP=FFFF SZyhxPnC", state.summary)
        assertFailsWith<IllegalArgumentException> { Z80State(bc = 0x10000) }
    }
}
