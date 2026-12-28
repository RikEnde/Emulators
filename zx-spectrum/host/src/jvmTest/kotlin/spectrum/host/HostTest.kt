// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import spectrum.JoystickMove
import spectrum.JoystickType
import spectrum.SpectrumMachine
import spectrum.Tape
import spectrum.Ula
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HostTest {
    private val rom = loadRom(null)
    private val programs = File(System.getProperty("spectrum.programs"))

    private class Waiter : Emulator.Listener {
        val stopped = CountDownLatch(1)
        val loaded = CompletableFuture<TapeStatus>()
        override fun frameReady() {}
        override fun stopped(error: Throwable) = throw error
        override fun debuggerStopped() = stopped.countDown()
        override fun tapeChanged(status: TapeStatus?) {
            if (status != null && status.block == status.blocks) loaded.complete(status)
        }
    }

    private fun inDirectory(test: (File) -> Unit) {
        val directory = Files.createTempDirectory("spectrum").toFile()
        try {
            test(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun readsTheOptions() {
        val options = Options.parse(arrayOf("--scale", "3", "--type", "p1\\n", "--break", "$028E", "--break", "1303"))
        assertEquals(3, options.scale)
        assertEquals("p1\n", options.typeText)
        assertEquals(listOf(0x028E, 0x1303), options.breakpoints)
        assertEquals(false, options.headless)
        assertEquals(0x10..0x20, Options.parse(arrayOf("--disassemble", "10-20")).disassemble)
        val loading = Options.parse(arrayOf("--run", "a.tap", "--real-tape-speed", "--joystick", "sinclair2", "--type", "y"))
        assertEquals(File("a.tap"), loading.run)
        assertEquals("load \"\"\ny", loading.typing)
        assertEquals("j\"\"\ny", loading.copy(typesWords = false).typing)
        assertEquals("y", loading.copy(run = null, tape = File("a.tap")).typing)
        assertEquals(false, loading.fastTape)
        assertEquals(JoystickType.SINCLAIR_2, loading.joystick)
        assertEquals(null, Options.parse(arrayOf("--joystick", "none")).joystick)
        assertEquals(0, Options.parse(arrayOf("--debug-port", "0")).debugPort)
        for (wrong in listOf(
            "--scale 9", "--break xyz", "--disassemble 20-10", "--tapes x", "--state", "--type", "--joystick atari",
            "--debug-port x", "--debug-port 0 --screenshot x", "--run x --tape y", "--run x --state y",
        )) {
            assertFailsWith<IllegalArgumentException>(wrong) { Options.parse(wrong.split(" ").toTypedArray()) }
        }
    }

    @Test
    fun carriesOnFromLastTimeUnlessToldWhatToStartWith() {
        fun resumes(vararg args: String) = Options.parse(arrayOf(*args)).resumes
        assertTrue(resumes())
        assertTrue(resumes("--scale", "3", "--no-sound"))
        for (option in listOf("--state", "--type", "--screenshot", "--run", "--tape")) assertEquals(false, resumes(option, "x"), option)
        assertEquals(false, resumes("--debug-port", "0"))
    }

    @Test
    fun savesAndLoadsAState() = inDirectory { directory ->
        val file = File(directory, "new/game.${StateFile.EXTENSION}")
        val machine = runHeadless(rom, Options(typeText = "border 2\n")).machine
        repeat(2) { StateFile.save(machine, file) }
        assertEquals(listOf(file.name), file.parentFile.list()!!.toList(), "no temporary file is left")
        assertContentEquals(machine.saveState(), StateFile.load(file, rom).saveState())
        assertEquals(2, runHeadless(rom, Options(state = file, frames = 1)).machine.ula.border)

        val snapshot = File(directory, "game.Z80")
        StateFile.save(machine, snapshot)
        // The format has no place for WZ.
        assertEquals(machine.cpu.state().copy(wz = 0), StateFile.load(snapshot, rom).cpu.state())
        assertEquals(2, runHeadless(rom, Options(state = snapshot, frames = 1)).machine.ula.border)
        assertContains(assertFailsWith<IOException> { StateFile.save(machine, File(directory, "game.sna")) }.message!!, ".z80")

        fun refuses(name: String, bytes: ByteArray, expected: String) {
            val wrong = File(directory, name).apply { writeBytes(bytes) }
            assertContains(assertFailsWith<IOException> { StateFile.load(wrong, rom) }.message!!, expected)
        }
        refuses("hello.bas", "10 PRINT 42".encodeToByteArray(), "not a Spectrum save state")
        refuses("half.zxstate", file.readBytes().let { it.copyOf(it.size / 2) }, "cut short")
        refuses("empty.zxstate", ByteArray(0), "cut short")
        assertFailsWith<IOException> { StateFile.load(File(directory, "short.sna").apply { writeBytes(ByteArray(9)) }, rom) }
        assertFailsWith<IOException> { StateFile.load(File(directory, "none"), rom) }
    }

    @Test
    fun tapesComeFromFilesAndSources() = inDirectory { directory ->
        val tape = TapeFile.load(File(programs, "hello.bas"))
        assertEquals("hello.bas", tape.name)
        assertEquals("Program: hello", tape.blocks[0].title)
        tape.changed = true
        for (name in listOf("copy.tap", "copy.tzx")) {
            TapeFile.save(tape, File(directory, name))
            assertEquals(name to false, tape.name to tape.changed)
            assertEquals(tape.blocks.map { it.title }, TapeFile.load(File(directory, name)).blocks.map { it.title })
        }
        for ((name, message) in mapOf("bad.asm" to "bad.asm:1: ", "bad.tap" to "bad.tap: ", "bad.txt" to "is no tape")) {
            val file = File(directory, name).apply { writeText("x y") }
            assertContains(assertFailsWith<IOException> { TapeFile.load(file) }.message!!, message)
        }
        assertFailsWith<IOException> { TapeFile.load(File(directory, "none.tap")) }
    }

    @Test
    fun aHeadlessRunLoadsAProgram() {
        val run = runHeadless(rom, Options(run = File(programs, "hello.bas"), frames = 1))
        assertEquals(1, run.machine.ula.border)
        assertTrue(run.machine.tape.atEnd)
    }

    @Test
    fun theRunningMachineLoadsFastAndSavesItsTape() = inDirectory { directory ->
        val listener = Waiter()
        val emulator = Emulator(rom, sound = false, listener)
        emulator.typesWords = true
        emulator.loadAndRun(TapeFile.load(File(programs, "greeting.asm")))
        val started = System.nanoTime()
        emulator.start()
        try {
            val status = listener.loaded.get(60, TimeUnit.SECONDS)
            assertEquals("greeting.asm", status.name)
            assertEquals(4, status.blocks)
            // At real speed this tape takes 16 seconds.
            assertTrue(System.nanoTime() - started < 14_000_000_000)

            fun save(name: String): IOException? {
                val result = CompletableFuture<List<IOException>>()
                emulator.saveTape(File(directory, name)) { result.complete(listOfNotNull(it)) }
                return result.get(60, TimeUnit.SECONDS).firstOrNull()
            }
            assertEquals(null, save("greeting.tap"))
            assertEquals(4, TapeFile.load(File(directory, "greeting.tap")).blocks.size)
            // The folder can't be made, as there is a file with its name.
            assertTrue(save("greeting.tap/no.tap") != null)

            emulator.powerCycle()
            val kept = CompletableFuture<Tape?>()
            emulator.post { kept.complete(it.tape.tape.takeIf { _ -> it.tape.block == 0 && !it.tape.playing }) }
            assertEquals("greeting.tap", kept.get(60, TimeUnit.SECONDS)?.name)
        } finally {
            emulator.stop()
        }
    }

    @Test
    fun aQuickPushOnTheJoystickIsSeen() {
        val emulator = Emulator(rom, sound = false, Waiter())
        emulator.replaceMachine(runHeadless(rom, Options()).machine)
        emulator.joystick = JoystickType.SINCLAIR_1
        emulator.joystick(JoystickMove.FIRE, true)
        emulator.joystick(JoystickMove.FIRE, false)
        emulator.start()
        try {
            // Fire is the 0 key: the ROM puts it in LAST K, once.
            Thread.sleep(500)
            val keys = CompletableFuture<List<Int>>()
            emulator.post { keys.complete(listOf(it.peek(0x5C08), it.peek(0x5C00))) }
            assertEquals(listOf('0'.code, 0xFF), keys.get(60, TimeUnit.SECONDS), "the last key, and none down now")
        } finally {
            emulator.stop()
        }
    }

    @Test
    fun theRunningMachineCanBeReplacedAndSaved() = inDirectory { directory ->
        val machine = runHeadless(rom, Options(typeText = "border 2\n")).machine
        val emulator = Emulator(rom, sound = false, Waiter())
        emulator.replaceMachine(machine)
        emulator.start()
        val saved = CountDownLatch(1)
        emulator.saveState(File(directory, "a.zxstate")) { if (it == null) saved.countDown() }
        assertTrue(saved.await(60, TimeUnit.SECONDS))
        emulator.stop()
        val last = File(directory, "b.zxstate").also(emulator::saveStateAfterStop)
        assertEquals(2, StateFile.load(last, rom).ula.border)
    }

    @Test
    fun refusesARomOfTheWrongSize() {
        val file = File.createTempFile("spectrum", ".rom")
        try {
            file.writeBytes(ByteArray(100))
            assertContains(assertFailsWith<IOException> { loadRom(file) }.message!!, "must be 16384 bytes")
        } finally {
            file.delete()
        }
    }

    @Test
    fun aHeadlessRunTypesAllOfTheText() {
        for (options in listOf(Options(typeText = "border 2\n10 print 7\nrun\n"), Options(typeText = "b2\n10 p7\nr\n", typesWords = false))) {
            val run = runHeadless(rom, options.copy(frames = 1))
            assertEquals(2, run.machine.ula.border)
            assertEquals(null, run.breakpoint)
        }
    }

    @Test
    fun aHeadlessRunEndsAtABreakpoint() {
        assertEquals(0x028E, runHeadless(rom, Options(breakpoints = listOf(0x028E))).breakpoint)
    }

    @Test
    fun disassemblesTheRom() {
        assertContains(disassemble(SpectrumMachine(rom), 0..7), "JP $11CB")
    }

    @Test
    fun theDebuggerStopsTheRunningMachineAtABreakpoint() {
        val listener = Waiter()
        val emulator = Emulator(rom, sound = false, listener)
        emulator.debugTarget.setBreakpoint(0x028E, true)
        emulator.start()
        try {
            assertTrue(listener.stopped.await(60, TimeUnit.SECONDS))
            assertTrue(emulator.paused)
            val pc = CountDownLatch(1)
            emulator.post { if (it.cpu.pc == 0x028E) pc.countDown() }
            assertTrue(pc.await(60, TimeUnit.SECONDS))
            assertEquals(Ula.WIDTH * Ula.HEIGHT, IntArray(Ula.WIDTH * Ula.HEIGHT).also(emulator::copyFrame).size)
        } finally {
            emulator.stop()
        }
    }
}
