// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import slop.cpu.Z80Debugger
import slop.cpu.Z80View
import slop.debugger.DebugSession
import slop.debugger.DebugTarget
import spectrum.Key
import spectrum.KeyStroke
import spectrum.SpectrumMachine
import spectrum.Typist
import spectrum.Ula
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Runs one Spectrum on a thread of its own in real time, a frame at a time.
 *
 * Only that thread touches the machine. Other threads talk to it through
 * [post] and read the picture through [copyFrame].
 *
 * With sound, the sound card sets the pace: writing to it waits until there is
 * room. Without, the thread sleeps until it is time for the next frame.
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

    /** Lets go of every key, for when the host's key-up events may be lost. What [type] still has to type goes on. */
    fun releaseAll() = post { typist.releaseHeld(it.keyboard) }

    /** Switches off and on: a 48K Spectrum has no reset button. */
    fun powerCycle() = replaceMachine(SpectrumMachine(rom))

    /** Carries on with [fresh], such as one from [StateFile.load], in place of the machine running now. */
    fun replaceMachine(fresh: SpectrumMachine) = post {
        typist.cancel(it.keyboard)
        fresh.typesWords = typesWords
        machine = fresh
        frameUnfinished = false
        debug.debugger.resume()
        paused = false
    }

    /** Hands [receive] the machine's state, on the emulation thread. */
    fun saveState(receive: (ByteArray) -> Unit) = post { receive(it.saveState()) }

    /** The state of the machine as [stop] left it. */
    fun stateAfterStop(): ByteArray {
        check(thread == null) { "Stop the emulator first" }
        return machine.saveState()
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
            debug.tick(machine.cpu, isPaused, machine.ula.frames)
            if (isPaused) {
                audio?.rest()
                Thread.sleep(10)
                paceStart = System.nanoTime()
                paceCycles = 0
                continue
            }
            val before = machine.cycles
            try {
                runFrame()
            } catch (e: Exception) {
                fail(e)
                continue
            }
            if (audio != null) {
                audio.write(samples, machine.beeper.drain(samples, machine.cycles), volume)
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

    /** Runs to the end of the frame, or until the debugger stops the machine, and shows the picture. */
    private fun runFrame() {
        val machine = machine
        val cpu = machine.cpu
        if (!frameUnfinished) typist.onFrame(machine)
        frameUnfinished = !machine.runFrame({ debug.shouldStop(cpu) }, { debug.stepped(cpu) })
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
    }
}
