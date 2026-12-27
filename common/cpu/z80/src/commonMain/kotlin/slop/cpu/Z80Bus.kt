// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/**
 * The Z80's view of the machine: 64 KiB of memory, and I/O ports with 16-bit
 * addresses of their own.
 *
 * Every clock cycle (T-state) of the CPU is in exactly one of these calls, in
 * order, so a machine can advance its hardware inside them. It can add wait
 * states of its own, as the Spectrum's ULA does, by advancing further; the CPU
 * doesn't count those.
 *
 * Addresses are unsigned 16-bit values; data is an unsigned 8-bit value.
 * Implementations must return normally and must not call back into the CPU.
 */
interface Z80Bus {
    /**
     * An opcode fetch, four cycles: [address] is on the bus for the first two
     * and [refresh], made of I and R, for the last two. The bytes after a CB, DD,
     * ED or FD prefix are fetched like this too, but not displacements, operands,
     * or the last byte of a DD CB or FD CB instruction. A halted CPU keeps
     * fetching, and ignores what it gets.
     */
    fun fetch(address: Int, refresh: Int): Int

    /** A memory read, three cycles. */
    fun read(address: Int): Int

    /** A memory write, three cycles. */
    fun write(address: Int, value: Int)

    /** An `IN`, four cycles including the wait state the CPU adds. [port] has all 16 address lines. */
    fun input(port: Int): Int

    /** An `OUT`, four cycles like [input]. */
    fun output(port: Int, value: Int)

    /**
     * [cycles] cycles in which the CPU works internally. Nothing is read or
     * written, but [address], the last one used, is still on the bus, and the
     * Spectrum's ULA holds the CPU up for that too.
     */
    fun idle(address: Int, cycles: Int)

    /**
     * The CPU accepts a maskable interrupt, six cycles, with [refresh] on the
     * bus at the end. Returns the byte the interrupting device puts on the data
     * bus: the low half of the vector's address in mode 2, an instruction in mode
     * 0. With no device answering it is usually $FF, which mode 0 runs as `RST $38`.
     */
    fun acknowledgeInterrupt(refresh: Int): Int = 0xFF
}
