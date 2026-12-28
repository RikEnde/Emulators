// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import kotlin.test.Test
import kotlin.test.assertEquals

class KeyboardTest {
    private val machine = SpectrumMachine(ByteArray(SpectrumMachine.ROM_SIZE))
    private val keyboard = machine.keyboard

    @Test
    fun readsTheHalfRowsWhoseAddressLinesAreLow() {
        keyboard.press(Key.Q)
        keyboard.press(Key.P)
        assertEquals(0b11110, keyboard.read(0xFB))
        assertEquals(0b11110, keyboard.read(0xDF))
        assertEquals(0b11111, keyboard.read(0xFE))
        assertEquals(0b11111, keyboard.read(0xFF))
        keyboard.press(Key.E)
        assertEquals(0b11010, keyboard.read(0x00))
        keyboard.release(Key.Q)
        assertEquals(0b11011, keyboard.read(0xFB))
        keyboard.releaseAll()
        assertEquals(0b11111, keyboard.read(0x00))
    }

    @Test
    fun everyKeyHasAPlaceOfItsOwn() {
        assertEquals(40, Key.entries.map { it.line to it.bit }.toSet().size)
        assertEquals(Key.entries.toSet(), KeyLegend.rows.flatten().map { it.key }.toSet())
        assertEquals(listOf(10, 10, 10, 10), KeyLegend.rows.map { it.size })
    }

    @Test
    fun aHeldKeyStaysDownWhileTheHostRepeatsIt() {
        val typist = Typist()
        typist.keyDown(65, listOf(KeyStroke(setOf(Key.A), exact = false)))
        repeat(20) {
            typist.keyDown(65, listOf(KeyStroke(setOf(Key.A), exact = false)))
            typist.onFrame(machine)
            assertEquals(true, keyboard.isPressed(Key.A))
        }
        typist.keyUp(65)
        typist.onFrame(machine)
        assertEquals(false, keyboard.isPressed(Key.A))
    }

    @Test
    fun aSymbolReplacesTheShiftThePersonHolds() {
        val typist = Typist()
        typist.shift(Key.CAPS_SHIFT, down = true)
        typist.onFrame(machine)
        assertEquals(true, keyboard.isPressed(Key.CAPS_SHIFT))
        typist.keyDown(50, KeyStroke.forCharacter('@'))
        typist.onFrame(machine)
        assertEquals(listOf(Key.DIGIT_2, Key.SYMBOL_SHIFT), Key.entries.filter(keyboard::isPressed))
        typist.keyUp(50)
        repeat(3) { typist.onFrame(machine) }
        assertEquals(listOf(Key.CAPS_SHIFT), Key.entries.filter(keyboard::isPressed))
        typist.cancel(keyboard)
        assertEquals(emptyList(), Key.entries.filter(keyboard::isPressed))
    }

    @Test
    fun lettingGoOfThePersonsKeysLeavesNothingDown() {
        val typist = Typist()
        typist.shift(Key.SYMBOL_SHIFT, down = true)
        typist.keyDown(65, listOf(KeyStroke(setOf(Key.A), exact = false)))
        typist.onFrame(machine)
        assertEquals(listOf(Key.A, Key.SYMBOL_SHIFT), Key.entries.filter(keyboard::isPressed))
        typist.releaseHeld(keyboard)
        assertEquals(emptyList(), Key.entries.filter(keyboard::isPressed))
    }
}
