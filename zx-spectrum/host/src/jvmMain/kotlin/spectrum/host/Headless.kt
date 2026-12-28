// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import slop.cpu.Z80Debugger
import slop.cpu.Z80Disassembler
import spectrum.SpectrumMachine
import spectrum.Typist

/** How long a headless run waits, past its frames, for text to be typed: two minutes. */
private const val HEADLESS_LIMIT_FRAMES = 2 * 60 * 50

/** The machine after [runHeadless], and the breakpoint it stopped at, if it did. */
class HeadlessRun(val machine: SpectrumMachine, val breakpoint: Int?)

/**
 * Runs a Spectrum for [Options.frames] frames as fast as possible, and on until
 * [Options.typeText] is typed and a second after, for up to [HEADLESS_LIMIT_FRAMES]
 * more. Stops before the instruction at the first of [Options.breakpoints] reached.
 */
fun runHeadless(rom: ByteArray, options: Options): HeadlessRun {
    val machine = SpectrumMachine(rom)
    val typist = Typist()
    options.typeText?.let(typist::type)
    val debugger = Z80Debugger(machine::peek)
    for (address in options.breakpoints) debugger.setBreakpoint(address, true)
    var settleFrames = 0
    var frames = 0
    while (frames < options.frames || ((typist.busy || settleFrames > 0) && frames < options.frames + HEADLESS_LIMIT_FRAMES)) {
        if (typist.busy) settleFrames = 50 else if (settleFrames > 0) settleFrames--
        typist.onFrame(machine)
        val finished = machine.runFrame({ debugger.active && debugger.shouldStop(machine.cpu) })
        if (!finished) return HeadlessRun(machine, machine.cpu.pc)
        frames++
    }
    return HeadlessRun(machine, null)
}

/** A listing of [range] as the CPU sees memory now. */
fun disassemble(machine: SpectrumMachine, range: IntRange): String =
    Z80Disassembler(machine::peek).listing(range.first, range.last)
