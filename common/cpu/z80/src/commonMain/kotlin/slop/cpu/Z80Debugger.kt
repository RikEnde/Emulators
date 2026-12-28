// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import slop.cpu.Z80Operation.*

/**
 * Breakpoints and stepping for a [Z80]; [CpuDebugger] says how to use it. It
 * reads memory through [peek], which must not have side effects, and only to see
 * which instruction is next.
 *
 * An interrupt routine can end in RETI, RETN or a plain RET, so what tells the
 * end of a routine here is a return that takes the stack back to where it was.
 */
class Z80Debugger(private val peek: (address: Int) -> Int) : CpuDebugger<Z80> {
    private enum class Mode { RUN, STEP_INTO, STEP_OVER, STEP_OVER_CALL, STEP_OUT, RUN_TO }

    private val breaks = BooleanArray(0x10000)
    private var breakCount = 0
    private var mode = Mode.RUN

    /** False for the first check after a stop or a command, so the PC's own breakpoint is passed. */
    private var armed = true

    /** The step has done what it was asked to: stop at the next check. */
    private var completed = false

    /** Where the command was given, where it should end, and where the stack was. */
    private var start = 0
    private var target = 0
    private var stackLevel = 0

    /** During a step over, an interrupt routine is running. */
    private var inInterrupt = false

    /** During a step over, the instruction was a HALT, so the interrupt is the end of it. */
    private var waited = false

    /** The instruction about to run is a return, and where the stack is before it. */
    private var returning = false
    private var stackBefore = 0

    override val kind get() = Z80View.KIND

    override var stopReason: StopReason? = null
        private set

    override val active: Boolean get() = mode != Mode.RUN || breakCount > 0

    override val breakpoints: List<Int> get() = (0..0xFFFF).filter { breaks[it] }

    fun isBreakpoint(address: Int): Boolean = breaks[address and 0xFFFF]

    override fun setBreakpoint(address: Int, on: Boolean) {
        val a = address and 0xFFFF
        if (breaks[a] != on) {
            breaks[a] = on
            breakCount += if (on) 1 else -1
        }
    }

    override fun toggleBreakpoint(address: Int): Boolean {
        val on = !isBreakpoint(address)
        setBreakpoint(address, on)
        return on
    }

    override fun clearBreakpoints() {
        breaks.fill(false)
        breakCount = 0
    }

    override fun resume() = begin(Mode.RUN)

    /**
     * Execute one instruction, or take one interrupt. A HALT lasts until its
     * interrupt, if interrupts are enabled, and this stops in the routine. An
     * LDIR or another repeating instruction does one round.
     */
    override fun stepInto() = begin(Mode.STEP_INTO)

    /**
     * Execute one instruction, but a CALL or RST until it returns, a repeating
     * instruction until it is done, and a HALT until its interrupt has been
     * dealt with. An interrupt on the way runs without stopping.
     *
     * A routine can return somewhere else than after the CALL, as those do that
     * read data placed there: the Spectrum's calculator, after RST $28. This stops
     * wherever such a routine returns to.
     */
    override fun stepOver(cpu: Z80) {
        when (Z80InstructionSet.at(cpu.pc, peek)?.operation) {
            CALL, RST, LDIR, LDDR, CPIR, CPDR, INIR, INDR, OTIR, OTDR -> {
                begin(Mode.STEP_OVER_CALL)
                start = cpu.pc
                target = Z80Disassembler(peek).instruction(cpu.pc).next
            }
            else -> begin(Mode.STEP_OVER)
        }
        stackLevel = cpu.sp
    }

    /** Run until the current routine returns: stop after the return that takes the stack above where it is now. */
    override fun stepOut(cpu: Z80) {
        begin(Mode.STEP_OUT)
        stackLevel = cpu.sp
    }

    override fun runTo(address: Int) {
        begin(Mode.RUN_TO)
        target = address and 0xFFFF
    }

    private fun begin(newMode: Mode) {
        mode = newMode
        armed = false
        completed = false
        inInterrupt = false
        waited = false
    }

    override fun shouldStop(cpu: Z80): Boolean {
        val pc = cpu.pc
        val reason = when {
            armed && breaks[pc] && !cpu.halted -> StopReason.BREAKPOINT
            completed -> StopReason.STEP
            !armed -> null
            mode == Mode.STEP_OVER_CALL && pc == target && atOrAbove(cpu.sp) -> StopReason.STEP
            mode == Mode.RUN_TO && pc == target && !cpu.halted -> StopReason.RUN_TO
            else -> null
        }
        if (reason != null) {
            stopReason = reason
            begin(Mode.RUN)
            return true
        }
        armed = true
        if (mode == Mode.STEP_OVER || mode == Mode.STEP_OVER_CALL || mode == Mode.STEP_OUT) {
            val operation = Z80InstructionSet.at(pc, peek)?.operation
            returning = operation == RET || operation == RETI || operation == RETN
            stackBefore = cpu.sp
        }
        return false
    }

    override fun stepped(cpu: Z80) {
        val instruction = cpu.lastStep == Z80Step.INSTRUCTION
        val interrupted = cpu.lastStep == Z80Step.INTERRUPT || cpu.lastStep == Z80Step.NMI
        // Not a RET whose condition failed.
        val returned = instruction && returning && cpu.sp != stackBefore
        // With interrupts off, a HALT would normally last forever, so a step doesn't wait for that.
        val waiting = cpu.halted && cpu.iff1
        val stuck = cpu.halted && !cpu.iff1
        when (mode) {
            Mode.RUN, Mode.RUN_TO -> {}
            Mode.STEP_INTO -> completed = !waiting
            Mode.STEP_OVER -> when {
                interrupted -> inInterrupt = true
                inInterrupt -> if (returned && atOrAbove(cpu.sp)) {
                    inInterrupt = false
                    completed = waited
                }
                waiting -> waited = true
                else -> completed = true
            }
            // An interrupt before the CALL, or between two rounds, returns to the start.
            Mode.STEP_OVER_CALL -> completed = returned && atOrAbove(cpu.sp) && cpu.pc != start
            Mode.STEP_OUT -> completed = returned && cpu.sp != stackLevel && atOrAbove(cpu.sp) || stuck
        }
    }

    override fun describeStop(cpu: Z80): String = when (stopReason) {
        StopReason.BREAKPOINT -> "Breakpoint at $" + hex4(cpu.pc)
        StopReason.RUN_TO -> "Ran to $" + hex4(cpu.pc)
        else -> when (cpu.lastStep) {
            Z80Step.INTERRUPT -> "Stepped into the interrupt routine"
            Z80Step.NMI -> "Stepped into the NMI routine"
            else -> "Stepped"
        }
    }

    /** The stack is back at [stackLevel], or further up. The pointer wraps, so that means within half the memory. */
    private fun atOrAbove(sp: Int) = ((sp - stackLevel) and 0xFFFF) in 0..0x7FFF
}
