// SPDX-License-Identifier: BSD-3-Clause

package spectrum.devkit

import java.io.File
import java.io.IOException
import kotlin.system.exitProcess

/** A source file that can't be built. The message names the file and line: `hello.asm:12: No such label or constant: loop`. */
class BuildError(message: String) : Exception(message)

/**
 * Builds source files: `.bas` for BASIC, `.asm` for the assembler. `code.bin@8000`
 * is machine code from another tool, to load at `$8000`.
 */
object Devkit {
    val SOURCE_EXTENSIONS = setOf("bas", "asm")

    /**
     * Builds [source]. [name] is its name on tape, and [exec] where machine code
     * starts, a label or a hex address, by default its first byte.
     * @throws BuildError if it can't be built.
     */
    fun build(source: File, name: String = tapeName(source), exec: String? = null): TapeProgram {
        try {
            if (isBinary(source)) return binary(source, name, exec)
            val text = source.readText()
            return when (source.extension.lowercase()) {
                "bas" -> {
                    if (exec != null) throw BuildError("${source.name}: a BASIC program has no start address")
                    TapeProgram.basic(name, text)
                }
                "asm" -> {
                    val assembly = Assembler.assemble(text)
                    val start = if (exec == null) assembly.start else assembly.symbols[exec] ?: hexAddress(exec)
                        ?: throw BuildError("--exec $exec: no such label or address in ${source.name}")
                    TapeProgram.code(name, assembly.start, assembly.code, start, assembly)
                }
                else -> throw BuildError("${source.name}: sources end in .bas (BASIC) or .asm (assembler)")
            }
        } catch (e: SourceError) {
            throw BuildError("${source.path}:${e.line}: ${e.reason}")
        } catch (e: IllegalArgumentException) {
            throw BuildError("${source.path}: ${e.message}")
        } catch (e: IOException) {
            throw BuildError("Can't read ${source.path}: ${e.message}")
        }
    }

    /** True if [build] takes [file]. */
    fun canBuild(file: File): Boolean = file.extension.lowercase() in SOURCE_EXTENSIONS || isBinary(file)

    private fun isBinary(file: File) = file.extension.substringBefore('@').equals("bin", ignoreCase = true)

    private fun binary(source: File, name: String, exec: String?): TapeProgram {
        val load = hexAddress(source.extension.substringAfter('@', ""))
            ?: throw BuildError("${source.name}: a .bin needs its load address in hex, as in ${source.nameWithoutExtension}.bin@8000")
        val start = if (exec == null) load else hexAddress(exec) ?: throw BuildError("--exec $exec: not a hex address")
        return TapeProgram.code(name, load, File(source.path.substringBeforeLast('@')).readBytes(), start)
    }

    /** The name [source] gets on tape: its file name without the extension, cut to 10 characters. */
    fun tapeName(source: File): String = source.nameWithoutExtension.take(TapeFile.MAX_NAME)

    /** `8000`, `$8000` or `0x8000`, or null. */
    private fun hexAddress(text: String): Int? =
        text.removePrefix("$").removePrefix("0x").toIntOrNull(16)?.takeIf { it in 0..0xFFFF }
}

const val DEVKIT_USAGE = """Usage: devkit [options] SOURCE...
Builds BASIC (.bas) and Z80 assembler (.asm) sources onto a TAP tape, one
after the other. LOAD "" loads each and runs it. Each is named on tape after its
source file, cut to 10 characters. Machine code from another tool goes on tape
as it is: code.bin@8000 loads at ${'$'}8000.
  -o FILE         The tape to write (default: the first source's name, .tap)
  --name NAME     The name on tape, up to 10 characters (one source only)
  --exec ADDR     Where machine code starts: a label or hex address
                  (one source only; default: its first byte)
  --symbols       Print the labels and constants of each assembled source
  --all DIR       Build each source in DIR onto its own tape, in the -o directory"""

fun main(args: Array<String>) {
    try {
        runDevkit(args.toList())
    } catch (e: BuildError) {
        System.err.println(e.message)
        exitProcess(1)
    } catch (e: IllegalArgumentException) {
        System.err.println(e.message)
        System.err.println(DEVKIT_USAGE)
        exitProcess(2)
    }
}

/** The command line, without exiting; for tests. */
fun runDevkit(args: List<String>, out: (String) -> Unit = ::println) {
    val sources = mutableListOf<File>()
    var output: File? = null
    var name: String? = null
    var exec: String? = null
    var symbols = false
    var all: File? = null
    var i = 0
    fun value(): String = args.getOrNull(++i) ?: throw IllegalArgumentException("${args[i - 1]} needs a value")
    while (i < args.size) {
        when (val arg = args[i]) {
            "-o" -> output = File(value())
            "--name" -> name = value()
            "--exec" -> exec = value()
            "--symbols" -> symbols = true
            "--all" -> all = File(value())
            "--help", "-h" -> return out(DEVKIT_USAGE)
            else -> if (arg.startsWith("-")) throw IllegalArgumentException("Unknown option: $arg") else sources += File(arg)
        }
        i++
    }

    fun build(source: File, name: String = Devkit.tapeName(source), exec: String? = null): TapeProgram {
        val program = Devkit.build(source, name, exec)
        val names = program.assembly?.symbols.orEmpty()
        if (symbols && names.isNotEmpty()) {
            out("${source.name}:")
            for ((label, value) in names.entries.sortedBy { it.value }) out("  %-20s $%04X".format(label, value and 0xFFFF))
        }
        return program
    }

    fun write(file: File, programs: List<TapeProgram>) {
        file.absoluteFile.parentFile.mkdirs()
        file.writeBytes(TapeProgram.tape(programs).toTap())
    }

    val directory = all
    if (directory != null) {
        require(sources.isEmpty() && name == null && exec == null) { "--all builds a whole directory: no sources, --name or --exec with it" }
        val files = directory.listFiles { file -> file.isFile && file.extension.lowercase() in Devkit.SOURCE_EXTENSIONS }
            ?.sortedBy { it.name } ?: throw BuildError("No directory ${directory.path}")
        files.groupBy { it.nameWithoutExtension }.values.firstOrNull { it.size > 1 }?.let { same ->
            throw BuildError("${same.joinToString(" and ") { it.name }} would both be ${same[0].nameWithoutExtension}.tap: rename one")
        }
        for (source in files) {
            val tape = File(output ?: File(directory, "build"), source.nameWithoutExtension + ".tap")
            write(tape, listOf(build(source)))
            out("${source.path} -> ${tape.path}")
        }
        return
    }

    require(sources.isNotEmpty()) { "No source files" }
    require(sources.size == 1 || name == null && exec == null) { "--name and --exec go with a single source" }
    val programs = sources.map { build(it, name ?: Devkit.tapeName(it), exec) }
    val tape = output ?: File(sources[0].parentFile, sources[0].nameWithoutExtension + ".tap")
    write(tape, programs)
    out("Wrote ${tape.path}: " + programs.joinToString(", ", transform = ::describe))
}

private fun describe(program: TapeProgram): String {
    val size = program.files.last().data.size
    return program.name + if (program.exec == null) " (BASIC, $size bytes)" else " (machine code, $size bytes, starts at $%04X)".format(program.exec)
}
