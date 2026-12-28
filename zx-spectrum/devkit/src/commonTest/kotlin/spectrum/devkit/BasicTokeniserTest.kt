// SPDX-License-Identifier: BSD-3-Clause

package spectrum.devkit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BasicTokeniserTest {
    private fun tokens(source: String) = BasicTokeniser.tokenise(source).program.map { it.toInt() and 0xFF }

    @Test
    fun aLineHasItsNumberAndLength() {
        assertEquals(listOf(1, 0x2C, 2, 0, 0xFB, 13), tokens("300 cls"))
    }

    @Test
    fun linesWithoutNumbersAreNumbered() {
        val program = BasicTokeniser.tokenise("cls\n\n  25 cls\nCLS\n")
        val numbers = program.program.toList().chunked(6).map { it[0] * 256 + it[1] }
        assertEquals(listOf(10, 25, 35), numbers)
        assertEquals(10, program.first)
    }

    @Test
    fun numbersHaveTheirValue() {
        assertEquals(listOf(0, 10, 9, 0, 0xE7, '2'.code, 0x0E, 0, 0, 2, 0, 0, 13), tokens("border 2"))
        val expected = mapOf(
            0.0 to listOf(0, 0, 0, 0, 0), 65535.0 to listOf(0, 0, 255, 255, 0), 65536.0 to listOf(0x91, 0, 0, 0, 0),
            0.5 to listOf(0x80, 0, 0, 0, 0), 1.5 to listOf(0x81, 0x40, 0, 0, 0), 0.1 to listOf(0x7D, 0x4C, 0xCC, 0xCC, 0xCD),
            1e-50 to listOf(0, 0, 0, 0, 0), 1e39 to null,
        )
        for ((number, bytes) in expected) assertEquals(bytes, BasicTokeniser.value(number), "$number")
    }

    @Test
    fun mistakesSayWhere() {
        fun mistake(source: String) = assertFailsWith<SourceError> { BasicTokeniser.tokenise(source) }.message
        assertEquals("line 2: Line 10 comes after line 10", mistake("10 cls\n10 cls"))
        assertEquals("line 1: Line numbers go from 1 to 9999", mistake("10000 cls"))
        assertEquals("line 1: Line 20 is empty", mistake("20"))
        assertEquals("line 1: 1e40 is too big", mistake("let a=1e40"))
        assertEquals("line 1: The Spectrum has no character 'é'", mistake("print \"é\""))
        assertEquals("line 1: There is no program", mistake("\n\n"))
    }
}
