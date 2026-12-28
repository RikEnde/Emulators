// SPDX-License-Identifier: BSD-3-Clause

package spectrum.devkit

import slop.cpu.Z80Disassembler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AssemblerTest {
    private fun assemble(vararg lines: String) = Assembler.assemble(" ORG \$8000\n" + lines.joinToString("\n"))

    /** The code of [lines], in hex. */
    private fun code(vararg lines: String) =
        assemble(*lines).code.joinToString(" ") { (it.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0') }

    private fun mistake(vararg lines: String) = assertFailsWith<SourceError> { assemble(*lines) }.message

    @Test
    fun assemblesEveryKindOfOperand() {
        val expected = mapOf(
            "NOP" to "00", "ld a,b" to "78", "LD (HL),5" to "36 05", "LD HL,\$1234" to "21 34 12", "LD HL,(\$1234)" to "2A 34 12",
            "LD BC,(\$1234)" to "ED 4B 34 12", "LD ( IX + 5 ),7" to "DD 36 05 07", "LD A,(IY-3)" to "FD 7E FD", "LD A,(IX)" to "DD 7E 00",
            "SET 3,(IX+2)" to "DD CB 02 DE", "RLC (IX+2),B" to "DD CB 02 00", "BIT 7,H" to "CB 7C", "EX AF,AF'" to "08", "EX AF,AF ; it's" to "08",
            "EX (SP),IX" to "DD E3", "JP (HL)" to "E9", "JP HL" to "E9", "JP (IX)" to "DD E9", "JP \$8000" to "C3 00 80", "JP NZ,\$8000" to "C2 00 80",
            "JR C,\$8000" to "38 FE", "JR \$" to "18 FE", "DJNZ \$+2" to "10 00", "RST \$38" to "FF", "RST 8*2" to "D7", "IM 2" to "ED 5E",
            "IN A,(\$FE)" to "DB FE", "IN A,(C)" to "ED 78", "OUT (254),A" to "D3 FE", "OUT (C),0" to "ED 71", "OUT (C),D" to "ED 51",
            "SUB A,B" to "90", "SUB B" to "90", "CP 'A'" to "FE 41", "CP ';'" to "FE 3B", "LD A,\"'\"" to "3E 27", "LD A,-1" to "3E FF",
            "SLL B" to "CB 30", "LD A,IXH" to "DD 7C", "ADD HL,SP" to "39", "LD A,(2+3)*4" to "3E 14", "LD A,((2+3)*4)" to "3A 14 00",
            "LD I,A" to "ED 47", "RET M" to "F8", "LDIR" to "ED B0", "AND ~1" to "E6 FE", "AND ~1&\$FF" to "E6 FE",
        )
        for ((source, hex) in expected) assertEquals(hex, code(source), source)
    }

    @Test
    fun labelsConstantsAndData() {
        val assembly = assemble(
            "size = later-table ; a comment, with 'quotes'",
            "colour EQU 2",
            "start: LD HL,table",
            "again",
            " LD A,<table : ".trimEnd(' ', ':'),
            " LD B,>table",
            "  jr again",
            "table DEFB 1,\"a;b\",'c',\"say \"\"hi\"\"\",-1",
            "later: DEFW \$1234,start,$",
            " DS 2",
            " DEFS colour,\$FF",
            " DB size",
        )
        val code = assembly.code.map { it.toInt() and 0xFF }
        assertEquals(listOf(0x21, 9, 0x80, 0x3E, 9, 0x06, 0x80, 0x18, 0xFA), code.take(9))
        val table = listOf(1) + "a;bcsay \"hi\"".map { it.code } + 0xFF
        assertEquals(table, code.subList(9, 9 + table.size))
        val later = 9 + table.size
        assertEquals(listOf(0x34, 0x12, 0, 0x80, later, 0x80, 0, 0, 0xFF, 0xFF, table.size), code.drop(later))
        assertEquals(setOf("start", "again", "table", "later"), assembly.labels)
        assertEquals(mapOf("size" to table.size, "colour" to 2, "again" to 0x8003), assembly.symbols - setOf("start", "table", "later"))
        assertEquals(listOf(AssembledLine(0x8000, 3, 4), AssembledLine(0x8003, 2, 6), AssembledLine(0x8005, 2, 7), AssembledLine(0x8007, 2, 8)), assembly.lines)
    }

    @Test
    fun blocksAreFilledUpBetween() {
        assertEquals("00 00 00 C9", code(" NOP", " ORG \$8003", " RET"))
        assertEquals("line 4: There is code at \$8000 already", mistake("NOP", " ORG \$8000", " NOP"))
    }

    @Test
    fun mistakesSayWhereAndWhat() {
        val expected = mapOf(
            "LD A,nowhere" to "No such label or constant: nowhere",
            "LD A,256" to "256 is $100, which doesn't fit",
            "LD (IX+128),A" to "0+128 is $80, which doesn't fit",
            "JR \$+200" to "\$+200 is too far for JR: 198 bytes, not -128 to 127",
            "BIT 8,A" to "There is no instruction BIT 8,A",
            "LD (HL),(HL)" to "There is no instruction LD (HL),(HL)",
            "MOV A,B" to "There is no instruction MOV",
            "start MOV" to "There is no instruction start",
            "HL: NOP" to "HL can't be a name, as it means something already",
            "x EQU 1\nx EQU 2" to null,
            "LD A,\"abc" to "A string has no end",
            "LD A,1/0" to "Division by zero",
            "LD A,€" to "Unexpected '€'",
            "DEFB \"π\",1" to "The Spectrum has no character 'π'",
            "ORG later\nlater NOP" to "ORG can't use later: define it before this line",
            "LD A," to "Something is missing next to a comma",
        )
        for ((source, message) in expected) {
            assertEquals(if (message == null) "line 3: x is already defined, on line 2" else "line 2: $message", mistake(source))
        }
        assertEquals("line 1: ${Expression.NO_ORG}", assertFailsWith<SourceError> { Assembler.assemble("start NOP") }.message)
        assertEquals("line 1: Nothing was assembled", assertFailsWith<SourceError> { Assembler.assemble("") }.message)
    }

    /** Whatever the disassembler shows can be assembled again, except where two opcodes do the same. */
    @Test
    fun assemblesWhatTheDisassemblerShows() {
        for (prefix in listOf(listOf(), listOf(0xCB), listOf(0xED), listOf(0xDD), listOf(0xFD, 0xCB, 0x85))) {
            for (opcode in 0..0xFF) {
                val bytes = prefix + opcode + listOf(0x34, 0x12, 0x56)
                val shown = Z80Disassembler({ bytes.getOrElse(it - 0x8000) { 0 } }).instruction(0x8000)
                val again = assemble(shown.text).code.map { it.toInt() and 0xFF }
                val text = Z80Disassembler({ again.getOrElse(it - 0x8000) { 0 } }).instruction(0x8000).text
                assertEquals(shown.text, text)
                if (shown.documented && prefix != listOf(0xED)) assertEquals(shown.bytes, again, shown.text)
            }
        }
    }
}
