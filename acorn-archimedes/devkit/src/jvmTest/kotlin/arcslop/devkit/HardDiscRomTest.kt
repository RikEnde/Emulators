// SPDX-License-Identifier: BSD-3-Clause

package arcslop.devkit

import arcslop.archimedes.ArcMachine
import arcslop.archimedes.ArcModel
import arcslop.archimedes.Cmos
import arcslop.archimedes.HardDisc
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** RISC OS 3.11's ADFS with the A440/1's hard disc controller and the later machines' IDE, with discs the devkit makes. */
class HardDiscRomTest {
    private val rom = File(System.getProperty("arcslop.romDirectory") ?: "roms", "riscos311.rom").readBytes()

    /** [model] at the desktop, configured as from the factory, with [image] as drive :4. */
    private fun desktopWith(model: ArcModel, image: ByteArray): Pair<ArcMachine, HardDisc> {
        val disc = HardDisc(image, sectorSize = model.hardDiscInterface!!.sectorSize)
        val machine = ArcMachine(rom, model, Cmos.defaults(rom, model))
        machine.hdc!!.drives[0] = disc
        machine.runForSeconds(20.0)
        return machine to disc
    }

    @Test
    fun riscOsUsesADevkitHardDisc() = riscOsUses(ArcModel.A440_1, HardDiscFormat.ST506)

    @Test
    fun riscOsUsesADevkitIdeDisc() = riscOsUses(ArcModel.A4000, HardDiscFormat.IDE)

    @Test
    fun riscOsUsesADevkitIdeDiscOnTheA5000() = riscOsUses(ArcModel.A5000, HardDiscFormat.IDE)

    private fun riscOsUses(model: ArcModel, format: HardDiscFormat) {
        // BASIC on the hard disc reads a file a directory down, makes a directory and writes there,
        // and writes to the devkit's directory: RISC OS makes old directories, the devkit new ones.
        val program = Adfs.typedFile("Hello", Adfs.TYPE_BASIC, BasicTokeniser.tokenise(
            """
            X%=OPENIN("ADFS::4.$.Docs.Inner")
            A$=GET$#X%
            CLOSE#X%
            OSCLI("CDir ADFS::4.$.New")
            X%=OPENOUT("ADFS::4.$.New.Out")
            BPUT#X%,A$+"!"
            CLOSE#X%
            X%=OPENOUT("ADFS::4.$.Docs.Out2")
            BPUT#X%,"Two"
            CLOSE#X%
            """.trimIndent(),
        ))
        val docs = AdfsDirectory("Docs", listOf(Adfs.typedFile("Inner", Adfs.TYPE_TEXT, "Inside".encodeToByteArray())))
        val (machine, disc) = desktopWith(model, AdfsHardDisc.write(AdfsDisc("Work", AdfsDirectory("Work", listOf(program, docs))), format))
        machine.command("Run ADFS::4.$.Hello")
        machine.runForSeconds(5.0)
        machine.savePicture("hard-disc-${model.name}")
        val read = AdfsHardDisc.read(disc.data)
        assertEquals("Work", read.name)
        val out = assertIs<AdfsFile>(assertNotNull(assertIs<AdfsDirectory>(read.root["New"])["Out"], "BASIC wrote no New.Out"))
        assertEquals("Inside!\n", out.data.decodeToString())
        val two = assertIs<AdfsFile>(assertNotNull(assertIs<AdfsDirectory>(read.root["Docs"])["Out2"], "BASIC wrote no Docs.Out2"))
        assertEquals("Two\n", two.data.decodeToString())
    }

    @Test
    fun bigFilesCrossCylinders() = bigFiles(ArcModel.A440_1, HardDiscFormat.ST506)

    @Test
    fun bigFilesCrossIdeCylinders() = bigFiles(ArcModel.A3020, HardDiscFormat.IDE)

    private fun bigFiles(model: ArcModel, format: HardDiscFormat) {
        // 200K is more than three cylinders of either: RISC OS loads it, and saves it again under another name.
        val big = ByteArray(200_000) { (it * 31 + it / 256).toByte() }
        val image = AdfsHardDisc.write(AdfsDisc("Big", AdfsDirectory("Big", listOf(AdfsFile("In", 0x20000, 0x20000, big)))), format)
        val (machine, disc) = desktopWith(model, image)
        machine.command("Load ADFS::4.$.In 20000")
        machine.command("Save ADFS::4.$.Out 20000 +${"%X".format(big.size)}")
        machine.runForSeconds(3.0)
        machine.savePicture("hard-disc-big-${format.name}")
        assertContentEquals(big, machine.peekBytes(0x20000, big.size), "loaded")
        val out = assertIs<AdfsFile>(AdfsHardDisc.read(disc.data).root["Out"])
        assertContentEquals(big, out.data, "saved")
    }
}
