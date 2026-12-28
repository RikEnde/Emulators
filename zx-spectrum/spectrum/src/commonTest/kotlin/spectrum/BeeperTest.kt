// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BeeperTest {
    private val beeper = Beeper().apply { startSampling(RATE, RATE, 0) }

    private fun samples(now: Long) = FloatArray(RATE).let { it.copyOf(beeper.drain(it, now)) }

    /** Changes the bit every [half] cycles for a second. */
    private fun tone(half: Int): FloatArray {
        var time = 0L
        while (time < Ula.CYCLES_PER_SECOND) {
            beeper.set(!beeper.out, time)
            time += half
        }
        return samples(Ula.CYCLES_PER_SECOND.toLong())
    }

    @Test
    fun aSecondIsTheRightNumberOfSamplesHoweverItIsTaken() {
        var count = 0
        for (now in 0L..Ula.CYCLES_PER_SECOND step 12_345) count += samples(now).size
        count += samples(Ula.CYCLES_PER_SECOND.toLong()).size
        assertEquals(RATE, count)
    }

    @Test
    fun aToneHasItsPitchAndLoudness() {
        val sound = tone(half = 1750) // 1000 Hz
        // The first of the 1000 waves starts with the sound.
        assertEquals(999, sound.toList().zipWithNext().count { (a, b) -> a < 0 && b >= 0 }, "waves after the first")
        assertTrue(sound.maxOf { abs(it) } in 0.25f..0.51f)
    }

    @Test
    fun aToneTooHighToHearMakesNoNoise() {
        val sound = tone(half = 20) // 87.5 kHz
        assertTrue(sound.drop(RATE / 5).all { abs(it) < 0.05f })
    }

    @Test
    fun aLoudspeakerAtRestIsSilentEitherWay() {
        assertTrue(samples(100_000).all { it == 0f })
        beeper.set(true, 100_000)
        assertTrue(samples(Ula.CYCLES_PER_SECOND.toLong()).drop(RATE / 5).all { abs(it) < 0.001f })
    }

    private companion object {
        const val RATE = 48_000
    }
}
