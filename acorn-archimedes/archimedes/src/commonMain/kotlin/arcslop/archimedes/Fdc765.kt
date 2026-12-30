// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import slop.cpu.StateReader
import slop.cpu.StateWriter

/**
 * The floppy disc controller inside the 82C711: an NEC µPD765 with the PC's
 * registers around it.
 *
 * | Port | Read | Write |
 * |---|---|---|
 * | 2 | | Digital output: drive (0-1), not reset (2), interrupt and data request enable (3), motors (4-7) |
 * | 4 | Main status | |
 * | 5 | Results | Commands and their parameters |
 * | 7 | Disc changed (7) | Data rate (0-1) |
 *
 * A command is a byte and its parameters, written to port 5 one at a time as
 * the main status allows. Data moves a byte at a time through [readData] and
 * [writeData], the chip's DMA acknowledge, each time it raises its data
 * request: IOC's FH0, a FIQ, for which RISC OS stands in for the DMA
 * controller. The last byte comes with terminal count. When the command ends
 * it interrupts through IOC's IL4 and the results wait at port 5.
 *
 * Discs are modelled sector by sector and turn at 300 rpm, as the [Wd1772]'s
 * do. A track reads only at the rate it was written: 500 kbit/s for high
 * density, 250 for double. A sector that isn't there is reported at the second
 * index hole; with no disc turning there are none, and the command waits
 * until it is reset, as the real chip does. Each index hole of the selected
 * drive also sets IOC's IF interrupt.
 *
 * Commands and status bits are the µPD765's, the ports the 82C711's.
 */
class Fdc765(private val clock: ArcClock, private val ioc: Ioc) : FloppyController {
    override val drives = arrayOfNulls<FloppyDisc>(4)

    private enum class Phase { COMMAND, EXECUTION, RESULT }

    private var phase = Phase.COMMAND

    /** The command and its parameters so far, or the results still to read. */
    private val bytes = ArrayDeque<Int>()

    private var digitalOutput = 0
    private var rate = RATE_250K
    private var stepMilliseconds = 6

    /** Where each drive's head is, and where the controller believes it is. */
    private val headTrack = IntArray(4)
    private val knownTrack = IntArray(4)

    /** When each drive's seek ends, or [NEVER]. */
    private val seekEnd = LongArray(4) { NEVER }

    /** For each drive the status Sense Interrupt will give, or -1. */
    private val seekStatus = IntArray(4) { -1 }

    /** The disc changed line: up from when a disc goes until the head steps with one in. */
    private val discChanged = BooleanArray(4) { true }
    private val lastDisc = arrayOfNulls<FloppyDisc>(4)

    private var resultInterrupt = false
    private var dataRequest = false
    private var dataRegister = 0
    private var terminalCount = false

    private var eventTime = NEVER
    private var action: (() -> Unit)? = null
    private var nextIndex = NEVER

    // The command under way.
    private var command = 0
    private var drive = 0
    private var side = 0
    private var cylinder = 0
    private var head = 0
    private var record = 0
    private var sizeCode = 0
    private var lastRecord = 0
    private var indexHoles = 0
    private var position = 0
    private val formatIds = ArrayList<Int>()

    private val running: Boolean get() = digitalOutput and NOT_RESET != 0
    private val selected: Int get() = digitalOutput and 3
    override val motorOn: Boolean get() = digitalOutput and 0xF0 != 0
    override val commandRunning: Boolean get() = phase == Phase.EXECUTION

    /** [drive] has a disc in it, and turns it. */
    private fun turning(drive: Int) = drives[drive] != null && digitalOutput and (0x10 shl drive) != 0

    // ---------------------------------------------------------------- registers

    fun read(port: Int): Int = when (port) {
        2 -> digitalOutput
        4 -> mainStatus()
        5 -> result()
        7 -> {
            noticeDiscs()
            if (discChanged[selected] && digitalOutput and (0x10 shl selected) != 0) 0x80 else 0
        }
        else -> 0xFF
    }

    fun write(port: Int, value: Int) {
        when (port) {
            2 -> setDigitalOutput(value)
            5 -> commandByte(value)
            7 -> rate = value and 3
        }
    }

    private fun mainStatus(): Int {
        if (!running) return 0
        var status = when (phase) {
            Phase.COMMAND -> REQUEST or (if (bytes.isEmpty()) 0 else BUSY)
            Phase.EXECUTION -> BUSY
            Phase.RESULT -> REQUEST or TO_CPU or BUSY
        }
        for (d in 0..3) if (seekEnd[d] != NEVER) status = status or (1 shl d)
        return status
    }

    private fun setDigitalOutput(value: Int) {
        val wasRunning = running
        digitalOutput = value
        if (!running) {
            reset()
        } else if (!wasRunning) {
            // Out of reset the chip finds all four drives newly ready, and interrupts.
            for (d in 0..3) seekStatus[d] = ST0_READY_CHANGED or d
        }
        scheduleIndex()
        updateLines()
    }

    /** Held in reset: any command is gone. The heads, the rate and the step time stay. */
    private fun reset() {
        phase = Phase.COMMAND
        bytes.clear()
        cancelEvent()
        seekEnd.fill(NEVER)
        seekStatus.fill(-1)
        resultInterrupt = false
        dataRequest = false
        terminalCount = false
    }

    private fun commandByte(value: Int) {
        if (!running || phase != Phase.COMMAND) return
        bytes += value
        if (bytes.size <= parameterCount(bytes.first())) return
        val block = bytes.toList()
        bytes.clear()
        start(block)
    }

    private fun result(): Int {
        if (phase != Phase.RESULT) return 0xFF
        resultInterrupt = false
        val value = bytes.removeFirst()
        if (bytes.isEmpty()) phase = Phase.COMMAND
        updateLines()
        return value
    }

    private fun parameterCount(command: Int): Int = when (command and 0x1F) {
        SPECIFY, SEEK -> 2
        SENSE_DRIVE, RECALIBRATE, READ_ID -> 1
        WRITE, WRITE_DELETED, READ, READ_DELETED, READ_TRACK -> 8
        FORMAT -> 5
        else -> 0
    }

    // ---------------------------------------------------------------- commands

    private fun start(block: List<Int>) {
        command = block[0]
        val code = command and 0x1F
        if (block.size > 1 && code != SPECIFY) {
            drive = block[1] and 3
            side = (block[1] ushr 2) and 1
        }
        when (code) {
            SPECIFY -> stepMilliseconds = 16 - (block[1] ushr 4)
            SENSE_DRIVE -> results(driveStatus())
            SENSE_INTERRUPT -> senseInterrupt()
            RECALIBRATE -> seek(0)
            SEEK -> seek(block[2])
            VERSION -> results(VERSION_765B)
            READ, WRITE, READ_DELETED, WRITE_DELETED, READ_TRACK, READ_ID, FORMAT -> {
                phase = Phase.EXECUTION
                terminalCount = false
                indexHoles = 0
                if (code == READ_ID) {
                    findAnyId()
                } else if (code == FORMAT) {
                    sizeCode = block[2]
                    lastRecord = block[3]
                    startFormat(filler = block[5])
                } else {
                    cylinder = block[2]
                    head = block[3]
                    record = block[4]
                    sizeCode = block[5]
                    lastRecord = block[6]
                    // The drives here never write deleted data or read whole tracks: ADFS asks for neither.
                    if (code == READ || code == WRITE) startTransfer() else fail(ST1_NO_DATA)
                }
            }
            else -> results(ST0_INVALID)
        }
        updateLines()
    }

    private fun results(vararg values: Int) {
        phase = Phase.RESULT
        bytes.clear()
        values.forEach { bytes += it }
    }

    private fun driveStatus(): Int {
        val disc = drives[drive]
        return drive or (side shl 2) or ST3_TWO_SIDED or ST3_READY or
            (if (headTrack[drive] == 0) ST3_TRACK_0 else 0) or
            (if (disc?.writeProtected == true) ST3_PROTECTED else 0)
    }

    private fun senseInterrupt() {
        val waiting = seekStatus.indexOfFirst { it >= 0 }
        if (waiting < 0) {
            results(ST0_INVALID)
            return
        }
        results(seekStatus[waiting], knownTrack[waiting])
        seekStatus[waiting] = -1
    }

    private fun seek(target: Int) {
        val steps = if (command and 0x1F == RECALIBRATE) headTrack[drive] else kotlin.math.abs(target - knownTrack[drive])
        if (steps > 0) {
            noticeDiscs()
            if (drives[drive] != null) discChanged[drive] = false
        }
        headTrack[drive] = if (command and 0x1F == RECALIBRATE) 0 else (headTrack[drive] + target - knownTrack[drive]).coerceIn(0, LAST_TRACK)
        knownTrack[drive] = target
        // The step time is given for 500 kbit/s, and the clock is halved for 250.
        val stepTicks = stepMilliseconds * TICKS_PER_MS * (if (rate == RATE_500K) 1 else 2)
        seekStatus[drive] = -1
        seekEnd[drive] = clock.ticks + steps * stepTicks + BYTE_TICKS_250K
        clock.schedule(seekEnd[drive])
    }

    // ---------------------------------------------------------------- finding sectors

    /** Ticks for a byte to pass the head at the rate set. */
    private val byteTicks: Long
        get() = when (rate) {
            RATE_500K -> BYTE_TICKS_250K / 2
            RATE_300K -> BYTE_TICKS_250K * 5 / 6
            RATE_250K -> BYTE_TICKS_250K
            else -> BYTE_TICKS_250K / 4
        }

    /** The sectors under the head, if they can be read at the rate and in the density (MFM) of the command. */
    private fun track(): List<FloppyDisc.Sector> {
        val disc = drives[drive]
        if (disc == null || !turning(drive) || command and MFM == 0) return emptyList()
        val sectors = disc.sectors(side, headTrack[drive])
        return if (rate == (if (FloppyDisc.isHighDensity(sectors)) RATE_500K else RATE_250K)) sectors else emptyList()
    }

    /** Ticks until the ID of the sector at [index] of [count] next passes the head. */
    private fun untilId(index: Int, count: Int): Long {
        val position = REVOLUTION * index / count + REVOLUTION / 100
        return (position - clock.ticks).mod(REVOLUTION) + 1
    }

    private fun untilIndex(): Long = REVOLUTION - clock.ticks % REVOLUTION

    /** Waits for the next index hole to look again; at the second, [error] is the outcome. */
    private fun retryAtIndex(error: Int, retry: () -> Unit) {
        after(untilIndex()) {
            if (turning(drive)) indexHoles++
            if (indexHoles >= 2) fail(error) else retry()
        }
    }

    private fun findAnyId() {
        val track = track()
        if (track.isEmpty()) {
            retryAtIndex(ST1_NO_ADDRESS_MARK) { findAnyId() }
            return
        }
        val index = track.indices.minBy { untilId(it, track.size) }
        after(untilId(index, track.size)) {
            val id = track[index]
            cylinder = id.track
            head = id.side
            record = id.number
            sizeCode = id.sizeCode
            finish(0, 0, 0)
        }
    }

    private fun findSector(then: (FloppyDisc.Sector) -> Unit) {
        val track = track()
        val index = track.indexOfFirst {
            it.track == cylinder && it.side == head && it.number == record && it.sizeCode == sizeCode
        }
        if (index < 0) {
            retryAtIndex(if (track.isEmpty()) ST1_NO_ADDRESS_MARK else ST1_NO_DATA) { findSector(then) }
            return
        }
        after(untilId(index, track.size)) { then(track[index]) }
    }

    // ---------------------------------------------------------------- reading and writing

    private val writing: Boolean get() = command and 0x1F == WRITE

    private fun startTransfer() {
        if (writing && drives[drive]?.writeProtected == true) {
            after(byteTicks) { fail(ST1_NOT_WRITABLE) }
        } else {
            findSector { if (writing) writeSector(it) else readSector(it) }
        }
    }

    private fun readSector(sector: FloppyDisc.Sector) {
        position = 0
        after(ID_TO_DATA * byteTicks) { readByte(sector) }
    }

    private fun readByte(sector: FloppyDisc.Sector) {
        if (dataRequest) {
            setDataRequest(false)
            fail(ST1_OVERRUN)
            return
        }
        if (position == sector.data.size) {
            // The CRC goes by.
            after(2 * byteTicks) { sectorDone() }
            return
        }
        dataRegister = sector.data[position++].toInt() and 0xFF
        // After terminal count the rest of the sector is read for its CRC alone.
        if (!terminalCount) setDataRequest(true)
        after(byteTicks) { readByte(sector) }
    }

    private fun writeSector(sector: FloppyDisc.Sector) {
        position = 0
        setDataRequest(true)
        after(ID_TO_DATA * byteTicks) { writeByte(sector) }
    }

    private fun writeByte(sector: FloppyDisc.Sector) {
        if (dataRequest) {
            setDataRequest(false)
            if (position > 0) drives[drive]?.changed()
            fail(ST1_OVERRUN)
            return
        }
        sector.data[position++] = dataRegister.toByte()
        // After terminal count the rest of the sector is zeros.
        if (terminalCount) dataRegister = 0
        if (position < sector.data.size) {
            if (!terminalCount) setDataRequest(true)
            after(byteTicks) { writeByte(sector) }
        } else {
            drives[drive]?.changed()
            after(2 * byteTicks) { sectorDone() }
        }
    }

    /** On to the next sector, unless that was the last wanted. */
    private fun sectorDone() {
        val done = terminalCount
        val endOfTrack = record == lastRecord
        if (!endOfTrack) {
            record++
        } else {
            record = 1
            if (command and MULTI_TRACK != 0 && side == 0) {
                side = 1
                head = 1
            } else {
                cylinder++
                if (command and MULTI_TRACK != 0) head = 0
                // Running off the end without terminal count is an error.
                if (!done) {
                    fail(ST1_END_OF_CYLINDER)
                    return
                }
            }
        }
        if (done) {
            finish(0, 0, 0)
        } else {
            indexHoles = 0
            startTransfer()
        }
    }

    // ---------------------------------------------------------------- formatting

    /** Format writes a track from one index hole to the next, asking for each sector's ID as it comes to it. */
    private fun startFormat(filler: Int) {
        val disc = drives[drive]
        if (disc?.writeProtected == true) {
            after(byteTicks) { fail(ST1_NOT_WRITABLE) }
            return
        }
        formatIds.clear()
        after(untilIndex()) {
            if (!turning(drive)) startFormat(filler) else formatSector(filler)
        }
    }

    private fun formatSector(filler: Int) {
        val count = formatIds.size
        if (count == 4 * lastRecord || terminalCount) {
            endFormat(filler)
            return
        }
        setDataRequest(true)
        after(byteTicks) { formatIdByte(filler) }
    }

    private fun formatIdByte(filler: Int) {
        if (dataRequest) {
            setDataRequest(false)
            fail(ST1_OVERRUN)
            return
        }
        formatIds += dataRegister
        if (formatIds.size % 4 != 0) {
            setDataRequest(true)
            after(byteTicks) { formatIdByte(filler) }
        } else {
            // The sectors are spread evenly round the track, so the next ID is due when this one has gone by.
            after(maxOf(byteTicks, REVOLUTION * (formatIds.size / 4) / lastRecord - clock.ticks % REVOLUTION)) { formatSector(filler) }
        }
    }

    private fun endFormat(filler: Int) {
        val sectors = formatIds.chunked(4).filter { it.size == 4 }.map { (c, h, r, n) ->
            FloppyDisc.Sector(c, h, r, n and 3, ByteArray(128 shl (n and 3)) { filler.toByte() })
        }
        // The last sector can end just past the index hole; the track is whole either way.
        drives[drive]?.replaceTrack(side, headTrack[drive], sectors)
        after(untilIndex()) { finish(0, 0, 0) }
    }

    // ---------------------------------------------------------------- the end of a command

    private fun fail(st1: Int) = finish(ST0_ABNORMAL, st1, 0)

    private fun finish(st0: Int, st1: Int, st2: Int) {
        cancelEvent()
        dataRequest = false
        results(st0 or (side shl 2) or drive, st1, st2, cylinder and 0xFF, head, record, sizeCode)
        resultInterrupt = true
        updateLines()
    }

    // ---------------------------------------------------------------- data transfer

    /** The CPU takes the byte requested; [last] is terminal count. */
    fun readData(last: Boolean): Int {
        if (last && phase == Phase.EXECUTION) terminalCount = true
        setDataRequest(false)
        return dataRegister
    }

    /** The CPU gives the byte requested; [last] is terminal count. */
    fun writeData(value: Int, last: Boolean) {
        if (last && phase == Phase.EXECUTION) terminalCount = true
        dataRegister = value and 0xFF
        setDataRequest(false)
    }

    private fun setDataRequest(on: Boolean) {
        dataRequest = on
        updateLines()
    }

    private fun updateLines() {
        val enabled = running && digitalOutput and LINES_ENABLED != 0
        ioc.setFloppy(dataRequest && enabled, interrupt = false)
        ioc.setFloppyInterrupt(enabled && (resultInterrupt || seekStatus.any { it >= 0 }))
    }

    // ---------------------------------------------------------------- time

    private fun after(ticks: Long, next: () -> Unit) {
        action = next
        eventTime = clock.ticks + ticks
        clock.schedule(eventTime)
    }

    private fun cancelEvent() {
        action = null
        eventTime = NEVER
    }

    /** Raises the disc changed line for any drive whose disc isn't the one seen last. */
    private fun noticeDiscs() {
        for (d in 0..3) {
            if (drives[d] !== lastDisc[d] || drives[d] == null) discChanged[d] = true
            lastDisc[d] = drives[d]
        }
    }

    /** While the selected drive's motor is on, its index holes come round. */
    private fun scheduleIndex() {
        nextIndex = if (digitalOutput and (0x10 shl selected) != 0) clock.ticks + untilIndex() else NEVER
        if (nextIndex != NEVER) clock.schedule(nextIndex)
    }

    override fun update() {
        val now = clock.ticks
        noticeDiscs()
        while (now >= eventTime) {
            val next = action
            cancelEvent()
            next?.invoke()
        }
        for (d in 0..3) {
            if (now >= seekEnd[d]) {
                seekEnd[d] = NEVER
                seekStatus[d] = ST0_SEEK_END or d
                updateLines()
            }
            if (seekEnd[d] != NEVER) clock.schedule(seekEnd[d])
        }
        if (now >= nextIndex) {
            if (turning(selected)) ioc.indexHole()
            scheduleIndex()
        }
        if (eventTime != NEVER) clock.schedule(eventTime)
        if (nextIndex != NEVER) clock.schedule(nextIndex)
    }

    // ---------------------------------------------------------------- save states

    /**
     * The registers, heads and seeks; the discs are media, saved apart. A
     * command under way can't be kept: it is saved as having failed to find
     * its sector, so ADFS tries it again.
     */
    internal fun save(out: StateWriter) {
        val abandoned = commandRunning
        val kept = if (abandoned) {
            listOf(ST0_ABNORMAL or (side shl 2) or drive, ST1_NO_DATA, 0, cylinder and 0xFF, head, record, sizeCode)
        } else {
            bytes.toList()
        }
        out.int((if (abandoned) Phase.RESULT else phase).ordinal)
        out.ints(kept.toIntArray())
        out.int(digitalOutput)
        out.int(rate)
        out.int(stepMilliseconds)
        out.ints(headTrack)
        out.ints(knownTrack)
        for (time in seekEnd) out.long(time)
        out.ints(seekStatus)
        for (changed in discChanged) out.boolean(changed)
        out.boolean(resultInterrupt || abandoned)
        out.int(dataRegister)
    }

    /** Puts back what [save] wrote, with the discs already in. */
    internal fun restore(input: StateReader) {
        fun into(array: IntArray) {
            input.ints().also { require(it.size == array.size) { "The save state is damaged" } }.copyInto(array)
        }
        cancelEvent()
        dataRequest = false
        terminalCount = false
        phase = Phase.entries[input.int(Phase.entries.indices)]
        bytes.clear()
        input.ints().forEach { bytes += it }
        require(phase == Phase.COMMAND || (phase == Phase.RESULT && bytes.isNotEmpty())) { "The save state is damaged" }
        digitalOutput = input.int(0..0xFF)
        rate = input.int(0..3)
        stepMilliseconds = input.int(1..16)
        into(headTrack)
        into(knownTrack)
        for (d in 0..3) seekEnd[d] = input.long()
        into(seekStatus)
        for (d in 0..3) discChanged[d] = input.boolean()
        resultInterrupt = input.boolean()
        dataRegister = input.int(0..0xFF)
        drives.copyInto(lastDisc)
        scheduleIndex()
        updateLines()
    }

    companion object {
        private const val NEVER = Long.MAX_VALUE
        private const val TICKS_PER_MS = ArcClock.TICKS_PER_SECOND / 1000
        private const val REVOLUTION = Wd1772.REVOLUTION
        private const val BYTE_TICKS_250K = Wd1772.BYTE_TICKS
        private const val LAST_TRACK = 83

        /** Bytes from a sector's ID field to its data field: the ID's CRC, the gap and the data mark. */
        private const val ID_TO_DATA = 30

        // Digital output register.
        private const val NOT_RESET = 0x04
        private const val LINES_ENABLED = 0x08

        // Data rates.
        private const val RATE_500K = 0
        private const val RATE_300K = 1
        private const val RATE_250K = 2

        // Main status register.
        const val REQUEST = 0x80
        const val TO_CPU = 0x40
        const val BUSY = 0x10

        // Commands: the low 5 bits, and flags above them.
        const val READ_TRACK = 0x02
        const val SPECIFY = 0x03
        const val SENSE_DRIVE = 0x04
        const val WRITE = 0x05
        const val READ = 0x06
        const val RECALIBRATE = 0x07
        const val SENSE_INTERRUPT = 0x08
        const val WRITE_DELETED = 0x09
        const val READ_ID = 0x0A
        const val READ_DELETED = 0x0C
        const val FORMAT = 0x0D
        const val SEEK = 0x0F
        const val VERSION = 0x10
        const val MFM = 0x40
        const val MULTI_TRACK = 0x80

        private const val VERSION_765B = 0x90

        // Status register 0.
        const val ST0_SEEK_END = 0x20
        const val ST0_ABNORMAL = 0x40
        const val ST0_INVALID = 0x80
        const val ST0_READY_CHANGED = 0xC0

        // Status register 1.
        const val ST1_NO_ADDRESS_MARK = 0x01
        const val ST1_NOT_WRITABLE = 0x02
        const val ST1_NO_DATA = 0x04
        const val ST1_OVERRUN = 0x10
        const val ST1_END_OF_CYLINDER = 0x80

        // Status register 3.
        const val ST3_TWO_SIDED = 0x08
        const val ST3_TRACK_0 = 0x10
        const val ST3_READY = 0x20
        const val ST3_PROTECTED = 0x40
    }
}
