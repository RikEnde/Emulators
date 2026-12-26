// SPDX-License-Identifier: BSD-3-Clause

package slop.debugger

import slop.cpu.CpuState

/** @param peek reads the snapshot's memory. */
class Cpu6502View(private val state: CpuState, private val peek: (address: Int) -> Int) : CpuView {
    override val name get() = "6502"

    override val pc get() = state.programCounter

    override val registers get() = listOf(
        Register("A", state.accumulator, digits = 2, general = true),
        Register("X", state.x, digits = 2, general = true),
        Register("Y", state.y, digits = 2, general = true),
        Register("SP", state.stackPointer, digits = 2, address = STACK + state.stackPointer),
        Register("PC", pc, digits = 4, address = pc),
        Register("P", state.status, digits = 2, summary = state.flags, flags = flags()),
    )

    private fun flags() = "NV-BDIZC".mapIndexedNotNull { i, flag ->
        if (flag == '-') null else flag.toString() to ((state.status shr (7 - i)) and 1).toString()
    }

    override val callTarget get() = if (peek(pc) == JSR) word(pc + 1) else null

    /**
     * The 6502 keeps no record of calls, so this takes any two bytes on the
     * stack that point at the end of a JSR for a return address. Data pushed
     * there can look like one.
     */
    override fun callStack(limit: Int): List<Int> {
        val found = mutableListOf(pc)
        var at = state.stackPointer + 1
        while (at < 0xFF && found.size < limit) {
            val call = (word(STACK + at) - 2) and 0xFFFF
            if (peek(call) == JSR) {
                found += call
                at += 2
            } else {
                at++
            }
        }
        return found
    }

    private fun word(address: Int) = peek(address) or (peek(address + 1) shl 8)

    private companion object {
        const val STACK = 0x100
        const val JSR = 0x20
    }
}
