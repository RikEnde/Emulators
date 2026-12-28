// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import spectrum.SpectrumMachine
import java.io.File
import java.io.IOException

/**
 * The 48K Spectrum's ROM (© Amstrad): [file], or the one the build put in the jar.
 * @throws IOException if it isn't there or isn't 16 KiB.
 */
fun loadRom(file: File?): ByteArray {
    val size = SpectrumMachine.ROM_SIZE
    if (file == null) {
        val stream = SpectrumMachine::class.java.getResourceAsStream("/spectrum/roms/48.rom")
            ?: throw IOException("The built-in 48.rom is missing from the jar")
        return stream.use { it.readBytes() }
    }
    if (!file.isFile) throw IOException("Missing ${file.absolutePath}")
    // Check before reading, so a wrong file can't be huge.
    if (file.length() != size.toLong()) throw IOException("${file.absolutePath} must be $size bytes, was ${file.length()}")
    return file.readBytes()
}
