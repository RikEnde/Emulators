// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.desktop

import appleiislop.apple2.Apple2Machine
import appleiislop.apple2.Video
import appleiislop.host.Options
import appleiislop.host.Roms
import appleiislop.host.USAGE
import appleiislop.host.disassemble
import appleiislop.host.runHeadless
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import javax.imageio.ImageIO
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

/** Writes [machine]'s picture to [file] as a PNG, as the window shows it at scale 1. */
fun saveScreenshot(machine: Apple2Machine, file: File) {
    val view = ScreenPanel.VIEW
    val image = BufferedImage(view.width, view.height, BufferedImage.TYPE_INT_RGB)
    image.setRGB(0, 0, view.width, view.height, machine.video.pixels, view.y * Video.WIDTH + view.x, Video.WIDTH)
    file.absoluteFile.parentFile?.mkdirs()
    ImageIO.write(image, "png", file)
}

fun main(args: Array<String>) {
    System.setProperty("apple.awt.application.name", "AppleIIslop")
    System.setProperty("apple.laf.useScreenMenuBar", "true")

    val options = try {
        Options.parse(args)
    } catch (e: IllegalArgumentException) {
        System.err.println(e.message)
        System.err.println(USAGE)
        exitProcess(2)
    }
    val roms = try {
        Roms.load(options.romDirectory, options.diskInterface, options.model)
    } catch (e: IOException) {
        val model = options.model
        val message = if (options.romDirectory == null) {
            "${e.message}\n\nThis build is incomplete. Pass --roms DIR with the ROMs for the ${model.title}: " +
                "${model.romFile}, ${model.characterRomFile} and, for disks, disk2.rom."
        } else {
            "${e.message}\n\nPut the ROMs for the ${model.title} in that directory: ${model.romFile}, " +
                "${model.characterRomFile} and, for disks, disk2.rom; or leave out --roms to use the built-in ones."
        }
        System.err.println(message)
        if (options.screenshot == null && options.disassemble == null && !GraphicsEnvironment.isHeadless()) {
            JOptionPane.showMessageDialog(null, message, "AppleIIslop", JOptionPane.ERROR_MESSAGE)
        }
        exitProcess(1)
    }
    if (!roms.hasDisk && options.disks.any { it != null }) {
        val where = options.romDirectory?.let { "put disk2.rom in ${it.path}" } ?: "this build has no disk2.rom"
        System.err.println("--disk needs the Disk II interface: $where.")
        exitProcess(2)
    }
    if (options.screenshot != null || options.disassemble != null) {
        val run = try {
            runHeadless(roms, options)
        } catch (e: IOException) {
            System.err.println("Couldn't load media: ${e.message}")
            exitProcess(1)
        }
        val machine = run.machine
        if (options.breakpoints.isNotEmpty()) {
            println(
                if (run.breakpoint != null) "Breakpoint at %04X: %s".format(run.breakpoint, machine.cpu.state().summary)
                else "No breakpoint reached before the run ended: ${machine.cpu.state().summary}",
            )
        }
        options.disassemble?.let { println(disassemble(machine, it, options.origin ?: it.first)) }
        options.screenshot?.let {
            saveScreenshot(machine, it)
            println("Saved ${it.path}")
        }
        return
    }
    SwingUtilities.invokeLater { EmulatorWindow(roms, options).show() }
}
