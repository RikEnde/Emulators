// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** An IDE drive through the 82C711's ports, where the A3020 and A4000 have it. */
class IdeTest {
    private val clock = ArcClock()
    private val ioc = Ioc(clock, Keyboard(), Pcf8583())
    private val ide = Ide(ioc)
    private val disc = HardDisc(ByteArray(4 * 4 * 32 * 512) { (it / 512 + it).toByte() }, sectorSize = 512)

    init {
        ioc.direct = SuperIo(Fdc765(clock, ioc), ide)
        ide.drives[0] = disc
    }

    private fun address(port: Int) = 0x3010000 + 4 * port
    private fun read(register: Int) = ioc.read(address(0x1F0 + register), false) and 0xFFFF
    private fun status() = read(7) and 0xFF

    /** Data goes out on bits 16-31 of the bus, as STR of a value shifted up gives it. */
    private fun write(port: Int, value: Int) = ioc.write(address(port), value shl 16)
    private fun interrupt() = ioc.peek(Ioc.IRQ_STATUS_B) and Ioc.HARD_DISC != 0

    private fun command(code: Int, cylinder: Int = 0, head: Int = 0, sector: Int = 1, count: Int = 1, flags: Int = 0xA0) {
        write(0x1F2, count)
        write(0x1F3, sector)
        write(0x1F4, cylinder and 0xFF)
        write(0x1F5, cylinder ushr 8)
        write(0x1F6, flags or head)
        write(0x1F7, code)
    }

    private fun readSector(): ByteArray {
        val bytes = ByteArray(512)
        for (i in 0 until 512 step 2) {
            val word = read(0)
            bytes[i] = word.toByte()
            bytes[i + 1] = (word ushr 8).toByte()
        }
        return bytes
    }

    @Test
    fun readsSectorsAcrossTheEndOfATrack() {
        // The last sector of head 0 on cylinder 1, then the first of head 1; IDE counts from 1.
        command(Ide.READ, cylinder = 1, head = 0, sector = 32, count = 2)
        val from = disc.offset(1, 0, 31)
        for (n in 0 until 2) {
            assertTrue(interrupt(), "an interrupt for sector $n")
            assertTrue(status() and Ide.DATA_REQUEST != 0)
            assertFalse(interrupt(), "reading the status clears it")
            assertContentEquals(disc.data.copyOfRange(from + n * 512, from + (n + 1) * 512), readSector())
        }
        assertFalse(interrupt())
        assertEquals(Ide.READY or Ide.SEEK_COMPLETE, status())
    }

    @Test
    fun writesASectorNumberedStraightThrough() {
        command(Ide.WRITE, sector = 0x85, flags = 0xE0)
        assertFalse(interrupt(), "the first sector is asked for without one")
        assertTrue(status() and Ide.DATA_REQUEST != 0)
        for (i in 0 until 256) write(0x1F0, i or 0x5500)
        assertTrue(interrupt())
        assertEquals(Ide.READY or Ide.SEEK_COMPLETE, status())
        val written = disc.data.copyOfRange(0x85 * 512, 0x86 * 512)
        assertContentEquals(ByteArray(512) { if (it % 2 == 0) (it / 2).toByte() else 0x55 }, written)
        assertEquals(1L, disc.changes)
    }

    @Test
    fun noSuchSectorIsAnError() {
        command(Ide.READ, cylinder = 4)
        assertTrue(interrupt())
        assertTrue(status() and Ide.ERROR != 0)
        assertEquals(Ide.NO_SECTOR, read(1))
        command(0xFF)
        assertEquals(Ide.ABORTED, read(1))
    }

    @Test
    fun identifyGivesTheGeometry() {
        command(Ide.IDENTIFY)
        val block = readSector()
        fun word(index: Int) = (block[index * 2].toInt() and 0xFF) or ((block[index * 2 + 1].toInt() and 0xFF) shl 8)
        assertEquals(listOf(4, 4, 32), listOf(word(1), word(3), word(6)))
        assertEquals(disc.data.size / 512, word(60) or (word(61) shl 16))
    }

    @Test
    fun theOtherDriveIsNotThere() {
        command(Ide.READ, flags = 0xB0)
        assertFalse(interrupt())
        assertEquals(0, status() and (Ide.READY or 0x80))
    }

    @Test
    fun theInterruptCanBeHeldOff() {
        write(0x3F6, Ide.INTERRUPT_OFF)
        command(Ide.READ)
        assertFalse(interrupt())
        write(0x3F6, 0)
        assertTrue(interrupt())
    }

    @Test
    fun withoutAnIdePortNothingAnswers() {
        ioc.direct = SuperIo(Fdc765(clock, ioc), null)
        assertEquals(0xFFFF, read(0))
    }
}
