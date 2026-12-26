// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.host

import appleiislop.apple2.Apple2Machine
import appleiislop.apple2.Apple2Model
import java.io.File
import java.io.IOException

/**
 * The ROMs (© Apple), read as each model needs them:
 *
 * | Model | Files |
 * |---|---|
 * | Apple II | `apple2.rom` (Integer BASIC and the monitor, 12 KiB), `video.rom` (2 KiB) |
 * | Apple II Plus | `apple2plus.rom` (Applesoft and the Autostart monitor, 12 KiB), `video.rom` |
 * | Apple IIe | `apple2e.rom` (16 KiB), `video-iie.rom` (4 KiB) |
 * | Enhanced Apple IIe | `apple2e-enhanced.rom` (16 KiB), `video-iie-enhanced.rom` (4 KiB) |
 *
 * and `disk2.rom` (256 bytes) for the Disk II interface. The build copies them
 * into the jar, so it runs from anywhere; --roms DIR reads them from a
 * directory instead. Without [diskInterface], or without disk2.rom, there is
 * no Disk II.
 */
class Roms private constructor(private val directory: File?, private val diskInterface: Boolean) {
    private val images = HashMap<String, ByteArray>()

    /** The Disk II interface is fitted: its ROM is there, and it wasn't left out. */
    val hasDisk: Boolean get() = diskInterface && exists(DISK)

    /** [name], which must be [size] bytes. */
    fun read(name: String, size: Int): ByteArray = images.getOrPut(name) {
        val (where, bytes) = if (directory == null) {
            val stream = builtIn(name) ?: throw IOException("The built-in $name is missing from the jar")
            "Built-in $name" to stream.use { it.readBytes() }
        } else {
            val file = File(directory, name)
            if (!file.isFile) throw IOException("Missing ${file.absolutePath}")
            // Check before reading, so a wrong file can't be huge.
            if (file.length() != size.toLong()) throw IOException("${file.absolutePath} must be $size bytes, was ${file.length()}")
            file.absolutePath to file.readBytes()
        }
        if (bytes.size != size) throw IOException("$where must be $size bytes, was ${bytes.size}")
        bytes
    }

    private fun builtIn(name: String) = Roms::class.java.getResourceAsStream(RESOURCES + name)

    private fun exists(name: String): Boolean =
        if (directory == null) builtIn(name)?.use { true } == true else File(directory, name).isFile

    /** Reads [model]'s ROMs; throws if one is missing. */
    fun check(model: Apple2Model) {
        read(model.romFile, model.romSize)
        read(model.characterRomFile, model.characterRomSize)
    }

    /**
     * Checks that a [model] with or without a [disk] interface can be made from
     * these ROMs, as a save state needs.
     * @throws IOException saying why not.
     */
    fun check(model: Apple2Model, disk: Boolean) {
        check(model)
        if (disk && !hasDisk) {
            throw IOException(
                "It needs the Disk II interface: " +
                    (directory?.let { "put $DISK in ${it.path}" } ?: "this build has no $DISK") + ", and don't pass --no-disk.",
            )
        }
    }

    /** A [model] just switched on, with the Disk II interface if [disk]. */
    fun newMachine(model: Apple2Model = Apple2Model.DEFAULT, disk: Boolean = hasDisk): Apple2Machine = Apple2Machine(
        model,
        read(model.romFile, model.romSize),
        read(model.characterRomFile, model.characterRomSize),
        if (disk) read(DISK, 0x100) else null,
    )

    companion object {
        const val DISK = "disk2.rom"
        private const val RESOURCES = "/appleiislop/roms/"

        /**
         * The ROMs in [directory], or the built-in ones if it is null; [model]'s
         * are read now, so a missing one is reported at once.
         */
        fun load(directory: File?, diskInterface: Boolean = true, model: Apple2Model = Apple2Model.DEFAULT): Roms =
            Roms(directory, diskInterface).also { it.check(model) }
    }
}
