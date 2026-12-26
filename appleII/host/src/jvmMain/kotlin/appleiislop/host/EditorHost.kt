// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.host

import appleiislop.apple2.Apple2Labels
import appleiislop.apple2.Apple2Model
import appleiislop.apple2.Disk
import slop.dap.DapHost
import slop.dap.DebugProgram
import slop.dap.SourceLine
import slop.debugger.DebugTarget
import appleiislop.devkit.BuildError
import appleiislop.devkit.Devkit
import appleiislop.devkit.Program
import java.io.File
import java.io.IOException

/**
 * Lets an editor debug assembler sources on [emulator], for `--debug-port`:
 * builds them with the devkit and runs them from a DOS disk in drive 1, as
 * `--run` does, on the [model] running then.
 *
 * @param inserted called with each source whose disk goes in drive 1.
 */
class EditorHost(
    private val emulator: Emulator,
    private val model: () -> Apple2Model,
    private val inserted: (File) -> Unit = {},
    private val close: () -> Unit = {},
) : DapHost {
    private var built: Pair<File, Program>? = null

    override val target: DebugTarget get() = emulator.debugTarget

    override fun build(source: File): DebugProgram {
        if (!source.extension.equals("asm", ignoreCase = true)) {
            throw IOException("Only assembler sources (.asm) can be debugged, not ${source.name}")
        }
        val program = try {
            Devkit.build(source)
        } catch (e: BuildError) {
            throw IOException(e.message, e)
        }
        built = source to program
        val assembly = program.assembly!!
        return DebugProgram(
            source,
            assembly.lines.map { SourceLine(it.address, it.size, it.line) },
            labels = assembly.symbols.filterKeys { it in assembly.labels },
            constants = assembly.symbols.filterKeys { it !in assembly.labels },
            entry = program.file.exec,
        )
    }

    override fun run() {
        val (source, program) = built ?: return
        if (!emulator.hasDisks) throw IOException("Debugging needs the Disk II interface: leave out --no-disk")
        val disk = try {
            Disk.parse(Devkit.disk(listOf(program)), Disk.SectorOrder.DOS)
        } catch (e: IllegalArgumentException) {
            throw IOException(e.message, e)
        }
        val floppy = Floppy(disk, program.file.runCommand, built = true)
        emulator.insertDisk(0, disk, null)
        emulator.powerCycle()
        val model = model()
        emulator.type(floppy.typing(model), delayFrames = SOURCE_BOOT_FRAMES, iie = model.isIie)
        inserted(source)
    }

    override fun quit() = close()

    override fun nameOf(address: Int): String? = Apple2Labels.forAddress(address)

    override val hexPrefix: String get() = "$"
}
