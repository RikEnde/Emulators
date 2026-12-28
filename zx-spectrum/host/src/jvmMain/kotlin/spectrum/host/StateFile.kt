// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import spectrum.SpectrumMachine
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipException

/**
 * Save states on disk: what [SpectrumMachine.saveState] makes, gzipped. The one
 * the emulator saves on quitting and carries on from is [resumeFile]; the person
 * names the others.
 */
object StateFile {
    const val EXTENSION = "zxstate"

    /** More than any state needs, so a wrong file can't fill the memory. */
    private const val MAX_BYTES = 1 shl 20

    fun resumeFile(): File = File(System.getProperty("user.home"), ".zx-spectrum/resume.$EXTENSION")

    /**
     * A Spectrum with [rom] that carries on from the state in [file].
     * @throws IOException if it can't be read, or isn't a state for this version and ROM.
     */
    fun load(file: File, rom: ByteArray): SpectrumMachine {
        if (!file.isFile) throw IOException("There is no file ${file.path}")
        val state = try {
            GZIPInputStream(file.inputStream()).use { it.readNBytes(MAX_BYTES) }
        } catch (e: ZipException) {
            throw IOException("${file.name} is not a Spectrum save state", e)
        } catch (e: EOFException) {
            throw IOException("${file.name} is cut short", e)
        }
        return try {
            SpectrumMachine(rom).apply { restoreState(state) }
        } catch (e: IllegalArgumentException) {
            throw IOException(e.message, e)
        }
    }

    /** Writes [state] to [file], replacing the file only once it is all written. */
    fun save(state: ByteArray, file: File) {
        val target = file.absoluteFile
        target.parentFile.mkdirs()
        val temporary = File(target.parentFile, ".${target.name}.tmp")
        try {
            GZIPOutputStream(temporary.outputStream()).use { it.write(state) }
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }
}
