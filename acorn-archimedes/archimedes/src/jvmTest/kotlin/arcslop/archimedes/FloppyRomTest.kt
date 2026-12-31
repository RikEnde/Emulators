// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADFS on the 1772 and on the 82C711's controller, driven from RISC OS's command line. */
class FloppyRomTest {
    /** At the desktop, F12 opens a command line at the bottom of the screen. */
    private fun commandLine(machine: ArcMachine) {
        machine.boot(20.0)
        machine.tap(ArcKey.F12)
        machine.runForSeconds(0.5)
    }

    @Test
    fun formatAndSaveToABlankDisc() = formatAndSave(ArcModel.A310, FloppyDisc.Format.L)

    @Test
    fun formatAndSaveToADoubleDensityDiscOnTheA3010() = formatAndSave(ArcModel.A3010, FloppyDisc.Format.L)

    @Test
    fun formatAndSaveToAHighDensityDiscOnTheA3010() = formatAndSave(ArcModel.A3010, FloppyDisc.Format.F)

    @Test
    fun formatAndSaveToAHighDensityDiscOnTheA5000() = formatAndSave(ArcModel.A5000, FloppyDisc.Format.F)

    @Test
    fun formatAndSaveToABlankDiscOnTheA540() = formatAndSave(ArcModel.A540, FloppyDisc.Format.L)

    private fun formatAndSave(model: ArcModel, format: FloppyDisc.Format) {
        val machine = freshMachine(model)
        commandLine(machine)
        // ADFS gives up on an empty drive, and sees a disc put in after that.
        machine.type("cat :0\n")
        machine.runForSeconds(8.0)
        val disc = FloppyDisc.blank()
        machine.fdc.drives[0] = disc
        machine.type("format 0 ${format.name}\n")
        machine.runForSeconds(1.0)
        machine.type("y")
        // 160 tracks at about 0.7 s each, then the free space map and root directory.
        var waited = 0
        while (disc.sectors(1, 79).isEmpty() && waited < 200) {
            machine.runForSeconds(5.0)
            waited += 5
        }
        machine.runForSeconds(10.0)
        machine.savePicture("format-${model.title}-${format.name}")
        for (side in 0..1) {
            val sectors = disc.sectors(side, 79)
            assertEquals(List(format.sectors) { format.sectorSize }, sectors.map { it.data.size }, "side $side isn't formatted")
        }
        // Save the first 4 KiB of the ROM, and look for it on the disc.
        machine.type("save :0.Test 3800000 +1000\n")
        machine.runForSeconds(6.0)
        machine.savePicture("save-${model.title}-${format.name}")
        val rom = loadRom().copyOfRange(0, 0x1000)
        // L format counts its sectors along side 0, then side 1, where the
        // others go cylinder by cylinder; a file is contiguous in that order.
        val tracks = if (format == FloppyDisc.Format.L) {
            (0..1).flatMap { side -> (0 until 80).map { track -> disc.sectors(side, track) } }
        } else {
            (0 until 80).flatMap { track -> (0..1).map { side -> disc.sectors(side, track) } }
        }
        val logical = tracks.flatMap { track -> track.sortedBy { it.number }.map { it.data } }
            .fold(ByteArray(0)) { all, data -> all + data }
        val found = (0..logical.size - rom.size step 256).any { logical.copyOfRange(it, it + rom.size).contentEquals(rom) }
        assertTrue(found, "the saved file isn't on the disc")
    }
}
