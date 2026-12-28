// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import spectrum.SpectrumMachine
import spectrum.Ula
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContains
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
        for (wrong in listOf("--scale 9", "--break xyz", "--disassemble 20-10", "--tape x", "--type")) {
            assertFailsWith<IllegalArgumentException>(wrong) { Options.parse(wrong.split(" ").toTypedArray()) }
        }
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
        // BORDER 2, then a program that stops at its end.
        val run = runHeadless(rom, Options(typeText = "b2\n10 p7\nr\n", frames = 1))
        assertEquals(2, run.machine.ula.border)
        assertEquals(null, run.breakpoint)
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
        val emulator = Emulator(rom, listener)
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
