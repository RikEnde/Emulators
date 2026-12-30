// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The HD63463 driven as ADFS drives it: 16-bit registers at IOC bank 5, speed 1. */
class HardDiscTest {
    private val clock = ArcClock()
    private val ioc = Ioc(clock, Keyboard(), Pcf8583())
    private val hdc = Hd63463(ioc)
    private val disc = HardDisc.blank(cylinders = 4)

    init {
        ioc.attach(5, hdc, speed = 1)
        hdc.drives[0] = disc
    }

    private fun status() = (ioc.read(HDC + 0x20, false) ushr 8) and 0xFF
    private fun result() = ioc.read(HDC + 0x24, false) and 0xFF
    private fun request() = ioc.peek(Ioc.IRQ_STATUS_B) and Ioc.HARD_DISC != 0

    /** IOC takes data from bits 16-31 of the bus, as ADFS's STR of a value shifted up gives it. */
    private fun write(offset: Int, value: Int) = ioc.write(HDC + offset, value shl 16)

    private fun command(code: Int, vararg parameters: Int) {
        val block = parameters.copyOf(16)
        for (i in 0 until 16 step 2) write(0x04, block[i] or (block[i + 1] shl 8))
        write(0x00, code)
    }

    /** Read or write parameters: head, drive, cylinder; sector, head, count. */
    private fun transfer(code: Int, cylinder: Int, head: Int, sector: Int, count: Int) =
        command(code, head and 7, 1, cylinder and 0xFF, cylinder ushr 8, sector, head, count and 0xFF, count ushr 8)

    @Test
    fun abortAnswersCommandAborted() {
        command(Hd63463.ABORT)
        assertTrue(status() and Hd63463.ABNORMAL_END != 0)
        assertEquals(Hd63463.ABORTED, result())
    }

    @Test
    fun readsSectorsAcrossTheEndOfATrack() {
        for (i in disc.data.indices) disc.data[i] = (i / 256 + i).toByte()
        command(Hd63463.SPECIFY, 0, 0, 0, 0, 0, 0, 31, 3)
        // The last sector of head 0 on cylinder 1, then the first of head 1.
        transfer(Hd63463.READ, cylinder = 1, head = 0, sector = 31, count = 2)
        val read = ByteArray(512)
        for (i in 0 until 512 step 2) {
            assertTrue(request(), "a data request before byte $i")
            assertEquals(0, status() and Hd63463.COMMAND_END)
            val word = ioc.read(HDC + if (i % 4 == 0) 0x08 else 0x0C, false)
            read[i] = word.toByte()
            read[i + 1] = (word ushr 8).toByte()
        }
        assertTrue(status() and Hd63463.COMMAND_END != 0)
        assertEquals(0, result())
        val from = disc.offset(1, 0, 31)
        assertContentEquals(disc.data.copyOfRange(from, from + 512), read)
    }

    @Test
    fun writesSectors() {
        transfer(Hd63463.WRITE, cylinder = 2, head = 3, sector = 5, count = 1)
        for (i in 0 until 256 step 2) write(if (i % 4 == 0) 0x28 else 0x2C, i or ((i + 1) shl 8))
        assertTrue(status() and Hd63463.COMMAND_END != 0)
        assertEquals(0, result())
        val at = disc.offset(2, 3, 5)
        assertContentEquals(ByteArray(256) { it.toByte() }, disc.data.copyOfRange(at, at + 256))
        assertEquals(1L, disc.changes)
    }

    @Test
    fun noSuchSectorIsAnError() {
        transfer(Hd63463.READ, cylinder = 4, head = 0, sector = 0, count = 1)
        assertTrue(status() and Hd63463.DRIVE_ERROR != 0)
        assertEquals(Hd63463.NO_SECTOR, result())
    }

    @Test
    fun noDriveIsNotReady() {
        command(Hd63463.CHECK_DRIVE, 0, 2)
        assertEquals(Hd63463.NOT_READY, result())
        command(Hd63463.SEEK, 0, 1, 3, 0)
        assertTrue(status() and Hd63463.SEEK_END != 0)
        assertEquals(0, result())
    }

    @Test
    fun theRequestLineFollowsTheController() {
        assertFalse(request())
        command(Hd63463.SEEK, 0, 1, 1, 0)
        assertTrue(request(), "seek end")
        command(Hd63463.POLLING_ON)
        assertFalse(request())
    }

    @Test
    fun configuringHardDiscsKeepsTheChecksum() {
        val cmos = ByteArray(256) { (it * 7).toByte() }
        val configured = Cmos.withHardDiscs(cmos, 1)
        assertEquals(1, Cmos.hardDiscs(configured))
        assertEquals((cmos[Cmos.DRIVES].toInt() and 7), configured[Cmos.DRIVES].toInt() and 7, "the floppies stay")
        assertTrue(Cmos.isValid(configured))
    }

    @Test
    fun theConfigurationIsFittedToTheModel() {
        val a440 = Cmos.withHardDiscs(ByteArray(256) { (it * 7).toByte() }, 1).let { Cmos.withHardDiscs(it, 0, HardDiscInterface.IDE) }
        val a4000 = Cmos.fittedTo(a440, ArcModel.A4000)
        assertEquals(0, Cmos.hardDiscs(a4000, HardDiscInterface.ST506))
        assertEquals(1, Cmos.hardDiscs(a4000, HardDiscInterface.IDE))
        assertTrue(Cmos.isValid(a4000))
        val a3010 = Cmos.fittedTo(a4000, ArcModel.A3010)
        assertEquals(0, Cmos.hardDiscs(a3010, HardDiscInterface.IDE))
        assertContentEquals(a440, Cmos.fittedTo(a3010, ArcModel.A440_1))
    }

    private companion object {
        /** IOC, bank 5, speed 1. */
        const val HDC = 0x32D0000
    }
}
