// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StateDataTest {
    @Test
    fun aCpuCarriesOnFromItsState() {
        val memory = IntArray(0x10000)
        // LDX #0; loop: INX; STX $0200; JMP loop
        intArrayOf(0xA2, 0x00, 0xE8, 0x8E, 0x00, 0x02, 0x4C, 0x02, 0x04).copyInto(memory, 0x0400)
        memory[0xFFFC] = 0x00
        memory[0xFFFD] = 0x04
        val bus = object : MemoryBus {
            override fun read(address: Int) = memory[address]
            override fun write(address: Int, value: Int) { memory[address] = value }
        }
        val cpu = Cpu6502(bus)
        cpu.reset()
        repeat(50) { cpu.step() }
        val out = StateWriter()
        cpu.saveState(out)
        val copy = Cpu6502(bus)
        copy.restoreState(StateReader(out.toByteArray()))
        assertEquals(cpu.state(), copy.state())
        assertEquals(cpu.totalCycles, copy.totalCycles)
        assertFailsWith<IllegalArgumentException> { Cpu6502(bus).restoreState(StateReader(ByteArray(10))) }
    }
}
