// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    @Test
    fun wordsCanBeTypedInFull() {
        machine.typesWords = true
        type("10 for n=1 to 3\n20 print \"Hello print \";n*n\n30 next n\nrun\n")
        assertEquals(listOf("Hello print 1", "Hello print 4", "Hello print 9"), lines().take(3))
        type("list\n")
        assertEquals(listOf("  10 FOR n=1 TO 3", "  20 PRINT \"Hello print \";n*n", "  30 NEXT n"), lines().drop(3).take(3))
    }

    @Test
    fun wordsInFullMakeTheSameProgramAsTheKeywordKeys() {
        // LET, IF, THEN (SYMBOL SHIFT G), PRINT and REM, with their keys.
        type("10la=5:ua<6")
        typist.tap(KeyStroke(Key.SYMBOL_SHIFT, Key.G))
        type("p\"a\":eprint it\n")
        val other = SpectrumMachine(rom).apply { typesWords = true }
        val otherTypist = Typist().apply { type("10 LET a=5: if a<6 then print \"a\": rem print it\n") }
        repeat(2000) {
            otherTypist.onFrame(other)
            other.runFrame()
        }
        fun program(of: SpectrumMachine) = (of.peekWord(0x5C53) until of.peekWord(0x5C4B)).map { of.peek(it) }
        assertEquals(program(machine), program(other))
    }

    @Test
    fun aLineWithAMistakeCanBeCorrected() {
        machine.typesWords = true
        type("print 1+\n")
        assertEquals("PRINT 1+?", lines().last().replace("L", "").replace(" ?", "?").trim())
        type("2\n")
        assertEquals("3", lines().first())
    }

    @Test
    fun wordsInAnswersToInputStayAsTheyAre() {
        machine.typesWords = true
        type("10 input a$\n20 print a$;len a$\nrun\n")
        type("print to\n")
        assertEquals("print to8", lines().first())
    }

    @Test
    fun theKeywordsAreTheRoms() {
        assertEquals(Keywords.words, (0xA5..0xFF).map { token(it, shortened = false) })
    }

    @Test
    fun beepPlaysTheNote() {
        runFrames(150)
        typist.tap(KeyStroke.EXTENDED_MODE)
        // BEEP is the red word below Z.
        typist.tap(KeyStroke(Key.SYMBOL_SHIFT, Key.Z))
        type("1,0")
        machine.beeper.startSampling(48_000, 48_000 * 3, machine.cycles)
        type("\n")
        val sound = FloatArray(48_000 * 3).let { it.copyOf(machine.beeper.drain(it, machine.cycles)) }.toList()
        // The first and last waves of the note; the key's click is long before it.
        val waves = sound.zipWithNext().withIndex().filter { (_, pair) -> pair.first < 0 && pair.second >= 0 }.map { it.index }
        val middle = waves.subList(waves.size / 4, waves.size * 3 / 4)
        val pitch = 48_000.0 * (middle.size - 1) / (middle.last() - middle.first())
        assertEquals(261.63, pitch, 1.5, "BEEP 1,0 is middle C")
        assertTrue(waves.size in 255..270, "It lasts a second, so it has about 262 waves, not ${waves.size}")
    }

    @Test
    fun aStateCarriesOnExactlyWhereItWas() {
        type("10 b1\n20 b2\n30 p7;\n40 g10\nr\n")
        // Between frames, and at several places partway through one.
        for (steps in listOf(0, 1, 777, 5_000)) {
            runFrames(1)
            repeat(steps) { machine.step() }
            val copy = SpectrumMachine(rom).apply { restoreState(machine.saveState()) }
            repeat(20) {
                machine.runFrame()
                copy.runFrame()
            }
            assertContentEquals(machine.saveState(), copy.saveState(), "after $steps steps")
            assertContentEquals(machine.ula.pixels, copy.ula.pixels, "after $steps steps")
            assertEquals(machine.cpu.state(), copy.cpu.state(), "after $steps steps")
        }
    }

    /** Runs until [text] is on the screen. */
    private fun waitFor(text: String, seconds: Int) {
        repeat(seconds * 50) {
            if (text in screenText()) return
            runFrames(1)
        }
        throw AssertionError("No \"$text\" after $seconds seconds:\n${screenText()}")
    }

    private fun program() = (machine.peekWord(0x5C53) until machine.peekWord(0x5C4B)).map(machine::peek)

    @Test
    fun savesVerifiesAndLoadsAProgram() {
        machine.typesWords = true
        type("10 print \"from tape\"\n20 let a=1.5\n")
        val program = program()
        type("save \"prog\" line 10\n")
        // Start tape, then press any key.
        typist.tap(KeyStroke(Key.SPACE))
        waitFor("0 OK", 30)
        val tape = machine.tape.tape!!
        assertEquals(listOf<String?>("Program: prog", "${program.size + 2} bytes"), tape.blocks.map { it.title })
        assertTrue(tape.changed)

        type("cls\nverify \"\"\n")
        waitFor("Program: prog", 30)
        waitFor("0 OK, 0:1", 30)
        runFrames(100) // The silence after the last block.
        assertTrue(machine.tape.atEnd)

        machine.tape.rewind(machine.cycles)
        type("new\n")
        type("load \"prog\"\n")
        waitFor("from tape", 40)
        waitFor("0 OK, 20:1", 5)
        assertEquals(program, program().take(program.size))
    }

    @Test
    fun loadsCodeAndStopsTheTapeInBetween() {
        val code = ByteArray(200) { (it * 3).toByte() }
        fun file(name: String) = listOf(
            Tape.withFlag(0, byteArrayOf(3) + name.padEnd(10).encodeToByteArray() + byteArrayOf(200.toByte(), 0, 0, 0x90.toByte(), 0, 0x80.toByte())),
            Tape.withFlag(0xFF, code),
        )
        machine.tape.tape = Tape.of(file("one") + file("two"))
        machine.typesWords = true
        type("load \"\"code\n")
        waitFor("Bytes: one", 20)
        waitFor("0 OK", 20)
        assertContentEquals(code, ByteArray(200) { machine.peek(0x9000 + it).toByte() })
        runFrames(500)
        assertEquals(false, machine.tape.playing)
        assertEquals(2, machine.tape.block)
        type("load \"\"code 40000\n")
        waitFor("Bytes: two", 20)
        waitFor("0 OK, 0:1", 20)
        assertContentEquals(code, ByteArray(200) { machine.peek(40000 + it).toByte() })
    }

    @Test
    fun aStateHasTheTapeToo() {
        machine.tape.tape = Tape.of(
            listOf(
                Tape.withFlag(0, byteArrayOf(3) + "screen    ".encodeToByteArray() + byteArrayOf(0, 1, 0, 0x90.toByte(), 0, 0x80.toByte())),
                Tape.withFlag(0xFF, ByteArray(256) { it.toByte() }),
            ),
            "screen.tap",
        )
        machine.typesWords = true
        type("load \"\"code\n")
        waitFor("Bytes: screen", 20)
        runFrames(170)
        val copy = SpectrumMachine(rom).apply { restoreState(machine.saveState()) }
        copy.typesWords = true
        assertEquals("screen.tap", copy.tape.tape!!.name)
        assertTrue(copy.tape.playing)
        repeat(400) {
            machine.runFrame()
            copy.runFrame()
        }
        assertContentEquals(machine.saveState(), copy.saveState())
        assertEquals(255, copy.peek(0x90FF))
    }

    @Test
    fun aRestoredMachineShowsItsPictureAtOnce() {
        runFrames(150)
        val copy = SpectrumMachine(rom).apply { restoreState(machine.saveState()) }
        assertContentEquals(machine.ula.pixels, copy.ula.pixels)
    }

    @Test
    fun refusesStatesThatDontFit() {
        val state = machine.saveState()
        fun refuses(wrong: ByteArray, rom: ByteArray = this.rom) =
            assertFailsWith<IllegalArgumentException> { SpectrumMachine(rom).restoreState(wrong) }.message
        assertEquals("Not a Spectrum save state", refuses("10 PRINT 42 and some more".encodeToByteArray()))
        assertEquals("Not a Spectrum save state", refuses(ByteArray(0)))
        assertEquals("The save state is cut short", refuses(state.copyOf(state.size - 1)))
        assertEquals("The save state is damaged", refuses(state + 0))
        val otherRom = rom.copyOf().also { it[0x100]++ }
        assertEquals("The save state is from a Spectrum with another ROM", refuses(state, otherRom))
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
    private fun token(code: Int, shortened: Boolean = true): String {
        var at = 0x0096
        repeat(code - 0xA5) {
            while (byte(at) < 0x80) at++
            at++
        }
        val text = buildString {
            while (byte(at) < 0x80) append(byte(at++).toChar())
            append((byte(at) and 0x7F).toChar())
        }
        if (!shortened) return text.trim()
        return when (text.trim()) {
            "RANDOMIZE" -> "RAND"
            "CONTINUE" -> "CONT"
            else -> text.trim()
        }
    }
}
