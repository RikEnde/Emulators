// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

import appleiislop.cpu.StateReader
import appleiislop.cpu.StateWriter

/**
 * The Apple IIe's memory management: the switches that choose between the
 * main 64 KiB and the auxiliary 64 KiB on the extended 80-column card, and
 * between the slots' ROMs and the IIe's own firmware at `$C100-$CFFF`.
 *
 * Writes to `$C000-$C00F` set them, even addresses off and odd on; bit 7 of
 * `$C011-$C01F` reads them back:
 *
 * | Switch | Off, on | Read | When on |
 * |---|---|---|---|
 * | 80STORE | `$C000`, `$C001` | `$C018` | PAGE2 picks main or auxiliary text page 1 (and hi-res page 1 with HIRES), instead of the page shown |
 * | RAMRD | `$C002`, `$C003` | `$C013` | Reads of `$0200-$BFFF` come from auxiliary memory |
 * | RAMWRT | `$C004`, `$C005` | `$C014` | Writes to `$0200-$BFFF` go to auxiliary memory |
 * | INTCXROM | `$C006`, `$C007` | `$C015` | `$C100-$CFFF` is the IIe's ROM, not the slots' |
 * | ALTZP | `$C008`, `$C009` | `$C016` | Zero page, the stack and the Language Card's RAM are auxiliary |
 * | SLOTC3ROM | `$C00A`, `$C00B` | `$C017` | `$C300-$C3FF` is slot 3's ROM, not the 80-column firmware |
 * | 80COL | `$C00C`, `$C00D` | `$C01F` | 80-column text, and double lo-res and hi-res with AN3 off |
 * | ALTCHARSET | `$C00E`, `$C00F` | `$C01E` | The second character set: lower-case inverse, and MouseText on the enhanced IIe |
 *
 * Reading `$C300-$C3FF` with the 80-column firmware there also switches the
 * firmware's other 2 KiB in at `$C800-$CFFF`, until something touches `$CFFF`.
 * RESET turns every switch here off but 80COL and ALTCHARSET, which belong to
 * the video. (*Apple IIe Technical Reference Manual*, chapters 2 and 4;
 * *Understanding the Apple IIe*, chapter 5.)
 */
class IieMmu(
    private val video: Video,
    private val languageCard: LanguageCard,
    /** `$0000-$BFFF` of the auxiliary 64 KiB. */
    val auxRam: ByteArray = ByteArray(0xC000),
) {
    /** The auxiliary 16 KiB behind `$D000-$FFFF`, banked as the [LanguageCard]'s main RAM is. */
    val auxLanguageCard = ByteArray(0x4000)

    var store80 = false
        set(value) {
            field = value
            video.store80 = value
        }
    var ramRead = false
    var ramWrite = false
    var internalCxRom = false
    var altZp = false
    var slotC3Rom = false

    /** The firmware's `$C800-$CFFF` is switched in. */
    var internalC8Rom = false

    /** A write to `$C000 + offset`, for offset 0-15. */
    fun write(offset: Int) {
        val on = offset and 1 != 0
        when (offset shr 1) {
            0 -> store80 = on
            1 -> ramRead = on
            2 -> ramWrite = on
            3 -> internalCxRom = on
            4 -> altZp = on
            5 -> slotC3Rom = on
            6 -> video.col80 = on
            7 -> video.altCharSet = on
        }
    }

    /** The switch `$C010 + offset` reads, for offset 1-15. */
    fun status(offset: Int): Boolean = when (offset) {
        0x1 -> languageCard.bank == 2
        0x2 -> languageCard.readRam
        0x3 -> ramRead
        0x4 -> ramWrite
        0x5 -> internalCxRom
        0x6 -> altZp
        0x7 -> slotC3Rom
        0x8 -> store80
        // RDVBLBAR: low during vertical blanking.
        0x9 -> !video.verticalBlank
        0xA -> video.text
        0xB -> video.mixed
        0xC -> video.page2
        0xD -> video.hires
        0xE -> video.altCharSet
        else -> video.col80
    }

    /**
     * True if an access to [address], in `$0200-$BFFF`, goes to auxiliary
     * memory: RAMRD or RAMWRT, unless 80STORE gives the display pages to PAGE2.
     */
    fun auxiliary(address: Int, write: Boolean): Boolean {
        if (store80 && (address in 0x0400..0x07FF || video.hires && address in 0x2000..0x3FFF)) return video.page2
        return if (write) ramWrite else ramRead
    }

    fun save(out: StateWriter) {
        out.bytes(auxRam)
        out.bytes(auxLanguageCard)
        for (on in listOf(store80, ramRead, ramWrite, internalCxRom, altZp, slotC3Rom, internalC8Rom)) out.boolean(on)
    }

    fun restore(input: StateReader) {
        input.bytes().also { require(it.size == auxRam.size) { "The save state is damaged" } }.copyInto(auxRam)
        input.bytes().also { require(it.size == auxLanguageCard.size) { "The save state is damaged" } }.copyInto(auxLanguageCard)
        store80 = input.boolean()
        ramRead = input.boolean()
        ramWrite = input.boolean()
        internalCxRom = input.boolean()
        altZp = input.boolean()
        slotC3Rom = input.boolean()
        internalC8Rom = input.boolean()
    }

    fun reset() {
        store80 = false
        ramRead = false
        ramWrite = false
        internalCxRom = false
        altZp = false
        slotC3Rom = false
        internalC8Rom = false
    }
}
