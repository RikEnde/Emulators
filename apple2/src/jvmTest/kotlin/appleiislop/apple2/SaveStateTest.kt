// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** A machine restored from its state goes on exactly as the original does. */
class SaveStateTest {
    private val roms = File(System.getProperty("appleiislop.romDirectory", "roms"))
    private fun machine(model: Apple2Model, disk: Boolean = false) = Apple2Machine(
        model,
        File(roms, model.romFile).readBytes(),
        File(roms, model.characterRomFile).readBytes(),
        if (disk) File(roms, "disk2.rom").readBytes() else null,
    )

    private fun type(m: Apple2Machine, text: String) {
        val typist = Typist()
        typist.enqueue(text, iie = m.model.isIie)
        repeat(1200) {
            if (!typist.busy) return
            typist.onFrame(m)
            m.runForTicks(Apple2Clock.TICKS_PER_FRAME.toLong())
        }
        throw AssertionError("The typing didn't finish")
    }

    private fun assertSame(a: Apple2Machine, b: Apple2Machine) {
        assertEquals(a.cpu.state(), b.cpu.state())
        assertEquals(a.clock.ticks, b.clock.ticks)
        assertContentEquals(a.ram, b.ram)
        assertContentEquals(a.video.pixels, b.video.pixels)
        assertContentEquals(a.saveState(), b.saveState())
    }

    @Test fun everyModelCarriesOnExactlyWhereItWas() {
        for (model in Apple2Model.entries) {
            val original = machine(model, disk = model.isIie)
            original.disk?.drives?.get(0)?.disk = Disk.blank()
            original.runForSeconds(1.0)
            // The blank disk doesn't boot: RESET goes to BASIC, once the drive stops.
            if (original.disk != null) {
                original.reset()
                original.runForSeconds(1.5)
            }
            type(original, if (model.hasApplesoft) "10 FOR I=1 TO 200:PRINT I:NEXT\nRUN\n" else "\n")
            val tape = Tape(samples = ShortArray(100) { (it * 300).toShort() })
            original.cassette.insert(tape)
            val snapshot = Apple2Snapshot.parse(Apple2Snapshot.of(original, listOf(original.disk?.drives?.get(0)?.disk, null)).toBytes())
            assertEquals(model, snapshot.model)
            assertContentEquals(tape.samples(), snapshot.tape!!.samples())

            val restored = machine(model, disk = model.isIie)
            restored.cassette.insert(snapshot.tape)
            restored.disk?.drives?.get(0)?.disk = snapshot.disks[0]
            snapshot.restoreInto(restored)
            assertSame(original, restored)
            repeat(30) {
                original.runForTicks(Apple2Clock.TICKS_PER_FRAME.toLong())
                restored.runForTicks(Apple2Clock.TICKS_PER_FRAME.toLong())
            }
            assertSame(original, restored)
        }
    }

    @Test fun aStateOnlyFitsItsOwnKindOfMachine() {
        val state = machine(Apple2Model.APPLE_IIE).saveState()
        assertFailsWith<IllegalArgumentException> { machine(Apple2Model.APPLE_II_PLUS).restoreState(state) }
        assertFailsWith<IllegalArgumentException> { machine(Apple2Model.APPLE_IIE, disk = true).restoreState(state) }
        assertFailsWith<IllegalArgumentException> { machine(Apple2Model.APPLE_IIE).restoreState(state.copyOf(state.size - 1)) }
        assertFailsWith<IllegalArgumentException> { Apple2Snapshot.parse("not a state".encodeToByteArray()) }
    }

    @Test fun disksKeepTheirNibblesAndSettings() {
        val disk = Disk.blank().apply { writeProtected = true }
        val snapshot = Apple2Snapshot.parse(Apple2Snapshot(Apple2Model.APPLE_II_PLUS, true, ByteArray(0), null, listOf(null, disk)).toBytes())
        assertNull(snapshot.disks[0])
        val copy = snapshot.disks[1]!!
        assertEquals(true, copy.writeProtected)
        assertContentEquals(disk.toNibbles(), copy.toNibbles())
    }
}
