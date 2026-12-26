// SPDX-FileCopyrightText: 2026 The Arcslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

import arcslop.archimedes.ArcClock
import arcslop.archimedes.ArcKey
import arcslop.archimedes.ArcMachine
import arcslop.archimedes.HardDisc
import arcslop.archimedes.Typist
import arcslop.cpu.Debugger
import arcslop.debugger.DebugSession
import arcslop.devkit.AdfsHardDisc
import arcslop.devkit.Program

/** How long a headless run with `--break` runs on after typing its command, at least. */
const val BREAK_WAIT_TICKS = 10L * ArcClock.TICKS_PER_SECOND

/** How long after power-on the desktop is ready for the command line, with time to spare. */
const val DESKTOP_TICKS = 22L * ArcClock.TICKS_PER_SECOND

/** What to type for [options]' `--run` or `--type` once the desktop is up, or null. */
fun commandText(options: Options, program: Program?): String? = when {
    program != null -> program.runCommand + "\n"
    else -> options.typeText
}

/**
 * Queue F12 and [text] on [typist], to start once the machine has run
 * [DESKTOP_TICKS]; [opened] runs when the command line is open, before the
 * typing.
 */
fun typeAtCommandLine(typist: Typist, machine: ArcMachine, text: String, opened: ((ArcMachine) -> Unit)? = null) {
    typist.enqueueKeys(listOf(ArcKey.F12), delayTicks = maxOf(1L, DESKTOP_TICKS - machine.clock.ticks))
    typist.enqueueWait(ArcClock.TICKS_PER_SECOND / 2L)
    if (opened != null) typist.enqueueAction(opened)
    typist.enqueue(text)
}

/**
 * Builds a machine and runs it for [Options.seconds] as fast as it can, with
 * the discs from [options], typing what `--run` or `--type` asks for (and
 * running on until it is typed). Blank CMOS RAM gets RISC OS's defaults, as
 * in the window. Disc changes are not saved.
 */
fun runHeadless(roms: Roms, options: Options): ArcMachine = runHeadlessToBreakpoint(roms, options).machine

/**
 * The machine after [runHeadlessToBreakpoint], why it stopped early, if it
 * did, and names for addresses, with the `--run` program's labels.
 */
class HeadlessRun(val machine: ArcMachine, val stop: String?, val labels: Map<Int, String>)

/**
 * [runHeadless], ending early when the CPU is about to execute one of
 * [Options.breakpoints], which are set as the window sets them.
 */
fun runHeadlessToBreakpoint(roms: Roms, options: Options): HeadlessRun {
    val cmos = options.cmosFile?.takeIf { options.cmosGiven && it.isFile }?.readBytes()
    val machine = roms.newMachine(options.model, options.ramSize, cmos)
    machine.cmos.time = Emulator::hostTime
    if (options.hasHardDisc) {
        val file = options.hardDiscFile?.takeIf { options.hardDiscGiven }
        machine.hdc?.drives?.set(0, if (file != null) HardDiscFile.load(file) else HardDisc(AdfsHardDisc.blank()))
    }
    for ((drive, file) in options.discs.withIndex()) {
        if (file != null) machine.fdc.drives[drive] = ProgramDisc.load(file)
    }
    val built = options.run?.let { ProgramDisc.build(it) }
    if (built != null) machine.fdc.drives[0] = built.disc
    val typist = Typist()
    val breakpoints = resolveBreakpoints(options.breakpoints, built?.labels ?: emptyMap())
    val debugger = Debugger(machine.memc::peekWord)
    val command = commandText(options, built?.program)
    if (command != null) {
        typeAtCommandLine(typist, machine, command) { for (address in breakpoints) debugger.setBreakpoint(address) }
    } else {
        for (address in breakpoints) debugger.setBreakpoint(address)
    }
    val fresh = machine.cmos.data.drop(0x10).all { it == 0.toByte() }
    if (fresh) machine.keyboard.press(ArcKey.DELETE)
    var end = (options.seconds * ArcClock.TICKS_PER_SECOND).toLong()
    var typed = false
    val cpu = machine.cpu
    var stop: String? = null
    while (machine.clock.ticks < end || typist.busy) {
        typist.update(machine)
        // A breakpoint in a program just typed needs time for it to load and run.
        if (!typed && !typist.busy && breakpoints.isNotEmpty() && command != null) {
            typed = true
            end = maxOf(end, machine.clock.ticks + BREAK_WAIT_TICKS)
        }
        val finished = Emulator.runFrame(machine, Emulator.Frame(machine.clock.ticks), { debugger.active && debugger.shouldStop(cpu) })
        if (!finished) {
            stop = DebugSession.describeStop(debugger.stopReason, cpu)
            break
        }
        if (fresh && machine.clock.ticks > 3 * ArcClock.TICKS_PER_SECOND && machine.keyboard.isHeld(ArcKey.DELETE)) {
            machine.keyboard.release(ArcKey.DELETE)
            machine.keyboardChanged()
        }
    }
    if (options.cmosGiven) options.cmosFile?.let {
        it.absoluteFile.parentFile?.mkdirs()
        it.writeBytes(machine.cmos.data)
    }
    val hardDisc = machine.hdc?.drives?.get(0)
    if (options.hardDiscGiven && hardDisc != null && hardDisc.changes > 0) options.hardDiscFile?.writeBytes(hardDisc.data)
    return HeadlessRun(machine, stop, debuggerLabels(built?.labels ?: emptyMap()))
}
