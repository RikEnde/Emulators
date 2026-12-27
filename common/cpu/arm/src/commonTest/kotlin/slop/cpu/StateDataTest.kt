// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StateDataTest {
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
