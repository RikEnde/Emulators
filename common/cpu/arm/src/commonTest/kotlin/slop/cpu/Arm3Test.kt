// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What the ARM3 adds to the ARM2: SWP, coprocessor 15 and the cache. It runs
 * at 24 MHz here, with memory at 12, so that a memory clock is two of its own.
 */
class Arm3Test {
    private val bus = TestBus()
    private val cpu = Arm3(bus, processorMHz = 24, memoryMHz = 12)

    private fun load(vararg program: Int, mode: Int = Arm2.SVC, registers: Map<Int, Int> = emptyMap()) {
        bus.poke(START, *program)
        cpu.loadState(List(15) { registers[it] ?: 0 }, START, mode or Arm2.I_BIT or Arm2.F_BIT)
    }

    /** Turn the cache on for all of memory, by a program elsewhere, and leave it empty. */
    private fun cacheOn(cacheable: Int = -1, disruptive: Int = 0) {
        bus.poke(0x400, mcr(3, 0), mcr(5, 1), mcr(2, 2), mcr(1, 2))
        cpu.loadState(List(15) { listOf(cacheable, disruptive, 1).getOrElse(it) { 0 } }, 0x400, Arm2.SVC)
        repeat(4) { cpu.step() }
        assertTrue(cpu.cacheOn)
    }

    @Test
    fun hasSwp() {
        bus.poke(0x2000, 0x11223344)
        load(0xE1020091.toInt(), registers = mapOf(1 to 0x55667788, 2 to 0x2000)) // SWP R0,R1,[R2]
        cpu.step()
        assertEquals(0x11223344, cpu.register(0))
        assertEquals(0x55667788, bus.readWord(0x2000))
    }

    @Test
    fun coprocessor15SaysItIsAnArm3() {
        load(mrc(0, 3))
        cpu.step()
        assertEquals(0x41560300, cpu.register(3))
        assertEquals(START + 4, cpu.pc)
        assertEquals(ArmStep.INSTRUCTION, cpu.lastStep)
    }

    @Test
    fun theCacheRegistersReadBack() {
        load(mcr(3, 0), mcr(4, 1), mcr(5, 2), mrc(3, 4), mrc(4, 5), mrc(5, 6), registers = mapOf(0 to 0x11, 1 to 0x22, 2 to 0x33))
        repeat(6) { cpu.step() }
        assertEquals(listOf(0x11, 0x22, 0x33), (4..6).map { cpu.register(it) })
    }

    @Test
    fun coprocessor15IsUndefinedInUserMode() {
        load(mrc(0, 3), mode = Arm2.USER)
        cpu.step()
        assertEquals(ArmStep.UNDEFINED, cpu.lastStep)
    }

    @Test
    fun otherCoprocessorInstructionsAreUndefined() {
        // An MRC from CP1, a CDP of CP15, and an LDC of CP15.
        for (instruction in listOf(0xEE100110, 0xEE000F00, 0xEC100F00)) {
            load(instruction.toInt())
            cpu.step()
            assertEquals(ArmStep.UNDEFINED, cpu.lastStep, instruction.toString(16))
        }
    }

    @Test
    fun withTheCacheOffItKeepsMemorysTime() {
        load(NOP, NOP, LDR_R0_R1, registers = mapOf(1 to 0x2000))
        cpu.step() // getting in step with memory
        assertEquals(1 * 2, cpu.step(), "1S")
        assertEquals(4 * 2, cpu.step(), "1S + 1N + 1I")
    }

    @Test
    fun aLineIsFetchedOnce() {
        cacheOn()
        load(NOP, NOP, NOP, NOP, branchBack(4))
        val first = List(4) { cpu.step() }
        // Up to two memory clocks to get in step, then an N cycle.
        assertTrue(first[0] in 6..8, "${first[0]}")
        assertEquals(listOf(2, 2, 2), first.drop(1), "the rest of the line, as it comes in")
        // The branch, whose own line is still coming in when the program goes back, and once round.
        repeat(1 + 5) { cpu.step() }
        assertEquals(listOf(1, 1, 1, 1), List(4) { cpu.step() }, "from the cache")
        assertEquals(3, cpu.step(), "a branch, and the two fetches it wastes")
    }

    @Test
    fun theProcessorGoesOnAtTheWordItWanted() {
        cacheOn()
        load(NOP, NOP, NOP, NOP, branchBack(4))
        cpu.loadState(List(15) { 0 }, START + 8, Arm2.SVC)
        val clocks = cpu.step()
        assertTrue(clocks in 10..12, "in step, 1N + 2S: $clocks")
        assertEquals(2, cpu.step())
    }

    @Test
    fun dataIsCachedToo() {
        cacheOn()
        load(LDR_R0_R1, LDR_R0_R1, LDR_R0_R1, NOP, registers = mapOf(1 to 0x2000))
        repeat(2) { cpu.step() }
        assertEquals(3, cpu.step(), "a fetch, a read and an internal cycle")
    }

    @Test
    fun writesGoToMemory() {
        cacheOn()
        load(NOP, STR_R0_R1, STR_R0_R1, NOP, registers = mapOf(0 to 5, 1 to 0x2000))
        repeat(2) { cpu.step() }
        val clocks = cpu.step()
        assertTrue(clocks in 7..9, "a fetch, getting in step, and 1N: $clocks")
        assertEquals(5, bus.readWord(0x2000))
    }

    @Test
    fun onlyCacheableAreasAreCached() {
        cacheOn(cacheable = 0)
        load(NOP, branchBack(1))
        repeat(4) { cpu.step() }
        assertTrue(cpu.step() > 4)
    }

    @Test
    fun aFlushEmptiesTheCache() {
        cacheOn()
        load(NOP, NOP, NOP, mcr(1, 0), branchBack(4))
        repeat(10) { cpu.step() }
        assertTrue(cpu.step() > 4, "the line has to come from memory again")
    }

    @Test
    fun aWriteToADisruptiveAreaEmptiesTheCache() {
        for ((disruptive, emptied) in listOf(0 to false, 1 to true)) {
            cacheOn(disruptive = disruptive)
            load(NOP, NOP, NOP, STR_R0_R1, branchBack(4), registers = mapOf(1 to 0x2000))
            repeat(10) { cpu.step() }
            assertEquals(emptied, cpu.step() > 4)
        }
    }

    @Test
    fun resetTurnsTheCacheOff() {
        cacheOn()
        cpu.reset()
        assertFalse(cpu.cacheOn)
    }

    @Test
    fun theClocksAddUp() {
        // At 25 MHz to 12 no memory clock is a whole number of processor clocks.
        val cpu = Arm3(bus, processorMHz = 25, memoryMHz = 12)
        bus.poke(START, *IntArray(2000) { NOP })
        cpu.loadState(List(15) { 0 }, START, Arm2.SVC)
        cpu.step()
        val clocks = (0 until 1200).sumOf { cpu.step() }
        assertEquals(2500, clocks, "1200 clocks at 12 MHz")
    }

    @Test
    fun aRestoredCpuKeepsTheSameTime() {
        cacheOn()
        load(LDR_R0_R1, NOP, STR_R0_R1, NOP, NOP, branchBack(5), registers = mapOf(1 to 0x2000))
        repeat(3) { cpu.step() }
        val saved = StateWriter().also { cpu.saveState(it) }.toByteArray()
        val copy = Arm3(bus, processorMHz = 24, memoryMHz = 12)
        val input = StateReader(saved)
        copy.restoreState(input)
        assertTrue(input.atEnd)
        assertEquals(List(50) { cpu.step() }, List(50) { copy.step() })
        assertContentEquals(
            StateWriter().also { cpu.saveState(it) }.toByteArray(),
            StateWriter().also { copy.saveState(it) }.toByteArray(),
        )
    }

    private companion object {
        const val START = 0x8000
        const val NOP = 0xE1A00000.toInt() // MOV R0,R0
        const val LDR_R0_R1 = 0xE5910000.toInt()
        const val STR_R0_R1 = 0xE5810000.toInt()

        /** B back to [START], from [words] words on. */
        fun branchBack(words: Int) = 0xEA000000.toInt() or (-(words + 2) and 0xFFFFFF)

        fun mcr(register: Int, rd: Int) = 0xEE000F10.toInt() or (register shl 16) or (rd shl 12)
        fun mrc(register: Int, rd: Int) = mcr(register, rd) or (1 shl 20)
    }
}
