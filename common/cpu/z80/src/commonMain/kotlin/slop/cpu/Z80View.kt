// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import slop.cpu.Z80Operation.CALL
import slop.cpu.Z80Operation.RST

/** @param memory reads the memory as it was, without side effects. */
class Z80View(
    private val state: Z80State,
    private val step: Z80Step = Z80Step.INSTRUCTION,
    private val halted: Boolean = false,
    override val cycles: Long = 0,
    private val memory: (address: Int) -> Int,
) : CpuView {
    /** [cpu] as it is now, with a copy of all 64 KiB as it sees it, read with [peek]. */
    constructor(cpu: Z80, peek: (address: Int) -> Int) :
        this(cpu.state(), cpu.lastStep, cpu.halted, cpu.totalCycles, copy(peek))

    override val pc get() = state.pc

    override val lastStep: String
        get() = when (step) {
            Z80Step.INSTRUCTION -> "instruction"
            Z80Step.INTERRUPT -> "took interrupt"
            Z80Step.NMI -> "took NMI"
            Z80Step.HALTED -> "waited"
        } + if (halted) " (HALT)" else ""

    /** As programs use them: A and F apart, the others in pairs. [register] knows the halves as well. */
    override val registers: List<Register>
        get() = listOf(
            byte("A", state.af shr 8),
            Register("F", state.af and 0xFF, digits = 2, summary = state.flags, flags = flags()),
            pair("BC", state.bc),
            pair("DE", state.de),
            pair("HL", state.hl),
            pair("IX", state.ix),
            pair("IY", state.iy),
            Register("SP", state.sp, digits = 4, address = state.sp),
            Register("PC", pc, digits = 4, address = pc),
            pair("AF'", state.af2),
            pair("BC'", state.bc2),
            pair("DE'", state.de2),
            pair("HL'", state.hl2),
            byte("I", state.i),
            byte("R", state.r),
            Register("IM", state.interruptMode, digits = 1, summary = interrupts),
        )

    private fun byte(name: String, value: Int) = Register(name, value and 0xFF, digits = 2, general = true)

    private fun pair(name: String, value: Int) = Register(name, value, digits = 4, general = true, address = value)

    /** The names Zilog gave the flags, and X and Y for the two it didn't document. */
    private fun flags() = listOf("S", "Z", "Y", "H", "X", "P/V", "N", "C").mapIndexed { n, flag ->
        flag to ((state.af shr (7 - n)) and 1).toString()
    }

    private val interrupts get() = if (state.iff1) "interrupts on" else "interrupts off"

    override fun register(name: String): Register? = when (name) {
        "AF" -> pair(name, state.af)
        "B" -> byte(name, state.bc shr 8)
        "C" -> byte(name, state.bc)
        "D" -> byte(name, state.de shr 8)
        "E" -> byte(name, state.de)
        "H" -> byte(name, state.hl shr 8)
        "L" -> byte(name, state.hl)
        "IXH" -> byte(name, state.ix shr 8)
        "IXL" -> byte(name, state.ix)
        "IYH" -> byte(name, state.iy shr 8)
        "IYL" -> byte(name, state.iy)
        else -> super.register(name)
    }

    override val registerText: String
        get() = """
            PC  ${hex4(pc)}  SP  ${hex4(state.sp)}  IX  ${hex4(state.ix)}  IY  ${hex4(state.iy)}
            AF  ${hex4(state.af)}  BC  ${hex4(state.bc)}  DE  ${hex4(state.de)}  HL  ${hex4(state.hl)}
            AF' ${hex4(state.af2)}  BC' ${hex4(state.bc2)}  DE' ${hex4(state.de2)}  HL' ${hex4(state.hl2)}
            Flags ${state.flags}
            I ${hex2(state.i)}   R ${hex2(state.r)}   IM ${state.interruptMode}   $interrupts
        """.trimIndent()

    /** A CALL whose condition holds, or an RST. */
    override val callTarget: Int?
        get() {
            val instruction = Z80InstructionSet.at(pc, ::peek) ?: return null
            val calls = instruction.operation == CALL || instruction.operation == RST
            if (!calls || !instruction.first.holds(state.af and 0xFF)) return null
            return Z80Disassembler(::peek).instruction(pc).target
        }

    /**
     * The Z80 keeps no record of calls, so this takes any word on the stack that
     * points just after a CALL or RST for a return address. Data pushed there can
     * look like one, and so can what is in memory past the end of the stack.
     */
    override fun callStack(limit: Int): List<Int> {
        val found = mutableListOf(pc)
        for (n in 0 until STACK_WORDS) {
            val at = state.sp + 2 * n
            if (found.size >= limit || at >= 0xFFFF) break
            callBefore(word(at))?.let { found += it }
        }
        return found
    }

    /** The address of the call that would have put [returnAddress] on the stack, if there is one. */
    private fun callBefore(returnAddress: Int): Int? {
        val call = (returnAddress - 3) and 0xFFFF
        val restart = (returnAddress - 1) and 0xFFFF
        return when {
            Z80InstructionSet.main[peek(call)]?.operation == CALL -> call
            Z80InstructionSet.main[peek(restart)]?.operation == RST -> restart
            else -> null
        }
    }

    override fun stackText(rows: Int): String =
        (0 until rows).map { state.sp + 2 * it }.takeWhile { it < 0xFFFF }
            .joinToString("\n") { "${hex4(it)}  ${hex4(word(it))}" }
            .ifEmpty { "(empty)" }

    override fun peek(address: Int): Int = memory(address and 0xFFFF)

    override fun memoryRow(address: Int): String =
        (0 until 16).chunked(8).joinToString("  ") { half -> half.joinToString(" ") { hex2(peek(address + it)) } }

    override fun instruction(address: Int, names: (Int) -> String?) = line(disassembler(names).instruction(address), names)

    override fun code(address: Int, before: Int, after: Int, names: (Int) -> String?): List<CodeLine> {
        val disassembler = disassembler(names)
        return (disassembler.before(address, before) + disassembler.instructions(address, after)).map { line(it, names) }
    }

    private fun disassembler(names: (Int) -> String?) = Z80Disassembler(::peek, names)

    private fun line(instruction: Z80DisassembledInstruction, names: (Int) -> String?): CodeLine {
        val name = names(instruction.address)?.let { "  ; $it" } ?: ""
        return CodeLine(instruction.address, "$instruction$name", instruction.text, instruction.target)
    }

    private fun word(address: Int) = peek(address) or (peek(address + 1) shl 8)

    companion object {
        val KIND = CpuKind(
            name = "Z80",
            addressMask = 0xFFFF,
            addressDigits = 4,
            registerRows = 5,
            registerColumns = 38,
            codeColumns = 52,
        )

        /** How far up the stack to look for return addresses. */
        private const val STACK_WORDS = 64

        private fun copy(peek: (Int) -> Int): (Int) -> Int {
            val memory = IntArray(0x10000) { peek(it) }
            return { memory[it] }
        }
    }
}
