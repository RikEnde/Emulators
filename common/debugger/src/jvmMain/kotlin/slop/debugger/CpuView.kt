// SPDX-License-Identifier: BSD-3-Clause

package slop.debugger

/** What a debugger shows of a CPU, as it was when a [DebugSnapshot] was made. Each kind of CPU has its own. */
interface CpuView {
    /** What people call the CPU, such as `6502`. */
    val name: String

    /** The address of the instruction about to run. */
    val pc: Int

    /** In the order to show them. */
    val registers: List<Register>

    /** Where the instruction at [pc] calls, or null if it isn't a call. */
    val callTarget: Int?

    /** [pc], then the address of each call that led there, innermost first: at most [limit] in all. */
    fun callStack(limit: Int): List<Int>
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
