// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

import arcslop.archimedes.ArcMachine
import arcslop.archimedes.ArcModel
import arcslop.archimedes.ArcSnapshot
import arcslop.archimedes.FloppyDisc
import arcslop.archimedes.HardDisc
import arcslop.archimedes.HardDiscInterface
import arcslop.devkit.AdfsHardDisc
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Save states on disk and through the [Emulator]: the state to resume from
 * leaves the discs in their files and reads them back from there; a named
 * state keeps its own copies.
 */
class StateFileTest {
    private val roms = Roms.load(File(System.getProperty("arcslop.romDirectory") ?: "roms"))
    private val directory = Files.createTempDirectory("acorn-archimedes").toFile()
    private val running = ArrayList<Emulator>()

    @AfterTest
    fun cleanUp() {
        for (emulator in running) emulator.stop()
        directory.deleteRecursively()
    }

    @Test
    fun savesAndLoadsAState() {
        val file = File(directory, "game.${StateFile.EXTENSION}")
        val disc = FloppyDisc.fromImage(ByteArray(FloppyDisc.Format.E.size) { it.toByte() })
        val snapshot = ArcSnapshot(
            ArcModel.A3000, byteArrayOf(1, 2, 3), listOf(null, disc, null, null), notes = mapOf("disc1.name" to "work.adf"),
        )
        StateFile.save(snapshot, file)
        assertEquals(listOf(file.name), directory.list()!!.toList(), "no temporary file is left")
        val loaded = StateFile.load(file)
        assertEquals(ArcModel.A3000, loaded.model)
        assertContentEquals(byteArrayOf(1, 2, 3), loaded.machine)
        assertContentEquals(disc.toImage(), loaded.floppies[1]!!.toImage())
        assertNull(loaded.hardDisc)
        assertEquals("work.adf", loaded.notes["disc1.name"])

        val notAState = File(directory, "disc.adf").apply { writeBytes(disc.toImage()) }
        assertFailsWith<IOException> { StateFile.load(notAState) }
    }

    @Test
    fun optionsThatSetUpTheMachineStartAfresh() {
        assertTrue(Options.parse(arrayOf()).resumes)
        assertTrue(Options.parse(arrayOf("--model", "A310", "--scale", "2")).resumes)
        assertFalse(Options.parse(arrayOf("--disc", "x.adf")).resumes)
        assertFalse(Options.parse(arrayOf("--run", "x.bas")).resumes)
        assertFalse(Options.parse(arrayOf("--type", "cat")).resumes)
        assertFalse(Options.parse(arrayOf("--screenshot", "x.png")).resumes)
        val state = Options.parse(arrayOf("--state", "game.arcstate"))
        assertFalse(state.resumes)
        assertEquals(File("game.arcstate"), state.state)
        assertFailsWith<IllegalArgumentException> { Options.parse(arrayOf("--state", "game.arcstate", "--model", "A310")) }
        assertFailsWith<IllegalArgumentException> { Options.parse(arrayOf("--state", "game.arcstate", "--disc", "x.adf")) }
        assertFailsWith<IllegalArgumentException> { Options.parse(arrayOf("--state", "game.arcstate", "--screenshot", "x.png")) }
    }

    private fun maker(model: ArcModel) = { cmos: ByteArray? -> roms.newMachine(model, null, cmos) }

    @Test
    fun aHardDiscGivenIsForTheModelsOwnController() {
        val ide = Options.parse(arrayOf("--model", "a4000", "--hd", "mine.hdf"))
        assertEquals(File("mine.hdf"), ide.hardDiscFile(HardDiscInterface.IDE))
        assertEquals("harddisc4.hdf", ide.hardDiscFile(HardDiscInterface.ST506).name)
        assertTrue(ide.hasHardDisc())
        assertFalse(ide.hasHardDisc(ArcModel.A410_1), "its controller doesn't take the disc")
        assertFalse(ide.hasHardDisc(ArcModel.A3010))
        assertEquals("idedisc4.hdf", Options.parse(arrayOf("--model", "A3020")).hardDiscFile(HardDiscInterface.IDE).name)
    }

    @Test
    fun theRamMustFitTheModel() {
        assertEquals(0x1000000, Options.parse(arrayOf("--ram", "16M", "--model", "A540")).ramSize)
        val alpha = Options.parse(arrayOf("--model", "a5000-alpha", "--ram", "8M"))
        assertEquals(ArcModel.A5000_ALPHA, alpha.model)
        val error = assertFailsWith<IllegalArgumentException> { Options.parse(arrayOf("--ram", "8M")) }
        assertEquals("--ram for the A440/1 must be one of 512K, 1M, 2M, 4M", error.message)
        assertFailsWith<IllegalArgumentException> { Options.parse(arrayOf("--ram", "1M", "--model", "A540")) }
    }

    @Test
    fun aHardDiscForTheOtherControllerIsRefused() {
        val file = File(directory, "disc.hdf")
        assertEquals(512, HardDiscFile.load(file, HardDiscInterface.IDE).sectorSize, "made blank")
        val error = assertFailsWith<IOException> { HardDiscFile.load(file, HardDiscInterface.ST506) }
        assertTrue("512-byte sectors" in error.message!!, error.message)
    }

    @Test
    fun changingTheModelKeepsEachHardDiscInItsOwnFile() {
        val st506File = File(directory, "harddisc4.hdf")
        val ideFile = File(directory, "idedisc4.hdf")
        val st506 = HardDiscFile.load(st506File, HardDiscInterface.ST506)
        val ide = HardDiscFile.load(ideFile, HardDiscInterface.IDE)
        val ideSize = ideFile.length()
        val emulator = emulator(st506, st506File)
        emulator.start()
        emulator.changeMachine(maker(ArcModel.A4000), ide, ideFile)
        emulator.onThread {
            assertEquals(ArcModel.A4000, it.model)
            assertEquals(ide, it.hdc!!.drives[0])
        }
        // The IDE drive writes a sector, as the ARM would have it do.
        emulator.onThread { machine ->
            fun port(port: Int, value: Int) = machine.ioc.write(0x3010000 + 4 * port, value shl 16)
            port(0x1F2, 1)
            port(0x1F3, 1)
            port(0x1F4, 100)
            port(0x1F5, 0)
            port(0x1F6, 0xA0)
            port(0x1F7, 0x30)
            repeat(256) { port(0x1F0, 0x5555) }
        }
        emulator.stop()
        assertEquals(ideSize, ideFile.length())
        assertEquals(0x55, ideFile.readBytes()[100 * 0x10000].toInt())
        assertContentEquals(st506.data, st506File.readBytes())
    }

    private fun emulator(hardDisc: HardDisc?, hardDiscFile: File?): Emulator = Emulator(
        newMachine = maker(ArcModel.A440_1),
        cmosFile = null,
        soundEnabled = false,
        listener = object : Emulator.Listener {
            override fun frameReady(frameCount: Long) {}
        },
        hardDisc = hardDisc,
        hardDiscFile = hardDiscFile,
        paced = false,
    ).also { running += it }

    /** Runs [block] on [emulator]'s thread and waits for it. */
    private fun <T> Emulator.onThread(block: (ArcMachine) -> T): T {
        var result: T? = null
        val done = CountDownLatch(1)
        post {
            result = block(it)
            done.countDown()
        }
        check(done.await(30, TimeUnit.SECONDS)) { "The emulator didn't answer" }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    @Test
    fun theResumeStateLeavesItsDiscsInTheirFiles() {
        val floppyFile = File(directory, "work.adf").apply { writeBytes(ByteArray(FloppyDisc.Format.E.size)) }
        val hardDiscFile = File(directory, "harddisc4.hdf").apply { writeBytes(AdfsHardDisc.blank()) }
        val first = emulator(HardDiscFile.load(hardDiscFile, HardDiscInterface.ST506), hardDiscFile)
        first.insertDisc(0, ProgramDisc.load(floppyFile), floppyFile)
        first.start()
        while (first.frameCount < 50) Thread.sleep(10)
        first.stop()
        val ticks = first.onThreadAfterStop { it.clock.ticks }

        val resume = ArcSnapshot.parse(first.snapshotAfterStop(ArcModel.A440_1, emptyMap(), embedDiscs = false).toBytes())
        assertNull(resume.floppies[0], "the floppy stays in its file")
        assertNull(resume.hardDisc, "the hard disc stays in its file")
        assertEquals(floppyFile.absolutePath, resume.notes["disc0.file"])
        assertEquals(hardDiscFile.absolutePath, resume.notes[Emulator.HARD_DISC_NOTE])
        val named = first.snapshotAfterStop(ArcModel.A440_1, emptyMap(), embedDiscs = true)
        assertNotNull(named.floppies[0])
        assertNotNull(named.hardDisc)

        val second = emulator(null, hardDiscFile)
        var missing: List<String>? = null
        var error: Exception? = null
        second.restore(resume, maker(ArcModel.A440_1), HardDiscFile.load(hardDiscFile, HardDiscInterface.ST506)) { m, e ->
            missing = m
            error = e
        }
        second.start()
        second.onThread {
            assertNotNull(it.fdc.drives[0])
            assertNotNull(it.hdc!!.drives[0])
            assertTrue(it.clock.ticks >= ticks, "it carries on from the state")
        }
        assertNull(error)
        assertEquals(emptyList(), missing)

        // A floppy file that has gone leaves its drive empty, and says so.
        assertTrue(floppyFile.delete())
        val third = emulator(null, hardDiscFile)
        third.restore(resume, maker(ArcModel.A440_1), HardDiscFile.load(hardDiscFile, HardDiscInterface.ST506)) { m, _ -> missing = m }
        third.start()
        third.onThread { assertNull(it.fdc.drives[0]) }
        assertEquals(listOf(floppyFile.absolutePath), missing)

        // A state from another machine leaves the machine as it was.
        val fourth = emulator(null, null)
        fourth.restore(resume, maker(ArcModel.A310), null) { _, e -> error = e }
        fourth.start()
        fourth.onThread { assertNotNull(it.hdc) }
        assertTrue(error is IllegalArgumentException)
    }

    /** The machine as [Emulator.stop] left it, read on this thread. */
    private fun <T> Emulator.onThreadAfterStop(block: (ArcMachine) -> T): T {
        lateinit var machine: ArcMachine
        // A posted command runs only while the thread does; read the state instead.
        val snapshot = snapshotAfterStop(ArcModel.A440_1, emptyMap(), embedDiscs = true)
        machine = roms.newMachine(ArcModel.A440_1, null, null)
        machine.hdc!!.drives[0] = snapshot.hardDisc
        for (drive in 0 until 4) machine.fdc.drives[drive] = snapshot.floppies[drive]
        snapshot.restoreInto(machine)
        return block(machine)
    }
}
