// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.host

import appleiislop.apple2.Apple2Machine
import appleiislop.apple2.Cassette
import appleiislop.apple2.Typist
import appleiislop.cpu.Debugger
import appleiislop.cpu.Disassembler

/** Frames to wait after power-on before typing: the monitor takes under a second to start BASIC. */
const val BOOT_FRAMES = 60

/** Allow DOS to boot before typing a source program's run command. */
const val SOURCE_BOOT_FRAMES = 300

/** How long a headless run waits, past its frames, for media to finish or text to be typed: two minutes. */
const val HEADLESS_LIMIT_FRAMES = 2 * 60 * 60

/** The machine after [runHeadless], and the breakpoint it stopped at, if it did. */
class HeadlessRun(val machine: Apple2Machine, val breakpoint: Int?)

/**
 * Builds a machine and runs [Options.screenshotFrames] frames (60ths of a
 * second) as fast as possible, with the disks and text from [options]. It runs
 * on while a disk in drive 1 is turning, a tape plays, or text is being typed, for up to
 * [HEADLESS_LIMIT_FRAMES] more, including one second after the final typed key.
 * Disk changes are not saved. With
 * [Options.breakpoints], stops before executing the instruction at the first breakpoint reached.
 */
fun runHeadless(roms: Roms, options: Options): HeadlessRun {
    val machine = roms.newMachine(options.model)
    machine.video.monochrome = options.monochrome
    var run: Floppy? = null
    for ((drive, file) in options.disks.withIndex()) {
        if (file == null) continue
        val floppy = Floppy.open(file)
        if (file == options.runFile) run = floppy
        machine.disk?.drives?.get(drive)?.disk = floppy.disk
    }
    options.tape?.let { machine.cassette.insert(TapeFile.load(it)); machine.cassette.play() }
    val typist = Typist()
    val iie = options.model.isIie
    run?.let { typist.enqueue(it.typing(options.model), delayFrames = SOURCE_BOOT_FRAMES, iie = iie) }
    options.typeText?.let { typist.enqueue(it, delayFrames = if (run == null) BOOT_FRAMES else 0, iie = iie) }
    val debugger = Debugger(machine.bus::peek)
    for (address in options.breakpoints) debugger.setBreakpoint(address)
    // With no disk in drive 1 the boot ROM turns the drive for ever, looking for one.
    fun loading() = machine.disk?.let { it.spinning && it.drives[0].disk != null } == true
    var frames = 0
    var typingSettle = 0
    while (frames < options.screenshotFrames ||
        ((typist.busy || typingSettle > 0 || loading() || machine.cassette.mode == Cassette.Mode.PLAYING) &&
            frames < options.screenshotFrames + HEADLESS_LIMIT_FRAMES)
    ) {
        if (typist.busy) typingSettle = 60 else if (typingSettle > 0) typingSettle--
        typist.onFrame(machine)
        val finished = Emulator.runFrame(machine, Frame(machine.clock.ticks), {
            debugger.active && debugger.shouldStop(machine.cpu)
        })
        if (!finished) return HeadlessRun(machine, machine.cpu.programCounter)
        frames++
    }
    return HeadlessRun(machine, null)
}

/**
 * A listing of [range] as the CPU sees memory after [runHeadless]: RAM, ROM or
 * the Language Card, as it is switched then. Reading for it changes nothing.
 * The listing numbers the code from [origin], where it will run once copied.
 */
fun disassemble(machine: Apple2Machine, range: IntRange, origin: Int = range.first): String =
    Disassembler(machine.bus::peek, cmos = machine.cpu.cmos).listing(range.first, range.last, origin)
