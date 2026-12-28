// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import slop.cpu.StateReader
import slop.cpu.StateWriter
import kotlin.math.absoluteValue

/**
 * Listens to the MIC socket, bit 3 of port $FE, for blocks saved as the ROM saves
 * them: a pilot tone, two sync pulses and two pulses for each bit. It hands
 * each one to [saved], from the flag to the parity byte. Whatever else a program
 * does with the bit isn't taken for a block, as it has no pilot tone. That goes
 * for blocks saved at another speed too.
 */
internal class TapeRecorder(private val saved: (ByteArray) -> Unit) {
    private enum class Phase { PILOT, SYNC, DATA }

    /** The level of the socket. */
    var level = false
        private set
    private var lastChange = 0L
    private var phase = Phase.PILOT
    private var pilots = 0

    /** The length of a bit's first pulse, once that is over; otherwise 0. */
    private var firstPulse = 0
    private var bits = 0
    private var bitCount = 0
    private var bytes = ByteArray(1024)
    private var size = 0

    /** The socket gets [level] at [now], in CPU cycles since the machine was switched on. */
    fun set(level: Boolean, now: Long) {
        if (level == this.level) return
        catchUp(now)
        this.level = level
        pulse(minOf(now - lastChange, Int.MAX_VALUE.toLong()).toInt())
        lastChange = now
    }

    /** Nothing changes after the last bit, so only time tells that a block is over. */
    fun catchUp(now: Long) {
        if (phase == Phase.DATA && now - lastChange > SILENCE) finish()
    }

    private fun pulse(length: Int) {
        when (phase) {
            Phase.PILOT -> when {
                (length - Tape.PILOT).absoluteValue < Tape.PILOT / 8 -> pilots++
                pilots >= ENOUGH_PILOTS && length in SYNC -> phase = Phase.SYNC
                else -> pilots = 0
            }
            Phase.SYNC -> {
                pilots = 0
                size = 0
                bitCount = 0
                firstPulse = 0
                phase = if (length in SYNC) Phase.DATA else Phase.PILOT
            }
            Phase.DATA -> if (firstPulse == 0) firstPulse = length else bit()
        }
    }

    private fun bit() {
        bits = (bits shl 1) or if (firstPulse > (Tape.ZERO + Tape.ONE) / 2) 1 else 0
        firstPulse = 0
        if (++bitCount < 8) return
        bitCount = 0
        if (size == bytes.size) bytes = bytes.copyOf(size * 2)
        bytes[size++] = bits.toByte()
    }

    private fun finish() {
        // The ROM doesn't always end the last pulse.
        if (firstPulse > 0) bit()
        phase = Phase.PILOT
        pilots = 0
        if (size in 2..Tape.MAX_BLOCK) saved(bytes.copyOf(size))
    }

    fun saveState(out: StateWriter) {
        out.boolean(level)
        out.long(lastChange)
        out.int(phase.ordinal)
        for (value in intArrayOf(pilots, firstPulse, bits and 0xFF, bitCount)) out.int(value)
        out.bytes(bytes, 0, size)
    }

    fun restoreState(input: StateReader) {
        level = input.boolean()
        lastChange = input.long()
        phase = Phase.entries[input.int(Phase.entries.indices)]
        pilots = input.int(0..Int.MAX_VALUE)
        firstPulse = input.int(0..Int.MAX_VALUE)
        bits = input.int(0..0xFF)
        bitCount = input.int(0..7)
        val saved = input.bytes()
        size = saved.size
        bytes = saved.copyOf(maxOf(size, 1024))
    }

    private companion object {
        /** Far fewer than a pilot tone has, and more than chance gives. */
        const val ENOUGH_PILOTS = 256
        val SYNC = 400..1100

        /** Longer than any pulse in a block, in cycles. */
        const val SILENCE = 5000
    }
}
