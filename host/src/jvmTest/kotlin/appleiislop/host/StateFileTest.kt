// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.host

import appleiislop.apple2.Apple2Model
import appleiislop.apple2.Apple2Snapshot
import appleiislop.apple2.Disk
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StateFileTest {
    @Test
    fun savesAndLoadsAState() {
        val directory = Files.createTempDirectory("appleiislop").toFile()
        try {
            val file = File(directory, "game.${StateFile.EXTENSION}")
            val disk = Disk.blank()
            val snapshot = Apple2Snapshot(
                Apple2Model.APPLE_IIE, true, byteArrayOf(1, 2, 3), disks = listOf(null, disk), notes = mapOf("disk1.name" to "work.dsk"),
            )
            StateFile.save(snapshot, file)
            assertEquals(listOf(file.name), directory.list()!!.toList(), "no temporary file is left")
            val loaded = StateFile.load(file)
            assertEquals(Apple2Model.APPLE_IIE, loaded.model)
            assertTrue(loaded.diskInterface)
            assertContentEquals(byteArrayOf(1, 2, 3), loaded.machine)
            assertNull(loaded.disks[0])
            assertContentEquals(disk.toNibbles(), loaded.disks[1]!!.toNibbles())
            assertEquals("work.dsk", loaded.notes["disk1.name"])

            val notAState = File(directory, "hello.bas").apply { writeText("10 PRINT 42\n") }
            assertFailsWith<IOException> { StateFile.load(notAState) }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun aStateFitsOnlyAMachineLikeIt() {
        val roms = Roms.load(null)
        val withDisks = roms.newMachine(Apple2Model.APPLE_II_PLUS)
        val withoutDisks = roms.newMachine(Apple2Model.APPLE_II_PLUS, disk = false)
        assertNull(withoutDisks.disk)
        val state = Apple2Snapshot.of(withDisks)
        assertFailsWith<IllegalArgumentException> { state.restoreInto(withoutDisks) }
        assertFailsWith<IllegalArgumentException> { state.restoreInto(roms.newMachine(Apple2Model.APPLE_IIE)) }
        state.restoreInto(roms.newMachine(Apple2Model.APPLE_II_PLUS))
    }
}
