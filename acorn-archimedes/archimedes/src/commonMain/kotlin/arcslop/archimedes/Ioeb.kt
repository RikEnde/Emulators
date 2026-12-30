// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import slop.cpu.StateReader
import slop.cpu.StateWriter

/**
 * IOEB, the I/O glue of the machines after the A3000, on IOC bank 5 where the
 * earlier ones have their [Latches].
 *
 * | Offset | Read | Write |
 * |---|---|---|
 * | `&48` | | VIDC's clock (bits 0-1): 24, 25.175 or 36 MHz; sync polarity (bit 2) |
 * | `&50` | 5, by which RISC OS knows the IOEB is there | |
 * | `&70` | The monitor's ID pins (bits 0-3) | |
 * | `&78` `&7C` | Joysticks 1 and 2, on the A3010 | |
 *
 * The monitor is a standard one, 15.6 kHz, that ties ID pin 0 to the
 * horizontal sync, by which RISC OS tells it from a VGA monitor. A joystick
 * reads as up, down, left, right and fire from bit 0 up, 0 when pressed; both
 * ports are empty, so nothing is.
 *
 * The register map follows MAME's `aa310.cpp`.
 */
class Ioeb(private val vidc: Vidc, private val joystickPorts: Boolean) : IocPeripheral {
    private var control = 0

    override fun read(offset: Int): Int = when (offset and 0xF8) {
        0x50 -> 0x05
        0x70 -> 0x0E or (if (vidc.horizontalSync != (control and 0x04 != 0)) 1 else 0)
        0x78 -> if (joystickPorts) 0x7F else 0xFF
        else -> 0xFF
    }

    override fun write(offset: Int, value: Int) {
        if (offset and 0xF8 == 0x48) setControl(value and 0x0F)
    }

    private fun setControl(value: Int) {
        control = value
        vidc.clockKHz = CLOCKS_KHZ[value and 3]
    }

    internal fun save(out: StateWriter) = out.int(control)

    internal fun restore(input: StateReader) = setControl(input.int(0..0x0F))

    private companion object {
        val CLOCKS_KHZ = intArrayOf(24_000, 25_175, 36_000, 24_000)
    }
}
