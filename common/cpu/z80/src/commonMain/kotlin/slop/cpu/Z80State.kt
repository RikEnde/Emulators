// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/** What one [Z80.step] did. */
enum class Z80Step {
    /** Fetched and executed one instruction. */
    INSTRUCTION,

    /** Took a maskable interrupt. */
    INTERRUPT,

    /** Took an NMI: jumped to $0066. */
    NMI,

    /** Did nothing for four cycles: the CPU waits for an interrupt after `HALT`. */
    HALTED,
}

/**
 * Register values for inspection or initialization, not a whole-machine save
 * state. The second register set has the names of the first with a 2 added:
 * [af2] is AF'.
 */
data class Z80State(
    val af: Int = 0xFFFF,
    val bc: Int = 0,
    val de: Int = 0,
    val hl: Int = 0,
    val ix: Int = 0,
    val iy: Int = 0,
    val sp: Int = 0xFFFF,
    val pc: Int = 0,
    val af2: Int = 0,
    val bc2: Int = 0,
    val de2: Int = 0,
    val hl2: Int = 0,
    val i: Int = 0,
    val r: Int = 0,
    val interruptMode: Int = 0,
    val iff1: Boolean = false,
    val iff2: Boolean = false,
    /** The hidden address register WZ, or MEMPTR: some undocumented flags come from it. */
    val wz: Int = 0,
    /** F if the last instruction set the flags, otherwise 0. `SCF` and `CCF` take undocumented flags from it. */
    val q: Int = 0,
) {
    init {
        for (word in listOf(af, bc, de, hl, ix, iy, sp, pc, af2, bc2, de2, hl2, wz)) require(word in 0..0xFFFF)
        for (byte in listOf(i, r, q)) require(byte in 0..0xFF)
        require(interruptMode in 0..2)
    }

    /** The flags SZYHXPNC, a capital letter for each one set: `sZyhxpNc`. */
    val flags: String
        get() = "SZYHXPNC".mapIndexed { n, c ->
            if (af and (0x80 shr n) != 0) c else c.lowercaseChar()
        }.joinToString("")

    /** One line for a log or a debugger. */
    val summary: String
        get() = "PC=${word(pc)} AF=${word(af)} BC=${word(bc)} DE=${word(de)} HL=${word(hl)} " +
            "IX=${word(ix)} IY=${word(iy)} SP=${word(sp)} $flags"

    private fun word(value: Int) = value.toString(16).uppercase().padStart(4, '0')
}
