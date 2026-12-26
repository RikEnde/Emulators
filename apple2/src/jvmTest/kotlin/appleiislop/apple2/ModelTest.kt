// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Each model on its own ROMs, and the IIe's memory and video. */
class ModelTest {
    private fun rom(name: String) = File(System.getProperty("appleiislop.romDirectory", "roms"), name).readBytes()
    private fun machine(model: Apple2Model) = Apple2Machine(model, rom(model.romFile), rom(model.characterRomFile))
    private fun screen(m: Apple2Machine) = m.textLines().joinToString("\n")

    private fun type(m: Apple2Machine, text: String, vararg keys: Int) {
        val typist = Typist()
        for (key in keys) typist.enqueueKey(key)
        typist.enqueue(text, iie = m.model.isIie)
        repeat(600) { typist.onFrame(m); m.runForTicks(Apple2Clock.TICKS_PER_FRAME.toLong()) }
        assertFalse(typist.busy)
    }

    @Test fun eachModelStartsItsOwnBasic() {
        val banners = mapOf(
            Apple2Model.APPLE_II_PLUS to "APPLE ][",
            Apple2Model.APPLE_IIE to "Apple ][",
            Apple2Model.APPLE_IIE_ENHANCED to "Apple //e",
        )
        for ((model, banner) in banners) {
            val m = machine(model)
            m.runForSeconds(1.0)
            assertContains(screen(m), banner, message = model.title)
            type(m, "PRINT 6*7\n")
            assertTrue(m.textLines().any { it.trim() == "42" }, screen(m))
            assertEquals(model.cmos, m.cpu.cmos)
        }
        // The Apple II waits in its monitor; CTRL+B starts Integer BASIC.
        val m = machine(Apple2Model.APPLE_II)
        m.runForSeconds(1.0)
        assertEquals("*", m.textLines().last { it.isNotBlank() }.trim())
        type(m, "\nPRINT 6*7\n", 2)
        assertTrue(m.textLines().any { it.trim() == "42" }, screen(m))
        assertTrue(m.textLines().any { it.startsWith(">") }, screen(m))
    }

    @Test fun theMmuSwitchesBetweenMainAndAuxiliaryMemory() {
        val m = machine(Apple2Model.APPLE_IIE_ENHANCED)
        val bus = m.bus
        val mmu = m.mmu!!
        bus.write(0x0300, 0x11)
        bus.write(0xC005, 0) // RAMWRT on
        bus.write(0x0300, 0x22)
        assertEquals(0x11, bus.read(0x0300), "reads still come from main memory")
        bus.write(0xC003, 0) // RAMRD on
        assertEquals(0x22, bus.read(0x0300))
        assertEquals(0x80, bus.read(0xC013) and 0x80)
        bus.write(0xC002, 0)
        bus.write(0xC004, 0)
        assertEquals(0x11, bus.read(0x0300))
        assertEquals(0x22, mmu.auxRam[0x0300].toInt())

        // ALTZP takes zero page and the stack.
        bus.write(0x0080, 0x33)
        bus.write(0xC009, 0)
        assertEquals(0, bus.read(0x0080))
        bus.write(0x0080, 0x44)
        bus.write(0xC008, 0)
        assertEquals(0x33, bus.read(0x0080))

        // With 80STORE, PAGE2 picks the memory behind text page 1, and the page shown stays 1.
        bus.write(0xC001, 0)
        bus.read(0xC055)
        bus.write(0x0400, 0xC1)
        assertEquals(0xC1, mmu.auxRam[0x0400].toInt() and 0xFF)
        assertTrue(m.video.page2)
        bus.read(0xC054)
        bus.write(0xC000, 0)

        // INTCXROM puts the IIe's ROM in place of the slots'; $C3xx is the 80-column firmware anyway.
        val firmware = rom(Apple2Model.APPLE_IIE_ENHANCED.romFile)
        assertEquals(firmware[0x300].toInt() and 0xFF, bus.read(0xC300))
        assertTrue(mmu.internalC8Rom, "touching \$C3xx switches in \$C800")
        assertEquals(firmware[0x800].toInt() and 0xFF, bus.read(0xC800))
        bus.read(0xCFFF)
        assertFalse(mmu.internalC8Rom)
        bus.write(0xC007, 0)
        assertEquals(firmware[0x600].toInt() and 0xFF, bus.read(0xC600))
        m.reset()
        assertFalse(mmu.internalCxRom, "RESET switches the slots' ROMs back")
    }

    @Test fun eightyColumnsShowTheAuxiliaryCharacterFirst() {
        val m = machine(Apple2Model.APPLE_IIE)
        m.runForSeconds(1.0)
        type(m, "PR#3\n")
        m.runForSeconds(0.5)
        type(m, "PRINT \"EIGHTY\"\n")
        assertTrue(m.video.col80)
        val line = m.textLines().first { it == "EIGHTY" }
        assertEquals("EIGHTY", line)
        // E, the first character, is in auxiliary memory; I, the second, in main.
        val row = m.textLines().indexOf(line)
        val address = Video.textAddress(row)
        assertEquals('E', Video.character(m.mmu!!.auxRam[address].toInt() and 0xFF, iie = true))
        assertEquals('I', Video.character(m.ram[address].toInt() and 0xFF, iie = true))
        // Half a character to the left of the 40-column E: 7 dots, not 14.
        val y = Video.TOP + row * 16 + 2
        val litLeft = (0 until 7).any { m.video.pixels[y * Video.WIDTH + Video.LEFT + it] != Video.BLACK }
        assertTrue(litLeft)
    }

    @Test fun doubleHiresColoursComeFromGroupsOfFourDots() {
        val m = machine(Apple2Model.APPLE_IIE_ENHANCED)
        m.runForSeconds(0.5)
        val bus = m.bus
        for (address in listOf(0xC050, 0xC052, 0xC057, 0xC00D, 0xC05E)) bus.write(address, 0)
        // Colour 9, orange, on every line: dots 0 and 3 of each four.
        for (colour in listOf(9, 6)) {
            for (y in 0 until 192) {
                val base = Video.hiresAddress(y)
                for (column in 0 until 40) {
                    fun byte(first: Int) = (0 until 7).sumOf { bit -> if (colour and (1 shl ((first + bit) and 3)) != 0) 1 shl bit else 0 }
                    m.mmu!!.auxRam[base + column] = byte(column * 14).toByte()
                    m.ram[base + column] = byte(column * 14 + 7).toByte()
                }
            }
            m.runForSeconds(0.05)
            val y = Video.TOP + 100
            for (x in 0 until Video.DISPLAY_WIDTH) {
                assertEquals(Video.PALETTE[colour], m.video.pixels[y * Video.WIDTH + Video.LEFT + x], "colour $colour at $x")
            }
        }
    }
}
