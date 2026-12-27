// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import java.util.zip.GZIPInputStream
import kotlinx.serialization.json.*
import kotlin.test.*

/** Compares the CPU with recorded results; see `resources/reference/README.md`. */
class Z80ReferenceTests {
    /** What the pins show for one clock cycle: `r-m-` is a memory read, `-w-i` a port write. */
    private data class Cycle(val address: Int, val value: Int?, val pins: String)

    private class RecordingBus : Z80Bus {
        val memory = IntArray(0x10000)
        val cycles = mutableListOf<Cycle>()

        /** What the ports answer, and what was sent to them. */
        var inputs = ArrayDeque<Int>()
        val ports = mutableListOf<Triple<Int, Int, String>>()

        private fun cycle(address: Int, value: Int? = null, pins: String = "----") {
            cycles += Cycle(address, value, pins)
        }

        override fun fetch(address: Int, refresh: Int): Int {
            cycle(address)
            cycle(address, pins = "r-m-")
            cycle(refresh, memory[address])
            cycle(refresh)
            return memory[address]
        }

        override fun read(address: Int): Int {
            cycle(address)
            cycle(address, pins = "r-m-")
            cycle(address, memory[address])
            return memory[address]
        }

        override fun write(address: Int, value: Int) {
            memory[address] = value
            cycle(address)
            cycle(address, value, "-wm-")
            cycle(address)
        }

        override fun input(port: Int): Int {
            val value = inputs.removeFirst()
            ports += Triple(port, value, "r")
            cycle(port)
            cycle(port)
            cycle(port, pins = "r--i")
            cycle(port, value)
            return value
        }

        override fun output(port: Int, value: Int) {
            ports += Triple(port, value, "w")
            cycle(port)
            cycle(port)
            cycle(port, value, "-w-i")
            cycle(port)
        }

        override fun idle(address: Int, cycles: Int) = repeat(cycles) { cycle(address) }
    }

    @Test fun allOpcodesMatchTheRecordedRegistersMemoryAndCycles() {
        val bus = RecordingBus()
        val cpu = Z80(bus)
        val resource = checkNotNull(javaClass.getResourceAsStream("/reference/z80-vectors.jsonl.gz"))
        var caseCount = 0
        val opcodes = mutableSetOf<String>()
        GZIPInputStream(resource).bufferedReader().useLines { lines ->
            for (line in lines) {
                val test = Json.parseToJsonElement(line).jsonObject
                val name = test.getValue("name").jsonPrimitive.content
                val initial = test.getValue("initial").jsonObject
                val expected = test.getValue("final").jsonObject
                val ports = test["ports"]?.jsonArray.orEmpty().map {
                    Triple(it.jsonArray[0].jsonPrimitive.int, it.jsonArray[1].jsonPrimitive.int, it.jsonArray[2].jsonPrimitive.content)
                }
                bus.memory.fill(0)
                for ((address, value) in initial.ram()) bus.memory[address] = value
                bus.cycles.clear()
                bus.ports.clear()
                bus.inputs = ArrayDeque(ports.filter { it.third == "r" }.map { it.second })
                cpu.loadState(initial.state())

                val count = cpu.step()

                assertEquals(expected.state(), cpu.state(), "$name: registers")
                for ((address, value) in expected.ram()) assertEquals(value, bus.memory[address], "$name: RAM $address")
                assertEquals(ports, bus.ports, "$name: ports")
                val cycles = test.getValue("cycles").jsonArray.map {
                    Cycle(it.jsonArray[0].jsonPrimitive.int, it.jsonArray[1].jsonPrimitive.intOrNull, it.jsonArray[2].jsonPrimitive.content)
                }
                assertEquals(cycles, bus.cycles, "$name: cycles")
                assertEquals(cycles.size, count, "$name: cycle count")
                opcodes += name.substringBeforeLast(' ')
                caseCount++
            }
        }
        assertEquals(1604, opcodes.size)
        assertEquals(CASES, caseCount)
    }

    private fun JsonObject.number(name: String) = getValue(name).jsonPrimitive.int

    private fun JsonObject.ram() = getValue("ram").jsonArray.map {
        it.jsonArray[0].jsonPrimitive.int to it.jsonArray[1].jsonPrimitive.int
    }

    private fun JsonObject.state() = Z80State(
        af = (number("a") shl 8) or number("f"),
        bc = (number("b") shl 8) or number("c"),
        de = (number("d") shl 8) or number("e"),
        hl = (number("h") shl 8) or number("l"),
        ix = number("ix"),
        iy = number("iy"),
        sp = number("sp"),
        pc = number("pc"),
        af2 = number("af_"),
        bc2 = number("bc_"),
        de2 = number("de_"),
        hl2 = number("hl_"),
        i = number("i"),
        r = number("r"),
        interruptMode = number("im"),
        iff1 = number("iff1") != 0,
        iff2 = number("iff2") != 0,
        wz = number("wz"),
        q = number("q"),
    )

    private companion object {
        const val CASES = 28_005
    }
}
