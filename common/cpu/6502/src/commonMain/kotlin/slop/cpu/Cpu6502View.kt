// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/** @param memory reads the memory as it was, without side effects. */
class Cpu6502View(
    private val state: CpuState,
    private val step: StepKind = StepKind.INSTRUCTION,
    private val halted: Boolean = false,
    override val cycles: Long = 0,
    /** The CPU is a 65C12, whose code disassembles differently. */
    private val cmos: Boolean = false,
    private val memory: (address: Int) -> Int,
) : CpuView {
    /** [cpu] as it is now, with a copy of all 64 KiB as it sees it (RAM, ROM, I/O), read with [peek]. */
    constructor(cpu: Cpu6502, peek: (address: Int) -> Int) :
        this(cpu.state(), cpu.lastStep, cpu.halted, cpu.totalCycles, cpu.cmos, copy(peek))

    override val pc get() = state.programCounter

    override val lastStep: String
        get() = when (step) {
            StepKind.INSTRUCTION -> "instruction"
            StepKind.IRQ -> "took IRQ"
            StepKind.NMI -> "took NMI"
            StepKind.HALTED -> "halted"
        } + if (halted) " (JAM)" else ""

    override val registers get() = listOf(
        Register("A", state.accumulator, digits = 2, general = true),
        Register("X", state.x, digits = 2, general = true),
        Register("Y", state.y, digits = 2, general = true),
        Register("SP", state.stackPointer, digits = 2, address = STACK + state.stackPointer),
        Register("PC", pc, digits = 4, address = pc),
        Register("P", state.status, digits = 2, summary = state.flags, flags = flags()),
    )

    private fun flags() = "NV-BDIZC".mapIndexedNotNull { i, flag ->
        if (flag == '-') null else flag.toString() to ((state.status shr (7 - i)) and 1).toString()
    }

    override val registerText: String
        get() = "PC ${hex4(pc)}   A ${hex2(state.accumulator)}   X ${hex2(state.x)}   Y ${hex2(state.y)}\n" +
            "SP ${hex2(state.stackPointer)}     P ${hex2(state.status)}   ${state.flags}"

    override val callTarget get() = if (peek(pc) == JSR) word(pc + 1) else null

    /**
     * The 6502 keeps no record of calls, so this takes any two bytes on the
     * stack that point at the end of a JSR for a return address. Data pushed
     * there can look like one.
     */
    override fun callStack(limit: Int): List<Int> {
        val found = mutableListOf(pc)
        var at = state.stackPointer + 1
        while (at < 0xFF && found.size < limit) {
            val call = (word(STACK + at) - 2) and 0xFFFF
            if (peek(call) == JSR) {
                found += call
                at += 2
            } else {
                at++
            }
        }
        return found
    }

    override fun stackText(rows: Int): String =
        (state.stackPointer + 1..minOf(state.stackPointer + rows, 0xFF))
            .joinToString("\n") { "${hex4(STACK + it)}  ${hex2(peek(STACK + it))}" }
            .ifEmpty { "(empty)" }

    override fun peek(address: Int): Int = memory(address and 0xFFFF)

    override fun memoryRow(address: Int): String =
        (0 until 16).chunked(8).joinToString("  ") { half -> half.joinToString(" ") { hex2(peek(address + it)) } }

    override fun instruction(address: Int, names: (Int) -> String?) = line(disassembler(names).instruction(address), names)

    override fun code(address: Int, before: Int, after: Int, names: (Int) -> String?): List<CodeLine> {
        val disassembler = disassembler(names)
        return (disassembler.before(address, before) + disassembler.instructions(address, after)).map { line(it, names) }
    }

    private fun disassembler(names: (Int) -> String?) = Disassembler(::peek, names, cmos)

    private fun line(instruction: DisassembledInstruction, names: (Int) -> String?): CodeLine {
        val name = names(instruction.address)?.let { "  ; $it" } ?: ""
        return CodeLine(instruction.address, "$instruction$name", instruction.text, instruction.target)
    }

    private fun word(address: Int) = peek(address) or (peek(address + 1) shl 8)

    companion object {
        val KIND = CpuKind(
            name = "6502",
            addressMask = 0xFFFF,
            addressDigits = 4,
            registerRows = 3,
            registerColumns = 30,
            codeColumns = 48,
        )

        private const val STACK = 0x100
        private const val JSR = 0x20

        private fun copy(peek: (Int) -> Int): (Int) -> Int {
            val memory = IntArray(0x10000) { peek(it) }
            return { memory[it] }
        }
    }
}
