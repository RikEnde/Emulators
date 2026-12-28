// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import slop.dap.DapHost
import slop.dap.DebugProgram
import slop.dap.SourceLine
import slop.debugger.DebugTarget
import spectrum.SpectrumLabels
import spectrum.Tape
import spectrum.devkit.BuildError
import spectrum.devkit.Devkit
import spectrum.devkit.TapeProgram
import java.io.File
import java.io.IOException

/**
 * Lets an editor debug assembler sources on [emulator], for `--debug-port`. It
 * builds them with the devkit and runs them as `--run` does, from a tape.
 */
class EditorHost(private val emulator: Emulator, private val close: () -> Unit = {}) : DapHost {
    private var built: Tape? = null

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
        built = TapeProgram.tape(listOf(program), source.name)
        val assembly = program.assembly!!
        return DebugProgram(
            source,
            assembly.lines.map { SourceLine(it.address, it.size, it.line) },
            labels = assembly.symbols.filterKeys { it in assembly.labels },
            constants = assembly.symbols.filterKeys { it !in assembly.labels },
            entry = program.exec!!,
        )
    }

    override fun run() {
        val tape = built ?: return
        emulator.powerCycle()
        emulator.loadAndRun(tape)
    }

    override fun quit() = close()

    override fun nameOf(address: Int): String? = SpectrumLabels.names[address]

    override val hexPrefix: String get() = "$"
}
