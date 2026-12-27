// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/** What a debugger needs to know about a kind of CPU before it has seen one: its addresses, and how much room to give it. */
class CpuKind(
    /** What people call it, such as `6502`. */
    val name: String,
    /** The highest address, all ones in binary: addresses wrap after it. */
    val addressMask: Int,
    /** How many hex digits an address is written with. */
    val addressDigits: Int,
    /** Instructions start at multiples of this. */
    val instructionAlignment: Int = 1,
    /** The size of [CpuView.registerText], in characters. */
    val registerRows: Int,
    val registerColumns: Int,
    /** The width of a [CodeLine.listing] that isn't unusually long. */
    val codeColumns: Int,
    val stackTitle: String = "Stack",
)
