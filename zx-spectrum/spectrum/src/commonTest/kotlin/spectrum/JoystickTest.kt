// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import kotlin.test.Test
import kotlin.test.assertEquals

class JoystickTest {
    private val joystick = Joystick()

    private fun pressed() = Key.entries.filter { joystick.keys.isPressed(it) }.toSet()

    @Test
    fun aKempstonHasABitForEachMove() {
        joystick.type = JoystickType.KEMPSTON
        val bits = listOf(JoystickMove.RIGHT to 1, JoystickMove.LEFT to 2, JoystickMove.DOWN to 4, JoystickMove.UP to 8, JoystickMove.FIRE to 16)
        for ((move, bit) in bits) {
            joystick.set(move, down = true)
            assertEquals(bit, joystick.port)
            joystick.set(move, down = false)
        }
        joystick.set(JoystickMove.UP, down = true)
        joystick.set(JoystickMove.FIRE, down = true)
        assertEquals(0b11000, joystick.port)
        assertEquals(emptySet(), pressed())
    }

    @Test
    fun theOthersPressKeys() {
        val moves = listOf(JoystickMove.LEFT, JoystickMove.RIGHT, JoystickMove.UP, JoystickMove.DOWN, JoystickMove.FIRE)
        val expected = mapOf(
            JoystickType.SINCLAIR_1 to "67980", JoystickType.SINCLAIR_2 to "12435", JoystickType.CURSOR to "58760",
        )
        for ((type, keys) in expected) {
            joystick.type = type
            for ((move, key) in moves.zip(keys.toList())) {
                joystick.set(move, down = true)
                assertEquals(setOf(Key.of(key)!!), pressed(), "$type $move")
                joystick.set(move, down = false)
            }
        }
    }

    @Test
    fun anotherTypeLetsGo() {
        joystick.type = JoystickType.CURSOR
        joystick.set(JoystickMove.FIRE, down = true)
        joystick.type = null
        joystick.set(JoystickMove.FIRE, down = true)
        assertEquals(emptySet(), pressed())
    }

    @Test
    fun programsReadIt() {
        // LD BC,$001F; IN A,(C); LD D,A; LD A,$EF; IN A,($FE)
        val program = intArrayOf(0x01, 0x1F, 0x00, 0xED, 0x78, 0x57, 0x3E, 0xEF, 0xDB, 0xFE)
        fun run(type: JoystickType?): Pair<Int, Int> {
            val machine = SpectrumMachine(ByteArray(SpectrumMachine.ROM_SIZE) { program.getOrElse(it) { 0 }.toByte() })
            machine.joystick.type = type
            machine.joystick.set(JoystickMove.FIRE, down = true)
            machine.keyboard.press(Key.DIGIT_9)
            repeat(5) { machine.step() }
            return machine.cpu.d to (machine.cpu.a and 0x1F)
        }
        assertEquals(0xFF to 0b11101, run(null))
        assertEquals(0x10 to 0b11101, run(JoystickType.KEMPSTON))
        assertEquals(0xFF to 0b11100, run(JoystickType.SINCLAIR_1))
    }
}
