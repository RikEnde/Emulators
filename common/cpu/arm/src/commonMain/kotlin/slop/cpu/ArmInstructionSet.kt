// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import slop.cpu.ArmKind.*
import slop.cpu.ArmOperation.*

/** Which operands an instruction takes, and which bits of the word identify it. */
enum class ArmKind(internal val mask: Int) {
    DATA(0x0DE00000), COMPARE(0x0DE00000), MOVE(0x0DE00000),
    MULTIPLY(0x0FE000F0), SWAP(0x0FB00FF0), TRANSFER(0x0C100000), BLOCK(0x0E100000),
    BRANCH(0x0F000000), SOFTWARE_INTERRUPT(0x0F000000),
}

/**
 * The ARM2 instructions, and SWP, which the ARM3 and ARM250 add. An assembler
 * adds the condition, suffixes and operands to [bits]. For example, ADDS
 * R2,R0,R1 is E0902001:
 *
 *     cond  00 I opcode S  Rn   Rd   operand 2
 *     1110  00 0  0100  1 0000 0010 000000000001
 *
 * ADD supplies 0100, the S sets bit 20 and the last 12 bits say R1, unshifted.
 * With I set those 12 bits give a rotated immediate instead.
 *
 * Each row shows bits 27-20, the part used to look up the instruction.
 * Letters stand for fields the operation leaves open.
 */
enum class ArmOperation(val kind: ArmKind, val bits: Int) {
    // Data processing: bits 24-21. Comparisons have no result register,
    // and moves use only the second operand.
    /* 00I 0000 S */ AND(DATA,    0x0 shl 21),
    /* 00I 0001 S */ EOR(DATA,    0x1 shl 21),
    /* 00I 0010 S */ SUB(DATA,    0x2 shl 21),
    /* 00I 0011 S */ RSB(DATA,    0x3 shl 21),
    /* 00I 0100 S */ ADD(DATA,    0x4 shl 21),
    /* 00I 0101 S */ ADC(DATA,    0x5 shl 21),
    /* 00I 0110 S */ SBC(DATA,    0x6 shl 21),
    /* 00I 0111 S */ RSC(DATA,    0x7 shl 21),
    /* 00I 1000 S */ TST(COMPARE, 0x8 shl 21),
    /* 00I 1001 S */ TEQ(COMPARE, 0x9 shl 21),
    /* 00I 1010 S */ CMP(COMPARE, 0xA shl 21),
    /* 00I 1011 S */ CMN(COMPARE, 0xB shl 21),
    /* 00I 1100 S */ ORR(DATA,    0xC shl 21),
    /* 00I 1101 S */ MOV(MOVE,    0xD shl 21),
    /* 00I 1110 S */ BIC(DATA,    0xE shl 21),
    /* 00I 1111 S */ MVN(MOVE,    0xF shl 21),

    // Multiply: 1001 in bits 7-4, bit 21 to add Rn.
    /* 000 0000 S */ MUL(MULTIPLY, 0x00000090),
    /* 000 0001 S */ MLA(MULTIPLY, 0x00200090),

    // Swap: among the comparisons without S, with 1001 in bits 7-4 too. B
    // swaps a byte. The ARM2 doesn't have it.
    /* 000 10B0 0 */ SWP(SWAP, 0x01000090),

    // Transfers: P for pre-indexing, U for up, W for write-back and bit 20
    // to load. Single transfers have a register offset (I) and byte size (B)
    // as options. S on a block transfer selects the user bank or restores status.
    /* 01I PUBW 0 */ STR(TRANSFER, 0x04000000),
    /* 01I PUBW 1 */ LDR(TRANSFER, 0x04100000),
    /* 100 PUSW 0 */ STM(BLOCK,    0x08000000),
    /* 100 PUSW 1 */ LDM(BLOCK,    0x08100000),

    // Branches: bit 24 to save the return address in R14.
    /* 1010 oooo */ B(BRANCH,  0x0A000000),
    /* 1011 oooo */ BL(BRANCH, 0x0B000000),

    // Software interrupt: a 24-bit SWI number.
    /* 1111 nnnn */ SWI(SOFTWARE_INTERRUPT, 0x0F000000),
}

internal object ArmInstructionSet {
    // Bits 27-20 are enough for all but multiply, swap and the reserved encodings
    // below. Make the table once, leaving out the coprocessor instructions.
    private val main = arrayOfNulls<ArmOperation>(256).apply {
        for (operation in ArmOperation.entries) {
            if (operation.kind == MULTIPLY || operation.kind == SWAP) continue
            for (opcode in indices) {
                if ((opcode shl 20) and operation.kind.mask == operation.bits) this[opcode] = operation
            }
        }
    }

    /** Null means the undefined instruction trap, including coprocessors. SWP is up to the CPU. */
    fun decode(word: Int): ArmOperation? {
        // A register shift can't have bits 7 and 4 both set. Multiply and
        // SWP go in this space.
        if (word and 0x0E000090 == 0x00000090) {
            if (word and SWAP.mask == SWP.bits) return SWP
            return when (word and MULTIPLY.mask) {
                MUL.bits -> MUL
                MLA.bits -> MLA
                else -> null
            }
        }
        // LDR and STR allow only an immediate shift of the offset register.
        if (word and 0x0E000010 == 0x06000010) return null
        return main[(word ushr 20) and 0xFF]
    }
}
