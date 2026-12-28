// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import slop.cpu.Z80Debugger
import slop.cpu.Z80View
import slop.debugger.DebugSession
import slop.debugger.DebugTarget
import spectrum.JoystickMove
import spectrum.JoystickType
import spectrum.Key
import spectrum.KeyStroke
import spectrum.SpectrumMachine
import spectrum.Tape
import spectrum.Typist
import spectrum.Ula
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * What is in the tape recorder: [block] of [blocks] is at the head, counting from
 * 0, and [changed] says that programs saved something that isn't in a file yet.
 */
data class TapeStatus(
    val name: String,
    val block: Int,
    val blocks: Int,
    val playing: Boolean,
    val changed: Boolean,
    /** It can be saved as TAP. */
    val fitsTap: Boolean,
)

/**
 * Runs one Spectrum on a thread of its own in real time, a frame at a time.
 *
 * Only that thread touches the machine. Other threads talk to it through
 * [post] and read the picture through [copyFrame].
 *
 * With sound, the sound card sets the pace: writing to it waits until there is
 * room. Without, the thread sleeps until it is time for the next frame.
 *
 * With [fastTape] on it runs flat out, without sound, while a program loads from
 * tape. The program can't tell, as the tape goes as fast as the CPU.
 */
class Emulator(private val rom: ByteArray, private val sound: Boolean, private val listener: Listener) {
    interface Listener {
        /** Called on the emulation thread after each completed frame. */
        fun frameReady()

        /** Called on the emulation thread when the emulator fails and pauses. */
        fun stopped(error: Throwable)

        /** Called on the emulation thread when the machine pauses or runs again, for any reason. */
        fun pausedChanged(paused: Boolean) {}

        /** Called on the emulation thread when the debugger stops the machine. */
        fun debuggerStopped() {}

        /** Called on the emulation thread when something changes about the tape; null for no tape. */
        fun tapeChanged(status: TapeStatus?) {}
    }

    private val commands = ConcurrentLinkedQueue<(SpectrumMachine) -> Unit>()
    private val frameLock = Any()
    private val published = IntArray(Ula.WIDTH * Ula.HEIGHT)
    private var machine = SpectrumMachine(rom)
    private val typist = Typist()
    private var thread: Thread? = null

    /** Breakpoints, stepping and snapshots; only the emulation thread touches it. */
    private val debug = DebugSession(Z80Debugger { machine.peek(it) }) { Z80View(it, machine::peek) }

    /** The debugger stopped the machine partway through a frame. */
    private var frameUnfinished = false
    private var reportedPaused = false
    private var reportedTape: TapeStatus? = null

    /** When a picture was last published, in nanoseconds. */
    private var lastPublished = 0L

    /** The frame in which each move of the joystick was made, and those to end once they have lasted long enough. */
    private val joystickSince = LongArray(JoystickMove.entries.size)
    private val joystickEnding = mutableSetOf<JoystickMove>()

    /** For the debugger window: its requests reach [debug] through the command queue. */
    val debugTarget: DebugTarget = debug.target(
        post = { block -> post { block() } },
        cpu = { machine.cpu },
        setPaused = { paused = it },
    )

    @Volatile private var running = false
    @Volatile var paused = false

    /** BASIC's words are typed in full, as [SpectrumMachine.typesWords] says. */
    @Volatile var typesWords = false
        set(value) {
            field = value
            post { it.typesWords = value }
        }

    /** From 0 to 1. */
    @Volatile var volume = 1f

    /** Tapes load as fast as the host can. */
    @Volatile var fastTape = true

    /** The tape starts and stops by itself, as [spectrum.TapeDeck.automatic] says. */
    @Volatile var automaticTape = true
        set(value) {
            field = value
            post { it.tape.automatic = value }
        }

    /** The interface the joystick is on, or null for no joystick. */
    @Volatile var joystick: JoystickType? = null
        set(value) {
            field = value
            post {
                joystickEnding.clear()
                it.joystick.type = value
            }
        }

    fun start() {
        check(thread == null)
        running = true
        thread = Thread(::run, "spectrum-emulation").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stop() {
        running = false
        thread?.join(1000)
        thread = null
    }

    /** Runs [command] on the emulation thread before the next frame. */
    fun post(command: (SpectrumMachine) -> Unit) { commands += command }

    /** The person presses or lets go of the key that stands for CAPS SHIFT or SYMBOL SHIFT. */
    fun shift(key: Key, down: Boolean) = post { typist.shift(key, down) }

    /** The host's key [hostKey] goes down, and stands for [strokes]. */
    fun keyDown(hostKey: Int, strokes: List<KeyStroke>) = post { typist.keyDown(hostKey, strokes) }

    fun keyUp(hostKey: Int) = post { typist.keyUp(hostKey) }

    /** Presses and lets go of [stroke], as for a menu. */
    fun tap(stroke: KeyStroke) = post { typist.tap(stroke) }

    /** Types [text] as [Typist.type] does. */
    fun type(text: String) = post { typist.type(text) }

    /** The joystick starts or stops with [move]. */
    fun joystick(move: JoystickMove, down: Boolean) = post {
        if (down) {
            joystickEnding -= move
            joystickSince[move.ordinal] = it.ula.frames
            it.joystick.set(move, true)
        } else {
            joystickEnding += move
        }
    }

    /** Lets go of every key and the joystick, for when the host's key-up events may be lost. What [type] still has to type goes on. */
    fun releaseAll() = post {
        typist.releaseHeld(it.keyboard)
        joystickEnding.clear()
        it.joystick.releaseAll()
    }

    /** Puts [tape] in the recorder, at its start, or takes out the one in it. */
    fun insertTape(tape: Tape?) = post { it.tape.tape = tape }

    /** Puts [tape] in the recorder and types the command that loads its first program. */
    fun loadAndRun(tape: Tape) {
        insertTape(tape)
        typeLoad()
    }

    /** Types the command that loads the next program on the tape. */
    fun typeLoad() = post { typist.type(Options.loadCommand(it.typesWords)) }

    fun playTape() = post { it.tape.play(it.cycles) }
    fun stopTape() = post { it.tape.stop(it.cycles) }
    fun rewindTape() = post { it.tape.rewind(it.cycles) }

    /** Saves the tape to [file], then tells [done], on the emulation thread, what went wrong if it did. */
    fun saveTape(file: File, done: (IOException?) -> Unit) = post { machine ->
        done(attempt { machine.tape.tape?.let { TapeFile.save(it, file) } })
    }

    /** Switches off and on: a 48K Spectrum has no reset button. The tape is rewound. */
    fun powerCycle() = replaceMachine(SpectrumMachine(rom), keepTape = true)

    /**
     * Carries on with [fresh], such as one from [StateFile.load], in place of the
     * machine running now. With [keepTape] it gets the tape that is in now.
     */
    fun replaceMachine(fresh: SpectrumMachine, keepTape: Boolean = false) = post {
        typist.cancel(it.keyboard)
        joystickEnding.clear()
        fresh.typesWords = typesWords
        fresh.joystick.type = joystick
        fresh.tape.automatic = automaticTape
        if (keepTape) fresh.tape.tape = it.tape.tape
        machine = fresh
        frameUnfinished = false
        debug.debugger.resume()
        paused = false
    }

    /** Saves the machine as [StateFile.save] does, then tells [done], on the emulation thread, what went wrong if it did. */
    fun saveState(file: File, done: (IOException?) -> Unit) = post { machine -> done(attempt { StateFile.save(machine, file) }) }

    private fun attempt(action: () -> Unit): IOException? = try {
        action()
        null
    } catch (e: IOException) {
        e
    }

    /** Saves the machine as [stop] left it. */
    fun saveStateAfterStop(file: File) {
        check(thread == null) { "Stop the emulator first" }
        StateFile.save(machine, file)
    }

    fun copyFrame(destination: IntArray) {
        synchronized(frameLock) { published.copyInto(destination) }
    }

    private fun fail(error: Exception) {
        paused = true
        debug.stopped(error.message ?: error.toString())
        listener.stopped(error)
    }

    private fun run() {
        val audio = if (sound) AudioOutput.open(SAMPLE_RATE, SAMPLE_RATE / 15) else null
        try {
            runWith(audio)
        } finally {
            audio?.close()
        }
    }

    private fun runWith(audio: AudioOutput?) {
        val samples = FloatArray(SAMPLE_RATE / 10)
        var soundMachine: SpectrumMachine? = null
        var paceStart = System.nanoTime()
        var paceCycles = 0L
        while (running) {
            try {
                while (true) (commands.poll() ?: break)(machine)
            } catch (e: Exception) {
                fail(e)
            }
            if (audio != null && machine !== soundMachine) {
                machine.beeper.startSampling(SAMPLE_RATE, samples.size, machine.cycles)
                soundMachine = machine
            }
            val isPaused = paused
            if (isPaused != reportedPaused) {
                reportedPaused = isPaused
                debug.pausedChanged(isPaused)
                listener.pausedChanged(isPaused)
            }
            reportTape()
            debug.tick(machine.cpu, isPaused, machine.ula.frames)
            if (isPaused) {
                audio?.rest()
                Thread.sleep(10)
                paceStart = System.nanoTime()
                paceCycles = 0
                continue
            }
            val before = machine.cycles
            val fast = fastTape && machine.tape.loading(before)
            try {
                runFrame(fast)
            } catch (e: Exception) {
                fail(e)
                continue
            }
            if (fast) {
                if (audio != null) machine.drainSound(samples)
                audio?.rest()
                paceStart = System.nanoTime()
                paceCycles = 0
                continue
            }
            if (audio != null) {
                audio.write(samples, machine.drainSound(samples), volume)
                continue
            }
            paceCycles += machine.cycles - before
            val ahead = paceStart + paceCycles * 1_000_000_000 / Ula.CYCLES_PER_SECOND - System.nanoTime()
            if (ahead > 0) {
                Thread.sleep(ahead / 1_000_000, (ahead % 1_000_000).toInt())
            } else if (ahead < -100_000_000) {
                // The host was busy: don't try to catch up.
                paceStart = System.nanoTime()
                paceCycles = 0
            }
        }
    }

    private fun reportTape() {
        val deck = machine.tape
        val status = deck.tape?.let { TapeStatus(it.name, deck.block, it.blocks.size, deck.playing, it.changed, it.fitsTap) }
        if (status == reportedTape) return
        reportedTape = status
        listener.tapeChanged(status)
    }

    /**
     * Runs to the end of the frame, or until the debugger stops the machine, and
     * shows the picture; when running [fast], only as often as at normal speed.
     */
    private fun runFrame(fast: Boolean) {
        val machine = machine
        val cpu = machine.cpu
        if (!frameUnfinished) {
            typist.onFrame(machine)
            joystickEnding.removeAll { move ->
                val over = machine.ula.frames >= joystickSince[move.ordinal] + JOYSTICK_FRAMES
                if (over) machine.joystick.set(move, false)
                over
            }
        }
        frameUnfinished = !machine.runFrame({ debug.shouldStop(cpu) }, { debug.stepped(cpu) })
        val now = System.nanoTime()
        if (fast && !frameUnfinished && now - lastPublished < 20_000_000) return
        lastPublished = now
        // Partway through a frame, show what is drawn so far.
        if (frameUnfinished) machine.ula.catchUp()
        synchronized(frameLock) { machine.ula.pixels.copyInto(published) }
        listener.frameReady()
        if (frameUnfinished) {
            paused = true
            listener.debuggerStopped()
        }
    }

    private companion object {
        const val SAMPLE_RATE = 48_000

        /** The least a move of the joystick lasts, so that a game sees it. */
        const val JOYSTICK_FRAMES = 2
    }
}
