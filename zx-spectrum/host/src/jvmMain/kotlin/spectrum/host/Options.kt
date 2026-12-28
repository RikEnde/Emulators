// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import spectrum.JoystickType
import java.io.File
import kotlin.system.exitProcess

const val USAGE = """Usage: zx-spectrum [options]
  --rom FILE          Use another 16 KiB ROM (default: the 48K Spectrum's, built in)
  --scale 1|2|3|4     Window size; 1 is 352 x 288 (default: 2)
  --run FILE          Put a tape (.tap or .tzx) in the recorder, load it and run it;
                      or build a source and do the same: BASIC (.bas), assembler
                      (.asm), or machine code with its load address in hex, as in
                      code.bin@8000
  --tape FILE         Only put it in the recorder, for LOAD ""
  --real-tape-speed   Load at the speed of a real tape recorder, not as fast as possible
  --joystick TYPE     The arrow keys, Space and Enter work as a joystick: kempston,
                      sinclair1, sinclair2 or cursor (default: none)
  --state FILE        Carry on from a state made with Machine > Save State As, or a
                      .z80 or .sna snapshot of a 48K Spectrum
  --type TEXT         Type TEXT once the Spectrum has started; \n is ENTER
  --keyword-keys      Type as on a real Spectrum, where one key gives a whole keyword:
                      at the start of a line p is PRINT
  --break ADDR        Set a breakpoint at hex ADDR; repeat for more. A headless run ends
                      at the first breakpoint or its frame limit
  --debug-port N      Let an editor debug .asm sources over the Debug Adapter Protocol
                      on port N of this computer; 0 picks a free one
  --screenshot FILE   Run without a window, save a PNG of the picture, then exit
  --disassemble A-B   Run without a window, then print the machine code from hex address
                      A to B, as in --disassemble 028E-02BE; with --screenshot, the
                      picture comes from the same run
  --frames N          50ths of a second to run before the screenshot or listing (default:
                      150); the run goes on while a tape loads or --type has more to type,
                      and a second after
  --no-sound          Run without sound
  --log-keys          Print each host key event and the Spectrum keys it presses"""

data class Options(
    /** Null means the ROM built into the jar. */
    val rom: File? = null,
    val scale: Int = 2,
    /** A tape, or a source to build onto one, for the recorder. */
    val tape: File? = null,
    /** The same, to load and run. */
    val run: File? = null,
    /** Tapes load as fast as the host can. */
    val fastTape: Boolean = true,
    /** What the arrow keys work as a joystick on, or null. */
    val joystick: JoystickType? = null,
    /** A save state or snapshot to carry on from. */
    val state: File? = null,
    val typeText: String? = null,
    /** BASIC's words are typed in full, not with a key each. */
    val typesWords: Boolean = true,
    val breakpoints: List<Int> = emptyList(),
    /** Where an editor can connect to debug programs, or null. */
    val debugPort: Int? = null,
    val screenshot: File? = null,
    /** Addresses to disassemble after running headless, or null. */
    val disassemble: IntRange? = null,
    /** Frames to run before the screenshot or the listing. */
    val frames: Int = 150,
    val sound: Boolean = true,
    val logKeys: Boolean = false,
) {
    val headless: Boolean get() = screenshot != null || disassemble != null

    /** What to type at the start: the command to load [run], then [typeText]. */
    val typing: String get() = (if (run != null) loadCommand(typesWords) else "") + typeText.orEmpty()

    /** The window carries on from where the emulator was last quit, unless these options say what to start with. */
    val resumes: Boolean
        get() = state == null && tape == null && run == null && typeText == null && debugPort == null && !headless

    companion object {
        /** Loads the next program from tape. As on a real Spectrum, J is LOAD and quotes are quotes. */
        fun loadCommand(typesWords: Boolean): String = if (typesWords) "load \"\"\n" else "j\"\"\n"

        fun parse(args: Array<String>): Options {
            var options = Options()
            var i = 0
            fun value(): String = args.getOrNull(++i) ?: throw IllegalArgumentException("${args[i - 1]} needs a value")
            while (i < args.size) {
                options = when (val arg = args[i]) {
                    "--rom" -> options.copy(rom = File(value()))
                    "--scale" -> options.copy(scale = value().toIntOrNull()?.takeIf { it in 1..4 }
                        ?: throw IllegalArgumentException("--scale must be from 1 to 4"))
                    "--state" -> options.copy(state = File(value()))
                    "--tape" -> options.copy(tape = File(value()))
                    "--run" -> options.copy(run = File(value()))
                    "--real-tape-speed" -> options.copy(fastTape = false)
                    "--joystick" -> options.copy(joystick = joystick(value()))
                    "--debug-port" -> options.copy(debugPort = value().toIntOrNull()?.takeIf { it in 0..0xFFFF }
                        ?: throw IllegalArgumentException("--debug-port must be from 0 to 65535"))
                    "--type" -> options.copy(typeText = value().replace("\\n", "\n"))
                    "--keyword-keys" -> options.copy(typesWords = false)
                    "--break" -> options.copy(breakpoints = options.breakpoints + (address(value())
                        ?: throw IllegalArgumentException("--break needs a hex address, as in 028E")))
                    "--screenshot" -> options.copy(screenshot = File(value()))
                    "--disassemble" -> options.copy(disassemble = parseRange(value()))
                    "--frames" -> options.copy(frames = value().toIntOrNull()?.takeIf { it > 0 }
                        ?: throw IllegalArgumentException("--frames must be a positive number"))
                    "--no-sound" -> options.copy(sound = false)
                    "--log-keys" -> options.copy(logKeys = true)
                    "--help", "-h" -> {
                        println(USAGE)
                        exitProcess(0)
                    }
                    else -> throw IllegalArgumentException("Unknown option: $arg")
                }
                i++
            }
            if (options.run != null && (options.tape != null || options.state != null)) {
                throw IllegalArgumentException("--run starts a Spectrum with its own tape: no --tape or --state with it")
            }
            if (options.debugPort != null && options.headless) {
                throw IllegalArgumentException("--debug-port needs the window: no --disassemble or --screenshot with it")
            }
            return options
        }

        private fun joystick(name: String): JoystickType? {
            if (name == "none") return null
            return JoystickType.entries.firstOrNull { it.name.replace("_", "").equals(name, ignoreCase = true) }
                ?: throw IllegalArgumentException("--joystick must be kempston, sinclair1, sinclair2, cursor or none")
        }

        /** A hex address such as `028E`, `$028E` or `0x028E`, or null. */
        private fun address(text: String): Int? =
            text.trim().removePrefix("$").removePrefix("0x").toIntOrNull(16)?.takeIf { it in 0..0xFFFF }

        /** `028E-02BE` in hex; a single address gives one instruction. */
        private fun parseRange(text: String): IntRange {
            val parts = text.split("-")
            val start = address(parts[0])
            val end = if (parts.size == 2) address(parts[1]) else start.takeIf { parts.size == 1 }
            if (start == null || end == null || end < start) {
                throw IllegalArgumentException("--disassemble needs hex addresses START-END, as in 028E-02BE")
            }
            return start..end
        }
    }
}
