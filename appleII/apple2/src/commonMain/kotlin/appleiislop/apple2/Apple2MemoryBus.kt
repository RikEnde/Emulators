// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

import appleiislop.cpu.MemoryBus

/**
 * Apple II address decoding (*Apple II Reference Manual*, chapter 4):
 *
 * | Address | Contents |
 * |---|---|
 * | `$0000-$BFFF` | RAM, 48 KiB |
 * | `$C000-$C07F` | Built-in I/O: the [SoftSwitches] |
 * | `$C080-$C08F` | Slot 0 I/O: the [LanguageCard] |
 * | `$C090-$C0FF` | Slot 1-7 I/O, 16 addresses each |
 * | `$C100-$C7FF` | Slot 1-7 ROM, 256 bytes each |
 * | `$C800-$CFFF` | Expansion ROM, shared by the slots; unused here |
 * | `$D000-$FFFF` | ROM: BASIC and the monitor, or the Language Card's RAM |
 *
 * On the IIe, given its [mmu], the RAM and the Language Card's can be the
 * auxiliary 64 KiB instead, and `$C100-$CFFF` can be the IIe's own ROM: the
 * 80-column firmware at `$C300` and `$C800`, and the rest of the monitor.
 * Its ROM is 16 KiB from `$C000`; the others' is 12 KiB from `$D000`.
 *
 * Each bus call advances [clock] by one cycle and then performs the access.
 * Where nothing answers, a read gets the byte the video generator last put on
 * the data bus, the "floating bus", which some programs use to follow the
 * display.
 */
class Apple2MemoryBus(
    val ram: ByteArray,
    rom: ByteArray,
    val clock: Apple2Clock,
    private val switches: SoftSwitches,
    val languageCard: LanguageCard?,
    val mmu: IieMmu? = null,
) : MemoryBus {
    private val rom = rom.copyOf()
    private val slots = arrayOfNulls<SlotCard>(8)

    /** Where `$D000` is in [rom]. */
    private val romBase = if (mmu != null) 0x1000 else 0

    init {
        require(ram.size == 0xC000) { "RAM must be 48 KiB" }
        if (mmu != null) {
            require(rom.size == 0x4000) { "The IIe ROM must be 16 KiB" }
            require(languageCard != null) { "The IIe has its Language Card built in" }
        } else {
            require(rom.size == 0x3000) { "The ROM must be 12 KiB" }
        }
    }

    /** Put a card in slot 1-7. Slot 0 is the Language Card's. */
    fun attach(slot: Int, card: SlotCard?) {
        require(slot in 1..7) { "Cards go in slots 1-7" }
        slots[slot] = card
    }

    fun card(slot: Int): SlotCard? = slots[slot]

    override fun read(address: Int): Int {
        val location = address and 0xFFFF
        clock.cycle()
        return readMapped(location, sideEffects = true)
    }

    override fun write(address: Int, value: Int) {
        val location = address and 0xFFFF
        val data = value and 0xFF
        clock.cycle()
        val mmu = mmu
        when (location) {
            in 0x0000..0x01FF -> (if (mmu?.altZp == true) mmu.auxRam else ram)[location] = data.toByte()
            in 0x0200..0xBFFF -> (if (mmu?.auxiliary(location, write = true) == true) mmu.auxRam else ram)[location] = data.toByte()
            in 0xC000..0xC07F -> switches.write(location and 0x7F, data)
            in 0xC080..0xC08F -> languageCard?.access(location and 0x0F, isWrite = true)
            in 0xC090..0xC0FF -> slots[(location shr 4) and 7]?.writeIo(location and 0x0F, data)
            in 0xC100..0xCFFF -> if (mmu != null) expansionRom(location, mmu)
            in 0xD000..0xFFFF -> languageCard?.write(location, data, languageCardRam())
        }
    }

    /** Debugger read without changing time or device state. */
    fun peek(address: Int): Int = readMapped(address and 0xFFFF, sideEffects = false)

    private fun languageCardRam(): ByteArray {
        val mmu = mmu
        return if (mmu?.altZp == true) mmu.auxLanguageCard else languageCard!!.ram
    }

    private fun readMapped(address: Int, sideEffects: Boolean): Int {
        val mmu = mmu
        return when (address) {
            in 0x0000..0x01FF -> (if (mmu?.altZp == true) mmu.auxRam else ram)[address].toInt() and 0xFF
            in 0x0200..0xBFFF -> (if (mmu?.auxiliary(address, write = false) == true) mmu.auxRam else ram)[address].toInt() and 0xFF
            in 0xC000..0xC07F -> if (sideEffects) switches.read(address and 0x7F) else switches.peek(address and 0x7F)
            in 0xC080..0xC08F -> {
                if (sideEffects) languageCard?.access(address and 0x0F, isWrite = false)
                switches.floatingBus()
            }
            in 0xC090..0xC0FF -> {
                val card = slots[(address shr 4) and 7]
                when {
                    card == null -> switches.floatingBus()
                    sideEffects -> card.readIo(address and 0x0F)
                    else -> card.peekIo(address and 0x0F)
                }
            }
            in 0xC100..0xCFFF -> if (mmu != null) {
                val internal = expansionRom(address, mmu, sideEffects)
                if (internal) rom[address - 0xC000].toInt() and 0xFF else slotRom(address)
            } else {
                slotRom(address)
            }
            else -> if (languageCard?.readRam == true) languageCard.read(address, languageCardRam())
            else rom[address - 0xD000 + romBase].toInt() and 0xFF
        }
    }

    private fun slotRom(address: Int): Int =
        if (address < 0xC800) slots[(address shr 8) and 7]?.readRom(address and 0xFF) ?: switches.floatingBus()
        else switches.floatingBus()

    /**
     * True if [address], `$C100-$CFFF`, is the IIe's own ROM. Touching `$C3xx`
     * with the 80-column firmware there switches its `$C800-$CFFF` in, and
     * touching `$CFFF` switches it out.
     */
    private fun expansionRom(address: Int, mmu: IieMmu, sideEffects: Boolean = true): Boolean {
        val internal = when (address shr 8) {
            0xC3 -> {
                val firmware = mmu.internalCxRom || !mmu.slotC3Rom
                if (firmware && sideEffects) mmu.internalC8Rom = true
                firmware
            }
            in 0xC8..0xCF -> mmu.internalCxRom || mmu.internalC8Rom
            else -> mmu.internalCxRom
        }
        if (address == 0xCFFF && sideEffects) mmu.internalC8Rom = false
        return internal
    }
}
