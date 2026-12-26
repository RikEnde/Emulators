// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.devkit

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DevkitTest {
    private val directory = Files.createTempDirectory("apple-devkit").toFile()

    @AfterTest
    fun cleanUp() {
        directory.deleteRecursively()
    }

    @Test
    fun takesMachineCodeWithItsLoadAddress() {
        val code = File(directory, "code.bin").apply { writeBytes(byteArrayOf(1, 0x60)) }
        assertTrue(Devkit.canBuild(File("${code.path}@6000")))
        assertFalse(Devkit.canBuild(File(directory, "code.txt")))
        val file = Devkit.build(File("${code.path}@6000")).file
        assertEquals(listOf("CODE", 0x6000, 0x6000, listOf<Byte>(1, 0x60), false),
            listOf(file.name, file.load, file.exec, file.data.toList(), file.isBasic))
        assertEquals("BLOAD CODE\nCALL ${0x6000}", file.runCommand)
        assertEquals(0x6001, Devkit.build(File("${code.path}@6000"), exec = "6001").file.exec)
        for (bad in listOf("", "@", "@start", "@FFFF")) {
            assertFailsWith<BuildError>(bad) { Devkit.build(File(code.path + bad)) }
        }
        assertFailsWith<BuildError> { Devkit.build(File("${code.path}@6000"), exec = "nowhere") }
        assertFailsWith<BuildError> { Devkit.build(File(directory, "missing.bin@6000")) }
    }
}
