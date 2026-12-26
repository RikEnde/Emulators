// SPDX-FileCopyrightText: 2026 The Arcslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package arcslop.desktop

import arcslop.archimedes.ArcMachine
import arcslop.archimedes.Vidc
import arcslop.cpu.Disassembler
import arcslop.devkit.BuildError
import arcslop.devkit.Swis
import arcslop.host.Options
import arcslop.host.Roms
import arcslop.host.USAGE
import arcslop.host.runHeadlessToBreakpoint
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import javax.imageio.ImageIO
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import javax.swing.UIManager
import kotlin.system.exitProcess

/** Writes [machine]'s picture to [file] as a PNG. */
fun saveScreenshot(machine: ArcMachine, file: File) {
    val vidc = machine.vidc
    val image = BufferedImage(vidc.frameWidth, vidc.frameHeight, BufferedImage.TYPE_INT_RGB)
    image.setRGB(0, 0, vidc.frameWidth, vidc.frameHeight, vidc.pixels, 0, Vidc.WIDTH)
    file.absoluteFile.parentFile?.mkdirs()
    ImageIO.write(image, "png", file)
}

fun useSystemLookAndFeel() {
    if (GraphicsEnvironment.isHeadless()) return
    try {
        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
    } catch (e: Exception) {
        System.err.println("Keeping Swing's own look: ${e.message}")
    }
}

fun main(args: Array<String>) {
    System.setProperty("apple.awt.application.name", "Arcslop")
    System.setProperty("apple.laf.useScreenMenuBar", "true")
    useSystemLookAndFeel()
    val options = try {
        Options.parse(args)
    } catch (e: IllegalArgumentException) {
        System.err.println(e.message)
        System.err.println(USAGE)
        exitProcess(2)
    }
    val roms = try {
        Roms.load(options.romDirectory)
    } catch (e: IOException) {
        val message = "${e.message}\n\nArcslop needs RISC OS 3.11 as ${Roms.NAME}: pass --roms DIR with the 2 MiB image."
        System.err.println(message)
        if (!options.headless && !GraphicsEnvironment.isHeadless()) {
            JOptionPane.showMessageDialog(null, message, "Arcslop", JOptionPane.ERROR_MESSAGE)
        }
        exitProcess(1)
    }
    if (options.headless) {
        val run = try {
            runHeadlessToBreakpoint(roms, options)
        } catch (e: IllegalArgumentException) {
            System.err.println(e.message)
            exitProcess(2)
        } catch (e: BuildError) {
            System.err.println(e.message)
            exitProcess(1)
        } catch (e: Exception) {
            System.err.println("Couldn't run: ${e.message}")
            exitProcess(1)
        }
        val machine = run.machine
        if (options.breakpoints.isNotEmpty()) {
            println(run.stop ?: "No breakpoint reached in ${options.seconds} seconds")
        }
        if (options.disassemble != null || options.breakpoints.isNotEmpty()) println(machine.cpu.state().summary)
        options.disassemble?.let {
            val labels = run.labels
            println(Disassembler({ a -> machine.memc.peekWord(a) }, Swis::name) { labels[it] }.listing(it.first, it.last))
        }
        options.screenshot?.let {
            saveScreenshot(machine, it)
            println("Saved ${it.path}")
        }
        return
    }
    SwingUtilities.invokeLater { EmulatorWindow(roms, options).show() }
}
