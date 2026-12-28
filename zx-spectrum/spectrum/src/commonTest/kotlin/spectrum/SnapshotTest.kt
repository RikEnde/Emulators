// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SnapshotTest {
    private fun machine() = SpectrumMachine(ByteArray(SpectrumMachine.ROM_SIZE))

    /** A header with every register different: A is 1, F is 2 and so on. PC is $8000. */
    private val oldHeader = ByteArray(30) { (it + 1).toByte() }.also {
        it[6] = 0
        it[7] = 0x80.toByte()
        it[12] = (0x01 or (5 shl 1)).toByte()
        it[27] = 1
        it[28] = 0
        it[29] = 2
    }

    @Test
    fun loadsAnOldZ80() {
        val ram = ByteArray(0xC000) { (it * 13).toByte() }
        val machine = machine()
        Snapshot.loadZ80(oldHeader + ram, machine)
        val cpu = machine.cpu.state()
        assertEquals(
            listOf(0x0102, 0x0403, 0x0605, 0x8000, 0x0A09, 0x0F0E, 0x1110, 0x1312, 0x1514, 0x1617, 0x1918, 0x1B1A),
            listOf(cpu.af, cpu.bc, cpu.hl, cpu.pc, cpu.sp, cpu.de, cpu.bc2, cpu.de2, cpu.hl2, cpu.af2, cpu.iy, cpu.ix),
        )
        assertEquals(listOf(0x0B, 0x8C, 2, true, false), listOf(cpu.i, cpu.r, cpu.interruptMode, cpu.iff1, cpu.iff2))
        assertEquals(5, machine.ula.border)
        assertContentEquals(ram, machine.ram())
    }

    @Test
    fun loadsAPackedZ80() {
        val header = oldHeader.copyOf().also { it[12] = (it[12].toInt() or 0x20).toByte() }
        // 1, ED, 0 five times and then 0 for the rest, 255 at a time.
        val rest = 0xC000 - 7
        val packed = ArrayList<Int>(listOf(1, 0xED, 0, 0xED, 0xED, 4, 0))
        repeat(rest / 255) { packed += listOf(0xED, 0xED, 255, 0) }
        packed += listOf(0xED, 0xED, rest % 255, 7, 0, 0xED, 0xED, 0)
        val machine = machine()
        Snapshot.loadZ80(header + packed.map { it.toByte() }, machine)
        assertEquals(listOf(1, 0xED, 0, 0, 0, 0, 0), (0x4000..0x4006).map(machine::peek))
        assertEquals(7, machine.peek(0xFFFF))
    }

    @Test
    fun loadsAnSna() {
        val file = ByteArray(27 + 0xC000)
        fun word(at: Int, value: Int) {
            file[at] = value.toByte()
            file[at + 1] = (value shr 8).toByte()
        }
        file[0] = 0x3F
        for ((n, at) in (1..17 step 2).withIndex()) word(at, 0x1111 * (n + 1))
        file[19] = 4
        file[20] = 0x99.toByte()
        word(21, 0xAAAA)
        word(23, 0xFF00)
        file[25] = 1
        file[26] = 3
        word(27 + 0xFF00 - 0x4000, 0x8123)
        val machine = machine()
        Snapshot.loadSna(file, machine)
        val cpu = machine.cpu.state()
        assertEquals(
            listOf(0x1111, 0x2222, 0x3333, 0x4444, 0x5555, 0x6666, 0x7777, 0x8888, 0x9999, 0xAAAA, 0xFF02, 0x8123),
            listOf(cpu.hl2, cpu.de2, cpu.bc2, cpu.af2, cpu.hl, cpu.de, cpu.bc, cpu.iy, cpu.ix, cpu.af, cpu.sp, cpu.pc),
        )
        assertEquals(listOf(0x3F, 0x99, 1, true, true), listOf(cpu.i, cpu.r, cpu.interruptMode, cpu.iff1, cpu.iff2))
        assertEquals(3, machine.ula.border)
    }

    @Test
    fun aSavedZ80HasEverything() {
        val machine = machine()
        Snapshot.loadZ80(oldHeader + ByteArray(0xC000) { if (it % 700 < 350) (it / 9).toByte() else 0xED.toByte() }, machine)
        // Runs around ED, which is what the packing treats apart.
        for ((n, byte) in listOf(1, 0xED, 0, 0, 0, 0, 0, 0, 0xED, 0xED, 5, 5, 5, 5, 5, 0xED).withIndex()) machine.poke(0x9000 + n, byte)
        for (steps in listOf(0, 3000, 9000)) {
            repeat(steps) { machine.step() }
            val copy = machine()
            Snapshot.loadZ80(Snapshot.saveZ80(machine), copy)
            assertEquals(machine.cpu.state().copy(wz = 0, q = 0), copy.cpu.state())
            assertContentEquals(machine.ram(), copy.ram())
            assertEquals(machine.ula.cycle, copy.ula.cycle)
            assertEquals(machine.ula.border, copy.ula.border)
        }
    }

    @Test
    fun aHaltedCpuIsHaltedAgain() {
        val machine = machine()
        machine.poke(0x8000, 0x76)
        Snapshot.loadZ80(oldHeader.copyOf().also { it[27] = 0 } + machine.ram(), machine)
        repeat(5) { machine.step() }
        assertEquals(0x8001, machine.cpu.pc)
        val copy = machine()
        Snapshot.loadZ80(Snapshot.saveZ80(machine), copy)
        repeat(5) { copy.step() }
        assertEquals(0x8001, copy.cpu.pc)
    }

    @Test
    fun refusesOtherFiles() {
        fun refuses(load: () -> Unit) = assertFailsWith<IllegalArgumentException> { load() }.message
        assertEquals("Not a .z80 snapshot, or cut short", refuses { Snapshot.loadZ80(ByteArray(10), machine()) })
        assertEquals("Not a snapshot of a 48K Spectrum", refuses { Snapshot.loadSna(ByteArray(131_103), machine()) })
        assertEquals("Not a .sna snapshot, or cut short", refuses { Snapshot.loadSna(ByteArray(100), machine()) })
        val good = Snapshot.saveZ80(machine())
        assertEquals("The snapshot is cut short", refuses { Snapshot.loadZ80(good.copyOf(good.size - 1), machine()) })
        val other = good.copyOf().also { it[34] = 4 }
        assertEquals("The snapshot is of another model than the 48K Spectrum", refuses { Snapshot.loadZ80(other, machine()) })
    }
}
