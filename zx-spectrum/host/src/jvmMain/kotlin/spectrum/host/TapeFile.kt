// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import spectrum.Tape
import spectrum.devkit.BuildError
import spectrum.devkit.Devkit
import spectrum.devkit.TapeProgram
import java.io.File
import java.io.IOException

/** Tapes on disk: TAP and TZX files, and sources that the devkit builds onto a tape. */
object TapeFile {
    /**
     * The tape in [file]. A `.bas` or `.asm` source, or `code.bin@8000`, is built onto one.
     * @throws IOException if it can't be read or built.
     */
    fun load(file: File): Tape {
        if (Devkit.canBuild(file)) {
            return try {
                TapeProgram.tape(listOf(Devkit.build(file)), file.name)
            } catch (e: BuildError) {
                throw IOException(e.message, e)
            }
        }
        if (file.extension.lowercase() !in setOf("tap", "tzx")) {
            throw IOException("${file.name} is no tape (.tap or .tzx) or source (.bas, .asm or .bin@ADDR)")
        }
        if (!file.isFile) throw IOException("There is no file ${file.path}")
        return try {
            Tape.parse(file.readBytes(), file.name)
        } catch (e: IllegalArgumentException) {
            throw IOException("${file.name}: ${e.message}", e)
        }
    }

    /** Writes [tape] to [file], as TZX if that is its extension, else as TAP. The tape then has its name. */
    fun save(tape: Tape, file: File) {
        val bytes = try {
            if (file.extension.equals("tzx", ignoreCase = true)) tape.toTzx() else tape.toTap()
        } catch (e: IllegalArgumentException) {
            throw IOException("${e.message}: save it as .tzx", e)
        }
        replaceFile(file) { it.write(bytes) }
        tape.name = file.name
        tape.changed = false
    }
}
