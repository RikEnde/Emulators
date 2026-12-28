// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TapeTest {
    /** The changes of the signal, as the level and when. */
    private val changes = mutableListOf<Pair<Boolean, Long>>()
    private val deck = TapeDeck { level, time -> if (level != (changes.lastOrNull()?.first ?: false)) changes += level to time }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun tzx(vararg blocks: Int) = Tape.parse("ZXTape!\u001A".encodeToByteArray() + bytes(1, 20) + bytes(*blocks))

    /** Plays all of [tape]; when the signal changed. */
    private fun play(tape: Tape): List<Long> {
        changes.clear()
        deck.tape = tape
        deck.play(0)
        deck.catchUp(1_000_000_000)
        return changes.map { it.second }
    }

    private val header = Tape.withFlag(0, bytes(0) + "hello     ".encodeToByteArray() + bytes(5, 0, 10, 0, 5, 0))

    @Test
    fun aTapFileComesBackAsItWas() {
        val data = Tape.withFlag(0xFF, bytes(1, 2, 3, 4, 5))
        val file = bytes(19, 0) + header + bytes(7, 0) + data
        val tape = Tape.parse(file, "hello.tap")
        assertEquals(listOf<String?>("Program: hello", "7 bytes"), tape.blocks.map { it.title })
        assertContentEquals(file, tape.toTap())
        assertContentEquals(file, Tape.parse(tape.toTzx()).toTap())
        assertContentEquals(file, Tape.of(listOf(header, data)).toTap())
        assertFalse(tape.changed)
    }

    @Test
    fun parityIsAllBytesTogether() {
        assertContentEquals(bytes(0xFF, 1, 2, 0xFC), Tape.withFlag(0xFF, bytes(1, 2)))
    }

    @Test
    fun refusesOtherFiles() {
        fun refuses(file: ByteArray) = assertFailsWith<IllegalArgumentException> { Tape.parse(file) }.message
        assertEquals("The tape is empty", refuses(ByteArray(0)))
        assertEquals("The tape is cut short, or isn't a TAP or TZX file", refuses("10 PRINT 42".encodeToByteArray()))
        assertEquals("The tape is cut short, or isn't a TAP or TZX file", refuses(bytes(19, 0) + header.copyOf(10)))
        assertEquals("The tape has a CSW recording ($18), which is not supported", assertFailsWith<IllegalArgumentException> { tzx(0x18) }.message)
        assertEquals("The tape is cut short", assertFailsWith<IllegalArgumentException> { tzx(0x12, 1) }.message)
    }

    @Test
    fun aBlockSoundsLikeTheRoms() {
        val times = play(Tape.of(listOf(bytes(0xFF, 0x80))))
        // The first pulse is low, like the silence before it, so the first change is at its end.
        val pulses = (listOf(0L) + times).zipWithNext { a, b -> (b - a).toInt() }
        // After the last one the signal is high for a millisecond, and then low.
        assertEquals(List(3223) { 2168 } + listOf(667, 735) + List(18) { 1710 } + List(14) { 855 } + 3500, pulses)
        assertFalse(deck.level)
        assertFalse(deck.playing)
        assertTrue(deck.atEnd)
    }

    @Test
    fun turboBlocksHaveTheirOwnPulses() {
        // Two pilot pulses of 100, syncs of 50 and 60, bits of 10 and 20, and only 2 bits of the last byte.
        val tape = tzx(0x11, 100, 0, 50, 0, 60, 0, 10, 0, 20, 0, 2, 0, 2, 0, 0, 1, 0, 0, 0x40)
        assertEquals(listOf(100L, 200, 250, 310, 320, 330, 350, 370), play(tape))
        assertFalse(tape.fitsTap)
    }

    @Test
    fun tonesPulsesLoopsAndLevels() {
        // Twice a tone of 2 pulses and pulses of 5 and 7; then a level, and samples of 100 cycles: 1 1 0 1.
        val tape = tzx(
            0x30, 2, 'h'.code, 'i'.code,
            0x24, 2, 0, 0x12, 10, 0, 2, 0, 0x13, 2, 5, 0, 7, 0, 0x25,
            0x2B, 1, 0, 0, 0, 1,
            0x15, 100, 0, 0, 0, 4, 1, 0, 0, 0xD0,
        )
        // The last pulse of the loop is high, and so are the first samples.
        assertEquals(listOf(10L, 20, 25, 32, 42, 52, 57, 264, 364), play(tape))
        assertEquals(listOf(null, null, null, null, null, null, null), tape.blocks.map { it.title })
    }

    @Test
    fun aTapeThatStopsGoesOnWhenItIsPlayedAgain() {
        for (stop in listOf(intArrayOf(0x20, 0, 0), intArrayOf(0x2A, 0, 0, 0, 0))) {
            val tone = intArrayOf(0x12, 10, 0, 3, 0)
            assertEquals(listOf(10L, 20), play(tzx(*tone, *stop, *tone)))
            assertFalse(deck.playing)
            assertFalse(deck.atEnd)
            deck.play(2_000_000_000)
            deck.catchUp(2_100_000_000)
            assertTrue(deck.atEnd)
        }
    }

    @Test
    fun aJumpForEverEnds() {
        play(tzx(0x23, 0, 0))
        assertFalse(deck.playing)
    }

    @Test
    fun stoppingKeepsThePlace() {
        deck.tape = tzx(0x12, 100, 0, 4, 0)
        deck.play(1000)
        deck.catchUp(1150)
        deck.stop(1150)
        deck.catchUp(5000)
        deck.play(6000)
        deck.catchUp(10_000)
        assertEquals(listOf(1100L, 6050, 6150, 6250), changes.map { it.second })
        deck.rewind(20_000)
        assertEquals(0, deck.block)
    }

    @Test
    fun startsForALoaderAndStopsWhenNobodyListens() {
        deck.tape = Tape.of(listOf(header, header))
        // Reading the keyboard now and then does nothing.
        for (n in 0..1000) deck.read(n * 70_000L, n.toLong())
        assertFalse(deck.playing)
        val start = 100_000_000L
        for (n in 0..30) deck.read(start + n * 59, (n and 0xFF).toLong() shl 40)
        assertTrue(deck.playing)
        assertTrue(deck.loading(start + 2000))
        deck.catchUp(start + 300_000_000)
        assertFalse(deck.playing)
        assertEquals(1, deck.block)
        // Started by hand it doesn't stop.
        deck.play(start + 300_000_000)
        deck.catchUp(start + 600_000_000)
        assertEquals(2, deck.block)

        deck.rewind(start + 600_000_000)
        deck.automatic = false
        deck.romLoads(start + 600_000_000)
        assertFalse(deck.playing)
    }

    @Test
    fun hearsWhatIsSaved() {
        // What one deck plays, another saves.
        val other = TapeDeck { _, _ -> }
        val player = TapeDeck(other::save)
        val blocks = listOf(header, Tape.withFlag(0xFF, ByteArray(300) { (it * 7).toByte() }))
        player.tape = Tape.of(blocks)
        player.play(1000)
        player.catchUp(1_000_000_000)
        assertNull(player.tape!!.blocks.firstOrNull { it.standardData == null })
        other.catchUp(1_000_000_000)
        val saved = other.tape!!
        assertTrue(saved.changed)
        assertContentEquals(player.tape!!.toTap(), saved.toTap())
        assertEquals(0, other.block, "a new tape is at its start, ready to load")
    }
}
