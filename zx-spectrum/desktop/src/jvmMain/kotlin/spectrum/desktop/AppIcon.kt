// SPDX-License-Identifier: BSD-3-Clause

package spectrum.desktop

import java.awt.Color
import java.awt.RenderingHints
import java.awt.Taskbar
import java.awt.geom.Area
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import javax.swing.JFrame

/**
 * The application icon: the slanted red, yellow, green and cyan stripes of the
 * Spectrum's case, on black, in a rounded square like the other emulators' icons.
 */
object AppIcon {
    private val BLACK = Color(0x1C1C1E)

    /** The stripes from the left. */
    private val STRIPES = listOf(0xE0241B, 0xFFD500, 0x1FA548, 0x1BA7DE).map(::Color)

    // As parts of the icon's size.
    private const val CORNER = 0.36
    private const val STRIPE_WIDTH = 0.115

    /** Where the first stripe starts at the bottom, and how far right of that it is at the top. */
    private const val LEFT = 0.12
    private const val SLANT = 0.30

    /** The icon at [size] x [size] pixels. */
    fun render(size: Int): BufferedImage {
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.scale(size.toDouble(), size.toDouble())
        g.color = BLACK
        val square = RoundRectangle2D.Double(0.0, 0.0, 1.0, 1.0, CORNER, CORNER)
        g.fill(square)
        // Each stripe goes on to the right end, under the next ones, so no black shows between them.
        val right = LEFT + STRIPES.size * STRIPE_WIDTH
        for ((n, colour) in STRIPES.withIndex()) {
            val left = LEFT + n * STRIPE_WIDTH
            val stripe = Path2D.Double().apply {
                moveTo(left, 1.0)
                lineTo(left + SLANT, 0.0)
                lineTo(right + SLANT, 0.0)
                lineTo(right, 1.0)
                closePath()
            }
            g.color = colour
            g.fill(Area(square).apply { intersect(Area(stripe)) })
        }
        g.dispose()
        return image
    }

    /** Sets the icon of [frame] (its title bar, the Windows taskbar, Linux docks) and of the macOS Dock. */
    fun install(frame: JFrame) {
        frame.iconImages = listOf(16, 32, 64, 128, 256).map(::render)
        try {
            val taskbar = Taskbar.getTaskbar()
            if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) taskbar.iconImage = render(512)
        } catch (_: UnsupportedOperationException) {
            // No taskbar on this platform; window icons are enough.
        }
    }

    /** Writes the icon to [file] in the format its extension names: `.icns` for macOS, `.ico` for Windows, or `.png`. */
    fun writeFile(file: File) {
        val bytes = when (file.extension.lowercase()) {
            "icns" -> icns()
            "ico" -> ico()
            "png" -> png(512)
            else -> throw IllegalArgumentException("Unknown icon type: ${file.name}")
        }
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    private fun png(size: Int): ByteArray = ByteArrayOutputStream().also { ImageIO.write(render(size), "png", it) }.toByteArray()

    /** Apple icon image: a big-endian "icns" header, then typed PNG entries. */
    private fun icns(): ByteArray {
        // ic11-ic14 and ic10 are the Retina (@2x) versions of 16, 32, 128, 256 and 512.
        // Not icp6: iconutil reads it as 48 pixels.
        val types = listOf(
            "icp4" to 16, "icp5" to 32, "ic07" to 128, "ic08" to 256, "ic09" to 512,
            "ic11" to 32, "ic12" to 64, "ic13" to 256, "ic14" to 512, "ic10" to 1024,
        )
        val entries = ByteArrayOutputStream()
        val out = DataOutputStream(entries)
        for ((type, size) in types) {
            val data = png(size)
            out.writeBytes(type)
            out.writeInt(8 + data.size)
            out.write(data)
        }
        val file = ByteArrayOutputStream()
        DataOutputStream(file).apply {
            writeBytes("icns")
            writeInt(8 + entries.size())
            write(entries.toByteArray())
        }
        return file.toByteArray()
    }

    /** Windows icon: a little-endian directory of PNG images (Vista and later). */
    private fun ico(): ByteArray {
        val images = listOf(16, 32, 48, 64, 128, 256).map { it to png(it) }
        val header = ByteBuffer.allocate(6 + 16 * images.size).order(ByteOrder.LITTLE_ENDIAN)
        header.putShort(0).putShort(1).putShort(images.size.toShort())
        var offset = header.capacity()
        for ((size, data) in images) {
            header.put((size % 256).toByte()).put((size % 256).toByte()) // 0 means 256
            header.put(0).put(0).putShort(1).putShort(32)
            header.putInt(data.size).putInt(offset)
            offset += data.size
        }
        return ByteArrayOutputStream().apply {
            write(header.array())
            for ((_, data) in images) write(data)
        }.toByteArray()
    }
}
