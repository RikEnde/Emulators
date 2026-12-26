// SPDX-FileCopyrightText: 2026 The Beebslop contributors
// SPDX-FileCopyrightText: 2026 The Arcslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

import arcslop.dap.DapHost
import arcslop.dap.DebugProgram
import arcslop.dap.SourceLine
import arcslop.debugger.DebugTarget
import arcslop.devkit.Adfs
import arcslop.devkit.BuildError
import java.io.File
import java.io.IOException

/**
 * Lets an editor debug assembler sources on [emulator], for `--debug-port`:
 * builds them with the devkit onto a disc in drive 0 and runs them from the
 * command line, as `--run` does.
 *
 * Wimp tasks share the application space at &8000, so a breakpoint there
 * set before the program's command line opens could stop in another task.
 * The editor's breakpoints, and its stop at the entry, wait until then.
 *
 * @param started called with each source when its disc goes in.
 */
class EditorHost(
    private val emulator: Emulator,
    private val started: (File, ProgramDisc.Built) -> Unit = { _, _ -> },
    private val close: () -> Unit = {},
) : DapHost {
    private var built: Pair<File, ProgramDisc.Built>? = null

    private val lock = Any()
    /** The program's command line is open, so breakpoints can go in. */
    private var open = false
    private val waiting = LinkedHashSet<Int>()
    private var runTo: Int? = null

    override val target: DebugTarget = object : DebugTarget by emulator.debugTarget {
        override fun setBreakpoint(address: Int, on: Boolean) = synchronized(lock) {
            when {
                open -> emulator.debugTarget.setBreakpoint(address, on)
                on -> waiting += address
                else -> waiting -= address
            }
        }

        override fun debugRunTo(address: Int) = synchronized(lock) {
            if (open) emulator.debugTarget.debugRunTo(address) else runTo = address
        }
    }

    override fun build(source: File): DebugProgram {
        if (!source.extension.equals("asm", ignoreCase = true)) {
            throw IOException("Only assembler sources (.asm) can be debugged, not ${source.name}")
        }
        val disc = try {
            ProgramDisc.build(source)
        } catch (e: BuildError) {
            throw IOException(e.message, e)
        }
        synchronized(lock) { open = false }
        built = source to disc
        val program = disc.program
        val assembly = program.assembly!!
        val file = program.file
        return DebugProgram(
            source,
            assembly.lines.map { SourceLine(it.address, it.size, it.line) },
            labels = assembly.symbols.filterKeys { it in assembly.labels },
            constants = assembly.symbols.filterKeys { it !in assembly.labels },
            // An Absolute file's load and exec addresses hold its type and date; it runs from &8000.
            entry = if (file.type == Adfs.TYPE_ABSOLUTE) ProgramDisc.ABSOLUTE_START else file.exec,
        )
    }

    override fun run() {
        val (source, disc) = built ?: return
        emulator.insertDisc(0, disc.disc, null)
        emulator.powerCycle()
        emulator.typeAtCommandLine(disc.program.runCommand + "\n") {
            synchronized(lock) {
                open = true
                for (address in waiting) emulator.debugTarget.setBreakpoint(address, true)
                waiting.clear()
                runTo?.let { emulator.debugTarget.debugRunTo(it) }
                runTo = null
            }
        }
        started(source, disc)
    }

    override fun quit() = close()

    override fun nameOf(address: Int): String? = debuggerLabels()[address]
}
