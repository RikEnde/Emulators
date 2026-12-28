// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import slop.cpu.Z80Operand.*
import slop.cpu.Z80Operation.*

/**
 * All the Z80's opcodes. There are 256, of which four are prefixes: [cb] and
 * [ed] hold the instructions after a CB and an ED.
 *
 * The bits of an opcode fall into three groups, xx yyy zzz. In much of the table
 * yyy or zzz is a register, always numbered like this:
 *
 *     000 B    001 C    010 D    011 E
 *     100 H    101 L    110 (HL) 111 A
 *
 * For example, LD is 01 yyy zzz, to register yyy from register zzz:
 *
 *     LD B,C     $41    01 000 001
 *     LD A,(HL)  $7E    01 111 110
 *
 * Only 01 110 110, which would be `LD (HL),(HL)`, is HALT instead. The
 * arithmetic is 10 yyy zzz, on A and register zzz, with yyy for the operation.
 * The rest is less regular: compare it with a table of the opcodes.
 *
 * The other two prefixes, DD and FD, have no tables. They change the instruction
 * after them, to use IX or IY:
 *
 * - `(HL)` becomes `(IX+d)`, with the displacement d in the byte after the opcode;
 *   H and L in the same instruction stay H and L.
 * - Otherwise HL becomes IX, and H and L become its halves, which is undocumented.
 * - `EX DE,HL`, EXX and the ED instructions don't change.
 *
 * Opcodes: https://clrhome.org/table/
 * Decoding: http://www.z80.info/decoding.htm
 */
internal object Z80InstructionSet {
    /** Null for the prefixes CB, DD, ED and FD. */
    val main: Array<Z80Instruction?> = arrayOfNulls<Z80Instruction>(256).apply {
        // 00: loads, 16-bit arithmetic, INC and DEC, short jumps.
        /* 00 000 000 */ this[0x00] = Z80Instruction(NOP)
        /* 00 000 001 */ this[0x01] = Z80Instruction(LD, BC, NN)
        /* 00 000 010 */ this[0x02] = Z80Instruction(LD, AT_BC, A)
        /* 00 000 011 */ this[0x03] = Z80Instruction(INC, BC)
        /* 00 000 100 */ this[0x04] = Z80Instruction(INC, B)
        /* 00 000 101 */ this[0x05] = Z80Instruction(DEC, B)
        /* 00 000 110 */ this[0x06] = Z80Instruction(LD, B, N)
        /* 00 000 111 */ this[0x07] = Z80Instruction(RLCA)
        /* 00 001 000 */ this[0x08] = Z80Instruction(EX, AF, AF2)
        /* 00 001 001 */ this[0x09] = Z80Instruction(ADD, HL, BC)
        /* 00 001 010 */ this[0x0A] = Z80Instruction(LD, A, AT_BC)
        /* 00 001 011 */ this[0x0B] = Z80Instruction(DEC, BC)
        /* 00 001 100 */ this[0x0C] = Z80Instruction(INC, C)
        /* 00 001 101 */ this[0x0D] = Z80Instruction(DEC, C)
        /* 00 001 110 */ this[0x0E] = Z80Instruction(LD, C, N)
        /* 00 001 111 */ this[0x0F] = Z80Instruction(RRCA)
        /* 00 010 000 */ this[0x10] = Z80Instruction(DJNZ, RELATIVE)
        /* 00 010 001 */ this[0x11] = Z80Instruction(LD, DE, NN)
        /* 00 010 010 */ this[0x12] = Z80Instruction(LD, AT_DE, A)
        /* 00 010 011 */ this[0x13] = Z80Instruction(INC, DE)
        /* 00 010 100 */ this[0x14] = Z80Instruction(INC, D)
        /* 00 010 101 */ this[0x15] = Z80Instruction(DEC, D)
        /* 00 010 110 */ this[0x16] = Z80Instruction(LD, D, N)
        /* 00 010 111 */ this[0x17] = Z80Instruction(RLA)
        /* 00 011 000 */ this[0x18] = Z80Instruction(JR, RELATIVE)
        /* 00 011 001 */ this[0x19] = Z80Instruction(ADD, HL, DE)
        /* 00 011 010 */ this[0x1A] = Z80Instruction(LD, A, AT_DE)
        /* 00 011 011 */ this[0x1B] = Z80Instruction(DEC, DE)
        /* 00 011 100 */ this[0x1C] = Z80Instruction(INC, E)
        /* 00 011 101 */ this[0x1D] = Z80Instruction(DEC, E)
        /* 00 011 110 */ this[0x1E] = Z80Instruction(LD, E, N)
        /* 00 011 111 */ this[0x1F] = Z80Instruction(RRA)
        /* 00 100 000 */ this[0x20] = Z80Instruction(JR, IF_NZ, RELATIVE)
        /* 00 100 001 */ this[0x21] = Z80Instruction(LD, HL, NN)
        /* 00 100 010 */ this[0x22] = Z80Instruction(LD, AT_NN, HL)
        /* 00 100 011 */ this[0x23] = Z80Instruction(INC, HL)
        /* 00 100 100 */ this[0x24] = Z80Instruction(INC, H)
        /* 00 100 101 */ this[0x25] = Z80Instruction(DEC, H)
        /* 00 100 110 */ this[0x26] = Z80Instruction(LD, H, N)
        /* 00 100 111 */ this[0x27] = Z80Instruction(DAA)
        /* 00 101 000 */ this[0x28] = Z80Instruction(JR, IF_Z, RELATIVE)
        /* 00 101 001 */ this[0x29] = Z80Instruction(ADD, HL, HL)
        /* 00 101 010 */ this[0x2A] = Z80Instruction(LD, HL, AT_NN)
        /* 00 101 011 */ this[0x2B] = Z80Instruction(DEC, HL)
        /* 00 101 100 */ this[0x2C] = Z80Instruction(INC, L)
        /* 00 101 101 */ this[0x2D] = Z80Instruction(DEC, L)
        /* 00 101 110 */ this[0x2E] = Z80Instruction(LD, L, N)
        /* 00 101 111 */ this[0x2F] = Z80Instruction(CPL)
        /* 00 110 000 */ this[0x30] = Z80Instruction(JR, IF_NC, RELATIVE)
        /* 00 110 001 */ this[0x31] = Z80Instruction(LD, SP, NN)
        /* 00 110 010 */ this[0x32] = Z80Instruction(LD, AT_NN, A)
        /* 00 110 011 */ this[0x33] = Z80Instruction(INC, SP)
        /* 00 110 100 */ this[0x34] = Z80Instruction(INC, AT_HL)
        /* 00 110 101 */ this[0x35] = Z80Instruction(DEC, AT_HL)
        /* 00 110 110 */ this[0x36] = Z80Instruction(LD, AT_HL, N)
        /* 00 110 111 */ this[0x37] = Z80Instruction(SCF)
        /* 00 111 000 */ this[0x38] = Z80Instruction(JR, IF_C, RELATIVE)
        /* 00 111 001 */ this[0x39] = Z80Instruction(ADD, HL, SP)
        /* 00 111 010 */ this[0x3A] = Z80Instruction(LD, A, AT_NN)
        /* 00 111 011 */ this[0x3B] = Z80Instruction(DEC, SP)
        /* 00 111 100 */ this[0x3C] = Z80Instruction(INC, A)
        /* 00 111 101 */ this[0x3D] = Z80Instruction(DEC, A)
        /* 00 111 110 */ this[0x3E] = Z80Instruction(LD, A, N)
        /* 00 111 111 */ this[0x3F] = Z80Instruction(CCF)

        // 01: LD between registers, and HALT.
        /* 01 000 000 */ this[0x40] = Z80Instruction(LD, B, B)
        /* 01 000 001 */ this[0x41] = Z80Instruction(LD, B, C)
        /* 01 000 010 */ this[0x42] = Z80Instruction(LD, B, D)
        /* 01 000 011 */ this[0x43] = Z80Instruction(LD, B, E)
        /* 01 000 100 */ this[0x44] = Z80Instruction(LD, B, H)
        /* 01 000 101 */ this[0x45] = Z80Instruction(LD, B, L)
        /* 01 000 110 */ this[0x46] = Z80Instruction(LD, B, AT_HL)
        /* 01 000 111 */ this[0x47] = Z80Instruction(LD, B, A)
        /* 01 001 000 */ this[0x48] = Z80Instruction(LD, C, B)
        /* 01 001 001 */ this[0x49] = Z80Instruction(LD, C, C)
        /* 01 001 010 */ this[0x4A] = Z80Instruction(LD, C, D)
        /* 01 001 011 */ this[0x4B] = Z80Instruction(LD, C, E)
        /* 01 001 100 */ this[0x4C] = Z80Instruction(LD, C, H)
        /* 01 001 101 */ this[0x4D] = Z80Instruction(LD, C, L)
        /* 01 001 110 */ this[0x4E] = Z80Instruction(LD, C, AT_HL)
        /* 01 001 111 */ this[0x4F] = Z80Instruction(LD, C, A)
        /* 01 010 000 */ this[0x50] = Z80Instruction(LD, D, B)
        /* 01 010 001 */ this[0x51] = Z80Instruction(LD, D, C)
        /* 01 010 010 */ this[0x52] = Z80Instruction(LD, D, D)
        /* 01 010 011 */ this[0x53] = Z80Instruction(LD, D, E)
        /* 01 010 100 */ this[0x54] = Z80Instruction(LD, D, H)
        /* 01 010 101 */ this[0x55] = Z80Instruction(LD, D, L)
        /* 01 010 110 */ this[0x56] = Z80Instruction(LD, D, AT_HL)
        /* 01 010 111 */ this[0x57] = Z80Instruction(LD, D, A)
        /* 01 011 000 */ this[0x58] = Z80Instruction(LD, E, B)
        /* 01 011 001 */ this[0x59] = Z80Instruction(LD, E, C)
        /* 01 011 010 */ this[0x5A] = Z80Instruction(LD, E, D)
        /* 01 011 011 */ this[0x5B] = Z80Instruction(LD, E, E)
        /* 01 011 100 */ this[0x5C] = Z80Instruction(LD, E, H)
        /* 01 011 101 */ this[0x5D] = Z80Instruction(LD, E, L)
        /* 01 011 110 */ this[0x5E] = Z80Instruction(LD, E, AT_HL)
        /* 01 011 111 */ this[0x5F] = Z80Instruction(LD, E, A)
        /* 01 100 000 */ this[0x60] = Z80Instruction(LD, H, B)
        /* 01 100 001 */ this[0x61] = Z80Instruction(LD, H, C)
        /* 01 100 010 */ this[0x62] = Z80Instruction(LD, H, D)
        /* 01 100 011 */ this[0x63] = Z80Instruction(LD, H, E)
        /* 01 100 100 */ this[0x64] = Z80Instruction(LD, H, H)
        /* 01 100 101 */ this[0x65] = Z80Instruction(LD, H, L)
        /* 01 100 110 */ this[0x66] = Z80Instruction(LD, H, AT_HL)
        /* 01 100 111 */ this[0x67] = Z80Instruction(LD, H, A)
        /* 01 101 000 */ this[0x68] = Z80Instruction(LD, L, B)
        /* 01 101 001 */ this[0x69] = Z80Instruction(LD, L, C)
        /* 01 101 010 */ this[0x6A] = Z80Instruction(LD, L, D)
        /* 01 101 011 */ this[0x6B] = Z80Instruction(LD, L, E)
        /* 01 101 100 */ this[0x6C] = Z80Instruction(LD, L, H)
        /* 01 101 101 */ this[0x6D] = Z80Instruction(LD, L, L)
        /* 01 101 110 */ this[0x6E] = Z80Instruction(LD, L, AT_HL)
        /* 01 101 111 */ this[0x6F] = Z80Instruction(LD, L, A)
        /* 01 110 000 */ this[0x70] = Z80Instruction(LD, AT_HL, B)
        /* 01 110 001 */ this[0x71] = Z80Instruction(LD, AT_HL, C)
        /* 01 110 010 */ this[0x72] = Z80Instruction(LD, AT_HL, D)
        /* 01 110 011 */ this[0x73] = Z80Instruction(LD, AT_HL, E)
        /* 01 110 100 */ this[0x74] = Z80Instruction(LD, AT_HL, H)
        /* 01 110 101 */ this[0x75] = Z80Instruction(LD, AT_HL, L)
        /* 01 110 110 */ this[0x76] = Z80Instruction(HALT)
        /* 01 110 111 */ this[0x77] = Z80Instruction(LD, AT_HL, A)
        /* 01 111 000 */ this[0x78] = Z80Instruction(LD, A, B)
        /* 01 111 001 */ this[0x79] = Z80Instruction(LD, A, C)
        /* 01 111 010 */ this[0x7A] = Z80Instruction(LD, A, D)
        /* 01 111 011 */ this[0x7B] = Z80Instruction(LD, A, E)
        /* 01 111 100 */ this[0x7C] = Z80Instruction(LD, A, H)
        /* 01 111 101 */ this[0x7D] = Z80Instruction(LD, A, L)
        /* 01 111 110 */ this[0x7E] = Z80Instruction(LD, A, AT_HL)
        /* 01 111 111 */ this[0x7F] = Z80Instruction(LD, A, A)

        // 10: arithmetic on A and a register.
        /* 10 000 000 */ this[0x80] = Z80Instruction(ADD, A, B)
        /* 10 000 001 */ this[0x81] = Z80Instruction(ADD, A, C)
        /* 10 000 010 */ this[0x82] = Z80Instruction(ADD, A, D)
        /* 10 000 011 */ this[0x83] = Z80Instruction(ADD, A, E)
        /* 10 000 100 */ this[0x84] = Z80Instruction(ADD, A, H)
        /* 10 000 101 */ this[0x85] = Z80Instruction(ADD, A, L)
        /* 10 000 110 */ this[0x86] = Z80Instruction(ADD, A, AT_HL)
        /* 10 000 111 */ this[0x87] = Z80Instruction(ADD, A, A)
        /* 10 001 000 */ this[0x88] = Z80Instruction(ADC, A, B)
        /* 10 001 001 */ this[0x89] = Z80Instruction(ADC, A, C)
        /* 10 001 010 */ this[0x8A] = Z80Instruction(ADC, A, D)
        /* 10 001 011 */ this[0x8B] = Z80Instruction(ADC, A, E)
        /* 10 001 100 */ this[0x8C] = Z80Instruction(ADC, A, H)
        /* 10 001 101 */ this[0x8D] = Z80Instruction(ADC, A, L)
        /* 10 001 110 */ this[0x8E] = Z80Instruction(ADC, A, AT_HL)
        /* 10 001 111 */ this[0x8F] = Z80Instruction(ADC, A, A)
        /* 10 010 000 */ this[0x90] = Z80Instruction(SUB, B)
        /* 10 010 001 */ this[0x91] = Z80Instruction(SUB, C)
        /* 10 010 010 */ this[0x92] = Z80Instruction(SUB, D)
        /* 10 010 011 */ this[0x93] = Z80Instruction(SUB, E)
        /* 10 010 100 */ this[0x94] = Z80Instruction(SUB, H)
        /* 10 010 101 */ this[0x95] = Z80Instruction(SUB, L)
        /* 10 010 110 */ this[0x96] = Z80Instruction(SUB, AT_HL)
        /* 10 010 111 */ this[0x97] = Z80Instruction(SUB, A)
        /* 10 011 000 */ this[0x98] = Z80Instruction(SBC, A, B)
        /* 10 011 001 */ this[0x99] = Z80Instruction(SBC, A, C)
        /* 10 011 010 */ this[0x9A] = Z80Instruction(SBC, A, D)
        /* 10 011 011 */ this[0x9B] = Z80Instruction(SBC, A, E)
        /* 10 011 100 */ this[0x9C] = Z80Instruction(SBC, A, H)
        /* 10 011 101 */ this[0x9D] = Z80Instruction(SBC, A, L)
        /* 10 011 110 */ this[0x9E] = Z80Instruction(SBC, A, AT_HL)
        /* 10 011 111 */ this[0x9F] = Z80Instruction(SBC, A, A)
        /* 10 100 000 */ this[0xA0] = Z80Instruction(AND, B)
        /* 10 100 001 */ this[0xA1] = Z80Instruction(AND, C)
        /* 10 100 010 */ this[0xA2] = Z80Instruction(AND, D)
        /* 10 100 011 */ this[0xA3] = Z80Instruction(AND, E)
        /* 10 100 100 */ this[0xA4] = Z80Instruction(AND, H)
        /* 10 100 101 */ this[0xA5] = Z80Instruction(AND, L)
        /* 10 100 110 */ this[0xA6] = Z80Instruction(AND, AT_HL)
        /* 10 100 111 */ this[0xA7] = Z80Instruction(AND, A)
        /* 10 101 000 */ this[0xA8] = Z80Instruction(XOR, B)
        /* 10 101 001 */ this[0xA9] = Z80Instruction(XOR, C)
        /* 10 101 010 */ this[0xAA] = Z80Instruction(XOR, D)
        /* 10 101 011 */ this[0xAB] = Z80Instruction(XOR, E)
        /* 10 101 100 */ this[0xAC] = Z80Instruction(XOR, H)
        /* 10 101 101 */ this[0xAD] = Z80Instruction(XOR, L)
        /* 10 101 110 */ this[0xAE] = Z80Instruction(XOR, AT_HL)
        /* 10 101 111 */ this[0xAF] = Z80Instruction(XOR, A)
        /* 10 110 000 */ this[0xB0] = Z80Instruction(OR, B)
        /* 10 110 001 */ this[0xB1] = Z80Instruction(OR, C)
        /* 10 110 010 */ this[0xB2] = Z80Instruction(OR, D)
        /* 10 110 011 */ this[0xB3] = Z80Instruction(OR, E)
        /* 10 110 100 */ this[0xB4] = Z80Instruction(OR, H)
        /* 10 110 101 */ this[0xB5] = Z80Instruction(OR, L)
        /* 10 110 110 */ this[0xB6] = Z80Instruction(OR, AT_HL)
        /* 10 110 111 */ this[0xB7] = Z80Instruction(OR, A)
        /* 10 111 000 */ this[0xB8] = Z80Instruction(CP, B)
        /* 10 111 001 */ this[0xB9] = Z80Instruction(CP, C)
        /* 10 111 010 */ this[0xBA] = Z80Instruction(CP, D)
        /* 10 111 011 */ this[0xBB] = Z80Instruction(CP, E)
        /* 10 111 100 */ this[0xBC] = Z80Instruction(CP, H)
        /* 10 111 101 */ this[0xBD] = Z80Instruction(CP, L)
        /* 10 111 110 */ this[0xBE] = Z80Instruction(CP, AT_HL)
        /* 10 111 111 */ this[0xBF] = Z80Instruction(CP, A)

        // 11: jumps, calls, the stack, and arithmetic on A and a byte.
        /* 11 000 000 */ this[0xC0] = Z80Instruction(RET, IF_NZ)
        /* 11 000 001 */ this[0xC1] = Z80Instruction(POP, BC)
        /* 11 000 010 */ this[0xC2] = Z80Instruction(JP, IF_NZ, NN)
        /* 11 000 011 */ this[0xC3] = Z80Instruction(JP, NN)
        /* 11 000 100 */ this[0xC4] = Z80Instruction(CALL, IF_NZ, NN)
        /* 11 000 101 */ this[0xC5] = Z80Instruction(PUSH, BC)
        /* 11 000 110 */ this[0xC6] = Z80Instruction(ADD, A, N)
        /* 11 000 111 */ this[0xC7] = Z80Instruction(RST, number = 0x00)
        /* 11 001 000 */ this[0xC8] = Z80Instruction(RET, IF_Z)
        /* 11 001 001 */ this[0xC9] = Z80Instruction(RET)
        /* 11 001 010 */ this[0xCA] = Z80Instruction(JP, IF_Z, NN)
        /* 11 001 100 */ this[0xCC] = Z80Instruction(CALL, IF_Z, NN)
        /* 11 001 101 */ this[0xCD] = Z80Instruction(CALL, NN)
        /* 11 001 110 */ this[0xCE] = Z80Instruction(ADC, A, N)
        /* 11 001 111 */ this[0xCF] = Z80Instruction(RST, number = 0x08)
        /* 11 010 000 */ this[0xD0] = Z80Instruction(RET, IF_NC)
        /* 11 010 001 */ this[0xD1] = Z80Instruction(POP, DE)
        /* 11 010 010 */ this[0xD2] = Z80Instruction(JP, IF_NC, NN)
        /* 11 010 011 */ this[0xD3] = Z80Instruction(OUT, AT_N, A)
        /* 11 010 100 */ this[0xD4] = Z80Instruction(CALL, IF_NC, NN)
        /* 11 010 101 */ this[0xD5] = Z80Instruction(PUSH, DE)
        /* 11 010 110 */ this[0xD6] = Z80Instruction(SUB, N)
        /* 11 010 111 */ this[0xD7] = Z80Instruction(RST, number = 0x10)
        /* 11 011 000 */ this[0xD8] = Z80Instruction(RET, IF_C)
        /* 11 011 001 */ this[0xD9] = Z80Instruction(EXX)
        /* 11 011 010 */ this[0xDA] = Z80Instruction(JP, IF_C, NN)
        /* 11 011 011 */ this[0xDB] = Z80Instruction(IN, A, AT_N)
        /* 11 011 100 */ this[0xDC] = Z80Instruction(CALL, IF_C, NN)
        /* 11 011 110 */ this[0xDE] = Z80Instruction(SBC, A, N)
        /* 11 011 111 */ this[0xDF] = Z80Instruction(RST, number = 0x18)
        /* 11 100 000 */ this[0xE0] = Z80Instruction(RET, IF_PO)
        /* 11 100 001 */ this[0xE1] = Z80Instruction(POP, HL)
        /* 11 100 010 */ this[0xE2] = Z80Instruction(JP, IF_PO, NN)
        /* 11 100 011 */ this[0xE3] = Z80Instruction(EX, AT_SP, HL)
        /* 11 100 100 */ this[0xE4] = Z80Instruction(CALL, IF_PO, NN)
        /* 11 100 101 */ this[0xE5] = Z80Instruction(PUSH, HL)
        /* 11 100 110 */ this[0xE6] = Z80Instruction(AND, N)
        /* 11 100 111 */ this[0xE7] = Z80Instruction(RST, number = 0x20)
        /* 11 101 000 */ this[0xE8] = Z80Instruction(RET, IF_PE)
        /* 11 101 001 */ this[0xE9] = Z80Instruction(JP, HL)
        /* 11 101 010 */ this[0xEA] = Z80Instruction(JP, IF_PE, NN)
        /* 11 101 011 */ this[0xEB] = Z80Instruction(EX, DE, HL)
        /* 11 101 100 */ this[0xEC] = Z80Instruction(CALL, IF_PE, NN)
        /* 11 101 110 */ this[0xEE] = Z80Instruction(XOR, N)
        /* 11 101 111 */ this[0xEF] = Z80Instruction(RST, number = 0x28)
        /* 11 110 000 */ this[0xF0] = Z80Instruction(RET, IF_P)
        /* 11 110 001 */ this[0xF1] = Z80Instruction(POP, AF)
        /* 11 110 010 */ this[0xF2] = Z80Instruction(JP, IF_P, NN)
        /* 11 110 011 */ this[0xF3] = Z80Instruction(DI)
        /* 11 110 100 */ this[0xF4] = Z80Instruction(CALL, IF_P, NN)
        /* 11 110 101 */ this[0xF5] = Z80Instruction(PUSH, AF)
        /* 11 110 110 */ this[0xF6] = Z80Instruction(OR, N)
        /* 11 110 111 */ this[0xF7] = Z80Instruction(RST, number = 0x30)
        /* 11 111 000 */ this[0xF8] = Z80Instruction(RET, IF_M)
        /* 11 111 001 */ this[0xF9] = Z80Instruction(LD, SP, HL)
        /* 11 111 010 */ this[0xFA] = Z80Instruction(JP, IF_M, NN)
        /* 11 111 011 */ this[0xFB] = Z80Instruction(EI)
        /* 11 111 100 */ this[0xFC] = Z80Instruction(CALL, IF_M, NN)
        /* 11 111 110 */ this[0xFE] = Z80Instruction(CP, N)
        /* 11 111 111 */ this[0xFF] = Z80Instruction(RST, number = 0x38)
    }

    /**
     * Shifts and single bits. All 256 follow the pattern, so the pattern makes
     * them: xx is 00 for a shift, with yyy for which one, or 01 BIT, 10 RES or
     * 11 SET, with yyy for the bit. zzz is the register.
     *
     * After DD CB or FD CB they all work on `(IX+d)`. One with a register for zzz
     * also puts its result in that register, which is undocumented.
     */
    val cb: Array<Z80Instruction> = run {
        val shifts = listOf(RLC, RRC, RL, RR, SLA, SRA, SLL, SRL)
        val registers = listOf(B, C, D, E, H, L, AT_HL, A)
        Array(256) { opcode ->
            val yyy = (opcode shr 3) and 7
            val register = registers[opcode and 7]
            when (opcode shr 6) {
                0 -> Z80Instruction(shifts[yyy], register, documented = shifts[yyy] != SLL)
                1 -> Z80Instruction(BIT, register, number = yyy)
                2 -> Z80Instruction(RES, register, number = yyy)
                else -> Z80Instruction(SET, register, number = yyy)
            }
        }
    }

    /** Null for the opcodes that do nothing. */
    val ed: Array<Z80Instruction?> = arrayOfNulls<Z80Instruction>(256).apply {
        /* 01 000 000 */ this[0x40] = Z80Instruction(IN, B, AT_C)
        /* 01 000 001 */ this[0x41] = Z80Instruction(OUT, AT_C, B)
        /* 01 000 010 */ this[0x42] = Z80Instruction(SBC, HL, BC)
        /* 01 000 011 */ this[0x43] = Z80Instruction(LD, AT_NN, BC)
        /* 01 000 100 */ this[0x44] = Z80Instruction(NEG)
        /* 01 000 101 */ this[0x45] = Z80Instruction(RETN)
        /* 01 000 110 */ this[0x46] = Z80Instruction(IM, number = 0)
        /* 01 000 111 */ this[0x47] = Z80Instruction(LD, I, A)
        /* 01 001 000 */ this[0x48] = Z80Instruction(IN, C, AT_C)
        /* 01 001 001 */ this[0x49] = Z80Instruction(OUT, AT_C, C)
        /* 01 001 010 */ this[0x4A] = Z80Instruction(ADC, HL, BC)
        /* 01 001 011 */ this[0x4B] = Z80Instruction(LD, BC, AT_NN)
        /* 01 001 100 */ this[0x4C] = Z80Instruction(NEG, documented = false)
        /* 01 001 101 */ this[0x4D] = Z80Instruction(RETI)
        /* 01 001 110 */ this[0x4E] = Z80Instruction(IM, number = 0, documented = false)
        /* 01 001 111 */ this[0x4F] = Z80Instruction(LD, R, A)
        /* 01 010 000 */ this[0x50] = Z80Instruction(IN, D, AT_C)
        /* 01 010 001 */ this[0x51] = Z80Instruction(OUT, AT_C, D)
        /* 01 010 010 */ this[0x52] = Z80Instruction(SBC, HL, DE)
        /* 01 010 011 */ this[0x53] = Z80Instruction(LD, AT_NN, DE)
        /* 01 010 100 */ this[0x54] = Z80Instruction(NEG, documented = false)
        /* 01 010 101 */ this[0x55] = Z80Instruction(RETN, documented = false)
        /* 01 010 110 */ this[0x56] = Z80Instruction(IM, number = 1)
        /* 01 010 111 */ this[0x57] = Z80Instruction(LD, A, I)
        /* 01 011 000 */ this[0x58] = Z80Instruction(IN, E, AT_C)
        /* 01 011 001 */ this[0x59] = Z80Instruction(OUT, AT_C, E)
        /* 01 011 010 */ this[0x5A] = Z80Instruction(ADC, HL, DE)
        /* 01 011 011 */ this[0x5B] = Z80Instruction(LD, DE, AT_NN)
        /* 01 011 100 */ this[0x5C] = Z80Instruction(NEG, documented = false)
        /* 01 011 101 */ this[0x5D] = Z80Instruction(RETN, documented = false)
        /* 01 011 110 */ this[0x5E] = Z80Instruction(IM, number = 2)
        /* 01 011 111 */ this[0x5F] = Z80Instruction(LD, A, R)
        /* 01 100 000 */ this[0x60] = Z80Instruction(IN, H, AT_C)
        /* 01 100 001 */ this[0x61] = Z80Instruction(OUT, AT_C, H)
        /* 01 100 010 */ this[0x62] = Z80Instruction(SBC, HL, HL)
        /* 01 100 011 */ this[0x63] = Z80Instruction(LD, AT_NN, HL)
        /* 01 100 100 */ this[0x64] = Z80Instruction(NEG, documented = false)
        /* 01 100 101 */ this[0x65] = Z80Instruction(RETN, documented = false)
        /* 01 100 110 */ this[0x66] = Z80Instruction(IM, number = 0, documented = false)
        /* 01 100 111 */ this[0x67] = Z80Instruction(RRD)
        /* 01 101 000 */ this[0x68] = Z80Instruction(IN, L, AT_C)
        /* 01 101 001 */ this[0x69] = Z80Instruction(OUT, AT_C, L)
        /* 01 101 010 */ this[0x6A] = Z80Instruction(ADC, HL, HL)
        /* 01 101 011 */ this[0x6B] = Z80Instruction(LD, HL, AT_NN)
        /* 01 101 100 */ this[0x6C] = Z80Instruction(NEG, documented = false)
        /* 01 101 101 */ this[0x6D] = Z80Instruction(RETN, documented = false)
        /* 01 101 110 */ this[0x6E] = Z80Instruction(IM, number = 0, documented = false)
        /* 01 101 111 */ this[0x6F] = Z80Instruction(RLD)
        /* 01 110 000 */ this[0x70] = Z80Instruction(IN, F, AT_C, documented = false)
        /* 01 110 001 */ this[0x71] = Z80Instruction(OUT, AT_C, documented = false)
        /* 01 110 010 */ this[0x72] = Z80Instruction(SBC, HL, SP)
        /* 01 110 011 */ this[0x73] = Z80Instruction(LD, AT_NN, SP)
        /* 01 110 100 */ this[0x74] = Z80Instruction(NEG, documented = false)
        /* 01 110 101 */ this[0x75] = Z80Instruction(RETN, documented = false)
        /* 01 110 110 */ this[0x76] = Z80Instruction(IM, number = 1, documented = false)
        /* 01 110 111 */ this[0x77] = Z80Instruction(NOP, documented = false)
        /* 01 111 000 */ this[0x78] = Z80Instruction(IN, A, AT_C)
        /* 01 111 001 */ this[0x79] = Z80Instruction(OUT, AT_C, A)
        /* 01 111 010 */ this[0x7A] = Z80Instruction(ADC, HL, SP)
        /* 01 111 011 */ this[0x7B] = Z80Instruction(LD, SP, AT_NN)
        /* 01 111 100 */ this[0x7C] = Z80Instruction(NEG, documented = false)
        /* 01 111 101 */ this[0x7D] = Z80Instruction(RETN, documented = false)
        /* 01 111 110 */ this[0x7E] = Z80Instruction(IM, number = 2, documented = false)
        /* 01 111 111 */ this[0x7F] = Z80Instruction(NOP, documented = false)

        // One round of a block, or all of it.
        /* 10 100 000 */ this[0xA0] = Z80Instruction(LDI)
        /* 10 100 001 */ this[0xA1] = Z80Instruction(CPI)
        /* 10 100 010 */ this[0xA2] = Z80Instruction(INI)
        /* 10 100 011 */ this[0xA3] = Z80Instruction(OUTI)
        /* 10 101 000 */ this[0xA8] = Z80Instruction(LDD)
        /* 10 101 001 */ this[0xA9] = Z80Instruction(CPD)
        /* 10 101 010 */ this[0xAA] = Z80Instruction(IND)
        /* 10 101 011 */ this[0xAB] = Z80Instruction(OUTD)
        /* 10 110 000 */ this[0xB0] = Z80Instruction(LDIR)
        /* 10 110 001 */ this[0xB1] = Z80Instruction(CPIR)
        /* 10 110 010 */ this[0xB2] = Z80Instruction(INIR)
        /* 10 110 011 */ this[0xB3] = Z80Instruction(OTIR)
        /* 10 111 000 */ this[0xB8] = Z80Instruction(LDDR)
        /* 10 111 001 */ this[0xB9] = Z80Instruction(CPDR)
        /* 10 111 010 */ this[0xBA] = Z80Instruction(INDR)
        /* 10 111 011 */ this[0xBB] = Z80Instruction(OTDR)
    }

    /**
     * What the instruction at [address] does, for a debugger. A DD or FD before it
     * makes no difference here, except that this gives null for DD CB and FD CB.
     * It is null for an opcode that does nothing, too.
     */
    fun at(address: Int, peek: (address: Int) -> Int): Z80Instruction? {
        fun byte(offset: Int) = peek((address + offset) and 0xFFFF) and 0xFF
        val prefixes = if (byte(0) == 0xDD || byte(0) == 0xFD) 1 else 0
        return when (val opcode = byte(prefixes)) {
            0xCB -> if (prefixes == 0) cb[byte(1)] else null
            0xED -> ed[byte(prefixes + 1)]
            else -> main[opcode]
        }
    }
}
