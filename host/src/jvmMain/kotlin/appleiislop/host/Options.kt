// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.host

import appleiislop.apple2.Apple2Model
import java.io.File
import kotlin.system.exitProcess

const val USAGE = """Usage: appleIIslop [options]
  --model NAME        II, II+, IIe or IIe-enhanced (default: II+)
  --roms DIR          Directory with the ROMs (default: built in): apple2.rom,
                      apple2plus.rom, apple2e.rom or apple2e-enhanced.rom for the
                      model; video.rom, or video-iie.rom or video-iie-enhanced.rom
                      for the IIe; and disk2.rom for disks
  --scale 1|2         Window size; 1 is 640 x 480 (default: 1)
  --screenshot FILE   Run without a window, save a PNG of the picture, then exit
  --disassemble A-B   Run without a window, then print the machine code from hex address
                      A to B, as in --disassemble FA62-FA80; with --screenshot, the
                      picture comes from the same run
  --origin ADDR       Number the listing from hex ADDR, for code that is copied there to run
  --break ADDR        Set a breakpoint at hex ADDR; repeat for more. A headless run ends
                      at the first breakpoint or its frame limit
  --debug-port N      Let an editor debug .asm sources over the Debug Adapter Protocol
                      on port N of this computer; 0 picks a free one
  --frames N          60ths of a second to run before the screenshot or listing (default: 120);
                      the run goes on while disk/tape playback or queued typing is active,
                      with one second for the last typed command to execute
  --tape FILE         Insert and play a PCM WAV cassette (use --no-disk for BASIC)
  --run FILE          Build a .bas/.asm source on a DOS disk, boot, load and run it; also
                      takes machine code with its load address in hex, as in hello.bin@6000
  --disk FILE         Put a disk image (.dsk, .do, .po or .nib) in drive 1; it boots at
                      power-on. Takes sources too, as --run does
  --disk2 FILE        Put a disk image in drive 2
  --no-disk           Leave out the Disk II interface, so the machine starts in BASIC
  --state FILE        Carry on from a save state made with Machine > Save State As
  --type TEXT         Type TEXT once the machine has started; \n is RETURN
  --mono              Show the picture as a green monochrome monitor does
  --no-sound          Run without sound
  --log-keys          Print each host key event and the Apple II key code it maps to"""

data class Options(
    val model: Apple2Model = Apple2Model.DEFAULT,
    /** Null means the ROMs built into the jar. */
    val romDirectory: File? = null,
    val scale: Int = 1,
    val screenshot: File? = null,
    /** Frames to run before the screenshot or the listing. */
    val screenshotFrames: Int = 120,
    /** Addresses to disassemble after running headless, or null. */
    val disassemble: IntRange? = null,
    /** Where the code in [disassemble] runs from, if it is copied there first; null for where it is. */
    val origin: Int? = null,
    val breakpoints: List<Int> = emptyList(),
    /** Where an editor can connect to debug programs, or null. */
    val debugPort: Int? = null,
    val logKeys: Boolean = false,
    val sound: Boolean = true,
    val disks: List<File?> = listOf(null, null),
    val diskInterface: Boolean = true,
    val typeText: String? = null,
    val monochrome: Boolean = false,
    val tape: File? = null,
    val runFile: File? = null,
    /** A save state to carry on from. */
    val state: File? = null,
    /** --model was given, so a state to resume must be that model. */
    val modelChosen: Boolean = false,
) {
    /**
     * The window carries on from where AppleIIslop was last quit, unless these
     * options set up the machine some other way.
     */
    val resumes: Boolean
        get() = state == null && tape == null && runFile == null && typeText == null &&
            disks.all { it == null } && screenshot == null && disassemble == null

    companion object {
        fun parse(args: Array<String>): Options {
            var options = Options()
            var i = 0
            fun value(): String = args.getOrNull(++i) ?: throw IllegalArgumentException("${args[i - 1]} needs a value")
            while (i < args.size) {
                options = when (val arg = args[i]) {
                    "--model" -> options.copy(modelChosen = true, model = value().let { name ->
                        Apple2Model.named(name) ?: throw IllegalArgumentException(
                            "--model must be one of " + Apple2Model.entries.joinToString(", ") { it.shortName },
                        )
                    })
                    "--roms" -> options.copy(romDirectory = File(value()))
                    "--scale" -> options.copy(scale = value().toIntOrNull()?.takeIf { it in 1..2 }
                        ?: throw IllegalArgumentException("--scale must be 1 or 2"))
                    "--screenshot" -> options.copy(screenshot = File(value()))
                    "--frames" -> options.copy(screenshotFrames = value().toIntOrNull()?.takeIf { it > 0 }
                        ?: throw IllegalArgumentException("--frames must be a positive number"))
                    "--log-keys" -> options.copy(logKeys = true)
                    "--no-sound" -> options.copy(sound = false)
                    "--mono" -> options.copy(monochrome = true)
                    "--tape" -> options.copy(tape = File(value()))
                    "--run" -> File(value()).let { options.copy(runFile = it, disks = listOf(it, options.disks[1])) }
                    "--disk" -> options.copy(disks = listOf(File(value()), options.disks[1]))
                    "--disk2" -> options.copy(disks = listOf(options.disks[0], File(value())))
                    "--no-disk" -> options.copy(diskInterface = false)
                    "--state" -> options.copy(state = File(value()))
                    "--type" -> options.copy(typeText = value().replace("\\n", "\n"))
                    "--disassemble" -> options.copy(disassemble = parseRange(value()))
                    "--origin" -> options.copy(origin = address(value())
                        ?: throw IllegalArgumentException("--origin needs a hex address, as in 0800"))
                    "--debug-port" -> options.copy(debugPort = value().toIntOrNull()?.takeIf { it in 0..0xFFFF }
                        ?: throw IllegalArgumentException("--debug-port must be from 0 to 65535"))
                    "--break" -> options.copy(breakpoints = options.breakpoints + (address(value())
                        ?: throw IllegalArgumentException("--break needs a hex address, as in FDED")))
                    "--help", "-h" -> {
                        println(USAGE)
                        exitProcess(0)
                    }
                    else -> throw IllegalArgumentException("Unknown option: $arg")
                }
                i++
            }
            if (options.origin != null && options.disassemble == null) {
                throw IllegalArgumentException("--origin only goes with --disassemble")
            }
            if (!options.diskInterface && options.disks.any { it != null }) {
                throw IllegalArgumentException("--disk and --disk2 need the Disk II interface: leave out --no-disk")
            }
            if (options.runFile != null && options.disks[0] != options.runFile) {
                throw IllegalArgumentException("--run and --disk select the same drive; use only one")
            }
            if (options.debugPort != null && (options.disassemble != null || options.screenshot != null)) {
                throw IllegalArgumentException("--debug-port needs the window: no --disassemble or --screenshot with it")
            }
            if (options.state != null && (options.modelChosen || options.disks.any { it != null } ||
                    options.tape != null || !options.diskInterface)
            ) {
                throw IllegalArgumentException("--state brings its own model, tape and disks: no --model, --tape, --run, --disk or --no-disk with it")
            }
            if (options.state != null && (options.screenshot != null || options.disassemble != null)) {
                throw IllegalArgumentException("--state needs the window: no --screenshot or --disassemble with it")
            }
            return options
        }

        /** A hex address such as `FDED`, `$FDED`, `&FDED` or `0xFDED`, or null. */
        private fun address(text: String): Int? =
            text.trim().removePrefix("$").removePrefix("&").removePrefix("0x")
                .toIntOrNull(16)?.takeIf { it in 0..0xFFFF }

        /** `FA62-FA80`, or `$FA62-$FA80`, in hex; a single address gives one instruction. */
        private fun parseRange(text: String): IntRange {
            val parts = text.split("-")
            val start = address(parts[0])
            val end = if (parts.size == 2) address(parts[1]) else start.takeIf { parts.size == 1 }
            if (start == null || end == null || end < start) {
                throw IllegalArgumentException("--disassemble needs hex addresses START-END, as in FA62-FA80")
            }
            return start..end
        }
    }
}
