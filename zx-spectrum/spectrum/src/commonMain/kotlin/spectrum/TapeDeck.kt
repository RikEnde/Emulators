// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import slop.cpu.StateReader
import slop.cpu.StateWriter
import kotlin.math.absoluteValue

/**
 * The cassette recorder on the EAR and MIC sockets.
 *
 * A Spectrum can't start or stop it, so the person has to press the buttons at
 * the right moment. While [automatic] is on, this does that for them: the tape
 * starts when the ROM or a program's own loader begins to listen, and stops
 * before the next block if nobody does any more.
 *
 * It needs no record button either. Any block a program saves goes at the end of
 * the tape, or on a blank one if there is none. That changes no file.
 *
 * Times are CPU cycles since the machine was switched on. Like the beeper, the
 * tape is only moved when somebody looks: call [catchUp] before using [level].
 *
 * @param changed is told each change of the signal, played or saved, and when it was.
 */
class TapeDeck(private val changed: (level: Boolean, time: Long) -> Unit) {
    /** The tape in it. A new one is at its start and doesn't play yet. */
    var tape: Tape? = null
        set(value) {
            field = value
            playing = false
            toStart()
        }

    /** Starts and stops by itself. */
    var automatic = true

    var playing = false
        private set

    /** The signal from the tape. */
    var level = false
        private set

    /** What it will be in the next pulse. */
    private var nextLevel = false

    /** The block at the head, or the number of blocks at the end of the tape. */
    var block = 0
        private set

    /** The pulse at the head, or -1 before the block. */
    private var pulse = -1

    /** When this pulse is over; while the tape stands still, how much of it is left. */
    private var pulseEnd = 0L

    private var loopStart = 0
    private var loopsLeft = 0

    /** Nobody pressed play. */
    private var startedItself = false

    /** Somebody is listening until then, as far as is known. */
    private var listenedUntil = 0L

    /** How often port $FE was read in a row by something that looks like a loader. */
    private var loaderReads = 0
    private var lastRead = 0L
    private var lastRegisters = 0L

    private val recorder = TapeRecorder { data ->
        // Not through the setter: a tape at its end stays there, before the new block.
        val tape = tape ?: Tape.blank().also { tape = it }
        tape.add(data)
    }

    val atEnd: Boolean get() = block >= (tape?.blocks?.size ?: 0)

    /** The tape plays and a loader is listening, so there is a point in hurrying. */
    fun loading(now: Long): Boolean = playing && now < listenedUntil

    /** The level at the MIC socket, bit 3 of port $FE. */
    fun save(level: Boolean, now: Long) = recorder.set(level, now).also { tell(now) }

    fun play(now: Long) = start(now, itself = false)

    fun stop(now: Long) {
        catchUp(now)
        if (playing) stopAt(now)
    }

    fun rewind(now: Long) {
        stop(now)
        toStart()
    }

    private fun toStart() {
        block = 0
        pulse = -1
        pulseEnd = 0
        loopsLeft = 0
    }

    private fun start(now: Long, itself: Boolean) {
        if (playing || atEnd) return
        playing = true
        startedItself = itself
        pulseEnd += now
    }

    private fun stopAt(time: Long) {
        playing = false
        pulseEnd = maxOf(0, pulseEnd - time)
    }

    /** Moves the tape to [now]. */
    fun catchUp(now: Long) {
        while (playing && pulseEnd <= now) advance()
        recorder.catchUp(now)
    }

    /** The ROM starts to load a block. */
    fun romLoads(now: Long) {
        // It waits a second before it listens.
        listenedUntil = maxOf(listenedUntil, now + ROM_WAITS)
        if (automatic) start(now, itself = true)
    }

    /**
     * Port $FE is read, with [registers] in B, C, D, E, H and L. Loaders measure
     * pulses by reading it in a tight loop that counts in one of those. A program
     * that looks at the keyboard doesn't.
     */
    fun read(now: Long, registers: Long) {
        val since = now - lastRead
        if (since > LOADER_PAUSES) loaderReads = 0
        if (since <= LOADER_READS && oneCounts(registers, lastRegisters)) loaderReads++
        lastRead = now
        lastRegisters = registers
        if (loaderReads < ENOUGH_READS) return
        listenedUntil = maxOf(listenedUntil, now + 2 * Ula.CYCLES_PER_FRAME)
        if (automatic) start(now, itself = true)
    }

    private fun oneCounts(now: Long, before: Long): Boolean {
        if (now == before) return false
        for (shift in 0..40 step 8) {
            val difference = ((now shr shift).toInt() - (before shr shift).toInt()).toByte().toInt()
            if (difference.absoluteValue == 1) return true
        }
        return false
    }

    /** The pulse at the head is over. */
    private fun advance() {
        val time = pulseEnd
        var steps = 0
        while (true) {
            val content = tape?.blocks?.getOrNull(block)?.content
            if (content is TapeContent.Signal && pulse + 1 < content.count) {
                if (pulse < 0 && startedItself && time >= listenedUntil) return stopAt(time)
                pulse++
                setLevel(content.level(pulse, nextLevel), time)
                nextLevel = content.next(pulse, level)
                pulseEnd = time + content.length(pulse)
                return
            }
            // A tape can jump or loop for ever without a sound.
            if (content == null || ++steps > 100_000) {
                block = tape?.blocks?.size ?: 0
                setLevel(nextLevel, time)
                return stopAt(time)
            }
            pulse = -1
            block++
            when (content) {
                TapeContent.Stop -> {
                    // Whoever was listening has what they wanted.
                    listenedUntil = time
                    loaderReads = 0
                    return stopAt(time)
                }
                is TapeContent.LoopStart -> {
                    loopStart = block
                    loopsLeft = content.times
                }
                TapeContent.LoopEnd -> if (loopsLeft > 1) {
                    loopsLeft--
                    block = loopStart
                }
                is TapeContent.Jump -> block = maxOf(0, block - 1 + content.blocks)
                is TapeContent.SetLevel -> nextLevel = content.high
                TapeContent.Info, is TapeContent.Signal -> {}
            }
        }
    }

    private fun setLevel(level: Boolean, time: Long) {
        this.level = level
        tell(time)
    }

    private fun tell(time: Long) = changed(level != recorder.level, time)

    fun saveState(out: StateWriter) {
        val tape = tape
        out.boolean(tape != null)
        if (tape != null) {
            out.string(tape.name)
            out.bytes(tape.toTzx())
            out.boolean(tape.changed)
        }
        for (flag in booleanArrayOf(playing, level, nextLevel, startedItself)) out.boolean(flag)
        for (value in intArrayOf(block, pulse, loopStart, loopsLeft, loaderReads)) out.int(value)
        for (value in longArrayOf(pulseEnd, listenedUntil, lastRead, lastRegisters)) out.long(value)
        recorder.saveState(out)
    }

    fun restoreState(input: StateReader) {
        tape = if (input.boolean()) {
            val name = input.string()
            Tape.parse(input.bytes(), name).also { it.changed = input.boolean() }
        } else {
            null
        }
        playing = input.boolean()
        level = input.boolean()
        nextLevel = input.boolean()
        startedItself = input.boolean()
        val blocks = tape?.blocks.orEmpty()
        block = input.int(0..blocks.size)
        pulse = input.int(-1..Int.MAX_VALUE)
        val content = blocks.getOrNull(block)?.content
        require(pulse == -1 || content is TapeContent.Signal && pulse < content.count) { "The save state is damaged" }
        loopStart = input.int(0..blocks.size)
        loopsLeft = input.int(0..0xFFFF)
        loaderReads = input.int(0..Int.MAX_VALUE)
        pulseEnd = input.long()
        listenedUntil = input.long()
        lastRead = input.long()
        lastRegisters = input.long()
        recorder.restoreState(input)
        tell(0)
    }

    private companion object {
        /** A little over the second that the ROM waits before it listens. */
        const val ROM_WAITS = Ula.CYCLES_PER_SECOND * 5 / 4

        /** The most cycles from one read to the next in a loader's loop, and between two such loops. */
        const val LOADER_READS = 500
        const val LOADER_PAUSES = 1500
        const val ENOUGH_READS = 20
    }
}
