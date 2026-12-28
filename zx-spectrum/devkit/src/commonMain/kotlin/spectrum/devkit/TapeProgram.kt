// SPDX-License-Identifier: BSD-3-Clause

package spectrum.devkit

import spectrum.Tape

/**
 * One file on a tape: a header with its [name] and what it is, and its [data].
 *
 * @param type 0 for a program, 3 for machine code or other bytes.
 * @param first for a program the line it starts at when it has loaded; for code the address it goes to.
 * @param second for a program its length without variables.
 */
class TapeFile(val name: String, private val type: Int, private val first: Int, private val second: Int, val data: ByteArray) {
    init {
        require(name.length in 1..MAX_NAME) { "A name on tape has 1 to $MAX_NAME characters, not \"$name\"" }
        require(data.isNotEmpty() && data.size <= 0xC000) { "$name is ${data.size} bytes, which doesn't fit in a Spectrum" }
    }

    /** The header and the data, each as a block on tape. */
    val blocks: List<ByteArray>
        get() {
            val codes = Characters.codes(name.padEnd(MAX_NAME))
            val numbers = listOf(data.size, first, second).flatMap { listOf(it, it shr 8) }
            val header = (listOf(type) + codes + numbers).map { it.toByte() }.toByteArray()
            return listOf(Tape.withFlag(Tape.HEADER_FLAG, header), Tape.withFlag(Tape.DATA_FLAG, data))
        }

    companion object {
        const val MAX_NAME = 10

        /** A program that runs from its first line as soon as it has loaded. */
        fun basic(name: String, program: BasicTokeniser.Program) =
            TapeFile(name, 0, program.first, program.program.size, program.program)

        fun code(name: String, address: Int, code: ByteArray): TapeFile {
            require(address >= 0x4000) { "The code starts in the ROM, at $${address.toString(16).uppercase()}" }
            return TapeFile(name, 3, address, 0x8000, code)
        }
    }
}

/**
 * A program as `LOAD ""` finds it on a tape: BASIC, or machine code behind a
 * line of BASIC that loads and starts it.
 *
 * @param assembly for machine code from an assembler source.
 * @param exec where machine code starts.
 */
class TapeProgram private constructor(val files: List<TapeFile>, val assembly: Assembly? = null, val exec: Int? = null) {
    val name: String get() = files.last().name

    companion object {
        /** BASIC and its variables are below this, with some room to spare. Code from here on is protected with CLEAR. */
        private const val LOWEST_CLEAR = 0x6000

        /** @throws SourceError if [source] can't be a program. */
        fun basic(name: String, source: String) = TapeProgram(listOf(TapeFile.basic(name, BasicTokeniser.tokenise(source))))

        fun code(name: String, address: Int, code: ByteArray, exec: Int, assembly: Assembly? = null): TapeProgram {
            val clear = if (address >= LOWEST_CLEAR) "CLEAR ${address - 1}: " else ""
            val loader = BasicTokeniser.tokenise("10 ${clear}LOAD \"\"CODE : RANDOMIZE USR $exec")
            return TapeProgram(listOf(TapeFile.basic(name, loader), TapeFile.code(name, address, code)), assembly, exec)
        }

        /** A tape with [programs], one after the other. */
        fun tape(programs: List<TapeProgram>, name: String = "") =
            Tape.of(programs.flatMap { program -> program.files.flatMap { it.blocks } }, name)
    }
}
