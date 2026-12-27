// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/** The bits of the Z80's F register. */
object Z80Flag {
    const val CARRY = 0x01

    /** The last operation was a subtraction; only `DAA` looks at it. */
    const val SUBTRACT = 0x02

    /** Parity of a logical result, or overflow of an arithmetic one. */
    const val PARITY = 0x04

    /** Undocumented: mostly a copy of the result's bit 3. */
    const val X = 0x08

    /** Carry out of bit 3; only `DAA` looks at it. */
    const val HALF_CARRY = 0x10

    /** Undocumented: mostly a copy of the result's bit 5. */
    const val Y = 0x20
    const val ZERO = 0x40
    const val SIGN = 0x80
}
