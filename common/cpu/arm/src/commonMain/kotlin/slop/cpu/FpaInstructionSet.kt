// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/** Which operands an [FpaOperation] takes, and so how it is encoded and written. */
enum class FpaKind {
    /** `ADFS F0,F1,F2`: a coprocessor data operation on two operands. */
    DYADIC,

    /** `MVFS F0,F1`: the same on one. */
    MONADIC,

    /** `CMF F0,F1`: a transfer of the result to the ARM's flags. */
    COMPARE,

    /** `FLTS F0,R1`. */
    FLOAT,

    /** `FIX R0,F1`. */
    FIX,

    /** `RFS R0`: a transfer between an ARM register and the status or control register. */
    STATUS,

    /** `LDFS F0,[R1]`. */
    TRANSFER,

    /** `LFM F0,4,[R1]`: several registers, in the chip's own format, as coprocessor 2. */
    MULTIPLE,
}

/**
 * The ARM's floating point instructions, which are those of coprocessors 1 and
 * 2. [bits] are the ones that tell an operation from the others of its kind.
 * Only those [inHardware] are in the FPA10; the others trap, for the support
 * code to do them.
 */
enum class FpaOperation(val kind: FpaKind, val bits: Int, val inHardware: Boolean = true) {
    ADF(FpaKind.DYADIC, 0x0),
    MUF(FpaKind.DYADIC, 0x1),
    SUF(FpaKind.DYADIC, 0x2),
    RSF(FpaKind.DYADIC, 0x3),
    DVF(FpaKind.DYADIC, 0x4),
    RDF(FpaKind.DYADIC, 0x5),
    POW(FpaKind.DYADIC, 0x6, inHardware = false),
    RPW(FpaKind.DYADIC, 0x7, inHardware = false),
    RMF(FpaKind.DYADIC, 0x8, inHardware = false),
    FML(FpaKind.DYADIC, 0x9),
    FDV(FpaKind.DYADIC, 0xA),
    FRD(FpaKind.DYADIC, 0xB),
    POL(FpaKind.DYADIC, 0xC, inHardware = false),

    MVF(FpaKind.MONADIC, 0x0),
    MNF(FpaKind.MONADIC, 0x1),
    ABS(FpaKind.MONADIC, 0x2),
    RND(FpaKind.MONADIC, 0x3, inHardware = false),
    SQT(FpaKind.MONADIC, 0x4, inHardware = false),
    LOG(FpaKind.MONADIC, 0x5, inHardware = false),
    LGN(FpaKind.MONADIC, 0x6, inHardware = false),
    EXP(FpaKind.MONADIC, 0x7, inHardware = false),
    SIN(FpaKind.MONADIC, 0x8, inHardware = false),
    COS(FpaKind.MONADIC, 0x9, inHardware = false),
    TAN(FpaKind.MONADIC, 0xA, inHardware = false),
    ASN(FpaKind.MONADIC, 0xB, inHardware = false),
    ACS(FpaKind.MONADIC, 0xC, inHardware = false),
    ATN(FpaKind.MONADIC, 0xD, inHardware = false),
    URD(FpaKind.MONADIC, 0xE),
    NRM(FpaKind.MONADIC, 0xF),

    // Bits 23-20: the operation and L.
    FLT(FpaKind.FLOAT, 0x0),
    FIX(FpaKind.FIX, 0x1),
    WFS(FpaKind.STATUS, 0x2),
    RFS(FpaKind.STATUS, 0x3),
    WFC(FpaKind.STATUS, 0x4),
    RFC(FpaKind.STATUS, 0x5),
    CMF(FpaKind.COMPARE, 0x9),
    CNF(FpaKind.COMPARE, 0xB),
    CMFE(FpaKind.COMPARE, 0xD),
    CNFE(FpaKind.COMPARE, 0xF),

    // Bit 20: L.
    STF(FpaKind.TRANSFER, 0x0),
    LDF(FpaKind.TRANSFER, 0x1),
    SFM(FpaKind.MULTIPLE, 0x0),
    LFM(FpaKind.MULTIPLE, 0x1),
    ;

    /** The instruction with the condition and every operand 0. */
    val instruction: Int
        get() = when (kind) {
            FpaKind.DYADIC -> 0x0E000100 or (bits shl 20)
            FpaKind.MONADIC -> 0x0E008100 or (bits shl 20)
            FpaKind.COMPARE -> 0x0E00F110 or (bits shl 20)
            FpaKind.FLOAT, FpaKind.FIX, FpaKind.STATUS -> 0x0E000110 or (bits shl 20)
            FpaKind.TRANSFER -> 0x0C000100 or (bits shl 20)
            FpaKind.MULTIPLE -> 0x0C000200 or (bits shl 20)
        }

    companion object {
        private val DYADICS = table(FpaKind.DYADIC)
        private val MONADICS = table(FpaKind.MONADIC)
        private val REGISTER_TRANSFERS = table(FpaKind.FLOAT, FpaKind.FIX, FpaKind.STATUS, FpaKind.COMPARE)

        private fun table(vararg kinds: FpaKind): Array<FpaOperation?> =
            Array(16) { bits -> entries.firstOrNull { it.kind in kinds && it.bits == bits } }

        /** The operation of [instruction], whatever its condition; null if it isn't a floating point one. */
        fun decode(instruction: Int): FpaOperation? {
            val coprocessor = (instruction ushr 8) and 0xF
            return when ((instruction ushr 24) and 0xF) {
                0xC, 0xD -> when (coprocessor) {
                    1 -> if (instruction and L != 0) LDF else STF
                    2 -> if (instruction and L != 0) LFM else SFM
                    else -> null
                }
                0xE -> {
                    val bits = (instruction ushr 20) and 0xF
                    when {
                        coprocessor != 1 -> null
                        instruction and 0x10 != 0 -> REGISTER_TRANSFERS[bits]
                            ?.takeIf { it.kind != FpaKind.FLOAT || precision(instruction) != null }
                        precision(instruction) == null -> null
                        instruction and MONADIC != 0 -> MONADICS[bits]
                        else -> DYADICS[bits]
                    }
                }
                else -> null
            }
        }

        /** The precision an arithmetic [instruction] or FLT rounds to: bits 19 and 7; null for the one there isn't. */
        fun precision(instruction: Int): FpaPrecision? =
            FpaPrecision.entries.getOrNull(((instruction ushr 18) and 2) or ((instruction ushr 7) and 1))

        /** The constants that can take the place of the last operand, by its low 3 bits. */
        val CONSTANTS = listOf("0", "1", "2", "3", "4", "5", "0.5", "10")

        private const val L = 1 shl 20
        private const val MONADIC = 1 shl 15
    }
}

/**
 * What a result is rounded to: [bits] of mantissa, and an exponent within
 * [exponents], as the registers hold it. [bias] is that of the format in memory.
 */
enum class FpaPrecision(val letter: Char, val bits: Int, val bias: Int, internal val exponents: IntRange) {
    SINGLE('S', 24, 127, 0x3F81..0x407E),
    DOUBLE('D', 53, 1023, 0x3C01..0x43FE),
    EXTENDED('E', 64, 16383, 0..0x7FFE),
}
