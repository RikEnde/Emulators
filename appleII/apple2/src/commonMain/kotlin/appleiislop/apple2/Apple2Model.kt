// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

/**
 * The machines this emulates. They share the 6502 bus, the soft switches, the
 * video generator and the slots; they differ in ROM, memory and keyboard:
 *
 * | Model | ROM | Memory | CPU |
 * |---|---|---|---|
 * | Apple II (1977) | Integer BASIC and the original monitor, which doesn't boot disks by itself | 48 KiB and a Language Card | 6502 |
 * | Apple II Plus (1979) | Applesoft BASIC and the Autostart monitor | 48 KiB and a Language Card | 6502 |
 * | Apple IIe (1983) | Applesoft, the monitor and the 80-column firmware, 16 KiB | 64 KiB and the 64 KiB extended 80-column card | 6502 |
 * | Enhanced Apple IIe (1985) | as the IIe, revised, with MouseText | as the IIe | 65C02 |
 *
 * The IIe has lower case, two Apple keys, 80 columns, double lo-res and
 * double hi-res; see [IieMmu].
 */
enum class Apple2Model(
    /** The name `--model` takes. */
    val shortName: String,
    val title: String,
    /** The main ROM's file, and its size: 12 KiB from `$D000`, or the IIe's 16 KiB from `$C000`. */
    val romFile: String,
    /** The character generator's file. */
    val characterRomFile: String,
) {
    APPLE_II("II", "Apple II", "apple2.rom", "video.rom"),
    APPLE_II_PLUS("II+", "Apple II Plus", "apple2plus.rom", "video.rom"),
    APPLE_IIE("IIe", "Apple IIe", "apple2e.rom", "video-iie.rom"),
    APPLE_IIE_ENHANCED("IIe-enhanced", "Enhanced Apple IIe", "apple2e-enhanced.rom", "video-iie-enhanced.rom");

    /** The IIe's memory management, 80 columns, lower case and Apple keys. */
    val isIie: Boolean get() = this == APPLE_IIE || this == APPLE_IIE_ENHANCED

    /** The enhanced IIe's 65C02, rather than the NMOS 6502. */
    val cmos: Boolean get() = this == APPLE_IIE_ENHANCED

    /** Applesoft BASIC is in ROM; the Apple II has Integer BASIC instead. */
    val hasApplesoft: Boolean get() = this != APPLE_II

    /** The Autostart ROM boots a disk at power-on; the Apple II's monitor waits at its `*` prompt. */
    val autostart: Boolean get() = this != APPLE_II

    /** Bytes in [romFile]. */
    val romSize: Int get() = if (isIie) 0x4000 else 0x3000

    /** Bytes in [characterRomFile]. The IIe's holds two character sets; only the first 2 KiB is used. */
    val characterRomSize: Int get() = if (isIie) 0x1000 else 0x800

    companion object {
        val DEFAULT = APPLE_II_PLUS

        /** The model called [name], as `--model` takes it, ignoring case; also `2`, `2+`, `plus`, `2e` and `enhanced`. */
        fun named(name: String): Apple2Model? {
            val key = name.trim().lowercase()
            return entries.firstOrNull { it.shortName.lowercase() == key } ?: when (key) {
                "2", "ii", "apple2" -> APPLE_II
                "2+", "2plus", "plus", "iiplus" -> APPLE_II_PLUS
                "2e", "iie" -> APPLE_IIE
                "enhanced", "2e-enhanced", "iiee", "enhanced-iie" -> APPLE_IIE_ENHANCED
                else -> null
            }
        }
    }
}
