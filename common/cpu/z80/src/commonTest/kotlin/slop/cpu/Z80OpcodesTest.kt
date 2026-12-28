// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Z80OpcodesTest {
    private val all = Z80Opcodes.operations.flatMap(Z80Opcodes::forms)

    /** The way the disassembler would show [form] at $8000, with $05 for a displacement and $1234 for a number. */
    private fun text(form: Z80Form) = form.operation + form.operands.joinToString(",", " ") {
        when (it.kind) {
            Z80OperandKind.FIXED -> it.text
            Z80OperandKind.NUMBER -> if (form.operation == "RST") "$" + hex2(it.number) else "${it.number}"
            Z80OperandKind.INDEXED -> "(${it.text}+$05)"
            Z80OperandKind.BYTE -> "$34"
            Z80OperandKind.WORD -> "$1234"
            Z80OperandKind.AT_WORD -> "($1234)"
            Z80OperandKind.AT_BYTE -> "($34)"
            Z80OperandKind.RELATIVE -> "$8036"
        }
    }.trimEnd()

    @Test
    fun theDisassemblerReadsEveryFormBack() {
        for (form in all) {
            val bytes = form.encode(displacement = 5, number = 0x1234)
            assertEquals(form.size, bytes.size, text(form))
            val shown = Z80Disassembler({ bytes.getOrElse(it - 0x8000) { 0 } }).instruction(0x8000)
            assertEquals(text(form), shown.text)
            assertEquals(form.size, shown.length, shown.text)
            assertEquals(form.documented, shown.documented, shown.text)
        }
    }

    @Test
    fun everyInstructionHasAForm() {
        val texts = all.map(::text).toSet()
        assertEquals(all.size, texts.size)
        val missing = mutableListOf<String>()
        for (prefix in listOf(listOf(), listOf(0xCB), listOf(0xED), listOf(0xDD), listOf(0xFD), listOf(0xDD, 0xCB, 5), listOf(0xFD, 0xCB, 5))) {
            for (opcode in 0..0xFF) {
                // After the other prefixes, an opcode the prefix doesn't change is shown as it is without.
                val bytes = prefix + opcode + if (prefix.size == 1 && prefix[0] in listOf(0xDD, 0xFD) && takesIndex(opcode)) listOf(5, 0x34, 0x12) else listOf(0x34, 0x12)
                val shown = Z80Disassembler({ bytes.getOrElse(it - 0x8000) { 0 } }).instruction(0x8000)
                if (opcode in listOf(0xCB, 0xDD, 0xED, 0xFD) && prefix.size < 2) continue
                if (shown.text.replace("$8037", "$8036") !in texts) missing += "$shown"
            }
        }
        assertEquals(emptyList(), missing)
    }

    /** With (HL) in it, which becomes (IX+d). */
    private fun takesIndex(opcode: Int) = Z80InstructionSet.main[opcode]
        ?.let { Z80Operand.AT_HL == it.first || Z80Operand.AT_HL == it.second } == true

    @Test
    fun theShortestAndDocumentedOpcodeIsTaken() {
        fun encode(operation: String, vararg operands: Any) = Z80Opcodes.forms(operation).single { form ->
            form.operands.map { if (it.kind == Z80OperandKind.FIXED) it.text else it.kind } == operands.toList()
        }.encode(number = 0x1234)
        assertEquals(listOf(0x2A, 0x34, 0x12), encode("LD", "HL", Z80OperandKind.AT_WORD))
        assertEquals(listOf(0xED, 0x44), encode("NEG"))
        assertEquals(listOf(0x00), encode("NOP"))
        assertTrue("SLL" in Z80Opcodes.operations && "NONE" !in Z80Opcodes.operations)
    }
}
