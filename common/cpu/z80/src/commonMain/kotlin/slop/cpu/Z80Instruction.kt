// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/** What an instruction does, by the name an assembler has for it. */
internal enum class Z80Operation {
    // Loads and exchanges.
    LD, PUSH, POP, EX, EXX,

    // Arithmetic and logic.
    ADD, ADC, SUB, SBC, AND, XOR, OR, CP, INC, DEC,
    DAA, CPL, NEG, SCF, CCF,

    // Rotates and shifts. The first four only work on A, and are faster.
    RLCA, RRCA, RLA, RRA,
    RLC, RRC, RL, RR, SLA, SRA, SRL,
    SLL, // undocumented: shift left, and a 1 comes in on the right
    RLD, RRD,

    // Single bits.
    BIT, RES, SET,

    // Jumps and calls.
    JP, JR, DJNZ, CALL, RET, RETN, RETI, RST,

    // Hardware and interrupts.
    IN, OUT, DI, EI, IM, HALT, NOP,

    // One round of a block: copy, compare, input or output. I goes up through
    // memory and D down; with an R they repeat until they are done.
    LDI, LDD, LDIR, LDDR,
    CPI, CPD, CPIR, CPDR,
    INI, IND, INIR, INDR,
    OUTI, OUTD, OTIR, OTDR,
}

/**
 * What an instruction works on. An `AT_` is the memory at that address, which
 * assemblers write in brackets. [text] is the way an assembler has it.
 */
internal enum class Z80Operand(val text: String) {
    NONE(""),

    A("A"), F("F"), B("B"), C("C"), D("D"), E("E"), H("H"), L("L"), I("I"), R("R"),
    AF("AF"), BC("BC"), DE("DE"), HL("HL"), SP("SP"),

    /** The one in the second register set. */
    AF2("AF'"),

    AT_BC("(BC)"), AT_DE("(DE)"), AT_HL("(HL)"), AT_SP("(SP)"),

    /** The byte after the opcode, and the word there. */
    N("n"), NN("nn"),

    /** The memory at the address after the opcode. */
    AT_NN("(nn)"),

    /** The port with the number after the opcode, and the port in BC, in spite of its name. */
    AT_N("(n)"), AT_C("(C)"),

    /** The byte after the opcode, as a distance to jump, counted from the next instruction. */
    RELATIVE("e"),

    /** Conditions: the zero, carry, parity and sign flags being off or on. */
    IF_NZ("NZ"), IF_Z("Z"), IF_NC("NC"), IF_C("C"), IF_PO("PO"), IF_PE("PE"), IF_P("P"), IF_M("M"),
}

/** Whether a jump with this for its condition goes ahead, with [flags] in F. Without a condition it always does. */
internal fun Z80Operand.holds(flags: Int): Boolean = when (this) {
    Z80Operand.IF_NZ -> flags and Z80Flag.ZERO == 0
    Z80Operand.IF_Z -> flags and Z80Flag.ZERO != 0
    Z80Operand.IF_NC -> flags and Z80Flag.CARRY == 0
    Z80Operand.IF_C -> flags and Z80Flag.CARRY != 0
    Z80Operand.IF_PO -> flags and Z80Flag.PARITY == 0
    Z80Operand.IF_PE -> flags and Z80Flag.PARITY != 0
    Z80Operand.IF_P -> flags and Z80Flag.SIGN == 0
    Z80Operand.IF_M -> flags and Z80Flag.SIGN != 0
    else -> true
}

/** One instruction, with its operands in the order an assembler has them: [first] is where the result goes. */
internal data class Z80Instruction(
    val operation: Z80Operation,
    val first: Z80Operand = Z80Operand.NONE,
    val second: Z80Operand = Z80Operand.NONE,
    /** The number that is part of the opcode: the bit for BIT, RES and SET, the address for RST, the mode for IM. */
    val number: Int = 0,
    val documented: Boolean = true,
)
