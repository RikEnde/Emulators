// SPDX-License-Identifier: BSD-3-Clause

package spectrum.desktop

import java.awt.Color
import java.awt.RenderingHints
import java.awt.Taskbar
import java.awt.geom.Area
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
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
}
