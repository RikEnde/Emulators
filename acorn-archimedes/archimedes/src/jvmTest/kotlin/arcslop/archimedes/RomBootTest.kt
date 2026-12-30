// SPDX-License-Identifier: BSD-3-Clause

package arcslop.archimedes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** RISC OS 3.11 on an A310, and on the ARM250 machines, from power-on with blank CMOS RAM. */
class RomBootTest {
    @Test
    fun bootsToTheDesktopWithTheIconBar() = bootsToTheDesktop(ArcModel.A310)

    @Test
    fun theA3010BootsToTheDesktop() = bootsToTheDesktop(ArcModel.A3010)

    @Test
    fun theA3020BootsToTheDesktop() = bootsToTheDesktop(ArcModel.A3020)

    @Test
    fun theA4000BootsToTheDesktop() = bootsToTheDesktop(ArcModel.A4000)

    private fun bootsToTheDesktop(model: ArcModel) {
        val machine = freshMachine(model)
        machine.boot(20.0)
        checkDesktop(machine)
    }

    @Test
    fun aConfiguredIdeDiscThatIsMissingDoesNotStopIt() {
        val machine = ArcMachine(loadRom(), ArcModel.A4000, Cmos.defaults(loadRom(), ArcModel.A4000))
        machine.runForSeconds(40.0)
        machine.savePicture("desktop-no-ide")
        checkDesktop(machine)
    }

    private fun checkDesktop(machine: ArcMachine) {
        val model = machine.model
        machine.savePicture("desktop-${model.title}")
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
