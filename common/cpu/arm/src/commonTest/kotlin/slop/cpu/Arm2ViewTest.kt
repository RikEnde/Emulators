// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class Arm2ViewTest {
    private val bus = TestBus()

    private fun view(pc: Int, r13: Int = 0xF000, r14: Int = 0, psr: Int = Arm2.USER) =
        Arm2View(ArmState(List(13) { it } + r13 + r14, pc, psr), swiNames = { if (it == 0) "OS_WriteC" else null }) { bus.readWord(it) }

    @Test
    fun findsWhereAnInstructionCalls() {
        bus.poke(0x8000, 0xEB0003FE.toInt(), 0xEA0003FE.toInt(), 0x0B0003FC) // BL &9000 / B &9004 / BLEQ &9000
        assertEquals(0x9000, view(0x8000).callTarget)
        assertNull(view(0x8004).callTarget)
        assertNull(view(0x8008).callTarget, "the condition fails")
        assertEquals(0x9000, view(0x8008, psr = Arm2.Z_BIT).callTarget)
    }

    @Test
    fun findsTheCallsInR14AndBehindOtherDataOnTheStack() {
        bus.poke(0x8000, 0xEB0003FE.toInt()) // BL &9000
        bus.poke(0x9008, 0xEB00003C.toInt()) // BL &9100
        bus.poke(0xF000, 0x1234, 0x8004 or Arm2.C_BIT)
        val cpu = view(0x9100, r14 = 0x900C)
        assertEquals(listOf(0x9100, 0x9008, 0x8000), cpu.callStack(limit = 32))
        assertEquals(listOf(0x9100, 0x9008), cpu.callStack(limit = 2))
    }

    @Test
    fun namesTheRegistersAndFlags() {
        val cpu = view(0x8000, r14 = 0x9004 or Arm2.Z_BIT, psr = Arm2.C_BIT or Arm2.SVC)
        assertEquals((0..12).map { "R$it" } + listOf("SP", "LR", "PC", "PSR"), cpu.registers.map { it.name })
        assertEquals(0xF000, cpu.register("R13")?.value)
        assertEquals(0x9004, cpu.register("LR")?.address, "without the flags")
        assertNull(cpu.register("R16"))
        val psr = cpu.register("PSR")!!
        assertEquals("nzCvif SVC", psr.summary)
        assertEquals(listOf("C" to "1", "Mode" to "SVC"), psr.flags.filter { it.second != "0" })
    }

    @Test
    fun listsCodeWithItsNames() {
        bus.poke(0x8000, 0xEF000000.toInt(), 0xEAFFFFFD.toInt()) // SWI 0 / B &8000
        val names = { address: Int -> if (address == 0x8000) "loop" else null }
        val lines = view(0x8004).code(0x8004, before = 1, after = 1, names)
        assertEquals(listOf("0008000  EF000000  .loop  SWI OS_WriteC", "0008004  EAFFFFFD  B loop"), lines.map { it.listing })
        assertEquals(0x8000, lines[1].target)
        // Nothing comes before address 0.
        assertEquals(listOf(0, 4), view(0).code(0, before = 16, after = 2, names).map { it.address })
    }

    @Test
    fun readsMemoryAsWordsAndBytes() {
        bus.poke(0x8000, 0x44332211)
        assertEquals(listOf(0x11, 0x22, 0x33, 0x44), (0..3).map { view(0).peek(0x8000 + it) })
        assertEquals("44332211 00000000 00000000 00000000", view(0).memoryRow(0x8000))
    }
}
