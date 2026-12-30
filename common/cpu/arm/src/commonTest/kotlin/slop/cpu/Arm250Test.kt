// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the ARM250 adds to the ARM2: SWP. */
class Arm250Test {
    private fun start(bus: TestBus, instruction: Int, vararg registers: Pair<Int, Int>): Arm250 {
        val given = registers.toMap()
        bus.poke(0x100, instruction)
        return Arm250(bus).apply { loadState(List(15) { given[it] ?: 0 }, 0x100, Arm2.SVC) }
    }

    @Test
    fun swapsAWord() {
        val bus = TestBus()
        bus.poke(0x2000, 0x11223344)
        val cpu = start(bus, SWP_R0_R1_R2, 1 to 0x55667788, 2 to 0x2000)
        assertEquals(6, cpu.step(), "1S + 2N + 1I")
        assertEquals(0x11223344, cpu.register(0))
        assertEquals(0x55667788, bus.readWord(0x2000))
        assertEquals(0x104, cpu.pc)
        assertEquals(ArmStep.INSTRUCTION, cpu.lastStep)
    }

    @Test
    fun rotatesAnUnalignedWordAsLdrDoes() {
        val bus = TestBus()
        bus.poke(0x2000, 0x11223344)
        val cpu = start(bus, SWP_R0_R1_R2, 1 to 0x55667788, 2 to 0x2001)
        cpu.step()
        assertEquals(0x44112233, cpu.register(0))
        assertEquals(0x55667788, bus.readWord(0x2000))
    }

    @Test
    fun swapsAByte() {
        val bus = TestBus()
        bus.poke(0x2000, 0x11223344)
        val cpu = start(bus, SWP_R0_R1_R2 or (1 shl 22), 1 to 0x55667788, 2 to 0x2002)
        cpu.step()
        assertEquals(0x22, cpu.register(0))
        assertEquals(0x11883344, bus.readWord(0x2000))
    }

    @Test
    fun swapsARegisterWithItself() {
        val bus = TestBus()
        bus.poke(0x2000, 0x11223344)
        val cpu = start(bus, 0xE1020090.toInt(), 0 to 0x55667788, 2 to 0x2000) // SWP R0,R0,[R2]
        cpu.step()
        assertEquals(0x11223344, cpu.register(0))
        assertEquals(0x55667788, bus.readWord(0x2000))
    }

    @Test
    fun anAbortLeavesTheRegister() {
        val bus = TestBus(abortFrom = 0x8000)
        val cpu = start(bus, SWP_R0_R1_R2, 0 to 5, 1 to 6, 2 to 0x9000)
        cpu.step()
        assertEquals(ArmStep.DATA_ABORT, cpu.lastStep)
        assertEquals(0x108 or Arm2.SVC, cpu.register(14))
        assertEquals(5, cpu.register(0))
        assertTrue(bus.writes.isEmpty())
    }

    @Test
    fun anAddressBeyond26BitsRaisesAnAddressException() {
        val cpu = start(TestBus(), SWP_R0_R1_R2, 2 to 0x04000000)
        cpu.step()
        assertEquals(ArmStep.ADDRESS_EXCEPTION, cpu.lastStep)
    }

    @Test
    fun cacheControlIsUndefined() {
        // MRC CP15,0,R0,C0,C0 reads an ARM3's identity; there is no such register here.
        val cpu = start(TestBus(), 0xEE100F10.toInt())
        cpu.step()
        assertEquals(ArmStep.UNDEFINED, cpu.lastStep)
    }

    private companion object {
        const val SWP_R0_R1_R2 = 0xE1020091.toInt()
    }
}
