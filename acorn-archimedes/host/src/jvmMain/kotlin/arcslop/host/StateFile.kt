// SPDX-FileCopyrightText: 2026 The Arcslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

import arcslop.archimedes.ArcSnapshot
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Save states on disk: an [ArcSnapshot], gzipped. The one Arcslop saves
 * on quitting and resumes from is [resumeFile]; others are named by the user.
 */
object StateFile {
    const val EXTENSION = "arcstate"

    /** The largest file read, gzipped: 4 MiB of RAM, four floppies and a 20MB hard disc fit easily. */
    private const val MAX_BYTES = 128L shl 20

    /** And unpacked: a 20MB hard disc of zeros packs very small. */
    private const val MAX_UNPACKED_BYTES = 256 shl 20

    /** Where the state to resume from is kept: beside the CMOS RAM and the hard disc, in ~/.arcslop. */
    fun resumeFile(): File = File(System.getProperty("user.home"), ".arcslop/resume.$EXTENSION")

    /** @throws IOException if it can't be read or isn't a save state this version can resume. */
    fun load(file: File): ArcSnapshot {
        if (file.length() > MAX_BYTES) throw IOException("${file.name} is too big for a save state")
        val bytes = try {
            GZIPInputStream(file.inputStream()).use { it.readNBytes(MAX_UNPACKED_BYTES + 1) }
                .also { if (it.size > MAX_UNPACKED_BYTES) throw IOException("${file.name} is too big for a save state") }
        } catch (e: java.util.zip.ZipException) {
            throw IOException("${file.name} is not an Arcslop save state", e)
        }
        return try {
            ArcSnapshot.parse(bytes)
        } catch (e: IllegalArgumentException) {
            throw IOException(e.message, e)
        }
    }

    /** Writes [snapshot] to [file], replacing the file only once it is all written. */
    fun save(snapshot: ArcSnapshot, file: File) {
        val target = file.absoluteFile
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, ".${target.name}.tmp")
        GZIPOutputStream(temporary.outputStream()).use { it.write(snapshot.toBytes()) }
        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
