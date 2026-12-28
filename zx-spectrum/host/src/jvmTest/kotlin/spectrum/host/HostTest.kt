// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import spectrum.SpectrumMachine
import spectrum.Ula
import java.io.File
import java.io.IOException
import java.nio.file.Files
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

    private class Waiter : Emulator.Listener {
        val stopped = CountDownLatch(1)
        override fun frameReady() {}
        override fun stopped(error: Throwable) = throw error
        override fun debuggerStopped() = stopped.countDown()
    }

    @Test
    fun readsTheOptions() {
        val options = Options.parse(arrayOf("--scale", "3", "--type", "p1\\n", "--break", "$028E", "--break", "1303"))
        assertEquals(3, options.scale)
        assertEquals("p1\n", options.typeText)
        assertEquals(listOf(0x028E, 0x1303), options.breakpoints)
        assertEquals(false, options.headless)
        assertEquals(0x10..0x20, Options.parse(arrayOf("--disassemble", "10-20")).disassemble)
        for (wrong in listOf("--scale 9", "--break xyz", "--disassemble 20-10", "--tape x", "--state", "--type")) {
            assertFailsWith<IllegalArgumentException>(wrong) { Options.parse(wrong.split(" ").toTypedArray()) }
        }
    }

    @Test
    fun carriesOnFromLastTimeUnlessToldWhatToStartWith() {
        fun resumes(vararg args: String) = Options.parse(arrayOf(*args)).resumes
        assertTrue(resumes())
        assertTrue(resumes("--scale", "3", "--no-sound"))
        for (option in listOf("--state", "--type", "--screenshot")) assertEquals(false, resumes(option, "x"), option)
    }

    @Test
    fun savesAndLoadsAState() {
        val directory = Files.createTempDirectory("spectrum").toFile()
        try {
            val file = File(directory, "new/game.${StateFile.EXTENSION}")
            val machine = runHeadless(rom, Options(typeText = "border 2\n")).machine
            repeat(2) { StateFile.save(machine.saveState(), file) }
            assertEquals(listOf(file.name), file.parentFile.list()!!.toList(), "no temporary file is left")
            assertContentEquals(machine.saveState(), StateFile.load(file, rom).saveState())
            assertEquals(2, runHeadless(rom, Options(state = file, frames = 1)).machine.ula.border)

            fun refuses(name: String, bytes: ByteArray, expected: String) {
                val wrong = File(directory, name).apply { writeBytes(bytes) }
                assertContains(assertFailsWith<IOException> { StateFile.load(wrong, rom) }.message!!, expected)
            }
            refuses("hello.bas", "10 PRINT 42".encodeToByteArray(), "not a Spectrum save state")
            refuses("half.zxstate", file.readBytes().let { it.copyOf(it.size / 2) }, "cut short")
            refuses("empty.zxstate", ByteArray(0), "cut short")
            assertFailsWith<IOException> { StateFile.load(File(directory, "none"), rom) }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun theRunningMachineCanBeReplacedAndSaved() {
        val machine = runHeadless(rom, Options(typeText = "border 2\n")).machine
        val emulator = Emulator(rom, sound = false, Waiter())
        emulator.replaceMachine(machine)
        emulator.start()
        val saved = CountDownLatch(1)
        emulator.saveState { saved.countDown() }
        assertTrue(saved.await(60, TimeUnit.SECONDS))
        emulator.stop()
        val copy = SpectrumMachine(rom).apply { restoreState(emulator.stateAfterStop()) }
        assertEquals(2, copy.ula.border)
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
