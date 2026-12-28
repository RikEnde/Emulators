// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import slop.cpu.Z80State

/**
 * Snapshots of a 48K Spectrum in the formats that other emulators use too. They
 * have the registers, the RAM and the border, and no tape.
 *
 * .z80: https://worldofspectrum.org/faq/reference/z80format.htm
 * .sna: https://worldofspectrum.org/faq/reference/formats.htm
 */
object Snapshot {
    private const val RAM_SIZE = 0xC000
    private const val PAGE_SIZE = 0x4000

    /** The Z80 bytes that start a run of equal ones. */
    private const val ESCAPE = 0xED

    /** The pages of a .z80 of a 48K Spectrum, and where they go in the RAM. */
    private val pages = mapOf(8 to 0x0000, 4 to 0x4000, 5 to 0x8000)

    // A .z80 has the time as a quarter of the frame, and how much of that is left.
    private const val QUARTER = Ula.CYCLES_PER_FRAME / 4

    private class Contents(val cpu: Z80State, val ram: ByteArray, val border: Int, val cycle: Int = 0)

    /**
     * Puts [machine] as the .sna in [file] says.
     * @throws IllegalArgumentException if it isn't one of a 48K Spectrum. The machine is as it was.
     */
    fun loadSna(file: ByteArray, machine: SpectrumMachine) = load(machine, sna(file))

    /** The same with a .z80, of any version. */
    fun loadZ80(file: ByteArray, machine: SpectrumMachine) = load(machine, z80(file))

    private fun load(machine: SpectrumMachine, contents: Contents) =
        machine.restore(contents.cpu, contents.ram, contents.border, contents.cycle)

    private fun ByteArray.byte(at: Int) = this[at].toInt() and 0xFF
    private fun ByteArray.word(at: Int) = byte(at) or (byte(at + 1) shl 8)

    private fun sna(file: ByteArray): Contents {
        require(file.size <= SNA_HEADER + RAM_SIZE) { "Not a snapshot of a 48K Spectrum" }
        require(file.size == SNA_HEADER + RAM_SIZE) { "Not a .sna snapshot, or cut short" }
        val ram = file.copyOfRange(SNA_HEADER, file.size)
        // The PC is on the stack, for the RETN that started it on the interface that made these.
        val sp = file.word(23)
        require(sp in 0x4000..0xFFFE) { "The snapshot is damaged" }
        val interrupts = file.byte(19) and 0x04 != 0
        val cpu = Z80State(
            i = file.byte(0), hl2 = file.word(1), de2 = file.word(3), bc2 = file.word(5), af2 = file.word(7),
            hl = file.word(9), de = file.word(11), bc = file.word(13), iy = file.word(15), ix = file.word(17),
            iff1 = interrupts, iff2 = interrupts, r = file.byte(20), af = file.word(21),
            sp = (sp + 2) and 0xFFFF, pc = ram.word(sp - 0x4000), interruptMode = file.byte(25).coerceAtMost(2),
        )
        return Contents(cpu, ram, file.byte(26) and 7)
    }

    private fun z80(file: ByteArray): Contents {
        require(file.size > Z80_HEADER) { "Not a .z80 snapshot, or cut short" }
        val flags = file.byte(12).let { if (it == 0xFF) 1 else it }
        val oldPc = file.word(6)
        val ram: ByteArray
        val pc: Int
        var cycle = 0
        if (oldPc != 0) {
            pc = oldPc
            val data = file.copyOfRange(Z80_HEADER, file.size)
            ram = if (flags and 0x20 != 0) unpack(data, RAM_SIZE) else data.copyOf(minOf(data.size, RAM_SIZE))
            require(ram.size == RAM_SIZE) { "The snapshot is cut short" }
        } else {
            val extra = file.word(30)
            require(extra in listOf(23, 54, 55) && file.size >= Z80_HEADER + 2 + extra) { "Not a .z80 snapshot, or cut short" }
            val model = file.byte(34)
            // The Interface 1 and Disciple don't matter while their ROMs aren't in.
            require(model in 0..1 || model == 3 && extra != 23) { "The snapshot is of another model than the 48K Spectrum" }
            require(file.byte(37) and 0x80 == 0) { "The snapshot is of a 16K Spectrum" }
            pc = file.word(32)
            if (extra != 23) cycle = ((file.byte(57) + 1) % 4 + 1) * QUARTER - file.word(55).coerceAtMost(QUARTER - 1) - 1
            ram = pages(file, Z80_HEADER + 2 + extra)
        }
        val cpu = Z80State(
            af = (file.byte(0) shl 8) or file.byte(1), bc = file.word(2), hl = file.word(4), pc = pc, sp = file.word(8),
            i = file.byte(10), r = (file.byte(11) and 0x7F) or ((flags and 1) shl 7),
            de = file.word(13), bc2 = file.word(15), de2 = file.word(17), hl2 = file.word(19),
            af2 = (file.byte(21) shl 8) or file.byte(22), iy = file.word(23), ix = file.word(25),
            iff1 = file.byte(27) != 0, iff2 = file.byte(28) != 0, interruptMode = (file.byte(29) and 3).coerceAtMost(2),
        )
        return Contents(cpu, ram, (flags shr 1) and 7, cycle)
    }

    private fun pages(file: ByteArray, start: Int): ByteArray {
        val ram = ByteArray(RAM_SIZE)
        val missing = pages.keys.toMutableSet()
        var at = start
        while (at < file.size) {
            require(at + 3 <= file.size) { "The snapshot is cut short" }
            val length = file.word(at)
            val page = file.byte(at + 2)
            at += 3
            val size = if (length == UNPACKED) PAGE_SIZE else length
            require(at + size <= file.size) { "The snapshot is cut short" }
            val data = file.copyOfRange(at, at + size)
            at += size
            val to = pages[page] ?: continue
            (if (length == UNPACKED) data else unpack(data, PAGE_SIZE)).copyInto(ram, to)
            missing -= page
        }
        require(missing.isEmpty()) { "The snapshot is cut short" }
        return ram
    }

    /** [size] bytes from [data], in which `ED ED count byte` stands for a run. */
    private fun unpack(data: ByteArray, size: Int): ByteArray {
        val out = ByteArray(size)
        var from = 0
        var to = 0
        while (to < size) {
            require(from < data.size) { "The snapshot is cut short" }
            if (from + 3 < data.size && data.byte(from) == ESCAPE && data.byte(from + 1) == ESCAPE) {
                val end = to + data.byte(from + 2)
                require(end <= size) { "The snapshot is damaged" }
                out.fill(data[from + 3], to, end)
                to = end
                from += 4
            } else {
                out[to++] = data[from++]
            }
        }
        return out
    }

    private fun pack(data: ByteArray): List<Byte> {
        val out = ArrayList<Byte>(data.size)
        var at = 0
        // The byte after a single ED can't start a run: with it that would look like ED ED.
        var afterEscape = false
        while (at < data.size) {
            val byte = data[at]
            var count = 1
            while (at + count < data.size && count < 0xFF && data[at + count] == byte) count++
            if (!afterEscape && (count >= 5 || byte == ESCAPE.toByte() && count >= 2)) {
                out += listOf(ESCAPE.toByte(), ESCAPE.toByte(), count.toByte(), byte)
                at += count
            } else {
                out += byte
                at++
                afterEscape = byte == ESCAPE.toByte()
            }
        }
        return out
    }

    /** The machine as a .z80, version 3. */
    fun saveZ80(machine: SpectrumMachine): ByteArray {
        val cpu = machine.cpu.state()
        // The format can't say that the CPU is halted, but it is again if it goes back to the HALT.
        val pc = if (machine.cpu.halted) (cpu.pc - 1) and 0xFFFF else cpu.pc
        val header = ByteArray(Z80_HEADER + 2 + 54)
        fun byte(at: Int, value: Int) { header[at] = value.toByte() }
        fun word(at: Int, value: Int) {
            byte(at, value)
            byte(at + 1, value shr 8)
        }
        byte(0, cpu.af shr 8)
        byte(1, cpu.af)
        word(2, cpu.bc)
        word(4, cpu.hl)
        word(8, cpu.sp)
        byte(10, cpu.i)
        byte(11, cpu.r)
        byte(12, (cpu.r shr 7) or (machine.ula.border shl 1) or 0x20)
        word(13, cpu.de)
        word(15, cpu.bc2)
        word(17, cpu.de2)
        word(19, cpu.hl2)
        byte(21, cpu.af2 shr 8)
        byte(22, cpu.af2)
        word(23, cpu.iy)
        word(25, cpu.ix)
        byte(27, if (cpu.iff1) 1 else 0)
        byte(28, if (cpu.iff2) 1 else 0)
        byte(29, cpu.interruptMode)
        word(30, 54)
        word(32, pc)
        byte(37, 3) // R and LDIR behave as they should.
        val cycle = machine.ula.cycle
        word(55, QUARTER - 1 - cycle % QUARTER)
        byte(57, (cycle / QUARTER + 3) % 4)
        byte(61, 0xFF) // ROM from $0000 to $3FFF.
        byte(62, 0xFF)
        val out = header.toMutableList()
        val ram = machine.ram()
        for ((page, from) in pages) {
            val packed = pack(ram.copyOfRange(from, from + PAGE_SIZE))
            val packs = packed.size < PAGE_SIZE
            val length = if (packs) packed.size else UNPACKED
            out += listOf(length.toByte(), (length shr 8).toByte(), page.toByte())
            out += if (packs) packed else ram.copyOfRange(from, from + PAGE_SIZE).asList()
        }
        return out.toByteArray()
    }

    private const val SNA_HEADER = 27
    private const val Z80_HEADER = 30

    /** In place of the length of a page: it is as it is. */
    private const val UNPACKED = 0xFFFF
}
