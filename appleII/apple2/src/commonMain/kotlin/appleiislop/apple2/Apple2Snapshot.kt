// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

import appleiislop.cpu.StateReader
import appleiislop.cpu.StateWriter

/**
 * Everything needed to carry on later where an Apple II left off: its
 * [model], whether it has the Disk II [diskInterface], its [machine] state
 * ([Apple2Machine.saveState]), and the tape and disks in it. The ROMs are not
 * included, since every copy of the emulator has them.
 *
 * A host that saves a disk to a file can leave it out ([disks] null) and
 * read the file again, so a disk changed outside the emulator isn't
 * overwritten by an older copy. [notes] are the host's, such as the files
 * the media came from.
 */
class Apple2Snapshot(
    val model: Apple2Model,
    val diskInterface: Boolean,
    val machine: ByteArray,
    val tape: Tape? = null,
    /** Drives 1 and 2. */
    val disks: List<Disk?> = listOf(null, null),
    val notes: Map<String, String> = emptyMap(),
) {
    init {
        require(disks.size == 2)
    }

    fun toBytes(): ByteArray {
        val out = StateWriter()
        for (c in MAGIC) out.byte(c.code)
        out.int(VERSION)
        out.string(model.shortName)
        out.boolean(diskInterface)
        out.bytes(machine)
        out.boolean(tape != null)
        tape?.saveState(out)
        for (disk in disks) {
            out.boolean(disk != null)
            disk?.saveState(out)
        }
        out.int(notes.size)
        for ((key, value) in notes) {
            out.string(key)
            out.string(value)
        }
        return out.toByteArray()
    }

    /** Puts the state into [target], a fresh machine of [model] with the tape and disks already in. */
    fun restoreInto(target: Apple2Machine) {
        require(target.model == model) { "The saved state is for the ${model.title}, not the ${target.model.title}" }
        target.restoreState(machine)
    }

    companion object {
        private const val MAGIC = "APPLE2STATE"

        /** Changes whenever the layout of any part does; older states are then not read. */
        const val VERSION = 1

        /** Takes [machine]'s state and puts it with [disks] and [notes]; the tape is the one in its recorder. */
        fun of(machine: Apple2Machine, disks: List<Disk?> = listOf(null, null), notes: Map<String, String> = emptyMap()) =
            Apple2Snapshot(machine.model, machine.disk != null, machine.saveState(), machine.cassette.tape, disks, notes)

        /**
         * Reads what [toBytes] wrote.
         * @throws IllegalArgumentException if it isn't a snapshot, is from another version, or is damaged.
         */
        fun parse(bytes: ByteArray): Apple2Snapshot {
            val input = StateReader(bytes)
            require(bytes.size > MAGIC.length && MAGIC.all { input.byte() == it.code }) { "Not an AppleIIslop save state" }
            val version = input.int()
            require(version == VERSION) { "The save state is from another version of AppleIIslop ($version, not $VERSION)" }
            val model = Apple2Model.named(input.string()) ?: throw IllegalArgumentException("The save state is damaged")
            val diskInterface = input.boolean()
            val machine = input.bytes()
            val tape = if (input.boolean()) Tape.restoreState(input) else null
            val disks = List(2) { if (input.boolean()) Disk.restoreState(input) else null }
            val notes = LinkedHashMap<String, String>()
            repeat(input.int(0..1000)) { notes[input.string()] = input.string() }
            require(input.atEnd) { "The save state is damaged" }
            return Apple2Snapshot(model, diskInterface, machine, tape, disks, notes)
        }
    }
}
