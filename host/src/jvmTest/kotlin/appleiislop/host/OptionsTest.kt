// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.host

import appleiislop.apple2.Apple2Model
import appleiislop.apple2.Disk
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OptionsTest {
    @Test fun invalidOptionsAreRejected() {
        for (args in listOf(
            arrayOf("--scale", "0"), arrayOf("--disk", "x.dsk", "--no-disk"), arrayOf("--origin", "1000"),
            arrayOf("--model", "IIc"), arrayOf("--state", "s.a2state", "--model", "IIe"),
            arrayOf("--debug-port", "4711", "--screenshot", "x.png"),
        )) {
            assertFailsWith<IllegalArgumentException>(args.joinToString(" ")) { Options.parse(args) }
        }
    }

    @Test fun modelsGoByTheirNames() {
        assertEquals(Apple2Model.APPLE_II_PLUS, Options.parse(emptyArray()).model)
        for ((name, model) in listOf("II" to Apple2Model.APPLE_II, "ii+" to Apple2Model.APPLE_II_PLUS,
            "IIe" to Apple2Model.APPLE_IIE, "enhanced" to Apple2Model.APPLE_IIE_ENHANCED)) {
            val options = Options.parse(arrayOf("--model", name))
            assertEquals(model, options.model)
            assertTrue(options.modelChosen)
        }
    }

    @Test fun onlyAPlainStartResumes() {
        assertTrue(Options.parse(emptyArray()).resumes)
        assertTrue(Options.parse(arrayOf("--model", "IIe")).resumes)
        assertFalse(Options.parse(arrayOf("--disk", "x.dsk")).resumes)
        assertFalse(Options.parse(arrayOf("--state", "x.a2state")).resumes)
        assertFalse(Options.parse(arrayOf("--type", "RUN\\n")).resumes)
    }

    @Test fun diskFileRoundtrip() {
        val directory = Files.createTempDirectory("apple-disks").toFile()
        try {
            val disk = Disk.blank()
            for (ext in listOf("dsk", "po", "nib")) {
                val file = File(directory, "test.$ext")
                DiskFile.save(disk, file)
                assertContentEquals(disk.toNibbles(), DiskFile.load(file).toNibbles())
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
