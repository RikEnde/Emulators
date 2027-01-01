// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import slop.cpu.StateReader
import slop.cpu.StateWriter

/**
 * Everything needed to carry on later where an Archimedes left off: its
 * [model], its [machine] state ([ArcMachine.saveState]), and the discs in it.
 * The ROM is not included, since every copy of the emulator has it.
 *
 * A host that saves a disc to a file can leave it out (null) and read the
 * file again, so a disc changed outside the emulator isn't overwritten by an
 * older copy. [notes] are the host's, such as the files the discs came from.
 */
class ArcSnapshot(
    val model: ArcModel,
    val machine: ByteArray,
    /** Floppy drives 0 to 3. */
    val floppies: List<FloppyDisc?> = List(4) { null },
    /** Hard drive 4, the first on the machine's controller. */
    val hardDisc: HardDisc? = null,
    val notes: Map<String, String> = emptyMap(),
) {
    init {
        require(floppies.size == 4)
    }

    /** The machine's RAM, which a machine to restore it into needs. */
    val ramSize: Int get() = StateReader(machine).int()

    /** Whether the machine has an FPA10, which a machine to restore it into needs too. */
    val fpa: Boolean get() = ArcMachine.hasFpa(machine)

    fun toBytes(): ByteArray {
        val out = StateWriter()
        for (c in MAGIC) out.byte(c.code)
        out.int(VERSION)
        out.string(model.title)
        out.bytes(machine)
        for (disc in floppies) {
            out.boolean(disc != null)
            disc?.saveState(out)
        }
        out.boolean(hardDisc != null)
        hardDisc?.let {
            out.int(it.heads)
            out.int(it.sectorsPerTrack)
            out.bytes(it.data)
        }
        out.int(notes.size)
        for ((key, value) in notes) {
            out.string(key)
            out.string(value)
        }
        return out.toByteArray()
    }

    /** Puts the state into [target], a fresh machine of [model] with the discs already in. */
    fun restoreInto(target: ArcMachine) = target.restoreState(machine)

    companion object {
        private const val MAGIC = "ARCSTATE"

        /** Changes whenever the layout of any part does; older states are then not read. */
        const val VERSION = 1

        /** Takes [machine]'s state, a [model], and puts it with the discs and [notes]. */
        fun of(
            machine: ArcMachine,
            model: ArcModel,
            floppies: List<FloppyDisc?> = List(4) { null },
            hardDisc: HardDisc? = null,
            notes: Map<String, String> = emptyMap(),
        ) = ArcSnapshot(model, machine.saveState(), floppies, hardDisc, notes)

        /**
         * Reads what [toBytes] wrote.
         * @throws IllegalArgumentException if it isn't a snapshot, is from another version, or is damaged.
         */
        fun parse(bytes: ByteArray): ArcSnapshot {
            val input = StateReader(bytes)
            require(bytes.size > MAGIC.length && MAGIC.all { input.byte() == it.code }) { "Not an Acorn Archimedes save state" }
            val version = input.int()
            require(version == VERSION) { "The save state is from another version of the emulator ($version, not $VERSION)" }
            val model = ArcModel.named(input.string()) ?: throw IllegalArgumentException("The save state is damaged")
            val machine = input.bytes()
            val floppies = List(4) { if (input.boolean()) FloppyDisc.restoreState(input) else null }
            val hardDisc = if (input.boolean()) {
                val heads = input.int(1..16)
                val sectors = input.int(1..64)
                val kind = requireNotNull(model.hardDiscInterface) { "The save state is damaged" }
                HardDisc(input.bytes(), heads, sectors, kind.sectorSize)
            } else {
                null
            }
            val notes = LinkedHashMap<String, String>()
            repeat(input.int(0..1000)) { notes[input.string()] = input.string() }
            require(input.atEnd) { "The save state is damaged" }
            return ArcSnapshot(model, machine, floppies, hardDisc, notes)
        }
    }
}
