// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A machine restored from a save state carries on exactly as the one it was saved from. */
class SaveStateTest {
    @Test
    fun aRestoredMachineCarriesOnAsTheOriginal() = carriesOn(ArcModel.A310)

    @Test
    fun aRestoredArm250MachineCarriesOnAsTheOriginal() = carriesOn(ArcModel.A4000)

    @Test
    fun aRestoredArm3MachineCarriesOnAsTheOriginal() = carriesOn(ArcModel.A5000)

    @Test
    fun aRestoredA540CarriesOnAsTheOriginal() = carriesOn(ArcModel.A540)

    private fun carriesOn(model: ArcModel) {
        val original = freshMachine(model)
        original.fdc.drives[0] = FloppyDisc.blank()
        original.boot(20.0)
        original.tap(ArcKey.F12)
        original.finishDiscCommand()
        val snapshot = ArcSnapshot.parse(ArcSnapshot.of(original, model, original.fdc.drives.toList()).toBytes())

        val copy = ArcMachine(loadRom(), model)
        for (drive in 0 until 4) copy.fdc.drives[drive] = snapshot.floppies[drive]
        snapshot.restoreInto(copy)
        assertContentEquals(original.saveState(), copy.saveState())

        for (machine in listOf(original, copy)) {
            machine.type("echo saved\n")
            machine.runForSeconds(0.5)
        }
        assertContentEquals(original.vidc.pixels, copy.vidc.pixels)
        assertContentEquals(original.saveState(), copy.saveState())
    }

    @Test
    fun aStateOnlyFitsAMachineLikeItsOwn() {
        val a310 = ArcMachine(loadRom(), ArcModel.A310)
        a310.runForSeconds(0.1)
        val state = a310.saveState()
        val error = assertFailsWith<IllegalArgumentException> { ArcMachine(loadRom(), ArcModel.A410_1).restoreState(state) }
        assertEquals("The saved state is for a machine without a hard disc controller", error.message)
        val arm250 = assertFailsWith<IllegalArgumentException> { ArcMachine(loadRom(), ArcModel.A3010).restoreState(state) }
        assertEquals("The saved state is for a machine with an ARM2", arm250.message)
        assertFailsWith<IllegalArgumentException> { ArcSnapshot.parse(state) }
        val a4000 = ArcMachine(loadRom(), ArcModel.A4000).saveState()
        val arm3 = assertFailsWith<IllegalArgumentException> { ArcMachine(loadRom(), ArcModel.A5000).restoreState(a4000) }
        assertEquals("The saved state is for a machine with an ARM250", arm3.message)
        val a5000 = ArcMachine(loadRom(), ArcModel.A5000, ramSize = 0x400000).saveState()
        val alpha = assertFailsWith<IllegalArgumentException> { ArcMachine(loadRom(), ArcModel.A5000_ALPHA).restoreState(a5000) }
        assertEquals("The saved state is for an ARM3 at 25 MHz, not 33", alpha.message)
    }
}
