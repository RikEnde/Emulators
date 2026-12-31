// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import slop.cpu.StateReader
import slop.cpu.StateWriter

/**
 * The 82C711, the PC's combined I/O chip, which the A5000s, A3010, A3020 and A4000
 * use for the floppy discs, the hard disc and the serial and printer ports. It is
 * on IOC's bus but selected without it, where address bit 21 is clear:
 *
 * | Address | |
 * |---|---|
 * | `&3010000-&3011FFF` | The PC's I/O ports, a word apart: port p is at `&3010000 + 4p` |
 * | `&3012000-&3029FFF` | Floppy data (DMA acknowledge) |
 * | `&302A000-&302BFFF` | Floppy data, the last byte (with terminal count) |
 *
 * | Ports | |
 * |---|---|
 * | `&1F0-&1F7`, `&3F6` | [Ide] |
 * | `&3F0-&3F7` | [Fdc765] |
 * | `&3F0`, `&3F1` | The chip's own configuration: index and data, after `&55` is written twice; `&AA` ends it |
 *
 * The serial and printer ports have nothing behind them: they read as idle,
 * and what is written to them is lost. The serial port does have its scratch
 * register, and moves where configuration register 2 says: RISC OS tells the
 * chip from an 82C710 by writing the scratch register at one address and
 * reading it at another.
 */
class SuperIo(private val fdc: Fdc765, private val ide: Ide?) : IocPeripheral {
    /** How many `&55`s have been written; at 2 the configuration registers are open. */
    private var configuring = 0
    private var configurationIndex = 0
    private val configuration = CONFIGURATION_DEFAULTS.copyOf()
    private var serialScratch = 0

    /** The first serial port's I/O address. */
    private val serial: Int get() = SERIAL_PORTS[configuration[2] and 3]

    override fun read(offset: Int): Int {
        if (offset >= LAST_DATA) return if (offset < END) fdc.readData(last = true) else 0xFFFF
        if (offset >= DATA) return fdc.readData(last = false)
        return if (offset >= PORTS) readPort((offset ushr 2) and 0x3FF) else 0xFFFF
    }

    override fun write(offset: Int, value: Int) {
        when {
            offset >= END -> Unit
            offset >= LAST_DATA -> fdc.writeData(value, last = true)
            offset >= DATA -> fdc.writeData(value, last = false)
            offset >= PORTS -> writePort((offset ushr 2) and 0x3FF, value)
        }
    }

    private fun readPort(port: Int): Int = when (port) {
        in serial..serial + 7 -> readSerial(port - serial)
        in 0x1F0..0x1F7 -> ide?.read(port and 7) ?: 0xFFFF
        0x3F6 -> ide?.alternateStatus() ?: 0xFF
        0x3F1 -> if (configuring == 2) configuration[configurationIndex] else 0xFF
        in 0x3F0..0x3F7 -> fdc.read(port and 7)
        // The printer's lines, all high with none connected: busy, for one.
        PRINTER + 1 -> 0x7F
        else -> 0xFF
    }

    private fun readSerial(register: Int): Int = when (register) {
        2 -> 0x01 // no interrupt
        5 -> 0x60 // ready to send, nothing received
        7 -> serialScratch
        else -> 0
    }

    private fun writePort(port: Int, value: Int) {
        val byte = value and 0xFF
        when (port) {
            serial + 7 -> serialScratch = byte
            in 0x1F0..0x1F7 -> ide?.write(port and 7, value)
            0x3F6 -> ide?.writeControl(byte)
            0x3F0 -> when {
                configuring == 2 && byte == 0xAA -> configuring = 0
                configuring == 2 -> configurationIndex = byte and 0xF
                byte == 0x55 -> configuring++
                else -> configuring = 0
            }
            0x3F1 -> if (configuring == 2) configuration[configurationIndex] = byte
            in 0x3F2..0x3F7 -> fdc.write(port and 7, byte)
        }
    }

    internal fun save(out: StateWriter) {
        out.int(configuring)
        out.int(configurationIndex)
        out.ints(configuration)
        out.int(serialScratch)
    }

    internal fun restore(input: StateReader) {
        configuring = input.int(0..2)
        configurationIndex = input.int(0..0xF)
        input.ints().also { require(it.size == configuration.size) { "The save state is damaged" } }.copyInto(configuration)
        serialScratch = input.int(0..0xFF)
    }

    private companion object {
        const val PORTS = 0x10000
        const val DATA = 0x12000
        const val LAST_DATA = 0x2A000
        const val END = 0x2C000

        /** Where the chip puts the printer port at power-on, and where configuration register 2 can put the serial port. */
        const val PRINTER = 0x278
        val SERIAL_PORTS = intArrayOf(0x3F8, 0x2F8, 0x338, 0x238)

        val CONFIGURATION_DEFAULTS = IntArray(16).also {
            it[0] = 0x3F
            it[1] = 0x9F
            it[2] = 0xDC
        }
    }
}
