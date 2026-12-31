// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/**
 * The ARM3's cache, on its way to [memory], and the clocks it saves: 4 KiB for
 * instructions and data alike, in 256 lines of four words. A line can go in
 * any of 64 places, in the one of four sets that address bits 4-5 choose.
 *
 * Two clocks meet here. The processor runs at [processorMHz] as long as the
 * cache has what it asks for. Memory runs at [memoryMHz], and the processor
 * waits to go in step with it:
 *
 * - A word in the cache takes one processor clock.
 * - A word that isn't brings its whole line, from the first word on: an N cycle
 *   and three S cycles of memory. The processor goes on as soon as it has the
 *   word it wanted. While the rest of the line comes in it can use each word
 *   as it arrives, or work by itself, at the pace of memory; for anything
 *   else it waits until the line is complete.
 * - A word from an area that isn't cacheable, such as I/O, takes an N or S
 *   cycle of memory. So does every write, as there is no write buffer.
 * - Going from the processor's clock to memory's takes until the start of the
 *   next memory clock, and one memory clock more.
 *
 * Only the time is modelled. The words always come from memory, and so can't
 * be out of date, as they can on an ARM3 when a program changes what a
 * logical address stands for and doesn't flush the cache.
 *
 * The timing follows Arculator's `arm.c`. Which place in the set a new line
 * takes is random on the ARM3, and here made up by a shift register.
 */
internal class Arm3Cache(
    private val memory: ArmBus,
    private val processorMHz: Int,
    private val memoryMHz: Int,
) : ArmBus {
    /**
     * Whether the cache is on: then every access is timed as it is made. With
     * it off, the processor runs on memory's clock.
     */
    var enabled = false

    /** Which of the 32 areas of 2 MiB may go in the cache, a bit each from address 0 up. */
    var cacheable = 0

    /** The areas where a write changes the word in the cache too; kept for programs to read back. */
    var updateable = 0

    /** The areas where a write empties the cache. */
    var disruptive = 0

    // Time is counted in a unit that both clocks are whole numbers of.
    private val processorClock = memoryMHz
    private val memoryClock = processorMHz

    /** Time since the last whole processor clock that [takeClocks] handed out. */
    private var time = 0

    /** Where in a memory clock [time] 0 was. */
    private var phase = 0

    private var onMemoryClock = false

    /** Words of the latest line still to come, and when the last of them will be there. */
    private var pendingWords = 0
    private var lineComplete = 0

    private var lastAddress = 0

    /** The line in each place, by its number (address bits 4-25), or -1. */
    private val lines = IntArray(SETS * WAYS) { -1 }

    /** A bit for each line of the address space: whether it is in [lines]. */
    private val present = IntArray(1 shl (LINE_NUMBER_BITS - 5))
    private var random = 1

    // ---------------------------------------------------------------- the ARM's bus

    override var privileged: Boolean
        get() = memory.privileged
        set(value) {
            memory.privileged = value
        }

    override fun abort(): Boolean = memory.abort()

    override fun fetch(address: Int): Int {
        if (enabled) read(address)
        return memory.fetch(address)
    }

    override fun readWord(address: Int): Int {
        if (enabled) read(address)
        return memory.readWord(address)
    }

    override fun readByte(address: Int): Int {
        if (enabled) read(address)
        return memory.readByte(address)
    }

    override fun writeWord(address: Int, value: Int) {
        if (enabled) write(address)
        memory.writeWord(address, value)
    }

    override fun writeByte(address: Int, value: Int) {
        if (enabled) write(address)
        memory.writeByte(address, value)
    }

    // ---------------------------------------------------------------- time

    /** Count the time to read the word at [address], and put its line in the cache. */
    fun read(address: Int) {
        val sequential = isSequential(address)
        lastAddress = address
        if (pendingWords > 0) {
            if (sequential) {
                pendingWords--
                time += memoryClock * S
                return
            }
            finishLine()
        }
        val line = (address and Arm2.ADDRESS_MASK) ushr 4
        when {
            isPresent(line) -> {
                toProcessorClock()
                time += processorClock
            }
            (cacheable ushr ((address ushr 21) and 31)) and 1 != 0 -> {
                toProcessorClock()
                toMemoryClock()
                val word = (address ushr 2) and 3
                lineComplete = time + memoryClock * (N + 3 * S)
                pendingWords = 3 - word
                time += memoryClock * (N + word * S)
                add(line)
            }
            sequential && onMemoryClock -> time += memoryClock * S
            else -> {
                toProcessorClock()
                toMemoryClock()
                time += memoryClock * N
            }
        }
    }

    private fun write(address: Int) {
        val sequential = isSequential(address)
        lastAddress = address
        // The rest of a line needs waiting for, but then the clock is memory's already.
        val afterLine = pendingWords > 0
        if (afterLine) finishLine()
        if ((disruptive ushr ((address ushr 21) and 31)) and 1 != 0) flush()
        if (sequential && onMemoryClock && !afterLine) {
            time += memoryClock * S
        } else {
            toMemoryClock()
            time += memoryClock * N
        }
    }

    /** Count [count] clocks in which the processor works by itself. */
    fun internal(count: Int) {
        for (i in 0 until count) {
            if (pendingWords > 0) {
                pendingWords--
                time += memoryClock
            } else {
                toProcessorClock()
                time += processorClock
            }
        }
    }

    /** Count [count] clocks with the cache off, all of them memory's. */
    fun uncached(count: Int) {
        if (pendingWords > 0) finishLine()
        toMemoryClock()
        time += count * memoryClock
    }

    /** How many whole processor clocks have gone by since the last call. */
    fun takeClocks(): Int {
        val clocks = time / processorClock
        val taken = clocks * processorClock
        time -= taken
        lineComplete = if (pendingWords > 0) lineComplete - taken else 0
        phase = (phase + taken) % memoryClock
        return clocks
    }

    /** The word after the last, in the same line: an S cycle, as MEMC makes them. */
    private fun isSequential(address: Int) = address and 0xC != 0 && address and 3.inv() == (lastAddress and 3.inv()) + 4

    private fun finishLine() {
        pendingWords = 0
        time = lineComplete
    }

    private fun toProcessorClock() {
        if (!onMemoryClock) return
        onMemoryClock = false
        val into = time % processorClock
        if (into != 0) time += processorClock - into
    }

    private fun toMemoryClock() {
        if (onMemoryClock) return
        onMemoryClock = true
        time += memoryClock - (phase + time) % memoryClock + memoryClock
    }

    // ---------------------------------------------------------------- lines

    fun flush() {
        for (i in lines.indices) {
            val line = lines[i]
            if (line < 0) continue
            present[line ushr 5] = present[line ushr 5] and (1 shl (line and 31)).inv()
            lines[i] = -1
        }
    }

    private fun isPresent(line: Int) = (present[line ushr 5] ushr (line and 31)) and 1 != 0

    private fun add(line: Int) {
        // The maximal shift register of 8 bits; six of them pick the place.
        random = if (random and 1 != 0) (random ushr 1) xor 0xB8 else random ushr 1
        val place = (line and (SETS - 1)) * WAYS + (random and (WAYS - 1))
        val old = lines[place]
        if (old >= 0) present[old ushr 5] = present[old ushr 5] and (1 shl (old and 31)).inv()
        lines[place] = line
        present[line ushr 5] = present[line ushr 5] or (1 shl (line and 31))
    }

    // ---------------------------------------------------------------- save states

    fun save(out: StateWriter) {
        out.int(processorMHz)
        out.boolean(enabled)
        out.int(cacheable)
        out.int(updateable)
        out.int(disruptive)
        out.int(time)
        out.int(phase)
        out.boolean(onMemoryClock)
        out.int(pendingWords)
        out.int(lineComplete)
        out.int(lastAddress)
        out.ints(lines)
        out.int(random)
    }

    fun restore(input: StateReader) {
        val savedMHz = input.int()
        require(savedMHz == processorMHz) { "The saved state is for an ARM3 at $savedMHz MHz, not $processorMHz" }
        enabled = input.boolean()
        cacheable = input.int()
        updateable = input.int()
        disruptive = input.int()
        time = input.int(0 until processorClock)
        phase = input.int(0 until memoryClock)
        onMemoryClock = input.boolean()
        pendingWords = input.int(0..3)
        lineComplete = input.int()
        lastAddress = input.int()
        val saved = input.ints()
        require(saved.size == lines.size && saved.all { it in -1 until (1 shl LINE_NUMBER_BITS) }) { "The save state is damaged" }
        flush()
        saved.copyInto(lines)
        for (line in lines) if (line >= 0) present[line ushr 5] = present[line ushr 5] or (1 shl (line and 31))
        random = input.int(1..0xFF)
    }

    private companion object {
        const val SETS = 4
        const val WAYS = 64

        /** The address space is 26 bits, and a line 16 bytes. */
        const val LINE_NUMBER_BITS = 22

        /** MEMC's cycles, in memory clocks. */
        const val S = 1
        const val N = 2
    }
}
