// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Z80DisassemblerTest {
    private val memory = IntArray(0x10000)

    private fun at(address: Int, vararg bytes: Int): Z80Disassembler {
        bytes.forEachIndexed { n, byte -> memory[(address + n) and 0xFFFF] = byte }
        return Z80Disassembler({ memory[it] })
    }

    private fun decode(vararg bytes: Int) = at(0x8000, *bytes).instruction(0x8000).also {
        assertEquals(bytes.size, it.length, it.toString())
    }

    private fun text(vararg bytes: Int): String = decode(*bytes).text

    @Test fun everyKindOfOperand() {
        assertEquals("NOP", text(0x00))
        assertEquals("LD B,C", text(0x41))
        assertEquals("LD A,\$41", text(0x3E, 0x41))
        assertEquals("LD HL,\$1234", text(0x21, 0x34, 0x12))
        assertEquals("LD (HL),A", text(0x77))
        assertEquals("LD A,(DE)", text(0x1A))
        assertEquals("LD (\$5C00),A", text(0x32, 0x00, 0x5C))
        assertEquals("LD BC,(\$5C00)", text(0xED, 0x4B, 0x00, 0x5C))
        assertEquals("ADD A,B", text(0x80))
        assertEquals("SUB B", text(0x90))
        assertEquals("ADD HL,SP", text(0x39))
        assertEquals("EX AF,AF'", text(0x08))
        assertEquals("EX (SP),HL", text(0xE3))
        assertEquals("OUT (\$FE),A", text(0xD3, 0xFE))
        assertEquals("IN B,(C)", text(0xED, 0x40))
        assertEquals("BIT 7,(HL)", text(0xCB, 0x7E))
        assertEquals("IM 2", text(0xED, 0x5E))
        assertEquals("RST \$10", text(0xD7))
        assertEquals("JP (HL)", text(0xE9))
        assertEquals("LDIR", text(0xED, 0xB0))
    }

    @Test fun jumpsShowTheirDestination() {
        assertEquals("CALL NZ,\$1234", text(0xC4, 0x34, 0x12))
        assertEquals("RET C", text(0xD8))
        assertEquals("JR \$8000", text(0x18, 0xFE))
        assertEquals("JR C,\$8012", text(0x38, 0x10))
        assertEquals("DJNZ \$7FFF", text(0x10, 0xFD))
        assertEquals(0x8012, decode(0x38, 0x10).target)
        assertEquals("JR \$0001", at(0xFFFE, 0x18, 0x01).instruction(0xFFFE).text)
    }

    @Test fun prefixesPutIxOrIyInPlaceOfHl() {
        assertEquals("LD IX,\$1234", text(0xDD, 0x21, 0x34, 0x12))
        assertEquals("LD IY,(\$1234)", text(0xFD, 0x2A, 0x34, 0x12))
        assertEquals("ADD IX,IX", text(0xDD, 0x29))
        assertEquals("JP (IY)", text(0xFD, 0xE9))
        assertEquals("LD A,(IX+\$05)", text(0xDD, 0x7E, 0x05))
        assertEquals("LD H,(IY-\$01)", text(0xFD, 0x66, 0xFF))
        assertEquals("LD (IX-\$80),\$12", text(0xDD, 0x36, 0x80, 0x12))
        assertEquals("SET 3,(IX+\$05)", text(0xDD, 0xCB, 0x05, 0xDE))
        assertTrue(decode(0xDD, 0xCB, 0x05, 0xDE).documented)
        assertTrue(decode(0xDD, 0x7E, 0x05).documented)
    }

    @Test fun undocumentedInstructionsAreMarked() {
        for ((bytes, text) in listOf(
            listOf(0xCB, 0x30) to "SLL B",
            listOf(0xED, 0x70) to "IN F,(C)",
            listOf(0xED, 0x71) to "OUT (C),0",
            listOf(0xED, 0x00) to "NOP",
            listOf(0xDD, 0x7C) to "LD A,IXH",
            listOf(0xFD, 0x2E, 0x12) to "LD IYL,\$12",
            listOf(0xDD, 0xCB, 0x05, 0x00) to "RLC (IX+\$05),B",
            listOf(0xDD, 0xCB, 0x05, 0x41) to "BIT 0,(IX+\$05)",
            // Prefixes that change nothing.
            listOf(0xDD, 0xEB) to "EX DE,HL",
            listOf(0xDD, 0x41) to "LD B,C",
            listOf(0xDD, 0xED, 0x44) to "NEG",
        )) {
            val instruction = decode(*bytes.toIntArray())
            assertEquals(text, instruction.text)
            assertFalse(instruction.documented, text)
        }
        assertEquals("8000  DD 7C       *LD A,IXH", decode(0xDD, 0x7C).toString())
        assertEquals(
            listOf("NOP", "NOP", "INC IY"),
            at(0x9000, 0xFD, 0xDD, 0xFD, 0x23).instructions(0x9000, 3).map { it.text },
        )
    }

    /** The CPU and the disassembler must agree where each instruction ends. */
    @Test fun lengthsMatchTheCpu() {
        val jumps = Regex("(JP|JR|DJNZ|CALL|RET|RETN|RETI|RST)( .*)?")
        val bus = Z80TestBus()
        val cpu = Z80(bus)
        val disassembler = Z80Disassembler({ bus.memory[it] })
        var checked = 0
        val mainTable = listOf(listOf(), listOf(0xDD), listOf(0xFD))
        val otherTables = listOf(listOf(0xCB), listOf(0xED), listOf(0xDD, 0xCB, 0x05), listOf(0xFD, 0xCB, 0x05))
        for (prefix in mainTable + otherTables) {
            for (opcode in 0..0xFF) {
                if (prefix in mainTable && opcode in listOf(0xCB, 0xDD, 0xED, 0xFD)) continue
                bus.memory.fill(0)
                bus.poke(0x8000, *(prefix + opcode).toIntArray())
                val instruction = disassembler.instruction(0x8000)
                if (jumps.matches(instruction.text)) continue
                // One round is left of anything that repeats.
                val lastRound = if (instruction.text in listOf("INIR", "INDR", "OTIR", "OTDR")) 0x0100 else 1
                cpu.loadState(Z80State(pc = 0x8000, sp = 0x7000, hl = 0x4000, de = 0x5000, bc = lastRound))
                cpu.step()
                assertEquals(instruction.next, cpu.pc, instruction.toString())
                checked++
            }
        }
        assertTrue(checked > 1500)
    }

    @Test fun listsARange() {
        // LD HL,$4000; loop: LD (HL),$FF; INC L; JR NZ,loop; RET
        val disassembler = at(0x8000, 0x21, 0x00, 0x40, 0x36, 0xFF, 0x2C, 0x20, 0xFB, 0xC9)
        assertEquals(
            """
            8000  21 00 40     LD HL,${'$'}4000
            8003  36 FF        LD (HL),${'$'}FF
            8005  2C           INC L
            8006  20 FB        JR NZ,${'$'}8003
            8008  C9           RET
            """.trimIndent(),
            disassembler.listing(0x8000, 0x8008),
        )
        // The same code, copied to $C000 before it runs.
        val moved = disassembler.range(0x8000, 0x8008, origin = 0xC000)
        assertEquals("C006  20 FB        JR NZ,\$C003", moved[3].toString())
    }

    @Test fun labelsNameAddresses() {
        at(0x8000, 0xCD, 0x6B, 0x0D, 0x3A, 0x08, 0x5C, 0xD7, 0x21, 0x6B, 0x0D)
        val names = mapOf(0x0D6B to "CLS", 0x5C08 to "LAST_K", 0x10 to "PRINT")
        val code = Z80Disassembler({ memory[it] }, { names[it] }).instructions(0x8000, 4)
        assertEquals(listOf("CALL CLS", "LD A,(LAST_K)", "RST PRINT", "LD HL,\$0D6B"), code.map { it.text })
        assertEquals(listOf(0x0D6B, 0x5C08, 0x10), code.take(3).map { it.target })
        assertNull(code[3].target, "It may be just a number")
    }

    @Test fun findsTheInstructionsBeforeAnAddress() {
        // LD A,$3E; LD ($1234),A; INC (IX+$05)
        val disassembler = at(0x8000, 0x3E, 0x3E, 0x32, 0x34, 0x12, 0xDD, 0x34, 0x05)
        val before = disassembler.before(0x8008, 3)
        assertEquals(listOf("LD (\$1234),A", "INC (IX+\$05)"), before.takeLast(2).map { it.text })
        assertEquals(0x8008, before.last().next)
        // Wherever it starts, it ends up at the last $21, LD HL, which needs two more bytes.
        assertTrue(at(0x9000, 0x21, 0x3E, 0x21, 0x21).before(0x9004, 1).isEmpty())
    }
}
