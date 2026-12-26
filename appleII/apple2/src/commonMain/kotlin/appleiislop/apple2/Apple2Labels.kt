// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package appleiislop.apple2

/**
 * The names programmers use for the monitor's routines and the soft switches,
 * as in the *Apple II Reference Manual* and the *Apple IIe Technical Reference
 * Manual*, so a debugger can show `JSR COUT` for `JSR $FDED`. The monitor
 * routines are at the same addresses on every model.
 */
object Apple2Labels {
    private val names = mapOf(
        0xC000 to "KBD", 0xC010 to "KBDSTRB", 0xC020 to "TAPEOUT", 0xC030 to "SPKR",
        0xC050 to "TXTCLR", 0xC051 to "TXTSET", 0xC052 to "MIXCLR", 0xC053 to "MIXSET",
        0xC054 to "LOWSCR", 0xC055 to "HISCR", 0xC056 to "LORES", 0xC057 to "HIRES",
        0xC060 to "TAPEIN", 0xC061 to "PB0", 0xC062 to "PB1", 0xC063 to "PB2",
        0xC064 to "PADDL0", 0xC070 to "PTRIG",
        0xF800 to "PLOT", 0xF819 to "HLINE", 0xF828 to "VLINE", 0xF832 to "CLRSCR", 0xF836 to "CLRTOP",
        0xF864 to "SETCOL", 0xF871 to "SCRN", 0xF941 to "PRNTAX", 0xF948 to "PRBLNK",
        0xFB1E to "PREAD", 0xFB2F to "INIT", 0xFB39 to "SETTXT", 0xFB40 to "SETGR", 0xFBC1 to "BASCALC",
        0xFBDD to "BELL1", 0xFC22 to "VTAB", 0xFC42 to "CLREOP", 0xFC58 to "HOME", 0xFC62 to "CR",
        0xFC66 to "LF", 0xFC70 to "SCROLL", 0xFC9C to "CLREOL", 0xFCA8 to "WAIT",
        0xFD0C to "RDKEY", 0xFD1B to "KEYIN", 0xFD35 to "RDCHAR", 0xFD67 to "GETLNZ", 0xFD6A to "GETLN",
        0xFD8E to "CROUT", 0xFDDA to "PRBYTE", 0xFDE3 to "PRHEX", 0xFDED to "COUT", 0xFDF0 to "COUT1",
        0xFE2C to "MOVE", 0xFE80 to "SETINV", 0xFE84 to "SETNORM", 0xFE89 to "SETKBD", 0xFE93 to "SETVID",
        0xFF3A to "BELL", 0xFF3F to "RESTORE", 0xFF4A to "SAVE", 0xFF65 to "MON", 0xFF69 to "MONZ",
    )

    /** The name of [address], or null. */
    fun forAddress(address: Int): String? = names[address]
}
