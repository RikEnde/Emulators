// SPDX-FileCopyrightText: 2026 The Beebslop contributors
// SPDX-FileCopyrightText: 2026 The Arcslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

/**
 * Keeps sound that stops and starts from clicking. The machine can stop with
 * its output anywhere in the wave, so [rest] brings the level back to silence
 * gently. Sound then stays silent for the first [delay] samples and fades in
 * over [ramp] more, so stepping through a program during a note, which plays
 * a few samples at a time, makes no noise. Samples are interleaved, [channels]
 * to a frame; [delay] and [ramp] count frames.
 */
internal class SoundFade(private val delay: Int, private val ramp: Int, private val channels: Int = 2) {
    private var played = 0
    private val last = FloatArray(channels)

    /** Fades the first [frames] frames of [samples] in place, as far as they need it. */
    fun apply(samples: FloatArray, frames: Int) {
        for (i in 0 until frames) {
            if (played >= delay + ramp) break
            val gain = (played - delay).coerceAtLeast(0).toFloat() / ramp
            for (c in 0 until channels) samples[i * channels + c] *= gain
            played++
        }
        if (frames > 0) samples.copyInto(last, 0, (frames - 1) * channels, frames * channels)
    }

    /** The sound has stopped: returns the frames that end it, none if it is silent. */
    fun rest(): FloatArray {
        val from = last.copyOf()
        last.fill(0f)
        played = 0
        if (from.all { it == 0f }) return FloatArray(0)
        return FloatArray(ramp * channels) { from[it % channels] * (ramp - 1 - it / channels) / ramp }
    }
}
