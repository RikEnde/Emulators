// SPDX-License-Identifier: BSD-3-Clause

package slop.debugger

import slop.cpu.CpuDebugger
import slop.cpu.CpuView
import slop.cpu.StopReason
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The machine's half of the debugger, for a CPU of class [C]: it drives the
 * [debugger], and decides when to make a [DebugSnapshot]. Use it
 * only on the thread that runs the machine; the window talks to it through
 * [target], which hops threads with the machine's own command queue.
 *
 * A machine loop uses it like this:
 *
 * ```
 * // Once per loop, after running queued commands:
 * if (paused != wasPaused) session.pausedChanged(paused)
 * session.tick(cpu, paused, frameCount)
 * // Around every step:
 * if (session.shouldStop(cpu)) { paused = true; break }
 * machine.step()
 * session.stepped(cpu)
 * ```
 *
 * @property debugger breakpoints and stepping. Change it only on the machine's thread.
 * @param view copies the CPU and its memory as they are now, for a snapshot:
 *   the window reads the copy on its own thread while the machine runs on.
 * @param framesPerSnapshot how many [tick]s apart the snapshots are while the
 *   machine runs; 5 frames at 50 Hz is ten a second.
 */
class DebugSession<C>(
    val debugger: CpuDebugger<C>,
    private val framesPerSnapshot: Int = 5,
    private val view: (C) -> CpuView,
) {
    private class Watcher(val receive: (DebugSnapshot) -> Unit)

    private val watchers = CopyOnWriteArrayList<Watcher>()
    private var stopReason: String? = null
    private var stop: DebugStop? = null
    private var snapshotDue = false
    private var ticksSinceSnapshot = 0

    /**
     * The [DebugTarget] for a debugger window.
     *
     * @param post runs a block on the machine's thread, before the next step.
     * @param cpu the machine's CPU now (a power cycle may replace it).
     * @param setPaused pauses or resumes the machine; called on the machine's thread.
     */
    fun target(post: (() -> Unit) -> Unit, cpu: () -> C, setPaused: (Boolean) -> Unit): DebugTarget =
        object : DebugTarget {
            override val cpuKind get() = debugger.kind
            override fun debugContinue() = resume { debugger.resume() }
            override fun debugPause() = post { setPaused(true) }
            override fun debugStepInto() = resume { debugger.stepInto() }
            override fun debugStepOver() = resume { debugger.stepOver(cpu()) }
            override fun debugStepOut() = resume { debugger.stepOut(cpu()) }
            override fun debugRunTo(address: Int) = resume { debugger.runTo(address) }
            override fun toggleBreakpoint(address: Int) = change { debugger.toggleBreakpoint(address) }
            override fun setBreakpoint(address: Int, on: Boolean) = change { debugger.setBreakpoint(address, on) }
            override fun clearBreakpoints() = change { debugger.clearBreakpoints() }
            override fun watch(receiver: (DebugSnapshot) -> Unit): AutoCloseable {
                val watcher = Watcher(receiver)
                watchers += watcher
                post { snapshotDue = true }
                return AutoCloseable { watchers -= watcher }
            }

            private fun resume(command: () -> Unit) = post {
                command()
                setPaused(false)
            }

            private fun change(command: () -> Unit) = post {
                command()
                snapshotDue = true
            }
        }

    /**
     * Call before each step. True means the debugger stopped the machine: don't
     * step, pause the machine. Cheap when there are no breakpoints and no step
     * under way.
     */
    fun shouldStop(cpu: C): Boolean {
        if (!debugger.active || !debugger.shouldStop(cpu)) return false
        stop = when (debugger.stopReason) {
            StopReason.BREAKPOINT -> DebugStop.BREAKPOINT
            StopReason.RUN_TO -> DebugStop.RUN_TO
            else -> DebugStop.STEP
        }
        stopReason = debugger.describeStop(cpu)
        return true
    }

    /** Call after each step. */
    fun stepped(cpu: C) {
        if (debugger.active) debugger.stepped(cpu)
    }

    /** The machine stopped for its own reason, such as a JAM opcode; [reason] says it for the window. */
    fun stopped(reason: String) {
        stopReason = reason
        stop = DebugStop.ERROR
        snapshotDue = true
    }

    /** Call when the machine pauses or runs again, for any reason. */
    fun pausedChanged(paused: Boolean) {
        if (!paused) {
            stopReason = null
            stop = null
        }
        snapshotDue = true
    }

    /** Call once per pass of the machine loop, paused or not: sends a snapshot when one is due. */
    fun tick(cpu: C, paused: Boolean, frame: Long) {
        if (!snapshotDue && (paused || ++ticksSinceSnapshot < framesPerSnapshot)) return
        snapshotDue = false
        ticksSinceSnapshot = 0
        if (watchers.isEmpty()) return
        val snapshot = DebugSnapshot(
            cpu = view(cpu),
            frame = frame,
            breakpoints = debugger.breakpoints,
            paused = paused,
            stopReason = if (paused) stopReason ?: "Paused" else null,
            stop = if (paused) stop ?: DebugStop.PAUSE else null,
        )
        for (watcher in watchers) watcher.receive(snapshot)
    }
}
