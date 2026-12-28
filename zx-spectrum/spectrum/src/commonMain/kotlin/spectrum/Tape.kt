// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/** What a block of a tape does when it comes past the head. */
internal sealed class TapeContent {
    /** A text or other information: nothing to hear. */
    data object Info : TapeContent()

    /** The tape stops, for a program that asks for the rest later. */
    data object Stop : TapeContent()

    /** What follows, up to [LoopEnd], comes [times] times. */
    class LoopStart(val times: Int) : TapeContent()
    data object LoopEnd : TapeContent()

    /** Goes on [blocks] further on, or back if it is negative. */
    class Jump(val blocks: Int) : TapeContent()

    /** The signal becomes [high] without taking time. */
    class SetLevel(val high: Boolean) : TapeContent()

    /**
     * [count] pulses. In each, the signal keeps one level for [length] CPU
     * cycles. That is the one that the pulse before left for it with [next],
     * mostly the opposite of its own, unless [level] says otherwise.
     */
    abstract class Signal(private val pause: Int) : TapeContent() {
        protected abstract val pulses: Int
        protected abstract fun pulse(n: Int): Int
        protected open fun pulseLevel(n: Int, left: Boolean) = left
        protected open fun pulseNext(level: Boolean) = !level

        /** After the pulses the signal changes once more, for a millisecond, so the last one has an end. Then it is low, and stays low for the next pulse. */
        val count: Int get() = pulses + if (pause > 1) 2 else pause

        fun length(n: Int): Int = when (n - pulses) {
            0 -> CYCLES_PER_MS
            1 -> (pause - 1) * CYCLES_PER_MS
            else -> pulse(n)
        }

        fun level(n: Int, left: Boolean): Boolean = when (n - pulses) {
            0 -> left
            1 -> false
            else -> pulseLevel(n, left)
        }

        /** The level for the pulse after this one, the [n]th, which had [level]. */
        fun next(n: Int, level: Boolean): Boolean = n < pulses && pulseNext(level)
    }

    /** Silence for [ms] milliseconds. */
    class Pause(ms: Int) : Signal(ms) {
        override val pulses get() = 0
        override fun pulse(n: Int) = 0
    }

    class Tone(private val length: Int, override val pulses: Int) : Signal(0) {
        override fun pulse(n: Int) = length
    }

    class Pulses(private val lengths: IntArray) : Signal(0) {
        override val pulses get() = lengths.size
        override fun pulse(n: Int) = lengths[n]
    }

    /** The level sampled at regular times, as [runs] of equal samples: the first at level [first], and so on in turns. */
    class Samples(private val first: Boolean, private val runs: IntArray, pause: Int) : Signal(pause) {
        override val pulses get() = runs.size
        override fun pulse(n: Int) = runs[n]
        override fun pulseLevel(n: Int, left: Boolean) = first == (n and 1 == 0)
        override fun pulseNext(level: Boolean) = level
    }

    /**
     * Bytes as the ROM saves them: a pilot tone, two short sync pulses, and then
     * two equal pulses for each bit, the highest bit first. The lengths differ
     * between tapes. Of the last byte only [lastBits] bits count.
     */
    class Data(
        private val pilot: Int,
        private val pilotCount: Int,
        private val sync: IntArray,
        private val zero: Int,
        private val one: Int,
        val bytes: ByteArray,
        lastBits: Int,
        pause: Int,
    ) : Signal(pause) {
        private val lead = pilotCount + sync.size
        override val pulses = lead + if (bytes.isEmpty()) 0 else (bytes.size * 8 - 8 + lastBits) * 2

        override fun pulse(n: Int): Int = when {
            n < pilotCount -> pilot
            n < lead -> sync[n - pilotCount]
            else -> {
                val bit = (n - lead) / 2
                if (bytes[bit / 8].toInt() and (0x80 shr (bit and 7)) != 0) one else zero
            }
        }
    }

    companion object {
        const val CYCLES_PER_MS = Ula.CYCLES_PER_SECOND / 1000
    }
}

/**
 * One block of a [Tape].
 *
 * @param raw the block as a TZX file has it: its ID and what follows.
 */
class TapeBlock internal constructor(internal val raw: ByteArray, internal val content: TapeContent) {
    /** The bytes of a block at the ROM's own speed, from the flag to the parity byte, or null for any other block. */
    val standardData: ByteArray? get() = if (raw[0].toInt() == Tape.STANDARD) raw.copyOfRange(5, raw.size) else null

    /** What the ROM would call it: `Program: jetpac`, or how long it is. Null for blocks without data. */
    val title: String?
        get() {
            val bytes = (content as? TapeContent.Data)?.bytes ?: return null
            if (bytes.size != Tape.HEADER_SIZE + 2 || bytes[0].toInt() != Tape.HEADER_FLAG) return "${bytes.size} bytes"
            val kind = when (bytes[1].toInt()) {
                0 -> "Program"
                1 -> "Number array"
                2 -> "Character array"
                3 -> "Bytes"
                else -> return "${bytes.size} bytes"
            }
            val name = (2 until 12).map { bytes[it].toInt() and 0xFF }
            return "$kind: " + name.joinToString("") { if (it in 32..126) it.toChar().toString() else "?" }.trimEnd()
        }
}

/**
 * A cassette: blocks of sound, in order.
 *
 * It is read from a TAP file, which has only the bytes of blocks that the ROM
 * can load, or from a TZX file, which also describes the sounds of tapes with
 * loaders of their own. What a program saves is added at its end.
 *
 * TZX: https://worldofspectrum.net/TZXformat.html
 *
 * @param name for a title: the file's, or empty.
 */
class Tape private constructor(blocks: List<TapeBlock>, var name: String) {
    private val list = blocks.toMutableList()
    val blocks: List<TapeBlock> get() = list

    /** It has something on it that isn't in a file yet. */
    var changed = false

    /** Every block is one the ROM can load, so [toTap] works. */
    val fitsTap: Boolean get() = list.all { it.standardData != null }

    /** Adds [data], from the flag to the parity byte, at the end. */
    fun add(data: ByteArray) {
        list += standardBlock(data)
        changed = true
    }

    /** The tape as a TAP file. */
    fun toTap(): ByteArray = Bytes().apply {
        for (block in list) {
            val data = requireNotNull(block.standardData) { "A TAP file can't have the blocks of this tape" }
            word(data.size)
            bytes(data)
        }
    }.toByteArray()

    /** The tape as a TZX file. */
    fun toTzx(): ByteArray = Bytes().apply {
        bytes(TZX_MAGIC)
        byte(1)
        byte(20)
        for (block in list) bytes(block.raw)
    }.toByteArray()

    /** Bytes to be, with numbers low byte first. */
    private class Bytes {
        private val list = ArrayList<ByteArray>()
        fun bytes(value: ByteArray) { list += value }
        fun byte(value: Int) { list += byteArrayOf(value.toByte()) }
        fun word(value: Int) { list += byteArrayOf(value.toByte(), (value shr 8).toByte()) }
        fun toByteArray(): ByteArray {
            val all = ByteArray(list.sumOf { it.size })
            var at = 0
            for (part in list) {
                part.copyInto(all, at)
                at += part.size
            }
            return all
        }
    }

    companion object {
        /** The ID of a TZX block at the ROM's own speed. */
        internal const val STANDARD = 0x10

        /** A header, without the flag before and the parity after it. */
        const val HEADER_SIZE = 17

        /** The first byte of a header, and of the data after one. */
        const val HEADER_FLAG = 0x00
        const val DATA_FLAG = 0xFF

        /** The most bytes a TAP or TZX block at the ROM's speed can have. */
        const val MAX_BLOCK = 0xFFFF

        // The ROM's own pulses, in cycles, and how long its pilot tones are.
        internal const val PILOT = 2168
        internal const val SYNC_1 = 667
        internal const val SYNC_2 = 735
        internal const val ZERO = 855
        internal const val ONE = 1710
        private const val HEADER_PILOTS = 8063
        private const val DATA_PILOTS = 3223

        /** The silence after a block, in milliseconds, which TAP files don't have. */
        private const val PAUSE = 1000

        private val TZX_MAGIC = "ZXTape!\u001A".encodeToByteArray()

        fun blank(name: String = "") = Tape(emptyList(), name)

        /** A tape of [blocks], each from its flag to its parity byte. */
        fun of(blocks: List<ByteArray>, name: String = "") = Tape(blocks.map(::standardBlock), name)

        /** [data] with the [flag] in front and the parity byte behind it, as the ROM saves it. */
        fun withFlag(flag: Int, data: ByteArray): ByteArray {
            val parity = data.fold(flag) { sum, byte -> sum xor byte.toInt() }
            return byteArrayOf(flag.toByte()) + data + parity.toByte()
        }

        /**
         * Reads a TAP or TZX [file].
         * @throws IllegalArgumentException if it is neither, is damaged, or has a kind of block that can't be played.
         */
        fun parse(file: ByteArray, name: String = ""): Tape {
            val tzx = file.size >= 10 && TZX_MAGIC.indices.all { file[it] == TZX_MAGIC[it] }
            return Tape(if (tzx) TzxReader(file).blocks() else tapBlocks(file), name)
        }

        private fun tapBlocks(file: ByteArray): List<TapeBlock> {
            require(file.isNotEmpty()) { "The tape is empty" }
            val blocks = ArrayList<TapeBlock>()
            var at = 0
            while (at < file.size) {
                require(at + 2 <= file.size) { "The tape is cut short, or isn't a TAP or TZX file" }
                val size = (file[at].toInt() and 0xFF) or ((file[at + 1].toInt() and 0xFF) shl 8)
                at += 2
                require(at + size <= file.size) { "The tape is cut short, or isn't a TAP or TZX file" }
                if (size > 0) blocks += standardBlock(file.copyOfRange(at, at + size))
                at += size
            }
            return blocks
        }

        private fun standardBlock(data: ByteArray): TapeBlock {
            require(data.size in 1..MAX_BLOCK) { "A block of ${data.size} bytes doesn't fit on a tape" }
            val head = byteArrayOf(
                STANDARD.toByte(), PAUSE.toByte(), (PAUSE shr 8).toByte(), data.size.toByte(), (data.size shr 8).toByte(),
            )
            return TapeBlock(head + data, standardContent(data, PAUSE))
        }

        internal fun standardContent(data: ByteArray, pause: Int) = TapeContent.Data(
            PILOT, if (data.isEmpty() || data[0] >= 0) HEADER_PILOTS else DATA_PILOTS, intArrayOf(SYNC_1, SYNC_2), ZERO, ONE, data, 8, pause,
        )
    }
}

/** Reads the blocks of a TZX [file]. */
private class TzxReader(private val file: ByteArray) {
    private var at = 10
    private var start = 0

    fun blocks(): List<TapeBlock> {
        require(file[8].toInt() == 1) { "TZX version ${file[8]} is not supported" }
        val blocks = ArrayList<TapeBlock>()
        while (at < file.size) {
            start = at
            val content = content(byte())
            blocks += TapeBlock(file.copyOfRange(start, at), content)
        }
        return blocks
    }

    private fun byte(): Int {
        require(at < file.size) { "The tape is cut short" }
        return file[at++].toInt() and 0xFF
    }

    private fun word() = byte() or (byte() shl 8)
    private fun triple() = word() or (byte() shl 16)

    private fun bytes(count: Int): ByteArray {
        require(count >= 0 && count <= file.size - at) { "The tape is cut short" }
        return file.copyOfRange(at, at + count).also { at += count }
    }

    private fun info(size: Int): TapeContent {
        bytes(size)
        return TapeContent.Info
    }

    private fun content(id: Int): TapeContent = when (id) {
        Tape.STANDARD -> {
            val pause = word()
            Tape.standardContent(bytes(word()), pause)
        }
        0x11 -> {
            val pilot = word()
            val sync = intArrayOf(word(), word())
            val zero = word()
            val one = word()
            val pilotCount = word()
            data(pilot, pilotCount, sync, zero, one)
        }
        0x12 -> TapeContent.Tone(word(), word())
        0x13 -> TapeContent.Pulses(IntArray(byte()) { word() })
        0x14 -> data(0, 0, IntArray(0), word(), word())
        0x15 -> samples()
        // No silence at all means that the tape stops.
        0x20 -> word().let { if (it == 0) TapeContent.Stop else TapeContent.Pause(it) }
        0x21 -> info(byte())
        0x22 -> TapeContent.Info
        0x23 -> TapeContent.Jump(word().toShort().toInt())
        0x24 -> TapeContent.LoopStart(word())
        0x25 -> TapeContent.LoopEnd
        // A choice for the person, of where to go on. It goes on here.
        0x28 -> info(word())
        // Stop the tape if this is a 48K Spectrum.
        0x2A -> TapeContent.Stop.also { info(long()) }
        0x2B -> {
            val body = bytes(long())
            require(body.isNotEmpty()) { "The tape is damaged" }
            TapeContent.SetLevel(body[0].toInt() != 0)
        }
        0x30 -> info(byte())
        0x31 -> {
            byte()
            info(byte())
        }
        0x32 -> info(word())
        0x33 -> info(byte() * 3)
        0x34 -> info(8)
        0x35 -> {
            bytes(16)
            info(long())
        }
        0x40 -> {
            byte()
            info(triple())
        }
        0x5A -> info(9)
        else -> {
            val kind = when (id) {
                0x16, 0x17 -> "a Commodore 64 block"
                0x18 -> "a CSW recording"
                0x19 -> "a generalized data block"
                0x26, 0x27 -> "a call sequence"
                else -> "an unknown block"
            }
            throw IllegalArgumentException("The tape has $kind ($${id.toString(16).uppercase()}), which is not supported")
        }
    }

    private fun long(): Int {
        val value = word().toLong() or (word().toLong() shl 16)
        require(value <= file.size) { "The tape is cut short" }
        return value.toInt()
    }

    /** From the number of bits in the last byte on. */
    private fun data(pilot: Int, pilotCount: Int, sync: IntArray, zero: Int, one: Int): TapeContent {
        val lastBits = lastBits()
        val pause = word()
        return TapeContent.Data(pilot, pilotCount, sync, zero, one, bytes(triple()), lastBits, pause)
    }

    private fun lastBits(): Int = byte().let { if (it in 1..8) it else 8 }

    private fun samples(): TapeContent {
        val cycles = word()
        val pause = word()
        val lastBits = lastBits()
        val bytes = bytes(triple())
        val count = if (bytes.isEmpty()) 0 else bytes.size * 8 - 8 + lastBits
        fun sample(n: Int) = bytes[n / 8].toInt() and (0x80 shr (n and 7)) != 0
        val runs = ArrayList<Int>()
        var from = 0
        for (n in 1..count) {
            if (n < count && sample(n) == sample(from)) continue
            runs += (n - from) * cycles
            from = n
        }
        return TapeContent.Samples(count > 0 && sample(0), runs.toIntArray(), pause)
    }
}
