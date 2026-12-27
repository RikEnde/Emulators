// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StateDataTest {
    @Test
    fun valuesReadBackInOrder() {
        val out = StateWriter()
        out.byte(0xAB)
        out.boolean(true)
        out.int(-2)
        out.long(0x1234_5678_9ABC_DEF0)
        out.bytes(ByteArray(100_000) { it.toByte() })
        out.ints(intArrayOf(1, -1, 0x7FFFFFFF))
        out.string("Slop £")
        val input = StateReader(out.toByteArray())
        assertEquals(0xAB, input.byte())
        assertTrue(input.boolean())
        assertEquals(-2, input.int())
        assertEquals(0x1234_5678_9ABC_DEF0, input.long())
        assertContentEquals(ByteArray(100_000) { it.toByte() }, input.bytes())
        assertContentEquals(intArrayOf(1, -1, 0x7FFFFFFF), input.ints())
        assertEquals("Slop £", input.string())
        assertTrue(input.atEnd)
        assertFailsWith<IllegalArgumentException> { input.byte() }
    }
}
