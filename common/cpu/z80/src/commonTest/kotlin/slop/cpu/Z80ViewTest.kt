// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Z80ViewTest {
    private val memory = IntArray(0x10000)

    private fun view(state: Z80State) = Z80View(state) { memory[it] }

    private fun put(address: Int, vararg bytes: Int) = bytes.forEachIndexed { n, byte -> memory[address + n] = byte }

    @Test fun showsTheRegisters() {
        val view = view(
            Z80State(
                af = 0x41C5, bc = 0x1234, hl = 0x5678, ix = 0x9ABC, iy = 0x5C3A, sp = 0xFF40, pc = 0x8000,
                de2 = 0xDDEE, i = 0x3F, r = 0x12, interruptMode = 1, iff1 = true,
            ),
        )
        assertEquals(
            """
            PC  8000  SP  FF40  IX  9ABC  IY  5C3A
            AF  41C5  BC  1234  DE  0000  HL  5678
            AF' 0000  BC' 0000  DE' DDEE  HL' 0000
            Flags SZyhxPnC
            I 3F   R 12   IM 1   interrupts on
            """.trimIndent(),
            view.registerText,
        )
        val lines = view.registerText.lines()
        assertEquals(Z80View.KIND.registerRows, lines.size)
        assertTrue(lines.all { it.length <= Z80View.KIND.registerColumns })
        val flags = view.registers.single { it.name == "F" }.flags
        assertEquals(listOf("S", "Z", "P/V", "C"), flags.filter { it.second == "1" }.map { it.first })
    }

    @Test fun knowsRegistersByAllTheirNames() {
        val view = view(Z80State(af = 0x4100, bc = 0x1234, ix = 0x9ABC, hl2 = 0x5678))
        val expected = mapOf(
            "A" to 0x41, "AF" to 0x4100, "BC" to 0x1234, "B" to 0x12, "C" to 0x34, "IXH" to 0x9A, "IXL" to 0xBC, "HL'" to 0x5678,
        )
        for ((name, value) in expected) assertEquals(value, view.register(name)?.value, name)
        assertNull(view.register("X"))
    }

    @Test fun findsWhereAnInstructionCalls() {
        put(0x8000, 0xCC, 0x34, 0x12) // CALL Z,$1234
        put(0x8003, 0xD7) // RST $10
        put(0x8004, 0xC3, 0x34, 0x12) // JP $1234
        assertEquals(0x1234, view(Z80State(pc = 0x8000, af = Z80Flag.ZERO)).callTarget)
        assertNull(view(Z80State(pc = 0x8000, af = 0)).callTarget)
        assertEquals(0x10, view(Z80State(pc = 0x8003)).callTarget)
        assertNull(view(Z80State(pc = 0x8004)).callTarget)
    }

    @Test fun findsTheCallsBehindOtherDataOnTheStack() {
        put(0x8000, 0xCD, 0x00, 0x90) // CALL $9000
        put(0x9000, 0xD7) // RST $10
        // From $0010: a pair pushed there, then the return addresses.
        put(0xFF00, 0x99, 0x99, 0x01, 0x90, 0x03, 0x80)
        val view = view(Z80State(pc = 0x0010, sp = 0xFF00))
        assertEquals(listOf(0x0010, 0x9000, 0x8000), view.callStack(limit = 32))
        assertEquals(listOf(0x0010, 0x9000), view.callStack(limit = 2))
        assertEquals("FF00  9999\nFF02  9001", view.stackText(rows = 2))
        assertEquals("FFFE  0000", view(Z80State(sp = 0xFFFE)).stackText(rows = 8))
        assertEquals("(empty)", view(Z80State(sp = 0xFFFF)).stackText(rows = 8))
    }

    @Test fun listsCodeWithItsNames() {
        put(0x8000, 0x3E, 0x02, 0xCD, 0x01, 0x16) // LD A,2; CALL $1601
        val names = { address: Int -> mapOf(0x8000 to "start", 0x1601 to "CHAN_OPEN")[address] }
        val lines = view(Z80State(pc = 0x8002)).code(0x8002, before = 1, after = 1, names)
        assertEquals(
            listOf("8000  3E 02        LD A,\$02  ; start", "8002  CD 01 16     CALL CHAN_OPEN"),
            lines.map { it.listing },
        )
        assertEquals(0x1601, lines[1].target)
        assertEquals("3E 02 CD 01 16 00 00 00  00 00 00 00 00 00 00 00", view(Z80State()).memoryRow(0x8000))
    }

    @Test fun keepsTheMemoryItWasMadeWith() {
        val bus = Z80TestBus()
        val cpu = Z80(bus)
        bus.memory[0] = 0x76
        val view = Z80View(cpu) { bus.memory[it] }
        assertEquals("instruction", view.lastStep)
        cpu.step()
        bus.memory[0] = 0
        assertEquals(0x76, view.peek(0))
        assertEquals("instruction (HALT)", Z80View(cpu) { bus.memory[it] }.lastStep)
        cpu.step()
        assertEquals("waited (HALT)", Z80View(cpu) { bus.memory[it] }.lastStep)
    }
}
