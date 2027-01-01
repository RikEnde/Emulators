// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/**
 * @param banks R8-R14 of each processor mode, by mode number (user, FIQ, IRQ,
 *   SVC): seven registers each.
 * @param swiNames names SWI numbers in the code: `SWI OS_WriteC`.
 * @param floats F0-F7 and the floating point status register, if there is an FPA.
 * @param memory reads the word at an address as it was, without side effects.
 */
class Arm2View(
    private val state: ArmState,
    private val banks: List<List<Int>> = List(4) { List(7) { 0 } },
    private val step: ArmStep = ArmStep.INSTRUCTION,
    override val cycles: Long = 0,
    private val swiNames: (Int) -> String? = { null },
    private val floats: Pair<List<Double>, Int>? = null,
    private val memory: (address: Int) -> Int,
) : CpuView {
    /** [cpu] as it is now. [memory] must be a copy: it is read while the machine runs on. */
    constructor(cpu: Arm2, swiNames: (Int) -> String? = { null }, memory: (address: Int) -> Int) : this(
        cpu.state(),
        (Arm2.USER..Arm2.SVC).map { mode -> (8..14).map { cpu.bankedRegister(mode, it) } },
        cpu.lastStep,
        cpu.totalCycles,
        swiNames,
        (cpu as? Arm3)?.fpa?.let { fpa -> List(8) { fpa.register(it) } to fpa.status },
        memory,
    )

    override val pc get() = state.pc

    override val lastStep: String
        get() = when (step) {
            ArmStep.INSTRUCTION -> "instruction"
            ArmStep.IRQ -> "took IRQ"
            ArmStep.FIQ -> "took FIQ"
            ArmStep.SWI -> "SWI"
            ArmStep.UNDEFINED -> "undefined instruction"
            ArmStep.PREFETCH_ABORT -> "prefetch abort"
            ArmStep.DATA_ABORT -> "data abort"
            ArmStep.ADDRESS_EXCEPTION -> "address exception"
            ArmStep.RESET -> "reset"
        }

    /** R0-R12, then R13 and R14 by their usual names, the PC, and the flags and mode that share R15 with it. */
    override val registers: List<Register>
        get() = state.registers.mapIndexed { i, value ->
            val name = if (i == 13) "SP" else if (i == 14) "LR" else "R$i"
            Register(name, value, digits = 8, general = true, address = (value and Arm2.PC_MASK).takeIf { i >= 13 })
        } + Register("PC", pc, digits = 8, address = pc) +
            Register("PSR", state.psr and Arm2.PC_MASK.inv(), digits = 8, summary = state.flags, flags = flags())

    private fun flags() = "NZCVIF".mapIndexed { i, flag -> flag.toString() to ((state.psr ushr (31 - i)) and 1).toString() } +
        ("Mode" to ArmState.MODE_NAMES[state.mode])

    override fun register(name: String): Register? = super.register(
        when (name) {
            "R13" -> "SP"
            "R14" -> "LR"
            "R15" -> "PC"
            else -> name
        },
    )

    override val registerText: String
        get() = buildString {
            for (row in 0 until 4) {
                appendLine((row * 4..row * 4 + 3).joinToString("  ") { i ->
                    if (i < 15) "R$i".padEnd(4) + hex8(state.registers[i]) else "PC  ${hex7(pc)}"
                })
            }
            appendLine("Flags ${state.flags}")
            appendLine()
            // The registers each mode keeps to itself: R8-R12 for FIQ, R13-R14 for every mode.
            appendLine("        R13      R14")
            for (mode in listOf(Arm2.USER, Arm2.IRQ, Arm2.SVC, Arm2.FIQ)) {
                val current = if (mode == state.mode) ">" else " "
                appendLine("$current ${ArmState.MODE_NAMES[mode]} ${hex8(banks[mode][5])} ${hex8(banks[mode][6])}")
            }
            appendLine("  FIQ R8-R12 " + banks[Arm2.FIQ].take(5).joinToString(" ") { it.toUInt().toString(16).uppercase() })
            floats?.let { (values, status) ->
                appendLine()
                for (row in 0 until 4) appendLine("F$row  ${values[row].toString().padEnd(24)}F${row + 4}  ${values[row + 4]}")
                appendLine("FPSR ${hex8(status)}")
            }
        }

    /** A BL whose condition passes. */
    override val callTarget: Int?
        get() {
            val instruction = peekWord(pc)
            if (!Debugger.isBranchWithLink(instruction) || !Debugger.conditionPasses(instruction ushr 28, state.psr)) return null
            return Disassembler.target(instruction, pc)
        }

    /**
     * The ARM keeps no record of calls: a BL leaves its return address in R14,
     * which a routine that calls others pushes on the stack. So this takes R14,
     * then any word on the stack (R13 upwards) that points just after a BL, for
     * a return address. Data pushed there can look like one, and R14 may be stale.
     */
    override fun callStack(limit: Int): List<Int> {
        val found = mutableListOf(pc)
        fun call(returnAddress: Int): Int? =
            ((returnAddress and Arm2.PC_MASK) - 4).takeIf { it >= 0 && Debugger.isBranchWithLink(peekWord(it)) }
        if (limit > 1) call(state.registers[14])?.let { found += it }
        val stack = state.registers[13] and Arm2.PC_MASK
        for (i in 0 until STACK_WORDS) {
            if (found.size >= limit) break
            val at = stack + 4 * i
            if (at > Arm2.PC_MASK) break
            call(peekWord(at))?.takeIf { it != found.last() }?.let { found += it }
        }
        return found
    }

    /** The stack is full descending, so what the next pull would get is at R13. */
    override fun stackText(rows: Int): String {
        val sp = state.registers[13] and Arm2.PC_MASK
        return (0 until rows).joinToString("\n") { i ->
            val offset = "&" + (4 * i).toString(16).uppercase()
            "R13+${offset.padEnd(4)} ${hex7(sp + 4 * i)}  ${hex8(peekWord(sp + 4 * i))}"
        }
    }

    /** The word at [address], rounded down to a word. */
    private fun peekWord(address: Int): Int = memory(address and Arm2.PC_MASK)

    override fun peek(address: Int): Int = (peekWord(address) ushr ((address and 3) * 8)) and 0xFF

    override fun memoryRow(address: Int): String = (0 until 4).joinToString(" ") { hex8(peekWord(address + 4 * it)) }

    override fun instruction(address: Int, names: (Int) -> String?) = line(disassembler(names).instruction(address), names)

    override fun code(address: Int, before: Int, after: Int, names: (Int) -> String?): List<CodeLine> {
        val first = maxOf(0, address - 4 * before)
        return disassembler(names).instructions(first, (address - first) / 4 + after).map { line(it, names) }
    }

    private fun disassembler(names: (Int) -> String?) = Disassembler(::peekWord, swiNames, names)

    private fun line(instruction: DisassembledInstruction, names: (Int) -> String?): CodeLine {
        val name = names(instruction.address)?.let { ".$it  " } ?: ""
        val listing = "${hex7(instruction.address)}  ${hex8(instruction.word)}  $name${instruction.text}"
        return CodeLine(instruction.address, listing, instruction.text, instruction.target)
    }

    companion object {
        val KIND = CpuKind(
            name = "ARM",
            addressMask = Arm2.ADDRESS_MASK,
            addressDigits = 7,
            instructionAlignment = 4,
            registerRows = 13,
            registerColumns = 54,
            codeColumns = 72,
            stackTitle = "Stack (R13 upwards)",
        )

        /** How far up the stack to look for return addresses. */
        private const val STACK_WORDS = 256

        private fun hex7(value: Int) = hex8(value and Arm2.ADDRESS_MASK).drop(1)
    }
}
