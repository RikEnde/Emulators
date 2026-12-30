// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The 82C711's floppy controller, at its ports on an ARM250 machine. */
class Fdc765Test {
    private val clock = ArcClock()
    private val ioc = Ioc(clock, Keyboard(), Pcf8583())
    private val fdc = Fdc765(clock, ioc)
    private val image = ByteArray(FloppyDisc.Format.F.size) { (it / 1024 + it).toByte() }
    private val disc = FloppyDisc.fromImage(image)

    /** The transfer under way is to the disc. */
    private var writing = false

    init {
        ioc.direct = SuperIo(fdc, null)
        ioc.write(0x3200000 or Ioc.FIQ_MASK, 0x01 shl 16)
        fdc.drives[0] = disc
        write(RATE, 0)
        // Drive 0 with its motor on, out of reset, with the interrupt and data request let through.
        write(OUTPUT, 0x1C)
        repeat(4) {
            command(Fdc765.SENSE_INTERRUPT)
            assertEquals(listOf(Fdc765.ST0_READY_CHANGED or it, 0), results())
        }
    }

    private fun read(port: Int) = ioc.read(0x3010000 + 4 * port, false) and 0xFF
    private fun write(port: Int, value: Int) = ioc.write(0x3010000 + 4 * port, value shl 16)
    private fun interrupt() = ioc.peek(Ioc.IRQ_STATUS_B) and Ioc.FLOPPY != 0

    private fun command(vararg bytes: Int) {
        for (byte in bytes) {
            assertTrue(read(STATUS) and (Fdc765.REQUEST or Fdc765.TO_CPU) == Fdc765.REQUEST, "it wants a command byte")
            write(DATA, byte)
        }
    }

    private fun results(): List<Int> = buildList {
        while (read(STATUS) and Fdc765.TO_CPU != 0) add(read(DATA))
    }

    /** Runs until [until], moving data for each request; the data moved, or null if a second went by. */
    private fun run(send: (Int) -> Int = { 0 }, last: Int = Int.MAX_VALUE, until: () -> Boolean): List<Int>? {
        val data = ArrayList<Int>()
        val end = clock.ticks + ArcClock.TICKS_PER_SECOND
        while (!until()) {
            if (clock.ticks > end) return null
            clock.ticks += 24
            fdc.update()
            if (!ioc.fiq) continue
            val address = if (data.size == last - 1) 0x302A000 else 0x3012000
            if (writing) {
                val value = send(data.size)
                ioc.write(address, value shl 16)
                data += value
            } else {
                data += ioc.read(address, true) and 0xFF
            }
        }
        return data
    }

    private fun seek(track: Int) {
        command(Fdc765.SEEK, 0, track)
        assertNotNull(run { interrupt() })
        command(Fdc765.SENSE_INTERRUPT)
        assertEquals(listOf(Fdc765.ST0_SEEK_END, track), results())
    }

    private fun transfer(code: Int, track: Int, sector: Int) =
        command(code or Fdc765.MFM, 0, track, 0, sector, 3, 9, 0x1B, 0xFF)

    @Test
    fun readsSectorsUntilTerminalCount() {
        seek(5)
        transfer(Fdc765.READ, track = 5, sector = 3)
        val data = assertNotNull(run(last = 2048) { interrupt() })
        val from = (5 * 2 * 10 + 3) * 1024
        assertContentEquals(image.copyOfRange(from, from + 2048), ByteArray(data.size) { data[it].toByte() })
        assertEquals(0, results().first() and 0xC0)
        assertFalse(interrupt(), "reading a result clears it")
    }

    @Test
    fun writesASector() {
        writing = true
        transfer(Fdc765.WRITE, track = 0, sector = 9)
        assertNotNull(run(send = { it * 7 and 0xFF }, last = 1024) { interrupt() })
        assertEquals(0, results().first() and 0xC0)
        assertContentEquals(ByteArray(1024) { (it * 7).toByte() }, disc.sectors(0, 0)[9].data)
        assertTrue(disc.changes > 0)
    }

    @Test
    fun aWriteProtectedDiscIsNotWritten() {
        disc.writeProtected = true
        transfer(Fdc765.WRITE, track = 0, sector = 0)
        assertNotNull(run { interrupt() })
        assertEquals(listOf(Fdc765.ST0_ABNORMAL, Fdc765.ST1_NOT_WRITABLE), results().take(2))
    }

    @Test
    fun aHighDensityDiscNeedsTheHighDensityRate() {
        command(Fdc765.READ_ID or Fdc765.MFM, 0)
        assertNotNull(run { interrupt() })
        assertEquals(0, results().first())
        write(RATE, 2)
        command(Fdc765.READ_ID or Fdc765.MFM, 0)
        assertNotNull(run { interrupt() })
        assertEquals(listOf(Fdc765.ST0_ABNORMAL, Fdc765.ST1_NO_ADDRESS_MARK), results().take(2))
    }

    @Test
    fun aMissingSectorIsAnError() {
        transfer(Fdc765.READ, track = 0, sector = 12)
        assertNotNull(run { interrupt() })
        assertEquals(listOf(Fdc765.ST0_ABNORMAL, Fdc765.ST1_NO_DATA), results().take(2))
    }

    @Test
    fun steppingWithADiscInClearsDiscChanged() {
        assertEquals(0x80, read(RATE) and 0x80)
        seek(1)
        assertEquals(0, read(RATE) and 0x80)
        fdc.drives[0] = null
        assertEquals(0x80, read(RATE) and 0x80)
        seek(0)
        assertEquals(0x80, read(RATE) and 0x80, "with no disc it stays")
    }

    @Test
    fun anUnknownCommandIsInvalid() {
        command(0x1F)
        assertEquals(listOf(Fdc765.ST0_INVALID), results())
    }

    private companion object {
        const val OUTPUT = 0x3F2
        const val STATUS = 0x3F4
        const val DATA = 0x3F5
        const val RATE = 0x3F7
    }
}
