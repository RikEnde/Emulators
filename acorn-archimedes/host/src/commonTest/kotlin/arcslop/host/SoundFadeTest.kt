// SPDX-FileCopyrightText: 2026 The Beebslop contributors
// SPDX-FileCopyrightText: 2026 The Arcslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SoundFadeTest {
    @Test
    fun soundFadesInAfterADelayAndOutWhenItStops() {
        val fade = SoundFade(delay = 2, ramp = 4)
        val samples = FloatArray(16) { if (it % 2 == 0) 1f else -1f }
        fade.apply(samples, 8)
        // Silent for 2 frames, then a quarter, a half, three quarters, then all.
        assertEquals(listOf(0f, 0f, 0f, 0f, 0f, 0f, 0.25f, -0.25f, 0.5f, -0.5f, 0.75f, -0.75f, 1f, -1f, 1f, -1f), samples.toList().map(::unsigned))

        val end = fade.rest()
        assertEquals(listOf(0.75f, -0.75f, 0.5f, -0.5f, 0.25f, -0.25f, 0f, 0f), end.toList().map(::unsigned))
        assertTrue(fade.rest().isEmpty(), "nothing more once it is silent")
    }

    /** -1 faded to nothing is -0, which equals 0 as a sound but not in a list. */
    private fun unsigned(sample: Float) = sample + 0f
}
