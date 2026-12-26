// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.host

import appleiislop.apple2.Apple2Model
import appleiislop.apple2.Disk
import appleiislop.devkit.BuildError
import appleiislop.devkit.Devkit
import java.io.File
import java.io.IOException

/**
 * A disk to put in a drive, and the DOS command that runs its program, if it
 * was built from a source. A source-built disk has no backing image: disk
 * changes are never written over source text.
 */
class Floppy(val disk: Disk, val runCommand: String, val built: Boolean, private val basic: Boolean = false) {
    /**
     * What to type on [model] to run the program: [runCommand], after booting
     * the disk on the Apple II, whose monitor doesn't boot it by itself. The
     * text ends with RETURN, or is empty if there's nothing to type.
     *
     * @throws IOException for an Applesoft program on the Apple II, which has Integer BASIC.
     */
    fun typing(model: Apple2Model): String {
        if (basic && !model.hasApplesoft) {
            throw IOException("Applesoft programs need the Apple II Plus or IIe: the Apple II has Integer BASIC")
        }
        val boot = if (model.autostart) "" else BOOT_COMMAND
        return boot + if (runCommand.isEmpty()) "" else "$runCommand\n"
    }

    companion object {
        /** The Apple II monitor's command to boot the disk in slot 6. */
        const val BOOT_COMMAND = "C600G\n"

        /**
         * [file] as a disk. A BASIC (.bas) or assembler (.asm) source, or
         * machine code (.bin@6000), is built onto a bootable DOS 3.3 disk first;
         * anything else is read as a disk image.
         *
         * @throws IOException if the file can't be read, built or isn't a disk.
         */
        fun open(file: File): Floppy {
            if (!Devkit.canBuild(file)) return Floppy(DiskFile.load(file), "", false)
            try {
                val program = Devkit.build(file)
                val command = if (program.file.name == "HELLO") "" else program.file.runCommand
                return Floppy(Disk.parse(Devkit.disk(listOf(program)), Disk.SectorOrder.DOS), command, true, program.file.isBasic)
            } catch (e: BuildError) {
                throw IOException(e.message, e)
            } catch (e: IllegalArgumentException) {
                throw IOException(e.message, e)
            }
        }
    }
}
