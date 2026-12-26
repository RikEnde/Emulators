// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

import appleiislop.cpu.StateReader
import appleiislop.cpu.StateWriter

/**
 * The Language Card in slot 0: 16 KiB of RAM that can take the place of the
 * ROM at `$D000-$FFFF`, making a 64 KiB machine. `$D000-$DFFF` has two banks,
 * because the 16 KiB has to fit in 12 KiB of addresses.
 *
 * It is switched by accesses to `$C080-$C08F`:
 *
 * | Bits 1-0 | Reading gives | Writing |
 * |---|---|---|
 * | 00 | RAM | protected |
 * | 01 | ROM | enabled, after two reads in a row |
 * | 10 | ROM | protected |
 * | 11 | RAM | enabled, after two reads in a row |
 *
 * Bit 3 clear selects bank 2 of `$D000`, set bank 1. A write access to an odd
 * address does not count as one of the two reads. The card powers on reading
 * ROM, write-enabled, with bank 2, and RESET does not change it, except on the
 * IIe, where the same switches are built in and RESET puts them back.
 * (*Understanding the Apple II*, chapter 5.)
 */
class LanguageCard {
    /** `$D000-$DFFF` bank 1, then bank 2, then `$E000-$FFFF`. */
    val ram = ByteArray(0x4000)

    var readRam = false
        private set
    var writeEnabled = true
        private set

    /** 1 or 2. */
    var bank = 2
        private set

    private var preWrite = false

    /** An access to `$C080 + offset`. */
    fun access(offset: Int, isWrite: Boolean) {
        bank = if (offset and 0x08 != 0) 1 else 2
        readRam = (offset and 0x03) == 0 || (offset and 0x03) == 3
        if (offset and 0x01 != 0) {
            if (isWrite) {
                preWrite = false
            } else {
                if (preWrite) writeEnabled = true
                preWrite = true
            }
        } else {
            preWrite = false
            writeEnabled = false
        }
    }

    /** Reads [address], `$D000-$FFFF`, from [memory]: the card's RAM, or the IIe's auxiliary 16 KiB. */
    fun read(address: Int, memory: ByteArray = ram): Int = memory[index(address)].toInt() and 0xFF

    fun write(address: Int, value: Int, memory: ByteArray = ram) {
        if (writeEnabled) memory[index(address)] = value.toByte()
    }

    fun save(out: StateWriter) {
        out.bytes(ram)
        out.boolean(readRam)
        out.boolean(writeEnabled)
        out.int(bank)
        out.boolean(preWrite)
    }

    fun restore(input: StateReader) {
        input.bytes().also { require(it.size == ram.size) { "The save state is damaged" } }.copyInto(ram)
        readRam = input.boolean()
        writeEnabled = input.boolean()
        bank = input.int(1..2)
        preWrite = input.boolean()
    }

    /** The power-on state: reading ROM, write-enabled, bank 2. */
    fun reset() {
        readRam = false
        writeEnabled = true
        bank = 2
        preWrite = false
    }

    /** Where [address], `$D000-$FFFF`, is in [ram]. */
    fun index(address: Int): Int = when {
        address >= 0xE000 -> address - 0xC000
        bank == 1 -> address - 0xD000
        else -> address - 0xC000
    }
}
