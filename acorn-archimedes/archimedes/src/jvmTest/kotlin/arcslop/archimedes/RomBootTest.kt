// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import slop.cpu.Arm3
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** RISC OS 3.11 on an A310, and on the ARM250 and ARM3 machines, from power-on with blank CMOS RAM. */
class RomBootTest {
    @Test
    fun bootsToTheDesktopWithTheIconBar() = bootsToTheDesktop(ArcModel.A310)

    @Test
    fun theA3010BootsToTheDesktop() = bootsToTheDesktop(ArcModel.A3010)

    @Test
    fun theA3020BootsToTheDesktop() = bootsToTheDesktop(ArcModel.A3020)

    @Test
    fun theA4000BootsToTheDesktop() = bootsToTheDesktop(ArcModel.A4000)

    @Test
    fun theA5000BootsToTheDesktop() = bootsToTheDesktop(ArcModel.A5000)

    @Test
    fun theA5000AlphaBootsToTheDesktop() = bootsToTheDesktop(ArcModel.A5000_ALPHA)

    @Test
    fun theA540BootsToTheDesktop() = bootsToTheDesktop(ArcModel.A540)

    @Test
    fun riscOsFindsTheRamOfEveryMemc() {
        for ((model, ramSize) in listOf(ArcModel.A540 to 0x1000000, ArcModel.A540 to 0xC00000, ArcModel.A5000 to 0x800000)) {
            // With this much RAM to clear, it is longer before RISC OS looks for DELETE: start with its defaults,
            // but no hard disc, as there is none here and RISC OS would wait for it.
            val cmos = Cmos.withHardDiscs(Cmos.defaults(loadRom(), model), 0, HardDiscInterface.IDE)
            val machine = ArcMachine(loadRom(), model, cmos, ramSize)
            machine.runForSeconds(25.0)
            check(machine)
        }
    }

    private fun bootsToTheDesktop(model: ArcModel) {
        val machine = freshMachine(model)
        machine.boot(20.0)
        check(machine)
    }

    private fun check(machine: ArcMachine) {
        checkDesktop(machine, "-${machine.ramSize / 1024}K")
        val cpu = machine.cpu
        if (cpu is Arm3) assertTrue(cpu.cacheOn, "RISC OS turns the cache on")
        // RISC OS keeps every page of RAM it has found mapped somewhere.
        val pages = (0 until Memc.LOGICAL_TOP step 0x1000).map { machine.memc.physicalAddress(it) }.filter { it >= 0 }.toSet()
        assertEquals(machine.ramSize, pages.size * 0x1000, "RAM in use")
    }

    @Test
    fun aConfiguredIdeDiscThatIsMissingDoesNotStopIt() {
        val machine = ArcMachine(loadRom(), ArcModel.A4000, Cmos.defaults(loadRom(), ArcModel.A4000))
        machine.runForSeconds(40.0)
        checkDesktop(machine, "-no-ide")
    }

    private fun checkDesktop(machine: ArcMachine, name: String) {
        val model = machine.model
        machine.savePicture("desktop-${model.name}$name")
        // Mode 12's 640 x 256 in a border, each line drawn twice.
        assertEquals(832, machine.vidc.frameWidth)
        assertEquals(576, machine.vidc.frameHeight)
        // The icon bar: a light grey strip across the bottom of the display.
        val row = machine.vidc.frameHeight - 40
        val iconBarGrey = 0xDDDDDD
        val grey = (100 until 700).count { machine.vidc.pixels[row * Vidc.WIDTH + it] == iconBarGrey }
        assertTrue(grey > 400, "only $grey icon bar pixels on row $row")
        // The desktop background above it, mid grey.
        assertEquals(0x777777, machine.vidc.pixels[200 * Vidc.WIDTH + 200])
    }

    @Test
    fun deleteAtPowerOnWritesTheDefaultConfiguration() {
        val machine = freshMachine()
        machine.boot(6.0)
        assertTrue(machine.cmos.data.drop(0x10).any { it != 0.toByte() }, "CMOS RAM still blank")
        assertTrue(machine.cmos.changes > 0)
    }
}
