// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import spectrum.Snapshot
import spectrum.SpectrumMachine
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipException

/**
 * Save states on disk: what [SpectrumMachine.saveState] makes, gzipped, or a
 * [Snapshot] for other emulators, by the file's extension. The one the emulator
 * saves on quitting and carries on from is [resumeFile]; the person names the others.
 */
object StateFile {
    const val EXTENSION = "zxstate"

    /** More than any state needs, with its tape, so a wrong file can't fill the memory. */
    private const val MAX_BYTES = 1 shl 26

    fun resumeFile(): File = File(System.getProperty("user.home"), ".zx-spectrum/resume.$EXTENSION")

    /** [file] is a snapshot, which has no tape in it. */
    fun isSnapshot(file: File) = file.extension.lowercase() in setOf("z80", "sna")

    /**
     * A Spectrum with [rom] that carries on from the state or snapshot in [file].
     * @throws IOException if it can't be read, or isn't a state for this version and ROM.
     */
    fun load(file: File, rom: ByteArray): SpectrumMachine {
        if (!file.isFile) throw IOException("There is no file ${file.path}")
        val machine = SpectrumMachine(rom)
        try {
            when (file.extension.lowercase()) {
                "z80" -> Snapshot.loadZ80(file.readBytes(), machine)
                "sna" -> Snapshot.loadSna(file.readBytes(), machine)
                else -> machine.restoreState(unzip(file))
            }
        } catch (e: IllegalArgumentException) {
            throw IOException(e.message, e)
        }
        return machine
    }

    private fun unzip(file: File): ByteArray {
        return try {
            GZIPInputStream(file.inputStream()).use { it.readNBytes(MAX_BYTES) }
        } catch (e: ZipException) {
            throw IOException("${file.name} is not a Spectrum save state", e)
        } catch (e: EOFException) {
            throw IOException("${file.name} is cut short", e)
        }
    }

    /** Writes the state of [machine] to [file], or a snapshot if it is a `.z80`. */
    fun save(machine: SpectrumMachine, file: File) = when (file.extension.lowercase()) {
        "z80" -> Snapshot.saveZ80(machine).let { bytes -> replaceFile(file) { it.write(bytes) } }
        "sna" -> throw IOException("The emulator reads .sna files but doesn't write them: save it as .z80")
        else -> machine.saveState().let { bytes -> replaceFile(file) { out -> GZIPOutputStream(out).use { it.write(bytes) } } }
    }
}

/** Lets [write] write [file], replacing the old one only once it is all written. */
internal fun replaceFile(file: File, write: (OutputStream) -> Unit) {
    val target = file.absoluteFile
    target.parentFile.mkdirs()
    val temporary = File(target.parentFile, ".${target.name}.tmp")
    try {
        temporary.outputStream().use(write)
        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } finally {
        temporary.delete()
    }
}
