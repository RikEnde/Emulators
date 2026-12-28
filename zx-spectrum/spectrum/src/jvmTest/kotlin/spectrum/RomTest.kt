// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The real ROM on the machine: it starts, and BASIC does what is typed. */
class RomTest {
    private val rom = File(System.getProperty("spectrum.rom")).readBytes()
    private val machine = SpectrumMachine(rom)
    private val typist = Typist()

    private fun runFrames(count: Int) = repeat(count) {
        typist.onFrame(machine)
        machine.runFrame()
    }

    /** Types [text] and gives BASIC a second for the last of it. */
    private fun type(text: String) {
        assertEquals(emptySet(), typist.type(text))
        var frames = 0
        while (typist.busy) {
            runFrames(1)
            assertTrue(++frames < 3000, "The ROM never came back for a key:\n${screenText()}")
        }
        runFrames(50)
    }

    /** The text on the screen, found by comparing its cells with the ROM's characters; `?` where none fits. */
    private fun screenText(): String = (0 until 24).joinToString("\n") { row ->
        (0 until 32).map { column ->
            val cell = List(8) { machine.peek(Ula.screenAddress(row * 8 + it) + column) }
            (32..127).firstOrNull { character(it) == cell }?.let(::char) ?: '?'
        }.joinToString("").trimEnd()
    }

    private fun character(code: Int) = List(8) { rom[0x3D00 + (code - 32) * 8 + it].toInt() and 0xFF }

    private fun char(code: Int) = when (code) {
        0x5E -> '^'
        0x60 -> '£'
        0x7F -> '©'
        else -> code.toChar()
    }

    private fun lines() = screenText().lines()

    @Test
    fun startsWithTheCopyrightMessage() {
        runFrames(150)
        assertEquals("© 1982 Sinclair Research Ltd", lines().last())
        assertEquals(7, machine.ula.border)
    }

    @Test
    fun runsAProgramTypedWithTheKeywordKeys() {
        type("10 fn=1 ")
        // TO is SYMBOL SHIFT with F.
        typist.tap(KeyStroke(Key.SYMBOL_SHIFT, Key.F))
        type("3\n20 p\"Hello \";n*n\n30 nn\nr\n")
        assertEquals(listOf("Hello 1", "Hello 4", "Hello 9"), lines().take(3))
        assertEquals("0 OK, 30:1", lines().last())
    }

    @Test
    fun typesEveryCharacterItKnows() {
        val characters = (KeyStroke.characters - '\n' - '"').sorted().joinToString("")
        type("p\"$characters\"\n")
        assertEquals(characters, lines().take(3).joinToString("").trimEnd())
    }

    @Test
    fun typesDoubledLetters() {
        type("p\"aabbbccAA  11==\"\n")
        assertEquals("aabbbccAA  11==", lines().first())
    }

    @Test
    fun aProgramThatRunsForAWhileDoesntLoseWhatIsTypedAfterIt() {
        // PAUSE would take the key, so this counts.
        type("10 fn=1 ")
        typist.tap(KeyStroke(Key.SYMBOL_SHIFT, Key.F))
        type("999\n20 nn\nr\np\"after\"\n")
        assertEquals("after", lines().first())
    }

    @Test
    fun aBorderSetByBasicShowsAroundThePicture() {
        type("b2\n")
        assertEquals(0xD70000, machine.ula.pixels.first())
        assertEquals(0xD70000, machine.ula.pixels.last())
    }

    /** The ROM's tables decide what a key gives; the keyboard's picture must say the same. */
    @Test
    fun theLegendsAreWhatTheRomMakesOfTheKeys() {
        for (legend in KeyLegend.rows.flatten()) {
            val main = legend.main.singleOrNull() ?: continue
            val expected = if (main.isLetter()) {
                val n = main - 'A'
                listOf(token(main.code + 0xA5), code(0x026A + n), code(0x022C + n), code(0x0246 + n))
            } else {
                val n = main - '0'
                val control = mapOf(
                    0x0C to "DELETE", 0x07 to "EDIT", 0x06 to "CAPS LOCK", 0x04 to "TRUE VIDEO", 0x05 to "INV. VIDEO",
                    0x08 to "←", 0x0A to "↓", 0x0B to "↑", 0x09 to "→", 0x0F to "GRAPHICS",
                )
                listOf(control[byte(0x0260 + n)], legend.symbol, legend.above, code(0x0284 + n))
            }
            assertEquals(expected, listOf(legend.keyword, legend.symbol, legend.above, legend.below), "Key $main")
        }
    }

    private fun byte(address: Int) = rom[address].toInt() and 0xFF

    private fun code(address: Int): String = when (val code = byte(address)) {
        in 0xA5..0xFF -> token(code)
        0x5E -> "↑"
        else -> char(code).toString()
    }

    /** The keywords from $A5 are in a list from $0096, each ending with bit 7 set. The keys have two of them shortened. */
    private fun token(code: Int): String {
        var at = 0x0096
        repeat(code - 0xA5) {
            while (byte(at) < 0x80) at++
            at++
        }
        val text = buildString {
            while (byte(at) < 0x80) append(byte(at++).toChar())
            append((byte(at) and 0x7F).toChar())
        }
        return when (text.trim()) {
            "RANDOMIZE" -> "RAND"
            "CONTINUE" -> "CONT"
            else -> text.trim()
        }
    }
}
