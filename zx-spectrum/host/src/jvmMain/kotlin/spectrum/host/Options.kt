// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import java.io.File
import kotlin.system.exitProcess

const val USAGE = """Usage: zx-spectrum [options]
  --rom FILE          Use another 16 KiB ROM (default: the 48K Spectrum's, built in)
  --scale 1|2|3|4     Window size; 1 is 352 x 288 (default: 2)
  --state FILE        Carry on from a state made with Machine > Save State As
  --type TEXT         Type TEXT once the Spectrum has started; \n is ENTER
  --keyword-keys      Type as on a real Spectrum, where one key gives a whole keyword:
                      at the start of a line p is PRINT
  --break ADDR        Set a breakpoint at hex ADDR; repeat for more. A headless run ends
                      at the first breakpoint or its frame limit
  --screenshot FILE   Run without a window, save a PNG of the picture, then exit
  --disassemble A-B   Run without a window, then print the machine code from hex address
                      A to B, as in --disassemble 028E-02BE; with --screenshot, the
                      picture comes from the same run
  --frames N          50ths of a second to run before the screenshot or listing (default:
                      150); the run goes on while --type has more to type, and a second after
  --no-sound          Run without sound
  --log-keys          Print each host key event and the Spectrum keys it presses"""

data class Options(
    /** Null means the ROM built into the jar. */
    val rom: File? = null,
    val scale: Int = 2,
    /** A save state to carry on from. */
    val state: File? = null,
    val typeText: String? = null,
    /** BASIC's words are typed in full, not with a key each. */
    val typesWords: Boolean = true,
    val breakpoints: List<Int> = emptyList(),
    val screenshot: File? = null,
    /** Addresses to disassemble after running headless, or null. */
    val disassemble: IntRange? = null,
    /** Frames to run before the screenshot or the listing. */
    val frames: Int = 150,
    val sound: Boolean = true,
    val logKeys: Boolean = false,
) {
    val headless: Boolean get() = screenshot != null || disassemble != null

    /** The window carries on from where the emulator was last quit, unless these options say what to start with. */
    val resumes: Boolean get() = state == null && typeText == null && !headless

    companion object {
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
            return options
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
