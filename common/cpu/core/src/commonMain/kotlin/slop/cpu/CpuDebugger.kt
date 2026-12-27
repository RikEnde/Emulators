// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/** Why a [CpuDebugger] stopped the CPU. */
enum class StopReason {
    /** The PC reached a breakpoint. */
    BREAKPOINT,

    /** A step into, over or out finished. */
    STEP,

    /** The PC reached the address of [CpuDebugger.runTo]. */
    RUN_TO,
}

/**
 * Breakpoints and stepping for a CPU of class [C], independent of any machine.
 *
 * The debugger never runs the CPU. The machine's own loop asks it before
 * every step, and tells it after:
 *
 * ```
 * while (...) {
 *     if (debugger.active && debugger.shouldStop(cpu)) { pause; break }
 *     machine.step()
 *     if (debugger.active) debugger.stepped(cpu)
 * }
 * ```
 *
 * That leaves timing, interrupt lines and the rest of the machine to the
 * machine. "Stopped at X" means the CPU is about to execute X: a breakpoint
 * stops before its instruction runs.
 *
 * Commands such as [stepOver] take effect when the machine runs again. After
 * any stop, or any command, the instruction at the PC runs before breakpoints
 * are checked again, so continuing from a breakpoint doesn't stop on it at once.
 *
 * Not thread safe: use it from the thread that runs the CPU.
 */
interface CpuDebugger<C> {
    val kind: CpuKind

    /** Why the last stop happened. */
    val stopReason: StopReason?

    /** False when there is nothing to check, so the machine can skip the calls. */
    val active: Boolean

    /** The breakpoint addresses, lowest first. */
    val breakpoints: List<Int>

    fun setBreakpoint(address: Int, on: Boolean = true)

    /** Sets a breakpoint at [address] or removes the one there; returns whether there is one now. */
    fun toggleBreakpoint(address: Int): Boolean

    fun clearBreakpoints()

    /** Run until a breakpoint. */
    fun resume()

    /** Execute one instruction, or take one interrupt and stop at the first instruction of its handler. */
    fun stepInto()

    /**
     * Execute one instruction, treating a call as one instruction. An
     * interrupt taken on the way runs to its return without stopping.
     */
    fun stepOver(cpu: C)

    /** Run until the current routine or interrupt handler returns. */
    fun stepOut(cpu: C)

    /** Run until the PC reaches [address], or a breakpoint. */
    fun runTo(address: Int)

    /**
     * Call before each step. True means stop: don't step, and see [stopReason].
     * False means go ahead and step, then call [stepped].
     */
    fun shouldStop(cpu: C): Boolean

    /** Call after each step that [shouldStop] allowed. */
    fun stepped(cpu: C)

    /** The last stop in words, while [cpu] is still there: `Breakpoint at $3000`. */
    fun describeStop(cpu: C): String
}
