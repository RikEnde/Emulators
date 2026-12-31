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
    override fun swap(instruction: Int) = swapWithMemory(instruction)
}
