// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

import java.util.Locale
import kotlin.system.exitProcess

/**
 * Runs one of Frank Cringle's Z80 instruction exercisers, `zexdoc` or `zexall`,
 * and shows what it prints. Each line is a group of instructions, tried with many
 * register values. The program adds the results up to a checksum and compares it
 * with the one from a real Z80.
 *
 * They take about a minute each, so they aren't part of `jvmTest`. See the Gradle
 * tasks of the same names.
 */
fun main(arguments: Array<String>) {
    val name = arguments.single()
    val program = checkNotNull(Zex::class.java.getResourceAsStream("/reference/$name.com")) { "No $name.com" }
        .use { it.readBytes() }
    val start = System.nanoTime()
    var line = StringBuilder()
    var failed = false
    var complete = false
    val cycles = Zex(program).run { character ->
        when (character) {
            '\r' -> Unit
            '\n' -> {
                println()
                failed = failed || "ERROR" in line
                complete = complete || "Tests complete" in line
                line = StringBuilder()
            }
            else -> {
                print(character)
                System.out.flush()
                line.append(character)
            }
        }
    }
    complete = complete || "Tests complete" in line
    println()
    val seconds = (System.nanoTime() - start) / 1e9
    println(
        "%.0f seconds here; %.1f hours on a 3.5 MHz Z80".format(Locale.ROOT, seconds, cycles / 3.5e6 / 3600),
    )
    println(if (failed || !complete) "FAILED" else "All correct")
    if (failed || !complete) exitProcess(1)
}

/** 64 KiB of memory, and as much of CP/M as the exercisers use: printing. */
private class Zex(program: ByteArray) : Z80Bus {
    private val memory = ByteArray(0x10000)

    init {
        program.copyInto(memory, PROGRAM)
        // CP/M programs call address 5 for anything they want. The address in the
        // jump there is also the end of the memory they can use.
        memory[BDOS] = RET.toByte()
        memory[BDOS + 2] = 0xF0.toByte()
    }

    /** Runs the program until it goes back to CP/M, and returns the clock cycles it took. */
    fun run(print: (Char) -> Unit): Long {
        val cpu = Z80(this)
        cpu.loadState(Z80State(pc = PROGRAM, sp = 0xF000))
        while (cpu.pc != EXIT) {
            if (cpu.pc == BDOS) {
                when (cpu.c) {
                    2 -> print(cpu.e.toChar())
                    9 -> {
                        var address = (cpu.d shl 8) or cpu.e
                        while (read(address) != '$'.code) {
                            print(read(address).toChar())
                            address = (address + 1) and 0xFFFF
                        }
                    }
                    else -> error("CP/M function ${cpu.c} isn't here")
                }
            }
            cpu.step()
        }
        return cpu.totalCycles
    }

    override fun fetch(address: Int, refresh: Int) = memory[address].toInt() and 0xFF
    override fun read(address: Int) = memory[address].toInt() and 0xFF
    override fun write(address: Int, value: Int) {
        memory[address] = value.toByte()
    }
    override fun input(port: Int) = 0xFF
    override fun output(port: Int, value: Int) = Unit
    override fun idle(address: Int, cycles: Int) = Unit

    private companion object {
        const val EXIT = 0x0000
        const val BDOS = 0x0005
        const val PROGRAM = 0x0100
        const val RET = 0xC9
    }
}
