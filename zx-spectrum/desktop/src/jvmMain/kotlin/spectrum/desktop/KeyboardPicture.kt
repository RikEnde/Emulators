// SPDX-License-Identifier: BSD-3-Clause

package spectrum.desktop

import spectrum.Key
import spectrum.KeyLegend
import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JPanel

/** A drawing of the Spectrum's keyboard with all the words on it, as large as the panel allows. */
class KeyboardPicture : JPanel() {
    init {
        preferredSize = Dimension((WIDTH * 0.9).toInt(), (HEIGHT * 0.9).toInt())
        background = CASE
    }

    override fun paintComponent(g: Graphics) {
        super.paintComponent(g)
        val scale = minOf(width / WIDTH, height / HEIGHT)
        val g2 = g.create() as Graphics2D
        g2.translate((width - WIDTH * scale) / 2, (height - HEIGHT * scale) / 2)
        g2.scale(scale, scale)
        draw(g2)
        g2.dispose()
    }

    companion object {
        /** One key and the space around it. */
        private const val PITCH = 100.0
        private const val ROW = 108.0
        private const val MARGIN = 20.0
        private const val KEY_WIDTH = 82.0
        private const val KEY_HEIGHT = 56.0

        /** Where the row starts, in keys. */
        private val INDENTS = listOf(0.0, 0.5, 0.75, 0.0)

        const val WIDTH = 10.75 * PITCH + 2 * MARGIN
        const val HEIGHT = 4 * ROW + 2 * MARGIN + 66

        private val CASE = Color(0x1C1C1E)
        private val KEY = Color(0x5B6B78)
        private val WHITE = Color(0xF4F4F4)
        private val RED = Color(0xFF6B5E)
        private val RED_ON_KEY = Color(0xFFB0A6)
        private val GREEN = Color(0x5FD068)

        private val INK = mapOf(
            "BLUE" to Color(0x7090FF), "RED" to RED, "MAGENTA" to Color(0xF070F0), "GREEN" to GREEN,
            "CYAN" to Color(0x50E0E0), "YELLOW" to Color(0xF0E050), "WHITE" to WHITE, "BLACK" to Color(0xA0A0A0),
        )

        private val HOST_KEYS = listOf(
            "Shift is CAPS SHIFT and Ctrl is SYMBOL SHIFT, for the red words on the keys.  " +
                "Symbols, arrows and Backspace work as usual.  Esc is BREAK.",
            "Tab is both shifts (extended mode): then a letter gives the green word above it, and Ctrl with a key the red one below.  " +
                "F1 to F10 are EDIT to DELETE.",
        )

        /** Draws it [WIDTH] by [HEIGHT]. */
        fun draw(g: Graphics2D) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            for ((n, row) in KeyLegend.rows.withIndex()) {
                var x = MARGIN + INDENTS[n] * PITCH
                for (legend in row) {
                    val pitch = when (legend.key) {
                        Key.CAPS_SHIFT -> 1.25 * PITCH
                        Key.SPACE -> 1.5 * PITCH
                        else -> PITCH
                    }
                    drawKey(g, legend, x, MARGIN + n * ROW + 32, pitch - PITCH + KEY_WIDTH)
                    x += pitch
                }
            }
            for ((n, line) in HOST_KEYS.withIndex()) {
                text(g, line, WIDTH / 2, HEIGHT - MARGIN - 24 + n * 22, WIDTH - 2 * MARGIN, 16f, WHITE)
            }
        }

        private fun drawKey(g: Graphics2D, legend: KeyLegend, x: Double, y: Double, width: Double) {
            g.color = KEY
            g.fill(RoundRectangle2D.Double(x, y, width, KEY_HEIGHT, 12.0, 12.0))
            val middle = x + width / 2
            when {
                legend.main.length > 1 -> {
                    val words = (if (legend.key == Key.SPACE) "BREAK SPACE" else legend.main).split(" ")
                    val first = y + KEY_HEIGHT / 2 + 5 - (words.size - 1) * 9
                    for ((n, word) in words.withIndex()) text(g, word, middle, first + n * 18, width - 8, 14f, WHITE)
                }
                legend.main[0].isDigit() -> {
                    text(g, legend.keyword, middle, y - 20, PITCH - 4, 12f, WHITE)
                    text(g, legend.above, middle, y - 6, PITCH - 4, 12f, INK[legend.above] ?: WHITE)
                    text(g, legend.main, x + width * 0.3, y + 38, width / 2, 28f, WHITE)
                    text(g, legend.symbol, x + width * 0.72, y + 36, width / 2, 20f, RED_ON_KEY)
                }
                else -> {
                    text(g, legend.above, middle, y - 6, PITCH - 4, 12f, GREEN)
                    text(g, legend.main, x + width * 0.25, y + 29, width / 2, 26f, WHITE)
                    text(g, legend.symbol, x + width * 0.7, y + 23, width / 2, if (legend.symbol.length > 2) 13f else 18f, RED_ON_KEY)
                    text(g, legend.keyword, middle, y + 48, width - 6, 13f, WHITE)
                }
            }
            text(g, legend.below, middle, y + KEY_HEIGHT + 14, PITCH - 4, 12f, RED)
        }

        /** [text] centred at [x], in [size] or as much smaller as it takes to fit in [width]. */
        private fun text(g: Graphics2D, text: String, x: Double, y: Double, width: Double, size: Float, colour: Color) {
            if (text.isEmpty()) return
            g.color = colour
            val font = Font(Font.SANS_SERIF, Font.BOLD, 12).deriveFont(size)
            val wanted: Rectangle2D = font.getStringBounds(text, g.fontRenderContext)
            val fitted = if (wanted.width <= width) font else font.deriveFont((size * width / wanted.width).toFloat())
            g.font = fitted
            g.drawString(text, (x - fitted.getStringBounds(text, g.fontRenderContext).width / 2).toFloat(), y.toFloat())
        }
    }
}
