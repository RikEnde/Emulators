// SPDX-License-Identifier: BSD-3-Clause

package spectrum.devkit

import spectrum.SpectrumMachine
import spectrum.Tape
import spectrum.Typist
import spectrum.Ula
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** What the devkit makes, on the real ROM. */
class DevkitOnMachineTest {
    private val rom = File(System.getProperty("spectrum.rom")).readBytes()
    private val programs = File(System.getProperty("spectrum.programs"))
    private val machine = SpectrumMachine(rom).apply { typesWords = true }
    private val typist = Typist()

    private fun runFrames(count: Int) = repeat(count) {
        typist.onFrame(machine)
        machine.runFrame()
    }

    private fun type(text: String) {
        assertEquals(emptySet(), typist.type(text))
        var frames = 0
        while (typist.busy) {
            runFrames(1)
            assertTrue(++frames < 20_000, "The ROM never came back for a key:\n${screenText()}")
        }
        runFrames(50)
    }

    private fun screenText(): String = (0 until 24).joinToString("\n") { row ->
        (0 until 32).map { column ->
            val cell = List(8) { machine.peek(Ula.screenAddress(row * 8 + it) + column) }
            (32..126).firstOrNull { code -> cell == List(8) { rom[0x3D00 + (code - 32) * 8 + it].toInt() and 0xFF } }?.toChar() ?: '?'
        }.joinToString("").trimEnd()
    }

    private fun waitFor(seconds: Int, what: String, condition: () -> Boolean) {
        repeat(seconds * 50) {
            if (condition()) return
            runFrames(1)
        }
        throw AssertionError("No $what after $seconds seconds:\n${screenText()}")
    }

    /** Loads and runs [program] from a tape. */
    private fun load(program: TapeProgram) {
        machine.tape.tape = TapeProgram.tape(listOf(program))
        type("load \"\"\n")
    }

    @Test
    fun theProgramIsWhatTheRomMakesOfTheSameLines() {
        val source = """
            10 FOR n=1 TO 10 STEP 2: PRINT n;" for 5 ";65535: NEXT n
            20 LET a1=5: LET b$="x1": IF a1>=5 AND b$<>"" THEN GO TO 100
            30 REM 5 to 10, "for" print
            40 DATA 1,2,300: READ x: RESTORE 40
            50 PRINT AT 1,2; INK 3;CHR$ 65;PEEK 23296: POKE 23296,7
            60 PRINT BIN 101;BIN 11111111
            100 DIM q(10,2): LET q(1,2)=1000: PAUSE 1: STOP
        """.trimIndent()
        type(source + "\n")
        val typed = (machine.peekWord(0x5C53) until machine.peekWord(0x5C4B)).map(machine::peek)
        assertEquals(typed, BasicTokeniser.tokenise(source).program.map { it.toInt() and 0xFF })
    }

    @Test
    fun functionsAndFractionsWork() {
        load(TapeProgram.basic("sums", "def fn s(x,y)=x*y+.5\ndef fn n$(a$)=a$+\"!\"\nprint fn s(3,4)'1.25e1'2e-1*5'100000'fn n$(\"hey\")"))
        waitFor(40, "result") { "hey!" in screenText() }
        assertEquals(listOf("12.5", "12.5", "1", "100000", "hey!"), screenText().lines().filter { it.isNotEmpty() }.take(6).drop(1))
    }

    @Test
    fun helloLoadsAndRuns() {
        load(Devkit.build(File(programs, "hello.bas")))
        waitFor(40, "greeting") { "9 STOP statement" in screenText() }
        assertEquals(6, screenText().lines().count { it.trim() == "Hello, ZX Spectrum" })
        assertContains(screenText(), "Built with the Spectrum devkit")
        assertEquals(1, machine.ula.border)
    }

    @Test
    fun greetingLoadsAndRuns() {
        load(Devkit.build(File(programs, "greeting.asm")))
        waitFor(60, "greeting") { "0 OK, 10:3" in screenText() }
        assertContains(screenText(), "\n      Hello from Z80 code\n")
    }

    @Test
    fun theStripesStandStillInEveryLine() {
        load(Devkit.build(File(programs, "stripes.asm")))
        waitFor(60, "stripes") { machine.cpu.interruptMode == 2 }
        runFrames(10)
        val pixels = machine.ula.pixels
        fun row(y: Int) = pixels.slice(y * Ula.WIDTH until (y + 1) * Ula.WIDTH)
        // Beside the screen, the border changes at the same place in every line where it does: in the retrace here, or in sight.
        fun changes(y: Int) = row(y).let { row ->
            (1 until Ula.BORDER_WIDTH).filter { row[it] != row[it - 1] } +
                (Ula.WIDTH - Ula.BORDER_WIDTH + 1 until Ula.WIDTH).filter { row[it] != row[it - 1] }
        }
        val places = (Ula.BORDER_HEIGHT + 2 until Ula.BORDER_HEIGHT + 190).flatMap(::changes).toSet()
        assertTrue(places.size <= 1, "The changes are at $places")
        assertEquals(8, (0 until Ula.HEIGHT).map { row(it)[0] }.toSet().size)
        // Each colour takes four lines.
        val left = (60 until 220).map { row(it)[0] }
        val lengths = left.indices.filter { it == 0 || left[it] != left[it - 1] }.zipWithNext { a, b -> b - a }.drop(1)
        assertEquals(setOf(4), lengths.toSet())

        typist.tap(spectrum.KeyStroke(spectrum.Key.SPACE))
        waitFor(5, "way back to BASIC") { "0 OK" in screenText() }
        assertEquals(1, machine.cpu.interruptMode)
    }

    @Test
    fun theMandelbrotSetIsMirrored() {
        val program = Devkit.build(File(programs, "mandelbrot.asm"))
        load(program)
        waitFor(30, "code") { machine.cpu.pc in 0x8000..0x8FFF }
        // The first rows of cells are enough: the whole picture takes minutes.
        val row = program.assembly!!.symbols.getValue("row")
        waitFor(120, "third row of cells") { machine.peek(row) == 3 }
        runFrames(2) // Until they are in the picture.
        fun colours(y: Int) = machine.ula.pixels.slice((Ula.BORDER_HEIGHT + y) * Ula.WIDTH until (Ula.BORDER_HEIGHT + y + 1) * Ula.WIDTH)
        for (y in 0 until 24) assertEquals(colours(y), colours(191 - y), "line $y")
        assertTrue((0 until 24).flatMap(::colours).toSet().size > 4)
        machine.keyboard.press(spectrum.Key.CAPS_SHIFT)
        machine.keyboard.press(spectrum.Key.SPACE)
        // BASIC's editor sets where errors go to its own routine.
        waitFor(5, "way back to BASIC") { machine.peekWord(machine.peekWord(0x5C3D)) == 0x107F }
    }

    @Test
    fun theCommandWritesTapes() {
        val directory = Files.createTempDirectory("spectrum").toFile()
        try {
            val lines = mutableListOf<String>()
            runDevkit(listOf("--all", programs.path, "-o", directory.path), lines::add)
            assertTrue("greeting.tap" in directory.list()!!.toList() && "hello.tap" in directory.list()!!.toList())
            assertEquals(listOf("Program: greeting", "Bytes: greeting"), Tape.parse(File(directory, "greeting.tap").readBytes()).blocks.map { it.title }.filterIndexed { n, _ -> n % 2 == 0 })

            val code = File(directory, "code.bin").apply { writeBytes(byteArrayOf(0xC9.toByte())) }
            val tape = File(directory, "new/both.tap")
            lines.clear()
            runDevkit(listOf("-o", tape.path, "--symbols", File(programs, "greeting.asm").path, "${code.path}@9000"), lines::add)
            assertContains(lines, "  message              \$800F")
            assertEquals("Wrote ${tape.path}: greeting (machine code, 39 bytes, starts at \$8000), code (machine code, 1 bytes, starts at \$9000)", lines.last())
            assertEquals(8, Tape.parse(tape.readBytes()).blocks.size)

            val bad = File(directory, "bad.asm").apply { writeText(" ORG \$8000\n JP nowhere\n") }
            assertEquals("${bad.path}:2: No such label or constant: nowhere", assertFailsWith<BuildError> { runDevkit(listOf(bad.path)) }.message)
            assertContains(assertFailsWith<BuildError> { runDevkit(listOf(code.path)) }.message!!, "needs its load address")
            assertFailsWith<IllegalArgumentException> { runDevkit(emptyList()) }
            assertFailsWith<IllegalArgumentException> { runDevkit(listOf("--name")) }
        } finally {
            directory.deleteRecursively()
        }
    }
}
