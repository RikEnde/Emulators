// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/**
 * The names of the ROM's routines, as in *The Complete Spectrum ROM Disassembly*
 * by Ian Logan and Frank O'Hara, and of the system variables, as in the
 * Spectrum's manual, so a debugger can show `CALL KEY-SCAN` for `CALL $028E`.
 */
object SpectrumLabels {
    private val routines = mapOf(
        0x0008 to "ERROR-1", 0x0010 to "PRINT-A", 0x0018 to "GET-CHAR", 0x0020 to "NEXT-CHAR",
        0x0028 to "FP-CALC", 0x0030 to "BC-SPACES", 0x0038 to "MASK-INT", 0x0066 to "RESET",
        0x028E to "KEY-SCAN", 0x02BF to "KEYBOARD", 0x0333 to "K-DECODE", 0x03B5 to "BEEPER",
        0x04C2 to "SA-BYTES", 0x0556 to "LD-BYTES", 0x09F4 to "PRINT-OUT", 0x0C0A to "PO-MSG",
        0x0D6B to "CLS", 0x0DAF to "CL-ALL", 0x0DFE to "CL-SC-ALL", 0x0E44 to "CL-LINE", 0x0EAC to "COPY",
        0x0F2C to "EDITOR", 0x107F to "ED-ERROR", 0x10A8 to "KEY-INPUT", 0x11B7 to "NEW", 0x11CB to "START-NEW",
        0x12A2 to "MAIN-EXEC", 0x1303 to "MAIN-4", 0x15D4 to "WAIT-KEY", 0x15E6 to "INPUT-AD",
        0x15F2 to "PRINT-A-2", 0x1601 to "CHAN-OPEN", 0x1795 to "AUTO-LIST", 0x196E to "LINE-ADDR",
        0x1A1B to "OUT-NUM-1", 0x1B17 to "LINE-SCAN", 0x1B8A to "LINE-RUN", 0x1E94 to "FIND-INT1",
        0x1E99 to "FIND-INT2", 0x1F54 to "BREAK-KEY", 0x203C to "PR-STRING", 0x2294 to "BORDER",
        0x22AA to "PIXEL-ADD", 0x22E5 to "PLOT-SUB", 0x2320 to "CIRCLE", 0x24B7 to "DRAW-LINE",
        0x24FB to "SCANNING", 0x2D28 to "STACK-A", 0x2D2B to "STACK-BC", 0x2DA2 to "FP-TO-BC",
        0x2DE3 to "PRINT-FP", 0x335B to "CALCULATE", 0x3D00 to "CHAR-SET",
    )

    private val variables = mapOf(
        0x5C00 to "KSTATE", 0x5C08 to "LAST_K", 0x5C09 to "REPDEL", 0x5C0A to "REPPER", 0x5C0B to "DEFADD",
        0x5C0D to "K_DATA", 0x5C0E to "TVDATA", 0x5C10 to "STRMS", 0x5C36 to "CHARS", 0x5C38 to "RASP",
        0x5C39 to "PIP", 0x5C3A to "ERR_NR", 0x5C3B to "FLAGS", 0x5C3C to "TV_FLAG", 0x5C3D to "ERR_SP",
        0x5C3F to "LIST_SP", 0x5C41 to "MODE", 0x5C42 to "NEWPPC", 0x5C44 to "NSPPC", 0x5C45 to "PPC",
        0x5C47 to "SUBPPC", 0x5C48 to "BORDCR", 0x5C49 to "E_PPC", 0x5C4B to "VARS", 0x5C4D to "DEST",
        0x5C4F to "CHANS", 0x5C51 to "CURCHL", 0x5C53 to "PROG", 0x5C55 to "NXTLIN", 0x5C57 to "DATADD",
        0x5C59 to "E_LINE", 0x5C5B to "K_CUR", 0x5C5D to "CH_ADD", 0x5C5F to "X_PTR", 0x5C61 to "WORKSP",
        0x5C63 to "STKBOT", 0x5C65 to "STKEND", 0x5C67 to "BREG", 0x5C68 to "MEM", 0x5C6A to "FLAGS2",
        0x5C6B to "DF_SZ", 0x5C6C to "S_TOP", 0x5C6E to "OLDPPC", 0x5C70 to "OSPPC", 0x5C71 to "FLAGX",
        0x5C72 to "STRLEN", 0x5C74 to "T_ADDR", 0x5C76 to "SEED", 0x5C78 to "FRAMES", 0x5C7B to "UDG",
        0x5C7D to "COORDS", 0x5C7F to "P_POSN", 0x5C80 to "PR_CC", 0x5C82 to "ECHO_E", 0x5C84 to "DF_CC",
        0x5C86 to "DF_CCL", 0x5C88 to "S_POSN", 0x5C8A to "SPOSNL", 0x5C8C to "SCR_CT", 0x5C8D to "ATTR_P",
        0x5C8E to "MASK_P", 0x5C8F to "ATTR_T", 0x5C90 to "MASK_T", 0x5C91 to "P_FLAG", 0x5C92 to "MEMBOT",
        0x5CB2 to "RAMTOP", 0x5CB4 to "P_RAMT",
    )

    val names: Map<Int, String> = routines + variables + mapOf(Ula.SCREEN to "SCREEN", Ula.ATTRIBUTES to "ATTRIBUTES")
}
