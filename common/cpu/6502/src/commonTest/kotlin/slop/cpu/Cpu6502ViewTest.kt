// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class Cpu6502ViewTest {
    private val memory = IntArray(0x10000)

    private fun view(state: CpuState) = Cpu6502View(state) { memory[it and 0xFFFF] }

    private fun put(address: Int, vararg bytes: Int) = bytes.forEachIndexed { i, byte -> memory[address + i] = byte }

    @Test
    fun findsWhereAnInstructionCalls() {
        put(0x2000, 0x20, 0x34, 0x12) // JSR $1234
        put(0x2003, 0x4C, 0x34, 0x12) // JMP $1234
        assertEquals(0x1234, view(CpuState(programCounter = 0x2000)).callTarget)
        assertNull(view(CpuState(programCounter = 0x2003)).callTarget)
    }

    @Test
    fun findsTheCallsBehindOtherDataOnTheStack() {
        put(0x2000, 0x20, 0x00, 0x30) // JSR $3000
        put(0x3000, 0x20, 0x00, 0x40) // JSR $4000
        // From $4000: a byte pushed there, then the return addresses, which are each JSR's last byte.
        put(0x1FB, 0x99, 0x02, 0x30, 0x02, 0x20)
        val cpu = view(CpuState(programCounter = 0x4000, stackPointer = 0xFA))
        assertEquals(listOf(0x4000, 0x3000, 0x2000), cpu.callStack(limit = 32))
        assertEquals(listOf(0x4000, 0x3000), cpu.callStack(limit = 2))
    }

    @Test
    fun namesTheFlags() {
        val status = view(CpuState(status = 0xA1)).registers.single { it.name == "P" }
        assertEquals("Nv-bdizC", status.summary)
        assertEquals(listOf("N", "C"), status.flags.filter { it.second == "1" }.map { it.first })
    }

    @Test
    fun listsCodeWithItsNames() {
        put(0x2000, 0xA2, 0x01, 0x20, 0xEE, 0xFF) // LDX #1 / JSR $FFEE
        val names = { address: Int -> mapOf(0x2000 to "start", 0xFFEE to "OSWRCH")[address] }
        val lines = view(CpuState(programCounter = 0x2002)).code(0x2002, before = 1, after = 1, names)
        assertEquals(listOf("2000  A2 01     LDX #$01  ; start", "2002  20 EE FF  JSR OSWRCH"), lines.map { it.listing })
        assertEquals(0xFFEE, lines[1].target)
    }

    @Test
    fun listsTheStackFromTheNextPull() {
        put(0x1FE, 0x12, 0x34)
        assertEquals("01FE  12\n01FF  34", view(CpuState(stackPointer = 0xFD)).stackText(rows = 32))
        assertEquals("01FE  12", view(CpuState(stackPointer = 0xFD)).stackText(rows = 1))
        assertEquals("(empty)", view(CpuState(stackPointer = 0xFF)).stackText(rows = 32))
    }
}
