// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

import arcslop.archimedes.ArcModel
import arcslop.archimedes.HardDiscInterface
import java.io.File
import kotlin.system.exitProcess

const val USAGE = """Usage: acorn-archimedes [options]
  --roms DIR          Directory with riscos311.rom (default: built in)
  --model NAME        A305, A310, A3000, A410/1, A420/1, A440 or A440/1 with an
                      ARM2; A540, A5000 or A5000-Alpha with an ARM3; or A3010,
                      A3020 or A4000 with an ARM250
                      (default: A440/1, with a 20MB hard disc)
  --ram SIZE          512K, 1M, 2M or 4M, in place of the model's own; also 8M
                      for the A5000s; 4M, 8M, 12M or 16M for the A540
  --fpa               With an FPA10 floating point chip, in an A540 or A5000. It
                      needs FPEmulator 4 or later: see README.md
  --hd FILE           The hard disc image for drive :4 (default:
                      ~/.arcslop/harddisc4.hdf, or idedisc4.hdf for the IDE of
                      the A5000s, A3020 and A4000, made blank if missing; without
                      a window, a blank disc unless this is given)
  --cmos FILE         Where the CMOS RAM is kept (default: ~/.arcslop/cmos.bin);
                      a missing file starts with RISC OS's defaults
  --state FILE        Carry on from a save state made with Machine > Save State As
                      (without it, the window carries on from where it was last
                      quit, unless the options set up the machine another way)
  --scale N           Window size: 1, 1.5 or 2; 1 is 832 x 576 (default: 1)
  --disc FILE         Put an ADFS disc image (.adf, .adl) in drive 0 (1.6MB ones
                      are for the A5000s and ARM250 models only); a BASIC
                      (.bas) or assembler (.asm) source, or machine code given
                      with its load address (code.bin@8000), is built onto a
                      disc first
  --disc1 FILE        Put an ADFS disc image or source in drive 1
  --run FILE          Build FILE onto a disc in drive 0 as --disc does, then at the
                      desktop open the command line (F12) and run its program
  --type TEXT         At the desktop, open the command line (F12) and type TEXT;
                      \n starts a new line
  --screenshot FILE   Run without a window, save a PNG of the picture, then exit
  --seconds N         Seconds to run before the screenshot or listing (default: 25;
                      with --break and --run or --type, 10 more after the typing)
  --disassemble A-B   Run without a window, then list the code from hex address A to B
  --break ADDR        Stop at ADDR and open the debugger; repeat for more. ADDR is
                      hex, or a label in the --run program; with --run or --type
                      it is set once the command line opens. Without a window
                      (with --disassemble or --screenshot), the run ends there
                      and the registers are printed
  --debug-port N      Let an editor debug .asm sources over the Debug Adapter Protocol
                      on port N of this computer; 0 picks a free one
  --no-sound          Run without sound"""

data class Options(
    /** Null means the ROM built into the jar. */
    val romDirectory: File? = null,
    val model: ArcModel = ArcModel.DEFAULT,
    /** RAM in place of the model's, or null. */
    val ramSize: Int? = null,
    /** With an FPA10. */
    val fpa: Boolean = false,
    /** The hard disc image for [model] from --hd, or null: a headless run only uses and saves a file then. */
    val hardDiscGiven: File? = null,
    val cmosFile: File? = File(System.getProperty("user.home"), ".arcslop/cmos.bin"),
    val scale: Double = 1.0,
    val discs: List<File?> = listOf(null, null),
    val screenshot: File? = null,
    val seconds: Double = 25.0,
    val disassemble: IntRange? = null,
    val sound: Boolean = true,
    /** A source to build onto a disc in drive 0 and run, or null. */
    val run: File? = null,
    /** Text to type at the command line once the desktop is up, or null. */
    val typeText: String? = null,
    /** Where to stop, as given: hex addresses or labels in the --run program. */
    val breakpoints: List<String> = emptyList(),
    /** True if --cmos was given; a headless run only saves the CMOS RAM then. */
    val cmosGiven: Boolean = false,
    /** Where an editor can connect to debug programs, or null. */
    val debugPort: Int? = null,
    /** A save state to carry on from. */
    val state: File? = null,
    /** --model was given, so a state to resume must be that model. */
    val modelChosen: Boolean = false,
) {
    val headless: Boolean get() = screenshot != null || disassemble != null

    /**
     * The window carries on from where the emulator was last quit, unless these
     * options set up the machine some other way.
     */
    val resumes: Boolean
        get() = state == null && run == null && typeText == null && discs.all { it == null } && !headless

    /**
     * Whether [on] has a hard disc in drive :4: it came with one, or --hd gives
     * one its controller takes.
     */
    fun hasHardDisc(on: ArcModel = model): Boolean =
        on.hardDisc || (hardDiscGiven != null && on.hardDiscInterface != null && on.hardDiscInterface == model.hardDiscInterface)

    /** The image for a controller of [kind]: --hd's if it is for that kind, or else the usual one in `~/.arcslop`. */
    fun hardDiscFile(kind: HardDiscInterface): File = hardDiscGiven?.takeIf { kind == model.hardDiscInterface }
        ?: File(
            System.getProperty("user.home"),
            when (kind) {
                HardDiscInterface.ST506 -> ".arcslop/harddisc4.hdf"
                HardDiscInterface.IDE -> ".arcslop/idedisc4.hdf"
            },
        )

    companion object {
        fun parse(args: Array<String>): Options {
            var options = Options()
            var i = 0
            fun value(): String = args.getOrNull(++i) ?: throw IllegalArgumentException("${args[i - 1]} needs a value")
            while (i < args.size) {
                options = when (val arg = args[i]) {
                    "--roms" -> options.copy(romDirectory = File(value()))
                    "--model" -> options.copy(modelChosen = true, model = value().let { name ->
                        ArcModel.named(name) ?: throw IllegalArgumentException(
                            "--model must be one of " + ArcModel.entries.joinToString(", ") { it.title },
                        )
                    })
                    "--hd" -> options.copy(hardDiscGiven = File(value()))
                    "--ram" -> options.copy(ramSize = when (value().uppercase()) {
                        "512K", "512" -> 0x80000
                        "1M", "1" -> 0x100000
                        "2M", "2" -> 0x200000
                        "4M", "4" -> 0x400000
                        "8M", "8" -> 0x800000
                        "12M", "12" -> 0xC00000
                        "16M", "16" -> 0x1000000
                        else -> throw IllegalArgumentException("--ram must be 512K, 1M, 2M, 4M, 8M, 12M or 16M")
                    })
                    "--cmos" -> options.copy(cmosFile = File(value()), cmosGiven = true)
                    "--fpa" -> options.copy(fpa = true)
                    "--scale" -> options.copy(scale = value().toDoubleOrNull()?.takeIf { it in 0.5..3.0 }
                        ?: throw IllegalArgumentException("--scale must be 1, 1.5 or 2"))
                    "--disc" -> options.copy(discs = listOf(File(value()), options.discs[1]))
                    "--disc1" -> options.copy(discs = listOf(options.discs[0], File(value())))
                    "--screenshot" -> options.copy(screenshot = File(value()))
                    "--seconds" -> options.copy(seconds = value().toDoubleOrNull()?.takeIf { it > 0 }
                        ?: throw IllegalArgumentException("--seconds must be a positive number"))
                    "--disassemble" -> options.copy(disassemble = parseRange(value()))
                    "--no-sound" -> options.copy(sound = false)
                    "--run" -> options.copy(run = File(value()))
                    "--type" -> options.copy(typeText = value().replace("\\n", "\n"))
                    "--break" -> options.copy(breakpoints = options.breakpoints + value())
                    "--state" -> options.copy(state = File(value()))
                    "--debug-port" -> options.copy(debugPort = value().toIntOrNull()?.takeIf { it in 0..0xFFFF }
                        ?: throw IllegalArgumentException("--debug-port must be from 0 to 65535"))
                    "--help", "-h" -> {
                        println(USAGE)
                        exitProcess(0)
                    }
                    else -> throw IllegalArgumentException("Unknown option: $arg")
                }
                i++
            }
            if (options.ramSize != null && options.ramSize !in options.model.ramSizes) {
                val sizes = options.model.ramSizes.joinToString(", ") { if (it < 0x100000) "${it / 1024}K" else "${it / 0x100000}M" }
                throw IllegalArgumentException("--ram for the ${options.model.title} must be one of $sizes")
            }
            if (options.fpa && options.state == null && !options.model.takesFpa) {
                val models = ArcModel.entries.filter { it.takesFpa }.joinToString(" or ") { it.title }
                throw IllegalArgumentException("--fpa needs --model $models, not the ${options.model.title}")
            }
            if (options.run != null && (options.discs[0] != null || options.typeText != null)) {
                throw IllegalArgumentException("--run puts in its own disc and types its own command: no --disc or --type with it")
            }
            if (options.debugPort != null && options.headless) {
                throw IllegalArgumentException("--debug-port needs the window: no --disassemble or --screenshot with it")
            }
            if (options.state != null && (options.modelChosen || options.ramSize != null || options.fpa || options.discs.any { it != null } ||
                    options.run != null || options.typeText != null)
            ) {
                throw IllegalArgumentException("--state brings its own machine and discs: no --model, --ram, --fpa, --disc, --run or --type with it")
            }
            if (options.state != null && options.headless) {
                throw IllegalArgumentException("--state needs the window: no --screenshot or --disassemble with it")
            }
            return options
        }

        /** A hex address such as `3800000`, `&3800000` or `0x3800000`, or null. */
        private fun address(text: String): Int? =
            text.trim().removePrefix("&").removePrefix("$").removePrefix("0x")
                .toIntOrNull(16)?.takeIf { it in 0..0x3FFFFFF }

        private fun parseRange(text: String): IntRange {
            val parts = text.split("-")
            val start = address(parts[0])
            val end = if (parts.size == 2) address(parts[1]) else start.takeIf { parts.size == 1 }
            if (start == null || end == null || end < start) {
                throw IllegalArgumentException("--disassemble needs hex addresses START-END, as in 3800000-3800040")
            }
            return start..end
        }
    }
}
