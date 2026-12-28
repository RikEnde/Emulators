// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/**
 * The loudspeaker. Bit 4 of port $FE pushes its cone out or lets it go, so a
 * program makes a tone by changing the bit in a timed loop. The sound of a tape
 * comes through it too, more softly.
 *
 * Like the ULA's picture, the sound is made afterwards: up to now, each time the
 * bit changes or the host asks. Each sample is the mean level over the 73 or so
 * cycles it covers, which keeps high tones from turning into false low ones. A
 * filter then takes out the constant part, as a loudspeaker at rest is silent
 * whichever way the bit is.
 *
 * Times are CPU cycles since the machine was switched on.
 */
class Beeper {
    /** Bit 4 of port $FE. */
    var out = false
        private set

    /** The signal of the tape, played or saved. */
    private var tape = false

    /** The sound is made up to here. */
    private var time = 0L

    private var sampleRate = 0
    private var samples = FloatArray(0)
    private var sampleCount = 0

    /** How far the next sample is: it is finished at [Ula.CYCLES_PER_SECOND], and each cycle adds [sampleRate]. */
    private var phase = 0
    private var levelSum = 0f
    private var levelCycles = 0
    private var lastInput = 0f
    private var lastOutput = 0f

    /** Bit 4 of port $FE becomes [out] at [now]. */
    fun set(out: Boolean, now: Long) {
        if (out == this.out) return
        catchUp(now)
        this.out = out
    }

    /** The signal of the tape becomes [level] at [now]. */
    fun setTape(level: Boolean, now: Long) {
        if (level == tape) return
        catchUp(now)
        tape = level
    }

    /**
     * Starts making samples, about -0.5 to 0.5, at [rate] Hz. It keeps up to
     * [capacity] for [drain]; if nobody takes them, newer ones are dropped.
     */
    fun startSampling(rate: Int, capacity: Int, now: Long) {
        require(rate in 1..200_000 && capacity > 0)
        sampleRate = rate
        samples = FloatArray(capacity)
        sampleCount = 0
        phase = 0
        levelSum = 0f
        levelCycles = 0
        lastInput = level()
        lastOutput = 0f
        time = now
    }

    /** Moves the samples up to [now] into [destination]; returns how many. */
    fun drain(destination: FloatArray, now: Long): Int {
        catchUp(now)
        val count = minOf(sampleCount, destination.size)
        samples.copyInto(destination, 0, 0, count)
        samples.copyInto(samples, 0, count, sampleCount)
        sampleCount -= count
        return count
    }

    private fun catchUp(now: Long) {
        if (sampleRate == 0) return
        while (time < now) {
            val toSampleEnd = (Ula.CYCLES_PER_SECOND - phase + sampleRate - 1) / sampleRate
            val cycles = minOf(toSampleEnd.toLong(), now - time).toInt()
            time += cycles
            levelSum += level() * cycles
            levelCycles += cycles
            phase += cycles * sampleRate
            if (phase >= Ula.CYCLES_PER_SECOND) finishSample()
        }
    }

    private fun finishSample() {
        phase -= Ula.CYCLES_PER_SECOND
        val input = levelSum / levelCycles
        lastOutput = input - lastInput + KEEP * lastOutput
        lastInput = input
        if (sampleCount < samples.size) samples[sampleCount++] = lastOutput
        levelSum = 0f
        levelCycles = 0
    }

    private fun level() = (if (out) LEVEL else 0f) + (if (tape) TAPE_LEVEL else 0f)

    private companion object {
        /** The height of the wave, of a full scale of -1 to 1. */
        const val LEVEL = 0.5f
        const val TAPE_LEVEL = 0.08f

        /** How much of a constant level is left a sample later: at 48 kHz, tones below about 40 Hz fade. */
        const val KEEP = 0.995f
    }
}
