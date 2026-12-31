// SPDX-License-Identifier: BSD-3-Clause

package arcslop.devkit

/** The kinds of hard disc RISC OS 3.11 takes, with the geometry the devkit gives a new one of each. */
enum class HardDiscFormat(val sectorSize: Int, val cylinders: Int) {
    /** For the A4x0 machines: a 20MB drive, as they had. */
    ST506(256, 615),

    /** For the A5000, A3020 and A4000: 40MB, as the first A5000s had; the others were sold with 60MB and 80MB. */
    IDE(512, 640),
    ;

    val cylinderSize: Int get() = sectorSize * AdfsHardDisc.SECTORS_PER_TRACK * AdfsHardDisc.HEADS
}

/**
 * Hard discs: ST506 ones for the A4x0 machines, with 256-byte sectors, and IDE
 * ones for the A5000, A3020 and A4000, with 512-byte sectors. Both have 32 sectors to
 * a track and 4 heads, so a cylinder is 32K or 64K, numbered cylinder by
 * cylinder. The image is the sectors in that order.
 *
 * The filing system is the old free space map with new ("Nick")
 * directories, as RISC OS 2 formatted hard discs and as RISC OS 3 still
 * reads and writes them: the map in the first 512 bytes, the root directory
 * (2048 bytes) at `&400`, and the boot block at `&C00`, which FileCore reads
 * to mount the disc. The directories RISC OS 3.11 makes here have the new
 * layout but the old signature, "Hugo", which [read] takes too. Disc
 * addresses are in units of 256 bytes, whichever the sector size. FileCore's
 * source, published by RISC OS Open, gives the boot block's layout:
 *
 * - `&000`: the defect list, a word for each bad sector's disc address, ended
 *   by `&200000xx`, where xx checks the list (0 for an empty list).
 * - `&1B0`-`&1BB`: parameters for the controller (step rate, gaps,
 *   precompensation), which ADFS gives its Specify command; unused for IDE.
 * - `&1BC`: where to park the heads.
 * - `&1C0`: the disc record, which gives the geometry and the root.
 * - `&1FF`: a check byte over the block.
 */
object AdfsHardDisc {
    const val SECTORS_PER_TRACK = 32
    const val HEADS = 4

    /** What disc addresses count. */
    private const val UNIT = 256

    private const val BOOT_BLOCK = 0xC00
    private const val BOOT_BLOCK_SIZE = 0x200
    private const val DEFECT_END = 0x20000000
    private const val PARK = 0x1BC
    private const val DISC_RECORD = 0x1C0

    /** The root directory's address. */
    private const val ROOT = 4

    /** Files start after the boot block. */
    private const val FIRST_FREE = (BOOT_BLOCK + BOOT_BLOCK_SIZE) / UNIT

    /** The controller parameters at `&1B0`: ADFS's own defaults, from its Specify block. */
    private val CONTROLLER = intArrayOf(0x00, 0x00, 0x00, 0x16, 0x0A, 0xA9, 0x0C, 0x0D, 0x80, 0x00, 0xFF, 0x03)

    /** [disc] on a hard disc of [format] with [cylinders] cylinders. */
    fun write(disc: AdfsDisc, format: HardDiscFormat = HardDiscFormat.ST506, cylinders: Int = format.cylinders): ByteArray {
        require(cylinders in 1..1024) { "The controller takes 1 to 1024 cylinders" }
        val size = cylinders * format.cylinderSize
        val units = size / UNIT
        val image = ByteArray(size)
        var next = FIRST_FREE

        fun allocate(bytes: Int): Int {
            val start = next
            next += (bytes + format.sectorSize - 1) / format.sectorSize * (format.sectorSize / UNIT)
            require(next <= units) { "The files don't fit on the hard disc" }
            return start
        }

        fun writeDirectory(directory: AdfsDirectory, at: Int, parent: Int, title: String) {
            val bytes = AdfsE.directoryBytes(directory, parent, title) { entry ->
                when (entry) {
                    is AdfsFile -> if (entry.data.isEmpty()) 0 else allocate(entry.data.size).also { entry.data.copyInto(image, it * UNIT) }
                    is AdfsDirectory -> allocate(AdfsE.NEW_DIRECTORY_SIZE).also { writeDirectory(entry, it, at, entry.name) }
                }
            }
            bytes.copyInto(image, at * UNIT)
        }

        val name = disc.name.take(Adfs.MAX_NAME_LENGTH)
        writeDirectory(AdfsDirectory(name, disc.root.entries), ROOT, ROOT, name)
        Adfs.writeFreeSpaceMap(image, units, next, name, disc.bootOption)
        val block = ByteArray(BOOT_BLOCK_SIZE)
        Adfs.putInt(block, 0, DEFECT_END, 4)
        if (format == HardDiscFormat.ST506) CONTROLLER.forEachIndexed { i, v -> block[0x1B0 + i] = v.toByte() }
        Adfs.putInt(block, PARK, (cylinders - 1) * format.cylinderSize, 4)
        val log2SectorSize = format.sectorSize.countTrailingZeroBits()
        val record = intArrayOf(log2SectorSize, SECTORS_PER_TRACK, HEADS, 0, 0, 0, 0, disc.bootOption, 0, 0)
        record.forEachIndexed { i, v -> block[DISC_RECORD + i] = v.toByte() }
        Adfs.putInt(block, DISC_RECORD + 12, ROOT * UNIT, 4)
        Adfs.putInt(block, DISC_RECORD + 16, size, 4)
        // The disc ID and name, as the map has them.
        Adfs.putInt(block, DISC_RECORD + 20, Adfs.getInt(image, UNIT + 0xFB, 2), 2)
        for (i in 0 until Adfs.MAX_NAME_LENGTH) block[DISC_RECORD + 22 + i] = (name.getOrNull(i)?.code ?: 0x20).toByte()
        block[BOOT_BLOCK_SIZE - 1] = check(block).toByte()
        block.copyInto(image, BOOT_BLOCK)
        return image
    }

    /** A blank hard disc of [format] called [name]. */
    fun blank(format: HardDiscFormat = HardDiscFormat.ST506, name: String = "HardDisc4"): ByteArray =
        write(AdfsDisc(name, AdfsDirectory(name, emptyList())), format)

    /** A hard disc's shape, from the disc record in its boot block. */
    class Geometry(val sectorSize: Int, val sectorsPerTrack: Int, val heads: Int)

    /** The geometry [image] was formatted with, under either kind of map; null if it isn't formatted. */
    fun geometry(image: ByteArray): Geometry? {
        if (image.size < BOOT_BLOCK + BOOT_BLOCK_SIZE) return null
        val block = image.copyOfRange(BOOT_BLOCK, BOOT_BLOCK + BOOT_BLOCK_SIZE)
        val log2SectorSize = block[DISC_RECORD].toInt() and 0xFF
        // Zeros have a good check byte, so an unformatted disc needs the sector size to tell.
        if (block[BOOT_BLOCK_SIZE - 1].toInt() and 0xFF != check(block) || log2SectorSize !in 8..10) return null
        return Geometry(1 shl log2SectorSize, block[DISC_RECORD + 1].toInt() and 0xFF, block[DISC_RECORD + 2].toInt() and 0xFF)
    }

    /** Reads a hard disc image. @throws IllegalArgumentException if it isn't one. */
    fun read(image: ByteArray): AdfsDisc {
        require(image.size > BOOT_BLOCK + BOOT_BLOCK_SIZE) { "Too short for a hard disc image" }
        val block = image.copyOfRange(BOOT_BLOCK, BOOT_BLOCK + BOOT_BLOCK_SIZE)
        require(block[BOOT_BLOCK_SIZE - 1].toInt() and 0xFF == check(block)) { "The boot block is broken" }
        val geometry = requireNotNull(geometry(image)) { "The disc isn't formatted" }
        val cylinderSize = geometry.sectorSize * geometry.sectorsPerTrack * geometry.heads
        require(cylinderSize > 0 && image.size % cylinderSize == 0) { "A hard disc image is whole cylinders of $cylinderSize bytes" }
        require(Adfs.getInt(block, DISC_RECORD + 9, 1) == 0) { "Only old-map hard discs are read here" }
        require(image[0xFF].toInt() and 0xFF == Adfs.mapCheck(image, 0) && image[0x1FF].toInt() and 0xFF == Adfs.mapCheck(image, UNIT)) {
            "The free space map is broken"
        }

        fun readDirectory(at: Int, name: String, depth: Int): AdfsDirectory {
            require(depth < 32) { "Directories nest too deeply" }
            require(at > 0 && at * UNIT + AdfsE.NEW_DIRECTORY_SIZE <= image.size) { "No directory at address $at" }
            val bytes = image.copyOfRange(at * UNIT, at * UNIT + AdfsE.NEW_DIRECTORY_SIZE)
            return AdfsDirectory(name, AdfsE.directoryEntries(bytes, "address $at").map {
                if (it.isDirectory) {
                    readDirectory(it.address, it.name, depth + 1)
                } else {
                    val from = it.address * UNIT
                    require(from.toLong() + it.length <= image.size) { "${it.name} runs off the disc" }
                    AdfsFile(it.name, it.load, it.exec, image.copyOfRange(from, from + it.length), it.attributes and 0x07)
                }
            })
        }

        val name = buildString {
            for (i in 0 until Adfs.MAX_NAME_LENGTH) {
                val c = block[DISC_RECORD + 22 + i].toInt() and 0xFF
                if (c !in 0x21..0x7E) break
                append(c.toChar())
            }
        }
        return AdfsDisc(name, readDirectory(ROOT, "$", 0), block[DISC_RECORD + 7].toInt() and 0xFF)
    }

    /**
     * FileCore's check byte: the bytes but the last added from the end
     * backwards, each sum's carry going into the next.
     */
    internal fun check(bytes: ByteArray): Int {
        var sum = 0
        var carry = 0
        for (i in bytes.size - 2 downTo 0) {
            val t = sum + (bytes[i].toInt() and 0xFF) + carry
            carry = t ushr 8
            sum = t and 0xFF
        }
        return sum
    }
}
