// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.host

import appleiislop.apple2.Apple2Clock
import appleiislop.apple2.Apple2Machine
import appleiislop.apple2.Apple2Snapshot
import appleiislop.apple2.Disk
import appleiislop.apple2.KeyboardText
import appleiislop.apple2.Tape
import appleiislop.apple2.Typist
import appleiislop.apple2.Video
import slop.cpu.Cpu6502View
import slop.cpu.Debugger
import slop.debugger.DebugSession
import slop.debugger.DebugTarget
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Runs one Apple II on a dedicated thread in real time, one frame (a 60th of a
 * second) at a time. Adapted from Beebslop's.
 *
 * Only the emulation thread touches the machine. Other threads talk to it
 * through [post] and read the picture through [copyFrame]. With sound on, the
 * blocking audio device sets the pace (its sample clock is the master clock);
 * without sound, the thread sleeps to match emulated time to wall time.
 *
 * A disk inserted from a file is saved back to it when the drive's motor
 * stops after writing, when it is ejected, and when the emulator stops.
 *
 * [snapshot] saves the machine and its media for [restore] to carry on from,
 * as a save state.
 */
class Emulator(
    private var newMachine: () -> Apple2Machine,
    private val soundEnabled: Boolean,
    private val listener: Listener,
) {
    interface Listener {
        /** Called on the emulation thread after each completed frame. */
        fun frameReady(frameCount: Long)

        /** Called on the emulation thread when the machine stops on an error. */
        fun stopped(error: Throwable)

        /** Called on the emulation thread when the disk drives start or stop. */
        fun diskMotorChanged(on: Boolean) {}

        /** Called when a changed disk couldn't be written back to [file]; it stays in, unsaved. */
        fun diskSaveFailed(drive: Int, file: File, error: IOException) {}

        /** Called on the emulation thread when the machine pauses or runs again, for any reason. */
        fun pausedChanged(paused: Boolean) {}

        /** Called on the emulation thread when the debugger stops the machine. */
        fun debuggerStopped() {}
    }

    /** A disk in a drive, and the file it is saved to, if any. */
    private class Slot(val disk: Disk, var file: File?, var saved: Long)

    private val commands = ConcurrentLinkedQueue<(Apple2Machine) -> Unit>()
    private val frameLock = Any()
    private val published = IntArray(Video.WIDTH * Video.HEIGHT)
    private val typist = Typist()
    private var machine = newMachine()
    private var thread: Thread? = null
    private val slots = arrayOfNulls<Slot>(2)
    private var diskMotor = false

    /** Breakpoints, stepping and snapshots; only the emulation thread touches it. */
    private val debug = DebugSession(Debugger { machine.bus.peek(it) }) { Cpu6502View(it, machine.bus::peek) }

    /** The frame under way, if the debugger stopped the machine partway through it. */
    private var unfinished: Frame? = null
    private var reportedPaused = false

    /** For the debugger window and an editor: their requests reach [debug] through the command queue. */
    val debugTarget: DebugTarget = debug.target(
        post = { block -> post { block() } },
        cpu = { machine.cpu },
        setPaused = { paused = it },
    )

    @Volatile private var running = false
    @Volatile var paused = false
    @Volatile var volume = 1f
    @Volatile var frameCount = 0L
        private set

    /** The recorder's state for the title bar, as `PLAYING 12s`, or empty without a tape. */
    @Volatile var tapeStatus = ""
        private set

    fun start() {
        check(thread == null)
        running = true
        thread = Thread(::run, "apple2-emulation").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stop() {
        running = false
        thread?.join(1000)
        thread = null
        for (drive in slots.indices) saveDisk(drive)
    }

    /** Run [command] on the emulation thread before the next frame. */
    fun post(command: (Apple2Machine) -> Unit) { commands += command }

    /** A key goes down, making [code]; on the IIe it counts as held until [keyUp]. */
    fun press(code: Int) = post {
        it.keyboard.press(code)
        it.keyboard.keyDown = true
    }

    /** Every key is up again. */
    fun keyUp() = post { it.keyboard.keyDown = false }

    /** Push button [index], 0-2: on the IIe, buttons 0 and 1 are the Open Apple and Solid Apple keys. */
    fun setButton(index: Int, down: Boolean) = post { it.gameIo.buttons[index] = down }

    /** The IIe's CAPS LOCK key, down or up. */
    fun setCapsLock(on: Boolean) = post { it.keyboard.capsLock = on }

    /** Let go of every key and button, for when key-up events may have been lost. */
    fun releaseAll() = post {
        it.gameIo.buttons.fill(false)
        it.keyboard.keyDown = false
    }

    /** RESET: the CPU and the cards restart; RAM survives, so BASIC programs can be kept. */
    fun pressBreak() = post {
        typist.cancel()
        it.reset()
        unfinished = null
        debug.debugger.resume()
        paused = false
    }

    /** Set or clear a breakpoint, as for --break; the debugger window has [debugTarget]. */
    fun setBreakpoint(address: Int, on: Boolean) = debugTarget.setBreakpoint(address, on)

    /** Type [text]; characters the keyboard cannot type are skipped and returned. */
    fun type(text: String, delayFrames: Int = 0, iie: Boolean = false): Set<Char> {
        val skipped = text.filter { it != '\t' && it != '\r' && !KeyboardText.canType(it, iie) }.toSet()
        post { typist.enqueue(text, delayFrames, iie) }
        return skipped
    }

    fun cancelTyping() = post { typist.cancel() }

    fun insertTape(tape: Tape?) = post { it.cassette.insert(tape) }
    fun playTape() = post { it.cassette.play() }
    fun recordTape() = post { it.cassette.record() }
    fun stopTape() = post { it.cassette.stop() }
    fun rewindTape() = post { it.cassette.rewind() }

    /** The tape as a WAV file, delivered to [receive] on the emulation thread. */
    fun exportTape(receive: (ByteArray?) -> Unit) = post {
        it.cassette.stop()
        receive(it.cassette.tape?.let(TapeFile::encode))
    }

    /** Whether the machine has a disk interface (the Disk II ROM was found). */
    val hasDisks: Boolean get() = machine.disk != null

    /** Put [disk] in drive 0 or 1; if [file] is given, changes are saved to it. */
    fun insertDisk(drive: Int, disk: Disk, file: File?) = post {
        saveDisk(drive)
        slots[drive] = Slot(disk, file, disk.changes)
        it.disk?.drives?.get(drive)?.disk = disk
    }

    fun ejectDisk(drive: Int) = post {
        saveDisk(drive)
        slots[drive] = null
        it.disk?.drives?.get(drive)?.disk = null
    }

    fun setWriteProtected(drive: Int, on: Boolean) = post { slots[drive]?.disk?.writeProtected = on }

    /**
     * Write the disk in [drive] to [file], and save later changes there too.
     * [done] gets null, or the error, on the emulation thread.
     */
    fun saveDiskAs(drive: Int, file: File, done: (IOException?) -> Unit) = post {
        val slot = slots[drive]
        if (slot == null) {
            done(IOException("There is no disk in drive ${drive + 1}."))
            return@post
        }
        try {
            DiskFile.save(slot.disk, file)
            slot.file = file
            slot.saved = slot.disk.changes
            done(null)
        } catch (e: IOException) {
            done(e)
        }
    }

    /**
     * Hands [receive], on the emulation thread, the machine and its media as
     * they are between frames, with [notes] for the host. With [embedDisks]
     * off, a disk saved to a file is saved now and left out, its file named in
     * the notes, for [restore] to read again: the state to resume from does
     * that, so the file stays the disk's only copy. A named state keeps its own
     * copies, so it still works later.
     */
    fun snapshot(notes: Map<String, String>, embedDisks: Boolean, receive: (Apple2Snapshot) -> Unit) = post {
        receive(takeSnapshot(it, notes, embedDisks))
    }

    /** [snapshot] of the machine as [stop] left it, taken on the calling thread. */
    fun snapshotAfterStop(notes: Map<String, String>, embedDisks: Boolean): Apple2Snapshot {
        check(thread == null) { "Stop the emulator first" }
        return takeSnapshot(machine, notes, embedDisks)
    }

    private fun takeSnapshot(machine: Apple2Machine, notes: Map<String, String>, embedDisks: Boolean): Apple2Snapshot {
        val all = LinkedHashMap(notes)
        val disks = slots.mapIndexed { drive, slot ->
            val file = slot?.file
            if (slot == null || file == null || embedDisks) return@mapIndexed slot?.disk
            saveDisk(drive)
            if (slot.file == null) return@mapIndexed slot.disk // It couldn't be saved: keep this copy.
            all[diskFileNote(drive)] = file.absolutePath
            all[diskProtectedNote(drive)] = slot.disk.writeProtected.toString()
            null
        }
        return Apple2Snapshot.of(machine, disks, all)
    }

    /**
     * Carries on from [snapshot] on a machine [newMachine] makes, which must
     * be its model, with its disk interface, tape and disks; the ones in now
     * come out. A disk it left in a file is read from there again, write
     * protected as it was; if that fails the drive is left empty and its file
     * is named in the list [done] gets. A disk that came in the snapshot has
     * no file: Save Disk As keeps its changes. [done] gets that list, or the
     * error that kept the machine as it was, on the emulation thread.
     */
    fun restore(
        snapshot: Apple2Snapshot,
        newMachine: () -> Apple2Machine,
        done: (missing: List<String>, error: Exception?) -> Unit = { _, _ -> },
    ) = post { old ->
        val missing = ArrayList<String>()
        val disks = List(2) { drive ->
            snapshot.disks[drive]?.let { return@List Slot(it, null, it.changes) }
            val path = snapshot.notes[diskFileNote(drive)] ?: return@List null
            try {
                val file = File(path)
                val disk = DiskFile.load(file)
                if (snapshot.notes[diskProtectedNote(drive)] == "true") disk.writeProtected = true
                Slot(disk, file.takeUnless(::isBundled), disk.changes)
            } catch (e: IOException) {
                missing += path
                null
            }
        }
        val fresh = try {
            newMachine().also { fresh ->
                fresh.video.monochrome = old.video.monochrome
                fresh.cassette.insert(snapshot.tape)
                for (drive in 0..1) fresh.disk?.drives?.get(drive)?.disk = disks[drive]?.disk
                snapshot.restoreInto(fresh)
            }
        } catch (e: Exception) {
            done(emptyList(), e)
            return@post
        }
        for (drive in slots.indices) saveDisk(drive)
        this.newMachine = newMachine
        disks.toTypedArray().copyInto(slots)
        typist.cancel()
        unfinished = null
        debug.debugger.resume()
        machine = fresh
        paused = false
        done(missing, null)
    }

    /** Switch off and on with fresh RAM and chips; the tape and disks stay in. */
    fun powerCycle() = post { restart(it) }

    /**
     * Switch off, and on again as the machine [newMachine] makes, such as
     * another model. The tape and disks stay in.
     */
    fun changeMachine(newMachine: () -> Apple2Machine) = post {
        this.newMachine = newMachine
        restart(it)
    }

    private fun restart(old: Apple2Machine) {
        typist.cancel()
        unfinished = null
        debug.debugger.resume()
        machine = newMachine().also { fresh ->
            fresh.cassette.insert(old.cassette.tape)
            fresh.video.monochrome = old.video.monochrome
            fresh.keyboard.capsLock = old.keyboard.capsLock
            for (drive in slots.indices) fresh.disk?.drives?.get(drive)?.disk = slots[drive]?.disk
        }
        paused = false
    }

    /** Writes a changed disk back to its file. */
    private fun saveDisk(drive: Int) {
        val slot = slots[drive] ?: return
        val file = slot.file ?: return
        if (slot.disk.changes == slot.saved) return
        slot.saved = slot.disk.changes
        try {
            DiskFile.save(slot.disk, file)
        } catch (e: IOException) {
            // Don't keep failing: the disk stays in, and Save Disk As can still save it.
            slot.file = null
            listener.diskSaveFailed(drive, file, e)
        }
    }

    fun copyFrame(destination: IntArray) {
        synchronized(frameLock) { published.copyInto(destination) }
    }

    /** Runs what [post] queued. One that fails pauses the machine, as an error in the machine does; the rest still run. */
    private fun runCommands() {
        while (true) {
            val command = commands.poll() ?: return
            try {
                command(machine)
            } catch (e: Exception) {
                paused = true
                listener.stopped(e)
            }
        }
    }

    private fun run() {
        val audio = if (soundEnabled) AudioOutput.open(SAMPLE_RATE, SAMPLE_RATE / 15) else null
        try {
            runWith(audio)
        } finally {
            audio?.close()
        }
    }

    private fun runWith(audio: AudioOutput?) {
        val samples = FloatArray(SAMPLE_RATE / 5)
        var soundMachine: Apple2Machine? = null
        var paceStart = System.nanoTime()
        var paceTicks = 0L
        while (running) {
            runCommands()
            if (audio != null && machine !== soundMachine) {
                machine.speaker.startSampling(SAMPLE_RATE, samples.size)
                soundMachine = machine
            }
            val isPaused = paused
            if (isPaused != reportedPaused) {
                reportedPaused = isPaused
                debug.pausedChanged(isPaused)
                listener.pausedChanged(isPaused)
            }
            debug.tick(machine.cpu, isPaused, frameCount)
            if (isPaused) {
                audio?.rest()
                Thread.sleep(10)
                paceStart = System.nanoTime()
                paceTicks = 0
                continue
            }
            val elapsed = try {
                runFrame()
            } catch (e: Exception) {
                paused = true
                debug.stopped(e.message ?: e.toString())
                listener.stopped(e)
                continue
            }
            if (audio != null) {
                audio.write(samples, soundMachine!!.speaker.drainSamples(samples), volume)
                continue
            }
            paceTicks += elapsed
            val ahead = paceStart + paceTicks * NANOS_PER_TICK - System.nanoTime()
            if (ahead > 0) {
                Thread.sleep(ahead / 1_000_000, (ahead % 1_000_000).toInt())
            } else if (ahead < -100_000_000) {
                // Fell far behind (host stall): don't try to catch up.
                paceStart = System.nanoTime()
                paceTicks = 0
            }
        }
    }

    /**
     * Runs one frame and publishes the picture, or runs until the debugger stops
     * the machine partway through one; returns the elapsed machine ticks. A
     * frame the debugger stopped is finished on the next call, and its
     * once-a-frame work (typing) isn't repeated.
     */
    private fun runFrame(): Long {
        val machine = machine
        val start = machine.clock.ticks
        val frame = unfinished ?: Frame(start).also { typist.onFrame(machine) }
        val cpu = machine.cpu
        val debug = debug
        val finished = runFrame(machine, frame, { debug.shouldStop(cpu) }, { debug.stepped(cpu) })
        val elapsed = machine.clock.ticks - start
        if (!finished) {
            unfinished = frame
            paused = true
            // The frame isn't finished: show what the program has drawn so far.
            synchronized(frameLock) { machine.video.drawScreenInto(published) }
            listener.frameReady(frameCount)
            listener.debuggerStopped()
            return elapsed
        }
        unfinished = null
        synchronized(frameLock) { machine.video.pixels.copyInto(published) }
        tapeStatus = if (machine.cassette.tape == null) "" else
            "${machine.cassette.mode} ${machine.cassette.seconds.toInt()}s"
        listener.frameReady(++frameCount)
        val disks = machine.disk?.spinning == true
        if (disks != diskMotor) {
            diskMotor = disks
            listener.diskMotorChanged(disks)
            // Save when the motor stops.
            if (!disks) for (drive in slots.indices) saveDisk(drive)
        }
        if (machine.cpu.halted) {
            // Like the real machine, a jammed CPU leaves the display running and
            // only RESET recovers it. Pause so the user knows why it froze.
            paused = true
            val address = (machine.cpu.programCounter - 1) and 0xFFFF
            debug.stopped("Halted by JAM at $%04X".format(address))
            listener.stopped(IllegalStateException("The 6502 executed a JAM opcode at $%04X and halted.".format(address)))
        }
        return elapsed
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        private const val NANOS_PER_TICK = 1_000_000_000L / Apple2Clock.TICKS_PER_SECOND

        private fun diskFileNote(drive: Int) = "disk$drive.file"
        private fun diskProtectedNote(drive: Int) = "disk$drive.protected"

        /** Runs one frame; returns the elapsed machine ticks. */
        fun runFrame(machine: Apple2Machine): Long {
            val start = machine.clock.ticks
            runFrame(machine, Frame(start))
            return machine.clock.ticks - start
        }

        /**
         * Runs [frame]: a 60th of a second of machine time from its start.
         *
         * [shouldStop] is asked before each step and [stepped] told after it,
         * for a debugger. True means the frame is done; false means
         * [shouldStop] stopped it, and calling again with the same [frame]
         * carries on where it left off.
         */
        inline fun runFrame(
            machine: Apple2Machine,
            frame: Frame,
            shouldStop: () -> Boolean = { false },
            stepped: () -> Unit = {},
        ): Boolean {
            while (machine.clock.ticks - frame.start < Apple2Clock.TICKS_PER_FRAME) {
                if (shouldStop()) return false
                machine.step()
                stepped()
            }
            return true
        }
    }
}

/** A frame under way, kept across debugger stops. */
class Frame(val start: Long)
