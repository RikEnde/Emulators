// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import slop.cpu.StateReader
import slop.cpu.StateWriter

/**
 * The IDE port of the A5000s, A3020 and A4000, with up to two drives, each a
 * controller of its own that answers as one ([HardDisc]s of 512-byte sectors).
 *
 * | Register | Read | Write |
 * |---|---|---|
 * | 0 | Data, 16 bits | Data, 16 bits |
 * | 1 | Error | |
 * | 2 | Sector count | Sector count: 0 is 256 |
 * | 3 | Sector, from 1 | Sector |
 * | 4 5 | Cylinder, low and high | Cylinder |
 * | 6 | Drive and head | Drive (4), sectors numbered straight through (6), head (0-3) |
 * | 7 | Status | Command |
 *
 * The device control register, apart from these, can hold the interrupt off
 * (bit 1) and reset the drives (bit 2).
 *
 * A drive interrupts, on IOC's IL3, when a sector is ready to read, when one
 * written has been taken, and when a command without data ends. Reading the
 * status clears it. Commands finish at once, as the [Hd63463]'s do: there is
 * no seek or rotation time, and the drive is never seen busy.
 *
 * Commands are the ATA standard's, as many as RISC OS's ADFS needs.
 */
class Ide(private val ioc: Ioc) : HardDiscController {
    override val drives = arrayOfNulls<HardDisc>(2)

    private var error = 0
    private var count = 0
    private var sector = 1
    private var cylinder = 0
    private var driveHead = 0
    private var control = 0
    private var status = READY or SEEK_COMPLETE
    private var interrupt = false

    /** The heads and sectors each drive pretends to have, once Initialise Drive Parameters has set them. */
    private val heads = IntArray(2)
    private val sectorsPerTrack = IntArray(2)

    // A data transfer under way.
    private var transfer = Transfer.NONE
    private var remaining = 0
    private val buffer = ByteArray(SECTOR_SIZE)
    private var bufferIndex = 0

    private enum class Transfer { NONE, READ, WRITE, FORMAT, IDENTIFY }

    private val unit: Int get() = (driveHead ushr 4) and 1
    private val disc: HardDisc? get() = drives[unit]
    private val linear: Boolean get() = driveHead and 0x40 != 0

    fun read(register: Int): Int {
        // For a drive that isn't there the other answers with a status of 0: neither busy nor ready.
        val disc = disc ?: return when (register) {
            0 -> 0xFFFF
            7 -> 0
            else -> 0xFF
        }
        return when (register) {
            0 -> readData(disc)
            1 -> error
            2 -> count
            3 -> sector
            4 -> cylinder and 0xFF
            5 -> cylinder ushr 8
            6 -> driveHead or 0xA0
            else -> {
                setInterrupt(false)
                status
            }
        }
    }

    fun write(register: Int, value: Int) {
        when (register) {
            0 -> writeData(value)
            1 -> Unit
            2 -> count = value and 0xFF
            3 -> sector = value and 0xFF
            4 -> cylinder = (cylinder and 0xFF00) or (value and 0xFF)
            5 -> cylinder = (cylinder and 0x00FF) or ((value and 0xFF) shl 8)
            6 -> driveHead = value and 0xFF
            else -> command(value and 0xFF)
        }
    }

    /** The status, without clearing the interrupt. */
    fun alternateStatus(): Int = if (disc == null) 0 else status

    fun writeControl(value: Int) {
        // Coming out of reset, the drives are ready with their registers as at power-on.
        if (control and SOFT_RESET != 0 && value and SOFT_RESET == 0) reset()
        control = value
        updateLine()
    }

    private fun reset() {
        error = 1
        count = 1
        sector = 1
        cylinder = 0
        driveHead = 0
        heads.fill(0)
        sectorsPerTrack.fill(0)
        transfer = Transfer.NONE
        status = READY or SEEK_COMPLETE
        setInterrupt(false)
    }

    // ---------------------------------------------------------------- commands

    private fun command(code: Int) {
        val disc = disc ?: return
        error = 0
        transfer = Transfer.NONE
        remaining = if (count == 0) 256 else count
        setInterrupt(false)
        when (code) {
            in 0x10..0x1F, in 0x70..0x7F -> end() // Recalibrate, Seek
            READ, READ + 1 -> {
                transfer = Transfer.READ
                loadSector(disc)
            }
            WRITE, WRITE + 1 -> {
                if (offset(disc) < 0) return fail(NO_SECTOR)
                transfer = Transfer.WRITE
                // The first sector is asked for by the status alone.
                requestData()
            }
            VERIFY, VERIFY + 1 -> {
                while (remaining > 0) {
                    if (offset(disc) < 0) return fail(NO_SECTOR)
                    nextSector(disc)
                }
                end()
            }
            FORMAT -> {
                if (offset(disc) < 0) return fail(NO_SECTOR)
                transfer = Transfer.FORMAT
                requestData()
            }
            DIAGNOSE -> {
                error = 1 // passed
                end()
            }
            SET_PARAMETERS -> {
                heads[unit] = (driveHead and 0xF) + 1
                sectorsPerTrack[unit] = count
                end()
            }
            IDENTIFY -> {
                identify(disc)
                transfer = Transfer.IDENTIFY
                requestData()
                setInterrupt(true)
            }
            in 0xE0..0xE3 -> end() // Standby, Idle: the disc spins on
            CHECK_POWER -> {
                count = 0xFF // spinning
                end()
            }
            else -> fail(ABORTED)
        }
    }

    private fun end() {
        transfer = Transfer.NONE
        status = READY or SEEK_COMPLETE
        setInterrupt(true)
    }

    private fun fail(reason: Int) {
        transfer = Transfer.NONE
        error = reason
        status = READY or SEEK_COMPLETE or ERROR
        setInterrupt(true)
    }

    private fun requestData() {
        bufferIndex = 0
        status = READY or SEEK_COMPLETE or DATA_REQUEST
    }

    private fun headCount(disc: HardDisc) = heads[unit].takeIf { it != 0 } ?: disc.heads
    private fun sectorCount(disc: HardDisc) = sectorsPerTrack[unit].takeIf { it != 0 } ?: disc.sectorsPerTrack

    /** The byte offset of the sector the registers name, or -1 if the drive has no such sector. */
    private fun offset(disc: HardDisc): Int {
        val head = driveHead and 0xF
        val number = if (linear) {
            (head shl 24) or (cylinder shl 8) or sector
        } else {
            if (sector !in 1..sectorCount(disc) || head >= headCount(disc)) return -1
            (cylinder * headCount(disc) + head) * sectorCount(disc) + sector - 1
        }
        return if (number in 0 until disc.data.size / SECTOR_SIZE) number * SECTOR_SIZE else -1
    }

    /** One sector is done: the registers move on to the next, but stay at the last. */
    private fun nextSector(disc: HardDisc) {
        remaining--
        count = remaining and 0xFF
        if (remaining == 0) return
        if (linear) {
            val number = (((driveHead and 0xF) shl 24) or (cylinder shl 8) or sector) + 1
            sector = number and 0xFF
            cylinder = (number ushr 8) and 0xFFFF
            driveHead = (driveHead and 0xF0) or ((number ushr 24) and 0xF)
            return
        }
        if (++sector <= sectorCount(disc)) return
        sector = 1
        val head = (driveHead and 0xF) + 1
        driveHead = (driveHead and 0xF0) or (if (head < headCount(disc)) head else 0)
        if (head >= headCount(disc)) cylinder = (cylinder + 1) and 0xFFFF
    }

    private fun loadSector(disc: HardDisc) {
        val at = offset(disc)
        if (at < 0) return fail(NO_SECTOR)
        disc.data.copyInto(buffer, 0, at, at + SECTOR_SIZE)
        requestData()
        setInterrupt(true)
    }

    private fun readData(disc: HardDisc): Int {
        if (transfer != Transfer.READ && transfer != Transfer.IDENTIFY) return 0xFFFF
        val value = (buffer[bufferIndex].toInt() and 0xFF) or ((buffer[bufferIndex + 1].toInt() and 0xFF) shl 8)
        bufferIndex += 2
        if (bufferIndex < SECTOR_SIZE) return value
        // The last sector's end isn't an interrupt: its arrival was.
        status = READY or SEEK_COMPLETE
        if (transfer == Transfer.READ) {
            nextSector(disc)
            if (remaining > 0) {
                loadSector(disc)
                return value
            }
        }
        transfer = Transfer.NONE
        return value
    }

    private fun writeData(value: Int) {
        if (transfer != Transfer.WRITE && transfer != Transfer.FORMAT) return
        val disc = disc ?: return
        buffer[bufferIndex] = value.toByte()
        buffer[bufferIndex + 1] = (value ushr 8).toByte()
        bufferIndex += 2
        if (bufferIndex < SECTOR_SIZE) return
        if (transfer == Transfer.FORMAT) {
            // The block holds the track's interleave; formatting leaves its sectors blank.
            sector = 1
            val at = offset(disc)
            if (at < 0) return fail(NO_SECTOR)
            disc.data.fill(0, at, minOf(at + sectorCount(disc) * SECTOR_SIZE, disc.data.size))
            disc.changes++
            return end()
        }
        val at = offset(disc)
        if (at < 0) return fail(NO_SECTOR)
        buffer.copyInto(disc.data, at)
        disc.changes++
        nextSector(disc)
        if (remaining == 0) {
            end()
        } else {
            requestData()
            setInterrupt(true)
        }
    }

    /** What Identify Drive says: 256 words, of which only the geometry and the names are filled in. */
    private fun identify(disc: HardDisc) {
        buffer.fill(0)
        fun word(index: Int, value: Int) {
            buffer[index * 2] = value.toByte()
            buffer[index * 2 + 1] = (value ushr 8).toByte()
        }

        /** Text goes two characters to a word, the first in the high byte. */
        fun text(index: Int, words: Int, text: String) {
            val padded = text.padEnd(words * 2)
            for (i in 0 until words) word(index + i, (padded[i * 2].code shl 8) or padded[i * 2 + 1].code)
        }

        val sectors = disc.data.size / SECTOR_SIZE
        word(0, 0x0040) // a fixed drive
        word(1, disc.cylinders)
        word(3, disc.heads)
        word(6, disc.sectorsPerTrack)
        text(10, 10, "1")
        text(23, 4, "1.0")
        text(27, 20, "Emulated IDE drive")
        word(49, 0x0200) // sectors can be numbered straight through
        word(53, 1) // words 54-58 and 60-61 are valid
        val perCylinder = headCount(disc) * sectorCount(disc)
        word(54, sectors / perCylinder)
        word(55, headCount(disc))
        word(56, sectorCount(disc))
        val current = sectors / perCylinder * perCylinder
        word(57, current)
        word(58, current ushr 16)
        word(60, sectors)
        word(61, sectors ushr 16)
    }

    // ---------------------------------------------------------------- the interrupt

    private fun setInterrupt(on: Boolean) {
        interrupt = on
        updateLine()
    }

    private fun updateLine() = ioc.setHardDisc(interrupt && control and INTERRUPT_OFF == 0)

    // ---------------------------------------------------------------- save states

    /** The registers and a transfer under way, with its sector buffer; the discs are media, saved apart. */
    internal fun save(out: StateWriter) {
        for (value in intArrayOf(error, count, sector, cylinder, driveHead, control, status)) out.int(value)
        out.boolean(interrupt)
        out.ints(heads)
        out.ints(sectorsPerTrack)
        out.int(transfer.ordinal)
        out.int(remaining)
        out.bytes(buffer)
        out.int(bufferIndex)
    }

    /** Puts back what [save] wrote, with the discs already in. */
    internal fun restore(input: StateReader) {
        error = input.int(0..0xFF)
        count = input.int(0..0xFF)
        sector = input.int(0..0xFF)
        cylinder = input.int(0..0xFFFF)
        driveHead = input.int(0..0xFF)
        control = input.int(0..0xFF)
        status = input.int(0..0xFF)
        interrupt = input.boolean()
        input.ints().also { require(it.size == heads.size) { "The save state is damaged" } }.copyInto(heads)
        input.ints().also { require(it.size == sectorsPerTrack.size) { "The save state is damaged" } }.copyInto(sectorsPerTrack)
        transfer = Transfer.entries[input.int(Transfer.entries.indices)]
        remaining = input.int(0..256)
        input.bytes().also { require(it.size == buffer.size) { "The save state is damaged" } }.copyInto(buffer)
        bufferIndex = input.int(0 until SECTOR_SIZE)
        updateLine()
    }

    companion object {
        const val SECTOR_SIZE = 512

        // Status bits.
        const val ERROR = 0x01
        const val DATA_REQUEST = 0x08
        const val SEEK_COMPLETE = 0x10
        const val READY = 0x40

        // Error bits.
        const val ABORTED = 0x04
        const val NO_SECTOR = 0x10

        // Device control bits.
        const val INTERRUPT_OFF = 0x02
        const val SOFT_RESET = 0x04

        // Commands. Those with 1 added do the same without retries.
        const val READ = 0x20
        const val WRITE = 0x30
        const val VERIFY = 0x40
        const val FORMAT = 0x50
        const val DIAGNOSE = 0x90
        const val SET_PARAMETERS = 0x91
        const val CHECK_POWER = 0xE5
        const val IDENTIFY = 0xEC
    }
}
