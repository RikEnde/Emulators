// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import slop.cpu.StateReader
import slop.cpu.StateWriter

/**
 * A floppy disc as tracks of sectors with ID fields, as its controller sees it.
 * Formatting a track replaces its sectors with whatever the format wrote.
 *
 * Images are the usual sector dumps, side 0 and side 1 of each track in turn:
 *
 * | Format | Size | Tracks × sides × sectors × bytes |
 * |---|---|---|
 * | ADFS F (`.adf`) | 1600 KiB | 80 × 2 × 10 × 1024 |
 * | ADFS D and E (`.adf`) | 800 KiB | 80 × 2 × 5 × 1024 |
 * | ADFS L (`.adl`) | 640 KiB | 80 × 2 × 16 × 256 |
 * | ADFS M | 320 KiB | 80 × 1 × 16 × 256 |
 * | ADFS S | 160 KiB | 40 × 1 × 16 × 256 |
 *
 * All number their sectors from 0. F is high density, for the 82C711 only.
 */
class FloppyDisc(val tracks: Int, val sides: Int) {
    class Sector(val track: Int, val side: Int, val number: Int, val sizeCode: Int, val data: ByteArray)

    private val layout = Array(sides) { Array(tracks) { mutableListOf<Sector>() } }

    var writeProtected = false

    /** Counts changes, so a front end can tell when to save. */
    var changes = 0L
        private set

    fun sectors(side: Int, track: Int): List<Sector> =
        if (side < sides && track in 0 until tracks) layout[side][track] else emptyList()

    fun replaceTrack(side: Int, track: Int, sectors: List<Sector>) {
        if (side >= sides || track !in 0 until tracks) return
        layout[side][track].clear()
        layout[side][track].addAll(sectors)
        changes++
    }

    fun changed() {
        changes++
    }

    /** Every sector as it is, formatted or not, and the write protection, for [restoreState]. */
    fun saveState(out: StateWriter) {
        out.int(tracks)
        out.int(sides)
        out.boolean(writeProtected)
        for (side in 0 until sides) {
            for (track in 0 until tracks) {
                out.int(layout[side][track].size)
                for (sector in layout[side][track]) {
                    out.int(sector.track)
                    out.int(sector.side)
                    out.int(sector.number)
                    out.int(sector.sizeCode)
                    out.bytes(sector.data)
                }
            }
        }
    }

    /** The disc as a sector dump, in the layout it was made with (sectors in ID order). */
    fun toImage(): ByteArray {
        val out = ArrayList<Byte>()
        for (track in 0 until tracks) {
            for (side in 0 until sides) {
                for (sector in layout[side][track].sortedBy { it.number }) out.addAll(sector.data.toList())
            }
        }
        return out.toByteArray()
    }

    companion object {
        /** The most a double density track holds: 250 kbit/s for a fifth of a second. */
        private const val DOUBLE_DENSITY_BYTES = 6250

        /** [track] holds more than double density has room for, so it was written at the high density rate. */
        fun isHighDensity(track: List<Sector>): Boolean = track.sumOf { it.data.size } > DOUBLE_DENSITY_BYTES

        /** A disc from an image of one of the sizes in the table above. */
        fun fromImage(image: ByteArray): FloppyDisc {
            val format = Format.entries.firstOrNull { it.size == image.size }
                ?: throw IllegalArgumentException("Unknown disc image size ${image.size}: expected an ADFS S, M, L, D, E or F image")
            val disc = FloppyDisc(format.tracks, format.sides)
            var offset = 0
            for (track in 0 until format.tracks) {
                for (side in 0 until format.sides) {
                    val sectors = (0 until format.sectors).map { number ->
                        val data = image.copyOfRange(offset, offset + format.sectorSize)
                        offset += format.sectorSize
                        Sector(track, side, number, format.sizeCode, data)
                    }
                    disc.layout[side][track].addAll(sectors)
                }
            }
            return disc
        }

        /** Reads what [saveState] wrote. */
        fun restoreState(input: StateReader): FloppyDisc {
            val disc = FloppyDisc(input.int(1..90), input.int(1..2))
            disc.writeProtected = input.boolean()
            for (side in 0 until disc.sides) {
                for (track in 0 until disc.tracks) {
                    repeat(input.int(0..64)) {
                        disc.layout[side][track] += Sector(input.int(), input.int(), input.int(), input.int(0..3), input.bytes())
                    }
                }
            }
            return disc
        }

        /** An unformatted double-sided 80-track disc, for formatting in either density. */
        fun blank(): FloppyDisc = FloppyDisc(80, 2)
    }

    enum class Format(val tracks: Int, val sides: Int, val sectors: Int, val sectorSize: Int) {
        F(80, 2, 10, 1024),
        E(80, 2, 5, 1024),
        L(80, 2, 16, 256),
        M(80, 1, 16, 256),
        S(40, 1, 16, 256),
        ;

        val size get() = tracks * sides * sectors * sectorSize
        val sizeCode get() = when (sectorSize) {
            128 -> 0
            256 -> 1
            512 -> 2
            else -> 3
        }
    }
}
