// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.host

import appleiislop.apple2.Apple2Machine
import appleiislop.apple2.Apple2Model
import appleiislop.apple2.Apple2Snapshot
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The [Emulator] running in real time, as the window drives it. */
class EmulatorTest {
    private val roms = Roms.load(File(System.getProperty("appleiislop.romDirectory")))
    private val disks = File(System.getProperty("appleiislop.diskDirectory"))
    private val directory = Files.createTempDirectory("appleiislop").toFile()
    private val running = ArrayList<Emulator>()

    private fun emulator(stopped: (Throwable) -> Unit = {}): Emulator = Emulator(
        newMachine = { roms.newMachine(Apple2Model.APPLE_II_PLUS) },
        soundEnabled = false,
        listener = object : Emulator.Listener {
            override fun frameReady(frameCount: Long) {}
            override fun stopped(error: Throwable) = stopped(error)
        },
    ).also { running += it }

    @AfterTest
    fun cleanUp() {
        for (emulator in running) emulator.stop()
        directory.deleteRecursively()
    }

    /** Runs [block] on [emulator]'s thread and waits for it. */
    private fun <T> Emulator.onThread(block: (Apple2Machine) -> T): T {
        var result: T? = null
        val done = CountDownLatch(1)
        post {
            result = block(it)
            done.countDown()
        }
        check(done.await(10, TimeUnit.SECONDS)) { "The emulator didn't answer" }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun Emulator.screen(): List<String> = onThread { it.textLines() }

    private fun Emulator.waitFor(seconds: Int, done: (List<String>) -> Boolean) {
        val until = System.nanoTime() + seconds * 1_000_000_000L
        while (!done(screen())) {
            check(System.nanoTime() < until) { "timed out:\n" + screen().joinToString("\n") }
            Thread.sleep(100)
        }
    }

    /** Waits for [command] to have been typed and BASIC to be ready for the next. */
    private fun Emulator.waitForPrompt(seconds: Int, command: String) = waitFor(seconds) { lines ->
        lines.any { it.trim() == "]$command" } && lines.last { it.isNotBlank() }.trim() == "]"
    }

    @Test
    fun aFailingCommandPausesTheMachineAndLaterOnesStillRun() {
        val reported = CompletableFuture<Throwable>()
        val emulator = emulator { reported.complete(it) }
        emulator.start()
        emulator.post { throw IllegalStateException("no such thing") }
        assertEquals("no such thing", reported.get(5, TimeUnit.SECONDS).message)
        assertTrue(emulator.paused)

        val later = CompletableFuture<Boolean>()
        emulator.post { later.complete(true) }
        assertTrue(later.get(5, TimeUnit.SECONDS))
    }

    @Test
    fun theResumeStateReadsItsDiskFromTheFile() {
        val file = File(directory, "work.dsk")
        disks.resolve("dos33-master.dsk").copyTo(file)
        val first = emulator()
        first.insertDisk(0, DiskFile.load(file), file)
        first.start()
        first.type("10 PRINT 6*7\n", delayFrames = 6 * 60)
        first.waitForPrompt(30, "10 PRINT 6*7")
        first.type("SAVE PROG\n")
        first.waitForPrompt(30, "SAVE PROG")
        first.stop()
        val snapshot = Apple2Snapshot.parse(first.snapshotAfterStop(mapOf("disk0.name" to "work.dsk"), embedDisks = false).toBytes())
        assertNull(snapshot.disks[0], "the disk stays in its file")
        assertEquals(file.absolutePath, snapshot.notes["disk0.file"])

        val second = emulator()
        var missing: List<String>? = null
        var error: Exception? = null
        second.restore(snapshot, { roms.newMachine(Apple2Model.APPLE_II_PLUS) }) { m, e ->
            missing = m
            error = e
        }
        second.start()
        second.type("NEW\nLOAD PROG\n")
        second.waitForPrompt(30, "LOAD PROG")
        second.type("RUN\n")
        second.waitFor(5) { lines -> lines.any { it.trim() == "42" } }
        assertNull(error)
        assertEquals(emptyList(), missing)

        // A disk file that has gone leaves its drive empty, and says so.
        assertTrue(file.delete())
        val third = emulator()
        third.restore(snapshot, { roms.newMachine(Apple2Model.APPLE_II_PLUS) }) { m, _ -> missing = m }
        third.start()
        third.onThread { assertNull(it.disk!!.drives[0].disk) }
        assertEquals(listOf(file.absolutePath), missing)
    }
}
