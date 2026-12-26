// SPDX-FileCopyrightText: 2026 The Elkslop contributors
// SPDX-FileCopyrightText: 2026 The Beebslop contributors
// SPDX-FileCopyrightText: 2026 The Arcslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package arcslop.cpu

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

    @Test
    fun aCpuCarriesOnFromItsState() {
        val bus = TestBus()
        // MOV R0, #0; loop: ADD R0, R0, #1; B loop
        bus.poke(0, 0xE3A00000.toInt(), 0xE2800001.toInt(), 0xEAFFFFFD.toInt())
        val cpu = Arm2(bus)
        repeat(50) { cpu.step() }
        val out = StateWriter()
        cpu.saveState(out)
        val copy = Arm2(bus)
        copy.restoreState(StateReader(out.toByteArray()))
        assertEquals(cpu.state(), copy.state())
        assertEquals(cpu.totalCycles, copy.totalCycles)
        assertEquals((8..14).map { cpu.bankedRegister(Arm2.FIQ, it) }, (8..14).map { copy.bankedRegister(Arm2.FIQ, it) })
        repeat(10) { cpu.step(); copy.step() }
        assertEquals(cpu.state(), copy.state())
        assertFailsWith<IllegalArgumentException> { Arm2(bus).restoreState(StateReader(ByteArray(10))) }
    }
}
