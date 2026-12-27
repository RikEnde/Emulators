// SPDX-License-Identifier: BSD-3-Clause

package slop.debugger

import slop.cpu.CpuView

/** What stopped the machine. */
enum class DebugStop { BREAKPOINT, STEP, RUN_TO, PAUSE, ERROR }

/**
 * The machine as the debugger window shows it, copied on the emulation thread
 * so the window can read it at leisure without touching the live machine.
 * [DebugSession] makes them.
 */
class DebugSnapshot(
    /** The CPU and the memory it sees. */
    val cpu: CpuView,
    /** Video frames since power on, as the machine counts them. */
    val frame: Long,
    val breakpoints: List<Int>,
    val paused: Boolean,
    /** Why the machine is stopped, or null while it runs. */
    val stopReason: String?,
    /** The kind of stop [stopReason] describes, or null while it runs. */
    val stop: DebugStop? = null,
)
