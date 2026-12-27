// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import slop.cpu.Z80Operand.*
import slop.cpu.Z80Operation.*

/**
 * One decoded instruction.
 *
 * [bytes] are all of it, prefixes included: 1 to 4 bytes. [target] is the address
 * it names, if it names one: where a jump or call goes, or the memory that
 * `LD A,($1234)` reads. The number in `LD HL,$1234` may be an address or not, so
 * that has none.
 */
data class Z80DisassembledInstruction(
    /** Where the instruction runs from: the origin, if the listing has one. */
    val address: Int,
    val bytes: List<Int>,
    /** `LD A,(IX+$05)`. */
    val text: String,
    val target: Int?,
    /** False for the undocumented opcodes, such as `SLL B` and `LD A,IXH`. */
    val documented: Boolean,
) {
    val length: Int get() = bytes.size

    /** The address of the instruction after this one. */
    val next: Int get() = (address + length) and 0xFFFF

    /** A listing line: `8000  DD 7E 05     LD A,(IX+$05)`, with `*` before undocumented instructions. */
    override fun toString(): String {
        val hex = bytes.joinToString(" ") { hex2(it) }.padEnd(11)
        return "${hex4(address)}  $hex ${if (documented) " " else "*"}$text"
    }
}

/**
 * A disassembler for the Z80, including the undocumented opcodes, from the same
 * [Z80InstructionSet] the CPU uses.
 *
 * It knows nothing about any machine: it reads memory through [peek], which must
 * not have side effects, and asks [label] for a name for each address an
 * instruction names, so a machine can show `CALL CLS` instead of `CALL $0D6B`.
 *
 * Addresses wrap at 64 KiB, as on the CPU.
 *
 * Code is often stored in one place and copied elsewhere to run. Each method
 * takes an `origin`: the address the code will run from. The bytes are read where
 * they are now, but the listing numbers them, and works out relative jumps, from
 * the origin.
 */
class Z80Disassembler(
    private val peek: (address: Int) -> Int,
    private val label: (address: Int) -> String? = { null },
) {
    /** Decodes the instruction stored at [address], as if it were at [origin]. */
    fun instruction(address: Int, origin: Int = address): Z80DisassembledInstruction = Decoder(address, origin).decode()

    /** [count] instructions, one after the other, stored from [address], as if they were at [origin]. */
    fun instructions(address: Int, count: Int, origin: Int = address): List<Z80DisassembledInstruction> {
        val result = mutableListOf<Z80DisassembledInstruction>()
        var offset = 0
        while (result.size < count) {
            result += instruction(address + offset, origin + offset).also { offset += it.length }
        }
        return result
    }

    /**
     * The instructions that start from [start] up to and including [end], as if
     * they were at [origin]. The last one can run past [end] by up to three bytes.
     */
    fun range(start: Int, end: Int, origin: Int = start): List<Z80DisassembledInstruction> {
        val result = mutableListOf<Z80DisassembledInstruction>()
        val size = ((end - start) and 0xFFFF) + 1
        var offset = 0
        while (offset < size) {
            result += instruction(start + offset, origin + offset).also { offset += it.length }
        }
        return result
    }

    /**
     * Up to [count] instructions that run into [address], ending just before it,
     * for showing the code above the PC. Instructions can't be read backwards for
     * certain, as any byte might be an operand. This decodes forwards from four
     * bytes per instruction back, then from one byte nearer each time, and keeps
     * the first run that lands exactly on [address]. Such a run falls into step
     * with the real code within a few instructions, so the ones nearest [address]
     * are very likely right. Empty if no run lands on it.
     */
    fun before(address: Int, count: Int): List<Z80DisassembledInstruction> {
        for (back in MAX_LENGTH * count downTo 1) {
            val run = mutableListOf<Z80DisassembledInstruction>()
            var offset = 0
            while (offset < back) {
                run += instruction(address - back + offset).also { offset += it.length }
            }
            if (offset == back) return run.takeLast(count)
        }
        return emptyList()
    }

    /** A listing of [range], one [Z80DisassembledInstruction.toString] per line. */
    fun listing(start: Int, end: Int, origin: Int = start): String = range(start, end, origin).joinToString("\n")

    /** Reads one instruction, the way the CPU would. */
    private inner class Decoder(private val address: Int, private val origin: Int) {
        private val bytes = mutableListOf<Int>()

        /** `IX` or `IY` after a prefix; otherwise empty. */
        private var index = ""

        /** `(IX+$05)`, once its displacement has been read. */
        private var indexed = ""
        private var target: Int? = null

        fun decode(): Z80DisassembledInstruction {
            var opcode = next()
            if (opcode == 0xDD || opcode == 0xFD) {
                // Before another prefix, this one does nothing.
                val following = peekNext()
                if (following == 0xDD || following == 0xFD) return result("NOP", documented = false)
                index = if (opcode == 0xDD) "IX" else "IY"
                opcode = next()
            }
            return when (opcode) {
                0xCB -> if (index.isEmpty()) plain(Z80InstructionSet.cb[next()]) else indexedCb()
                0xED -> plain(Z80InstructionSet.ed[next()] ?: NOTHING)
                else -> {
                    val instruction = checkNotNull(Z80InstructionSet.main[opcode])
                    if (index.isEmpty()) plain(instruction) else indexed(instruction)
                }
            }
        }

        /** An instruction that no prefix changes; if there is one, that is undocumented. */
        private fun plain(instruction: Z80Instruction) =
            result(text(instruction) { it.text }, instruction.documented && index.isEmpty())

        /** With IX or IY in place of HL, if the instruction has HL. See [Z80InstructionSet]. */
        private fun indexed(instruction: Z80Instruction): Z80DisassembledInstruction {
            val operands = listOf(instruction.first, instruction.second)
            return when {
                AT_HL in operands -> {
                    indexed = displacement()
                    result(text(instruction) { if (it == AT_HL) indexed else it.text }, instruction.documented)
                }
                instruction.operation == EX && instruction.first == DE -> plain(instruction)
                HL in operands -> result(text(instruction) { if (it == HL) index else it.text }, instruction.documented)
                H in operands || L in operands ->
                    result(text(instruction) { (if (it == H || it == L) index else "") + it.text }, documented = false)
                else -> plain(instruction)
            }
        }

        /** After DD CB, the displacement comes before the opcode. */
        private fun indexedCb(): Z80DisassembledInstruction {
            indexed = displacement()
            val instruction = Z80InstructionSet.cb[next()]
            val text = text(instruction.copy(first = AT_HL)) { indexed }
            // The result goes to a register as well, if the opcode has one. BIT has no result.
            val register = instruction.first
            val copy = if (register == AT_HL || instruction.operation == BIT) "" else ",${register.text}"
            return result(text + copy, instruction.documented && register == AT_HL)
        }

        private fun displacement(): String {
            val value = next().toByte().toInt()
            return if (value < 0) "($index-$${hex2(-value)})" else "($index+$${hex2(value)})"
        }

        /** [name] has the text for the operands that aren't numbers. */
        private fun text(instruction: Z80Instruction, name: (Z80Operand) -> String): String {
            val operands = when (instruction.operation) {
                BIT, RES, SET -> listOf("${instruction.number}", name(instruction.first))
                IM -> listOf("${instruction.number}")
                RST -> listOf(target(instruction.number, "$" + hex2(instruction.number)))
                // The brackets are a tradition: this jumps to HL, not to what it points at.
                JP if instruction.first == HL -> listOf("(${name(HL)})")
                OUT if instruction.second == NONE -> listOf(name(instruction.first), "0")
                else -> listOf(instruction.first, instruction.second).filter { it != NONE }.map { operand ->
                    when (operand) {
                        N -> "$" + hex2(next())
                        AT_N -> "($" + hex2(next()) + ")"
                        NN -> word().let { if (instruction.operation == LD) "$" + hex4(it) else target(it) }
                        AT_NN -> "(${target(word())})"
                        RELATIVE -> {
                            val distance = next().toByte()
                            target((origin + bytes.size + distance) and 0xFFFF)
                        }
                        else -> name(operand)
                    }
                }
            }
            return "${instruction.operation} ${operands.joinToString(",")}".trimEnd()
        }

        private fun target(address: Int, number: String = "$" + hex4(address)): String {
            target = address
            return label(address) ?: number
        }

        private fun peekNext() = peek((address + bytes.size) and 0xFFFF) and 0xFF

        private fun next(): Int = peekNext().also { bytes += it }

        private fun word(): Int {
            val low = next()
            return low or (next() shl 8)
        }

        private fun result(text: String, documented: Boolean) =
            Z80DisassembledInstruction(origin and 0xFFFF, bytes, text, target, documented)
    }

    private companion object {
        const val MAX_LENGTH = 4

        /** The ED opcodes that aren't in the table. */
        val NOTHING = Z80Instruction(NOP, documented = false)
    }
}

/** The low byte of [value] as two uppercase hex digits. */
internal fun hex2(value: Int): String = (value and 0xFF).toString(16).uppercase().padStart(2, '0')

/** The low 16 bits of [value] as four uppercase hex digits. */
internal fun hex4(value: Int): String = (value and 0xFFFF).toString(16).uppercase().padStart(4, '0')
