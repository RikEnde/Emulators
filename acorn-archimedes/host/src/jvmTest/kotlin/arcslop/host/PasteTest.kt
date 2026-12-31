// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

import arcslop.archimedes.ArcKey
import arcslop.archimedes.ArcMachine
import arcslop.archimedes.ArcModel
import arcslop.archimedes.Typist
import arcslop.devkit.BasicTokeniser
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertTrue

/** Pastes a program through the [Emulator], as the window does. */
class PasteTest {
    private val roms = Roms.load(File(System.getProperty("arcslop.romDirectory") ?: "../roms"))

    /** A machine at BASIC's prompt. */
    private fun basic(): ArcMachine {
        val machine = roms.newMachine(ArcModel.A310, null, null)
        machine.keyboard.press(ArcKey.DELETE)
        machine.runForSeconds(2.0)
        machine.keyboard.release(ArcKey.DELETE)
        machine.keyboardChanged()
        val typist = Typist()
        typeAtCommandLine(typist, machine, "basic\n")
        while (typist.busy) {
            typist.update(machine)
            Emulator.runFrame(machine)
        }
        machine.runForSeconds(1.0)
        return machine
    }

    private fun ArcMachine.bytes(address: Int, length: Int) =
        ByteArray(length) { (memc.peekWord((address + it) and 3.inv()) ushr (8 * ((address + it) and 3))).toByte() }

    @Test
    fun pastedTextArrivesWholeAndFasterThanRealTime() {
        val machine = basic()
        val emulator = Emulator(
            newMachine = { machine },
            cmosFile = null,
            soundEnabled = false,
            listener = object : Emulator.Listener {
                override fun frameReady(frameCount: Long) {}
            },
        )
        val program = (1..40).joinToString("\n") { "${it * 10} PRINT \"Line $it, AABBCC\"" }
        val expected = BasicTokeniser.tokenise(program)
        fun stored(): Boolean {
            val same = CompletableFuture<Boolean>()
            emulator.post { same.complete(it.bytes(PAGE, expected.size).contentEquals(expected)) }
            return same.get(10, TimeUnit.SECONDS)
        }
        emulator.start()
        try {
            val start = System.nanoTime()
            emulator.type(program + "\n", pasted = true)
            // Only a failure gets as far as the deadline.
            val deadline = start + TimeUnit.MINUTES.toNanos(2)
            while (!stored()) {
                assertTrue(System.nanoTime() < deadline, "BASIC doesn't have the whole program")
                Thread.sleep(20)
            }
            val seconds = (System.nanoTime() - start) / 1e9
            val emulated = emulator.frameCount / 50.0
            assertTrue(seconds < emulated / 2, "$emulated s of typing took $seconds s")
        } finally {
            emulator.stop()
        }
    }

    private companion object {
        /** Where RISC OS 3.11's BASIC puts the program. */
        const val PAGE = 0x8F00
    }
}
