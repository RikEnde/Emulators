// SPDX-License-Identifier: BSD-3-Clause

package spectrum.desktop

import spectrum.JoystickMove
import spectrum.Key
import spectrum.KeyStroke
import java.awt.Rectangle
import java.awt.event.KeyEvent
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopTest {
    private fun keys(keyCode: Int, char: Char = KeyEvent.CHAR_UNDEFINED, control: Boolean = false, alt: Boolean = false) =
        KeyMapping.strokes(keyCode, char, control, alt).map { it.keys }

    @Test
    fun lettersFollowTheShiftsThePersonHolds() {
        val held = listOf(KeyStroke(setOf(Key.A), exact = false))
        assertEquals(held, KeyMapping.strokes(KeyEvent.VK_A, 'a', control = false, alt = false))
        assertEquals(held, KeyMapping.strokes(KeyEvent.VK_A, 'A', control = false, alt = false))
        assertEquals(held, KeyMapping.strokes(KeyEvent.VK_A, '\u0001', control = true, alt = false))
    }

    @Test
    fun symbolsAreTypedWhereTheSpectrumHasThem() {
        assertEquals(listOf(setOf(Key.SYMBOL_SHIFT, Key.P)), keys(KeyEvent.VK_QUOTE, '"'))
        assertEquals(listOf(setOf(Key.SYMBOL_SHIFT, Key.DIGIT_2)), keys(KeyEvent.VK_2, '@'))
        assertEquals(listOf(setOf(Key.SYMBOL_SHIFT, Key.X)), keys(KeyEvent.VK_3, '£', alt = true))
        assertEquals(
            listOf(setOf(Key.CAPS_SHIFT, Key.SYMBOL_SHIFT), setOf(Key.SYMBOL_SHIFT, Key.Y)),
            keys(KeyEvent.VK_OPEN_BRACKET, '['),
        )
        assertEquals(emptyList(), keys(KeyEvent.VK_4, '€', alt = true))
    }

    @Test
    fun theOtherKeysHaveAPlaceToo() {
        assertEquals(listOf(setOf(Key.CAPS_SHIFT, Key.DIGIT_0)), keys(KeyEvent.VK_BACK_SPACE, '\b'))
        assertEquals(listOf(setOf(Key.CAPS_SHIFT, Key.DIGIT_5)), keys(KeyEvent.VK_LEFT))
        assertEquals(listOf(setOf(Key.CAPS_SHIFT, Key.SPACE)), keys(KeyEvent.VK_ESCAPE))
        assertEquals(listOf(setOf(Key.CAPS_SHIFT, Key.DIGIT_1)), keys(KeyEvent.VK_F1))
        assertEquals(listOf(setOf(Key.CAPS_SHIFT, Key.DIGIT_0)), keys(KeyEvent.VK_F10))
        assertEquals(emptyList(), keys(KeyEvent.VK_F11))
    }

    @Test
    fun thePictureKeepsItsShape() {
        assertEquals(Rectangle(0, 0, 704, 576), ScreenPanel.fitRectangle(704, 576))
        assertEquals(Rectangle(148, 0, 704, 576), ScreenPanel.fitRectangle(1000, 576))
    }

    @Test
    fun theIconHasItsStripesOnARoundedSquare() {
        val icon = AppIcon.render(256)
        assertEquals(0, icon.getRGB(0, 0) ushr 24, "the corners are clear")
        val middle = (0 until 256).map { icon.getRGB(it, 128) }.distinct()
        for (colour in listOf(0xE0241B, 0xFFD500, 0x1FA548, 0x1BA7DE)) assertTrue(colour or (0xFF shl 24) in middle)
    }

    @Test
    fun theArrowsAndSpaceWorkAJoystick() {
        assertEquals(JoystickMove.LEFT, KeyMapping.joystickMove(KeyEvent.VK_LEFT))
        assertEquals(JoystickMove.FIRE, KeyMapping.joystickMove(KeyEvent.VK_SPACE))
        assertEquals(null, KeyMapping.joystickMove(KeyEvent.VK_A))
    }

    @Test
    fun theIconFilesHoldPictures() {
        val directory = Files.createTempDirectory("spectrum").toFile()
        try {
            for ((name, start, first) in listOf(Triple("a.icns", 16, 16), Triple("a.ico", 6 + 16 * 6, 16), Triple("a.png", 0, 512))) {
                val bytes = directory.resolve(name).also(AppIcon::writeFile).readBytes()
                assertEquals(first, ImageIO.read(ByteArrayInputStream(bytes, start, bytes.size - start)).width, name)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun drawsTheKeyboard() {
        val image = BufferedImage(KeyboardPicture.WIDTH.toInt(), KeyboardPicture.HEIGHT.toInt(), BufferedImage.TYPE_INT_RGB)
        KeyboardPicture.draw(image.createGraphics())
        assertTrue(image.getRGB(0, 0, image.width, image.height, null, 0, image.width).toSet().size > 100)
    }
}
