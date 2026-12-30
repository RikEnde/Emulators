// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

import arcslop.archimedes.HardDisc
import arcslop.archimedes.HardDiscInterface
import arcslop.devkit.AdfsHardDisc
import arcslop.devkit.HardDiscFormat
import java.io.File
import java.io.IOException

/** Hard disc images on the host: plain sectors, as [HardDisc] takes them. */
object HardDiscFile {
    /**
     * The hard disc in [file], for a controller of [kind]; if there is no such
     * file, a blank disc, formatted as RISC OS formats one, is written there
     * first. A formatted disc says what its geometry is; one that isn't gets
     * the usual one.
     *
     * @throws IOException if it can't be read or made, or isn't a hard disc image for [kind].
     */
    fun load(file: File, kind: HardDiscInterface): HardDisc {
        if (!file.exists()) {
            file.absoluteFile.parentFile?.mkdirs()
            file.writeBytes(blankImage(kind))
        }
        val bytes = file.readBytes()
        val geometry = AdfsHardDisc.geometry(bytes)
        if (geometry != null && geometry.sectorSize != kind.sectorSize) {
            throw IOException(
                "${file.path}: the disc has ${geometry.sectorSize}-byte sectors, and this model takes $kind discs, with ${kind.sectorSize}",
            )
        }
        return try {
            if (geometry == null) {
                HardDisc(bytes, sectorSize = kind.sectorSize)
            } else {
                HardDisc(bytes, geometry.heads, geometry.sectorsPerTrack, kind.sectorSize)
            }
        } catch (e: IllegalArgumentException) {
            throw IOException("${file.path}: ${e.message}")
        }
    }

    /** A blank formatted disc for a controller of [kind], in no file. */
    fun blank(kind: HardDiscInterface) = HardDisc(blankImage(kind), sectorSize = kind.sectorSize)

    private fun blankImage(kind: HardDiscInterface): ByteArray = AdfsHardDisc.blank(
        when (kind) {
            HardDiscInterface.ST506 -> HardDiscFormat.ST506
            HardDiscInterface.IDE -> HardDiscFormat.IDE
        },
    )
}
