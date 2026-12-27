// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/**
 * What a debugger shows of a CPU and its memory, as they were at one moment:
 * the machine may have run on since. Each kind of CPU has its own.
 *
 * `names` gives an address its name, if it has one, such as a routine in ROM
 * or a label in the program.
 */
interface CpuView {
    /** The address of the instruction about to run. */
    val pc: Int

    /** Clock cycles since power on, without any wait states the machine adds. */
    val cycles: Long

    /** What the last step did, in a few words: `instruction` or `took IRQ`. */
    val lastStep: String

    /** In the order to show them. */
    val registers: List<Register>

    /** The registers laid out in lines, for a panel of [CpuKind.registerRows]. */
    val registerText: String

    /** Where the instruction at [pc] calls, or null if it isn't a call. */
    val callTarget: Int?

    /** [pc], then the address of each call that led there, innermost first: at most [limit] in all. */
    fun callStack(limit: Int): List<Int>

    /** What the next pulls from the stack would get, nearest first, a line each: at most [rows]. */
    fun stackText(rows: Int): String

    /** The byte at [address]. */
    fun peek(address: Int): Int

    /** The 16 bytes from [address] on in hex, grouped the way this CPU's programmers read memory. */
    fun memoryRow(address: Int): String

    /** The instruction at [address]. */
    fun instruction(address: Int, names: (Int) -> String?): CodeLine

    /** The instruction at [address], with up to [before] above it and enough below to make [after] from there on. */
    fun code(address: Int, before: Int, after: Int, names: (Int) -> String?): List<CodeLine>

    /** The register called [name], in capitals, including names that [registers] doesn't list. */
    fun register(name: String): Register? = registers.find { it.name == name }
}

class Register(
    val name: String,
    val value: Int,
    /** How many hex digits it has. */
    val digits: Int,
    /** It holds any number, not just an address or flags, so it is worth showing in decimal too. */
    val general: Boolean = false,
    /** The address it points at, if that is what it is for. */
    val address: Int? = null,
    /** Its flags on one line, such as `nv-BdIzC`, and each one's name and value. */
    val summary: String = "",
    val flags: List<Pair<String, String>> = emptyList(),
)

/** One instruction in a debugger's listing. */
data class CodeLine(
    val address: Int,
    /** The whole line: the address, the bytes, any name for the address, and [text]. */
    val listing: String,
    /** Just the instruction, such as `JSR OSWRCH`. */
    val text: String,
    /** The address the instruction names, if it names one. */
    val target: Int?,
)
