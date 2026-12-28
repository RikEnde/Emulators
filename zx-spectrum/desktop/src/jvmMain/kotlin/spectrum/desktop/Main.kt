// SPDX-License-Identifier: BSD-3-Clause

package spectrum.desktop

import spectrum.Ula
import spectrum.host.Options
import spectrum.host.USAGE
import spectrum.host.disassemble
import spectrum.host.loadRom
import spectrum.host.runHeadless
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import javax.imageio.ImageIO
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

/** Writes [pixels], a picture as [Ula.pixels] has it, to [file] as a PNG. */
fun saveScreenshot(pixels: IntArray, file: File) {
    val image = BufferedImage(Ula.WIDTH, Ula.HEIGHT, BufferedImage.TYPE_INT_RGB)
    image.setRGB(0, 0, Ula.WIDTH, Ula.HEIGHT, pixels, 0, Ula.WIDTH)
    file.absoluteFile.parentFile?.mkdirs()
    if (!ImageIO.write(image, "png", file)) throw IOException("Java can't write PNG files here")
}

fun main(args: Array<String>) {
    System.setProperty("apple.awt.application.name", "ZX Spectrum")
    System.setProperty("apple.laf.useScreenMenuBar", "true")

    val options = try {
        Options.parse(args)
    } catch (e: IllegalArgumentException) {
        System.err.println(e.message)
        System.err.println(USAGE)
        exitProcess(2)
    }
    val rom = try {
        loadRom(options.rom)
    } catch (e: IOException) {
        System.err.println(e.message)
        if (!options.headless && !GraphicsEnvironment.isHeadless()) {
            JOptionPane.showMessageDialog(null, e.message, "ZX Spectrum", JOptionPane.ERROR_MESSAGE)
        }
        exitProcess(1)
    }
    if (!options.headless) {
        SwingUtilities.invokeLater { EmulatorWindow(rom, options).show() }
        return
    }
    val run = try {
        runHeadless(rom, options)
    } catch (e: IOException) {
        System.err.println(e.message)
        exitProcess(1)
    }
    val machine = run.machine
    if (options.breakpoints.isNotEmpty()) {
        println(
            if (run.breakpoint != null) "Breakpoint at %04X: %s".format(run.breakpoint, machine.cpu.state().summary)
            else "No breakpoint reached before the run ended: ${machine.cpu.state().summary}",
        )
    }
    options.disassemble?.let { println(disassemble(machine, it)) }
    options.screenshot?.let {
        saveScreenshot(machine.ula.pixels, it)
        println("Saved ${it.path}")
    }
}
