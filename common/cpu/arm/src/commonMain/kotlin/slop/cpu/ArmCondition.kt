// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/** Bits 31-28 of every instruction, in order. Assemblers usually leave AL out. */
enum class ArmCondition {
    EQ, NE, CS, CC, MI, PL, VS, VC, HI, LS, GE, LT, GT, LE, AL, NV;

    internal fun holds(n: Boolean, z: Boolean, c: Boolean, v: Boolean): Boolean = when (this) {
        EQ -> z
        NE -> !z
        CS -> c
        CC -> !c
        MI -> n
        PL -> !n
        VS -> v
        VC -> !v
        HI -> c && !z
        LS -> !c || z
        GE -> n == v
        LT -> n != v
        GT -> !z && n == v
        LE -> z || n != v
        AL -> true
        NV -> false
    }
}
