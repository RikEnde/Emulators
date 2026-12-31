// SPDX-License-Identifier: BSD-3-Clause

package elkslop.host

import elkslop.electron.ElectronMachine
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertTrue

/** Pastes a program through the [Emulator], as the window does. */
class PasteTest {
    private val os = File("../roms/os.rom").readBytes()
    private val basic = File("../roms/basic.rom").readBytes()
    private val emulator = Emulator(
        createMachine = { ElectronMachine(os, basic) },
        soundEnabled = false,
        listener = object : Emulator.Listener {
            override fun frameReady(frameCount: Long) {}
            override fun stopped(error: Throwable) {}
        },
    )

    private fun screen(): List<String> {
        val lines = CompletableFuture<List<String>>()
        emulator.post { lines.complete(it.screenText()) }
        return lines.get(10, TimeUnit.SECONDS)
    }

    @Test
    fun pastedTextArrivesWholeAndFasterThanRealTime() {
        // The sum is only right if every line arrived.
        val program = "0 A=0\n" + (1..LINES).joinToString("") { "$it A=A+$it\n" } + "${LINES + 1} PRINT A\nRUN\n"
        emulator.start()
        try {
            val start = System.nanoTime()
            emulator.type(program, delayFrames = BOOT_FRAMES, pasted = true)
            val sum = (LINES * (LINES + 1) / 2).toString()
            // Only a failure gets as far as the deadline.
            val deadline = start + TimeUnit.MINUTES.toNanos(2)
            while (screen().none { it.trim() == sum }) {
                assertTrue(System.nanoTime() < deadline, "No $sum:\n" + screen().joinToString("\n"))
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
        const val BOOT_FRAMES = 100
        const val LINES = 60
    }
}
