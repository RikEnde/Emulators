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

/** What an instruction works on. An `AT_` is the memory at that address: what assemblers write in brackets. */
internal enum class Z80Operand {
    NONE,

    A, F, B, C, D, E, H, L, I, R,
    AF, BC, DE, HL, SP,

    /** AF', in the second register set. */
    AF2,

    AT_BC, AT_DE, AT_HL, AT_SP,

    /** The byte after the opcode, and the word there. */
    N, NN,

    /** The memory at the address after the opcode. */
    AT_NN,

    /** The port with the number after the opcode, and the port in BC, which assemblers write as `(C)`. */
    AT_N, AT_C,

    /** The byte after the opcode, as a distance to jump, counted from the next instruction. */
    RELATIVE,

    /** Conditions: the zero, carry, parity and sign flags being off or on. */
    IF_NZ, IF_Z, IF_NC, IF_C, IF_PO, IF_PE, IF_P, IF_M,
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
