// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/**
 * The ARM250: an ARM2 core on one chip with MEMC, VIDC and IOC, running at
 * 12 MHz in the A3010, A3020 and A4000.
 *
 * To a program it is an [Arm2] with one more instruction, SWP, which it takes
 * from the ARM3. Unlike the ARM3 it has no cache, and so no coprocessor 15 to
 * control one: coprocessor instructions are undefined, as on the ARM2.
 *
 * Clocks are counted in the chip's own cycles, as the ARM2's are; the machine
 * runs them faster.
 */
class Arm250(bus: ArmBus) : Arm2(bus) {
    /**
     * SWP Rd,Rm,[Rn]: loads Rd from the address in Rn and stores Rm there, with
     * nothing able to come in between. A word that isn't aligned is rotated as
     * LDR does it; the store ignores the low bits. If either access aborts, Rd
     * keeps its value.
     */
    override fun swap(instruction: Int) {
        val rn = (instruction ushr 16) and 0xF
        val rd = (instruction ushr 12) and 0xF
        val rm = instruction and 0xF
        val byte = instruction and BYTE != 0
        val address = if (rn == 15) (pc + 8) and PC_MASK else r[rn]
        if (address and ADDRESS_LIMIT != 0) {
            addressException()
            return
        }
        // R15 stores 12 on, with the status, as in STR.
        val stored = if (rm == 15) ((pc + 12) and PC_MASK) or psr else r[rm]
        val loaded = if (byte) bus.readByte(address) else bus.readWord(address).rotateRight((address and 3) * 8)
        cycles += S + 2 * N + I
        if (bus.abort()) {
            dataAbort()
            return
        }
        if (byte) bus.writeByte(address, stored and 0xFF) else bus.writeWord(address, stored)
        if (bus.abort()) {
            dataAbort()
            return
        }
        if (rd == 15) {
            pc = loaded and PC_MASK
            cycles += S + N
        } else {
            r[rd] = loaded
            pc = (pc + 4) and PC_MASK
        }
    }
}
