// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.host

import appleiislop.apple2.Apple2Snapshot
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Save states on disk: an [Apple2Snapshot], gzipped. The one AppleIIslop saves
 * on quitting and resumes from is [resumeFile]; others are named by the user.
 */
object StateFile {
    const val EXTENSION = "a2state"

    /** The largest file read: a IIe with two disks and a long tape fits easily. */
    private const val MAX_BYTES = 64L shl 20

    /** Where the state to resume from is kept, in ~/.appleiislop. */
    fun resumeFile(): File = File(System.getProperty("user.home"), ".appleiislop/resume.$EXTENSION")

    /** @throws IOException if it can't be read or isn't a save state this version can resume. */
    fun load(file: File): Apple2Snapshot {
        if (file.length() > MAX_BYTES) throw IOException("${file.name} is too big for a save state")
        val bytes = try {
            GZIPInputStream(file.inputStream()).use { it.readBytes() }
        } catch (e: java.util.zip.ZipException) {
            throw IOException("${file.name} is not an AppleIIslop save state", e)
        }
        return try {
            Apple2Snapshot.parse(bytes)
        } catch (e: IllegalArgumentException) {
            throw IOException(e.message, e)
        }
    }

    /** Writes [snapshot] to [file], replacing the file only once it is all written. */
    fun save(snapshot: Apple2Snapshot, file: File) {
        val target = file.absoluteFile
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, ".${target.name}.tmp")
        GZIPOutputStream(temporary.outputStream()).use { it.write(snapshot.toBytes()) }
        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
