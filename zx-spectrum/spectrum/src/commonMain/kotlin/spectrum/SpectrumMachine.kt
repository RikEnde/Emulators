// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import slop.cpu.StateReader
import slop.cpu.StateWriter
import slop.cpu.Z80
import slop.cpu.Z80Bus
import slop.cpu.Z80State

/**
 * A 48K ZX Spectrum, just switched on: a Z80 at 3.5 MHz, the ULA, 16 KiB of ROM
 * and 48 KiB of RAM.
 */
class SpectrumMachine(rom: ByteArray) {
    private val memory = ByteArray(0x10000)
    val ula = Ula(memory)
    val keyboard = KeyboardMatrix()
    val joystick = Joystick()

    val beeper = Beeper()
    val tape = TapeDeck(beeper::setTape)
    val cpu = Z80(Bus())

    /** CPU cycles since it was switched on. */
    val cycles: Long get() = ula.frames * Ula.CYCLES_PER_FRAME + ula.cycle

    init {
        require(rom.size == ROM_SIZE) { "The ROM must be $ROM_SIZE bytes, was ${rom.size}" }
        rom.copyInto(memory)
    }

    private val wordTyping = WordTyping(this)

    /** Another ROM may not load tapes there. */
    private val hasTapeLoader = peekWord(LD_BYTES) == 0x0814

    /** BASIC's words are typed in full, not with a key each as on a real Spectrum; see [WordTyping]. */
    var typesWords = false

    /** One instruction, or an interrupt. */
    fun step() {
        if (typesWords) wordTyping.beforeStep(cpu.pc)
        if (cpu.pc == LD_BYTES && hasTapeLoader) tape.romLoads(cycles)
        val frame = ula.frames
        cpu.interruptLine = ula.interrupt
        cpu.step()
        if (ula.frames != frame) tape.catchUp(cycles)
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

    /**
     * The sound since the last time into [destination], as [Beeper.drain] does, with
     * the tape's up to now.
     */
    fun drainSound(destination: FloatArray): Int {
        tape.catchUp(cycles)
        return beeper.drain(destination, cycles)
    }

    /**
     * Puts the machine as a snapshot file describes it: [ram] from $4000 to the
     * end, and [cycle] cycles after the last interrupt. The tape stays as it is.
     */
    internal fun restore(cpu: Z80State, ram: ByteArray, border: Int, cycle: Int) {
        require(ram.size == memory.size - ROM_SIZE)
        tape.stop(cycles)
        this.cpu.loadState(cpu)
        ram.copyInto(memory, ROM_SIZE)
        ula.restart(cycle, border)
    }

    /** The RAM, from $4000 to the end. */
    internal fun ram(): ByteArray = memory.copyOfRange(ROM_SIZE, memory.size)

    /**
     * Everything needed to carry on later exactly where it is now, with the tape,
     * but without the ROM and the keys that are down.
     */
    fun saveState(): ByteArray {
        val out = StateWriter()
        for (char in STATE_NAME) out.byte(char.code)
        out.int(STATE_VERSION)
        out.int(romHash())
        cpu.saveState(out)
        out.bytes(memory, ROM_SIZE, memory.size)
        ula.saveState(out)
        out.boolean(beeper.out)
        tape.saveState(out)
        return out.toByteArray()
    }

    /**
     * Carries on from [state], which [saveState] made. Do this with a machine just
     * switched on, and throw it away if this fails.
     * @throws IllegalArgumentException if it isn't a state, is damaged, or is from another version or ROM.
     */
    fun restoreState(state: ByteArray) {
        val input = StateReader(state)
        require(state.size > STATE_NAME.length && STATE_NAME.all { input.byte() == it.code }) { "Not a Spectrum save state" }
        val version = input.int()
        require(version == STATE_VERSION) {
            "The save state is from another version of the emulator ($version, not $STATE_VERSION)"
        }
        require(input.int() == romHash()) { "The save state is from a Spectrum with another ROM" }
        cpu.restoreState(input)
        val ram = input.bytes()
        require(ram.size == memory.size - ROM_SIZE) { "The save state is damaged" }
        ram.copyInto(memory, ROM_SIZE)
        ula.restoreState(input)
        beeper.set(input.boolean(), cycles)
        tape.restoreState(input)
        require(input.atEnd) { "The save state is damaged" }
    }

    /** Tells one ROM from another. */
    private fun romHash(): Int {
        var hash = 1
        for (address in 0 until ROM_SIZE) hash = 31 * hash + memory[address]
        return hash
    }

    private inner class Bus : Z80Bus {
        override fun fetch(address: Int, refresh: Int): Int {
            ula.access(address, 4)
            return peek(address)
        }

        override fun read(address: Int): Int {
            ula.access(address, 3)
            return peek(address)
        }

        override fun write(address: Int, value: Int) {
            ula.access(address, 3)
            poke(address, value)
        }

        /**
         * The ULA answers every even port. With no tape playing, bit 6 is the
         * loudspeaker's bit, as on an issue 3 Spectrum. Of the others, a Kempston
         * joystick answers the ones with bits 5 to 7 clear, if there is one.
         */
        override fun input(port: Int): Int {
            ula.port(port)
            if (port and 1 != 0) {
                val kempston = joystick.type == JoystickType.KEMPSTON && port and 0xE0 == 0
                return if (kempston) joystick.port else ula.floatingBus()
            }
            tape.catchUp(cycles)
            tape.read(cycles, registers())
            val ear = if (tape.playing) tape.level else beeper.out
            return 0xA0 or (if (ear) 0x40 else 0) or (keyboard.read(port shr 8) and joystick.keys.read(port shr 8))
        }

        private fun registers(): Long {
            val bcde = (cpu.b shl 24) or (cpu.c shl 16) or (cpu.d shl 8) or cpu.e
            return ((bcde.toLong() and 0xFFFFFFFFL) shl 16) or (cpu.h shl 8).toLong() or cpu.l.toLong()
        }

        override fun output(port: Int, value: Int) {
            ula.port(port)
            if (port and 1 != 0) return
            ula.catchUp()
            ula.border = value and 7
            tape.catchUp(cycles)
            tape.save(value and 0x08 != 0, cycles)
            beeper.set(value and 0x10 != 0, cycles)
        }

        override fun idle(address: Int, cycles: Int) = ula.idle(address, cycles)

        override fun acknowledgeInterrupt(refresh: Int): Int {
            ula.advance(6)
            return 0xFF
        }
    }

    companion object {
        const val ROM_SIZE = 0x4000

        /** The ROM's routine that loads a block from tape. */
        private const val LD_BYTES = 0x0556

        private const val STATE_NAME = "SPECTRUMSTATE"

        /** Changes with what [saveState] writes; states from other versions can't be read. */
        private const val STATE_VERSION = 2
    }
}
