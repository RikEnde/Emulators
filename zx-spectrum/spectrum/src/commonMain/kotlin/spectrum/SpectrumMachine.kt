// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import slop.cpu.Z80
import slop.cpu.Z80Bus

/**
 * A 48K ZX Spectrum, just switched on: a Z80 at 3.5 MHz, the ULA, 16 KiB of ROM
 * and 48 KiB of RAM.
 */
class SpectrumMachine(rom: ByteArray) {
    private val memory = ByteArray(0x10000)
    val ula = Ula(memory)
    val keyboard = KeyboardMatrix()

    /** Bit 4 of port $FE, the loudspeaker. With no tape playing it can be read back in bit 6. */
    private var speaker = false

    val cpu = Z80(Bus())

    init {
        require(rom.size == ROM_SIZE) { "The ROM must be $ROM_SIZE bytes, was ${rom.size}" }
        rom.copyInto(memory)
    }

    /** One instruction, or an interrupt. */
    fun step() {
        cpu.interruptLine = ula.interrupt
        cpu.step()
    }

    /**
     * Runs to the end of the frame.
     *
     * [shouldStop] is asked before each step and [stepped] told after it, for a
     * debugger. False means [shouldStop] stopped it partway; calling this again
     * finishes the same frame.
     */
    inline fun runFrame(shouldStop: () -> Boolean = { false }, stepped: () -> Unit = {}): Boolean {
        val frame = ula.frames
        while (ula.frames == frame) {
            if (shouldStop()) return false
            step()
            stepped()
        }
        return true
    }

    /** Memory as the CPU sees it, without taking time. */
    fun peek(address: Int): Int = memory[address and 0xFFFF].toInt() and 0xFF

    fun peekWord(address: Int): Int = peek(address) or (peek(address + 1) shl 8)

    /** Changes RAM without taking time; the ROM stays as it is. */
    fun poke(address: Int, value: Int) {
        if (address < ROM_SIZE) return
        if (address < Ula.SCREEN_END) ula.catchUp()
        memory[address] = value.toByte()
    }

    private inner class Bus : Z80Bus {
        override fun fetch(address: Int, refresh: Int): Int {
            ula.advance(4)
            return peek(address)
        }

        override fun read(address: Int): Int {
            ula.advance(3)
            return peek(address)
        }

        override fun write(address: Int, value: Int) {
            ula.advance(3)
            poke(address, value)
        }

        /** The ULA answers every even port. Nothing else is connected, so odd ones read $FF. */
        override fun input(port: Int): Int {
            ula.advance(4)
            if (port and 1 != 0) return 0xFF
            return 0xA0 or (if (speaker) 0x40 else 0) or keyboard.read(port shr 8)
        }

        override fun output(port: Int, value: Int) {
            ula.advance(4)
            if (port and 1 != 0) return
            ula.catchUp()
            ula.border = value and 7
            speaker = value and 0x10 != 0
        }

        override fun idle(address: Int, cycles: Int) = ula.advance(cycles)

        override fun acknowledgeInterrupt(refresh: Int): Int {
            ula.advance(6)
            return 0xFF
        }
    }

    companion object {
        const val ROM_SIZE = 0x4000
    }
}
