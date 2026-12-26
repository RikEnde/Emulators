// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.desktop

import appleiislop.host.Options
import appleiislop.host.Roms
import appleiislop.host.runHeadless
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopTest {
    @Test fun bundledRomsBootAndRender() {
        val m = runHeadless(Roms.load(null, false), Options.parse(arrayOf("--no-disk", "--type", "PRINT 2+2\\n"))).machine
        assertTrue(m.textLines().any { it.trim() == "4" })
        val file = Files.createTempFile("apple-frame", ".png").toFile()
        try {
            saveScreenshot(m, file)
            val image = javax.imageio.ImageIO.read(file)
            assertEquals(640, image.width)
            assertEquals(480, image.height)
        } finally {
            file.delete()
        }
    }
}
