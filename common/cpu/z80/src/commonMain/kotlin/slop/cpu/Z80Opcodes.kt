// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import slop.cpu.Z80Operand.*
import slop.cpu.Z80Operation.*

/** What can be written for an operand of a [Z80Form]. */
enum class Z80OperandKind {
    /** Exactly [Z80FormOperand.text], such as `A`, `(HL)` or `NZ`. */
    FIXED,

    /** Exactly [Z80FormOperand.number]: a bit, an interrupt mode or the address of an `RST`. */
    NUMBER,

    /** `(IX+d)` or `(IY+d)`, with IX or IY in [Z80FormOperand.text]. */
    INDEXED,

    /** A byte, or a word. */
    BYTE, WORD,

    /** An address or a port in brackets. */
    AT_WORD, AT_BYTE,

    /** An address to jump to; the instruction holds the distance to it. */
    RELATIVE,
}

data class Z80FormOperand(val kind: Z80OperandKind, val text: String = "", val number: Int = 0)

/** One way to write [operation], for an assembler, and its opcode. */
class Z80Form internal constructor(
    val operation: String,
    val operands: List<Z80FormOperand>,
    private val prefixes: List<Int>,
    private val opcode: Int,
    val documented: Boolean,
) {
    private val indexed = operands.any { it.kind == Z80OperandKind.INDEXED }

    /** How many bytes its number takes, after the opcode. */
    private val numberSize = when {
        operands.any { it.kind == Z80OperandKind.WORD || it.kind == Z80OperandKind.AT_WORD } -> 2
        operands.any { it.kind == Z80OperandKind.BYTE || it.kind == Z80OperandKind.AT_BYTE || it.kind == Z80OperandKind.RELATIVE } -> 1
        else -> 0
    }

    /** The length of the instruction in bytes. */
    val size: Int = prefixes.size + 1 + (if (indexed) 1 else 0) + numberSize

    /** The instruction, with [displacement] for its index register and [number] for the operand that is one, if it has them. */
    fun encode(displacement: Int = 0, number: Int = 0): List<Int> = buildList {
        addAll(prefixes)
        // After DD CB the displacement comes before the opcode.
        val early = indexed && prefixes.size == 2
        if (early) add(displacement and 0xFF)
        add(opcode)
        if (indexed && !early) add(displacement and 0xFF)
        if (numberSize > 0) add(number and 0xFF)
        if (numberSize > 1) add((number shr 8) and 0xFF)
    }
}

/**
 * Every instruction as an assembler has it, from the [Z80InstructionSet] that
 * the CPU and the disassembler use. Where several opcodes do the same, this has
 * the documented one, and the shortest.
 */
object Z80Opcodes {
    private val forms: Map<String, List<Z80Form>> = buildList {
        for (opcode in 0..0xFF) Z80InstructionSet.main[opcode]?.let { add(plain(it, emptyList(), opcode)) }
        for (opcode in 0..0xFF) add(plain(Z80InstructionSet.cb[opcode], listOf(0xCB), opcode))
        for (opcode in 0..0xFF) Z80InstructionSet.ed[opcode]?.let { add(plain(it, listOf(0xED), opcode)) }
        for ((prefix, index) in listOf(0xDD to "IX", 0xFD to "IY")) {
            for (opcode in 0..0xFF) Z80InstructionSet.main[opcode]?.let { indexed(it, prefix, index, opcode) }?.let(::add)
            for (opcode in 0..0xFF) indexedCb(prefix, index, opcode)?.let(::add)
        }
    }.sortedByDescending { it.documented }.distinctBy { it.operation to it.operands }.groupBy { it.operation }

    /** The names of the instructions, in capitals. */
    val operations: Set<String> get() = forms.keys

    /** The ways to write [operation], a name from [operations]; empty for any other. */
    fun forms(operation: String): List<Z80Form> = forms[operation].orEmpty()

    private fun plain(instruction: Z80Instruction, prefixes: List<Int>, opcode: Int) =
        form(instruction, prefixes, opcode, instruction.documented) { fixed(it.text) }

    /** [instruction] after a DD or FD, or null if that makes no difference. [Z80InstructionSet] has the rules. */
    private fun indexed(instruction: Z80Instruction, prefix: Int, index: String, opcode: Int): Z80Form? {
        val operands = listOf(instruction.first, instruction.second)
        fun form(documented: Boolean, operand: (Z80Operand) -> Z80FormOperand) =
            form(instruction, listOf(prefix), opcode, documented, operand)
        return when {
            AT_HL in operands -> form(instruction.documented) { if (it == AT_HL) at(index) else fixed(it.text) }
            instruction.operation == EX && instruction.first == DE -> null
            HL in operands -> form(instruction.documented) { fixed(if (it == HL) index else it.text) }
            H in operands || L in operands -> form(false) { fixed(if (it == H || it == L) index + it.text else it.text) }
            else -> null
        }
    }

    /** `RLC (IX+d)`, and the undocumented `RLC (IX+d),B`, which puts the result in B too. */
    private fun indexedCb(prefix: Int, index: String, opcode: Int): Z80Form? {
        val instruction = Z80InstructionSet.cb[opcode]
        val copy = instruction.first.takeIf { it != AT_HL }
        if (copy != null && instruction.operation == BIT) return null
        val form = form(instruction, listOf(prefix, 0xCB), opcode, instruction.documented && copy == null) { at(index) }
        if (copy == null) return form
        return Z80Form(form.operation, form.operands + fixed(copy.text), listOf(prefix, 0xCB), opcode, documented = false)
    }

    private fun form(
        instruction: Z80Instruction,
        prefixes: List<Int>,
        opcode: Int,
        documented: Boolean,
        operand: (Z80Operand) -> Z80FormOperand,
    ): Z80Form {
        val number = Z80FormOperand(Z80OperandKind.NUMBER, number = instruction.number)
        val operands = when (instruction.operation) {
            BIT, RES, SET -> listOf(number, operand(instruction.first))
            IM, RST -> listOf(number)
            JP if instruction.first == HL -> listOf(fixed("(${operand(HL).text})"))
            OUT if instruction.second == NONE -> listOf(operand(instruction.first), number)
            else -> listOf(instruction.first, instruction.second).filter { it != NONE }.map {
                when (it) {
                    N -> Z80FormOperand(Z80OperandKind.BYTE)
                    NN -> Z80FormOperand(Z80OperandKind.WORD)
                    AT_N -> Z80FormOperand(Z80OperandKind.AT_BYTE)
                    AT_NN -> Z80FormOperand(Z80OperandKind.AT_WORD)
                    RELATIVE -> Z80FormOperand(Z80OperandKind.RELATIVE)
                    else -> operand(it)
                }
            }
        }
        return Z80Form(instruction.operation.name, operands, prefixes, opcode, documented)
    }

    private fun fixed(text: String) = Z80FormOperand(Z80OperandKind.FIXED, text)
    private fun at(index: String) = Z80FormOperand(Z80OperandKind.INDEXED, index)
}
