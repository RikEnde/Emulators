// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import slop.cpu.Z80Debugger
import slop.cpu.Z80Disassembler
import spectrum.SpectrumMachine
import spectrum.Typist
import java.io.IOException

/** How long a headless run waits, past its frames, for text to be typed: two minutes. */
private const val HEADLESS_LIMIT_FRAMES = 2 * 60 * 50

/** And with a tape: long enough for a side of an hour's cassette. */
private const val HEADLESS_TAPE_FRAMES = 32 * 60 * 50

/** The machine after [runHeadless], and the breakpoint it stopped at, if it did. */
class HeadlessRun(val machine: SpectrumMachine, val breakpoint: Int?)

/**
 * Runs a Spectrum, just switched on or carrying on from [Options.state], for
 * [Options.frames] frames as fast as possible, and on until
 * [Options.typing] is typed and nothing loads from the tape, and a second
 * after, for up to [HEADLESS_LIMIT_FRAMES] more or [HEADLESS_TAPE_FRAMES] with a
 * tape. Stops before the instruction at the first of [Options.breakpoints] reached.
 * @throws IOException if the state or the tape can't be loaded.
 */
fun runHeadless(rom: ByteArray, options: Options): HeadlessRun {
    val machine = options.state?.let { StateFile.load(it, rom) } ?: SpectrumMachine(rom)
    machine.typesWords = options.typesWords
    machine.joystick.type = options.joystick
    (options.run ?: options.tape)?.let { machine.tape.tape = TapeFile.load(it) }
    val typist = Typist()
    typist.type(options.typing)
    val debugger = Z80Debugger(machine::peek)
    for (address in options.breakpoints) debugger.setBreakpoint(address, true)
    val limit = options.frames + if (machine.tape.tape != null) HEADLESS_TAPE_FRAMES else HEADLESS_LIMIT_FRAMES
    var settleFrames = 0
    var frames = 0
    while (true) {
        val busy = typist.busy || machine.tape.loading(machine.cycles)
        if (frames >= options.frames && (!busy && settleFrames == 0 || frames >= limit)) break
        if (busy) settleFrames = 50 else if (settleFrames > 0) settleFrames--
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
