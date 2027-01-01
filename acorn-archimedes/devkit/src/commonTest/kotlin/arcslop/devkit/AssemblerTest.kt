// SPDX-License-Identifier: BSD-3-Clause

package arcslop.devkit

import slop.cpu.Disassembler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AssemblerTest {
    private fun words(assembly: Assembly): List<Int> =
        (0 until assembly.code.size / 4).map { i ->
            (0 until 4).fold(0) { word, b -> word or ((assembly.code[i * 4 + b].toInt() and 0xFF) shl (8 * b)) }
        }

    @Test
    fun instructionsKnowTheirSourceLines() {
        val assembly = Assembler.assemble(
            """
            ; comment
            chr = 65
            P% = &8000
            .start MOV R0, #chr : BL out
            .text EQUS "HI" : ALIGN
            .out
              MOV PC, R14
            """.trimIndent(),
        )
        assertEquals(
            listOf(AssembledLine(0x8000, 4, 4), AssembledLine(0x8004, 4, 4), AssembledLine(0x800C, 4, 7)),
            assembly.lines,
        )
        assertEquals(setOf("start", "text", "out"), assembly.labels)
    }

    /** Each line assembles to one word that the disassembler prints as [expected] (the line itself by default). */
    private fun roundTrip(vararg lines: Pair<String, String?>) {
        val assembly = Assembler.assemble(lines.joinToString("\n") { it.first })
        val words = words(assembly)
        assertEquals(lines.size, words.size)
        for ((i, line) in lines.withIndex()) {
            val text = Disassembler.disassemble(words[i], assembly.start + 4 * i)
            assertEquals(line.second ?: line.first, text, "for ${line.first}")
        }
    }

    private fun same(line: String) = line to null

    @Test
    fun instructionWords() {
        // The disassembler shares the opcode table, so check the words themselves too.
        val assembly = Assembler.assemble(
            """
            .start  ADDS R2,R0,R1
                    MVNHS R3,R4
                    CMPLO R5,#1
                    MLAS R3,R0,R1,R2
                    STRB R0,[R1,#4]!
                    LDMFD R13!,{R0-R3,PC}^
                    BLEQ start
                    ADRNE R0,start
                    SWI &11
            """.trimIndent(),
        )
        assertEquals(
            listOf(0xE0902001, 0x21E03004, 0x33550001, 0xE0332190, 0xE5E10004, 0xE8FD800F, 0x0BFFFFF8, 0x124F0024, 0xEF000011)
                .map { it.toInt() },
            words(assembly),
        )
    }

    @Test
    fun dataProcessingMatchesTheDisassembler() = roundTrip(
        "MOV R0,#1" to "MOV R0,#&1", same("MOVS PC,R14"), same("ADD R1,R2,R3"), same("ADDEQS R1,R2,#&FF000000"),
        same("SUB R4,R5,R6,LSL #2"), "RSB R0,R0,#0" to "RSB R0,R0,#&0", same("ORR R0,R0,R1,ROR R2"), same("BIC R3,R3,#&FC000003"),
        "CMP R0,#10" to "CMP R0,#&A", "TEQP PC,#3" to "TEQP PC,#&3", same("CMN R1,R2,ASR #32"), same("MVNNE R0,R1,RRX"),
        "mov r0, r1, lsl#3" to "MOV R0,R1,LSL #3", "ADDSNE R0,R0,#4" to "ADDNES R0,R0,#&4",
        "MOV R0,R1,ASL #1" to "MOV R0,R1,LSL #1", "AND LR,SP,PC" to "AND R14,R13,PC",
        "ADC R0,R1,#%1010" to "ADC R0,R1,#&A", "EOR R0,R0,#1<<31" to "EOR R0,R0,#&80000000",
    )

    @Test
    fun multiplyAndTransfersMatchTheDisassembler() = roundTrip(
        same("MUL R0,R1,R2"), same("MLAS R3,R4,R5,R6"), same("LDR R0,[R1]"), "STRB R0,[R1,#4]!" to "STRB R0,[R1,#&4]!",
        "LDR R0,[R1],#-8" to "LDR R0,[R1],#-&8", same("LDR R2,[R3,-R4,LSL #2]"), "STRT R0,[R1],#4" to "STRT R0,[R1],#&4", same("LDREQB R0,[R1],R2"),
        "LDRBT R0,[R1],#1" to "LDRBT R0,[R1],#&1", "LDR R0,[R1,#&10]" to "LDR R0,[R1,#&10]",
        same("LDMFD R13!,{R0-R3,PC}^"), same("STMFD R13!,{R4,R5,R14}"), same("LDMIA R0,{R1}"), same("STMIB R0!,{R1-R12}"),
        "LDMNEEA R13!,{R0,R2}" to "LDMNEEA R13!,{R0,R2}",
        same("SWP R0,R1,[R2]"), same("SWPB R0,R0,[R13]"), "SWPNEB R3,R4,[ R5 ]" to "SWPNEB R3,R4,[R5]",
    )

    @Test
    fun branchesAddressesAndSwis() {
        val assembly = Assembler.assemble(
            """
            .start  B later
                    BLEQ start
                    BLE start
                    ADR R0,text
                    SWI "OS_WriteC"
                    SWI "XOS_Write0"
                    SWI OS_NewLine
                    SWI &400C0
                    LDR R1,word
            .later  MOV PC,R14
            .word   EQUD &12345678
            .text   EQUS "Hi" : EQUB 0 : ALIGN
            .after  DCD after
            """.trimIndent(),
        )
        assertEquals(0x8000, assembly.start)
        val listing = words(assembly).mapIndexed { i, w -> Disassembler.disassemble(w, 0x8000 + 4 * i) }
        assertEquals(
            listOf(
                "B &8024", "BLEQ &8000", "BLE &8000", "ADD R0,PC,#&18", "SWI &0", "SWI &20002", "SWI &3", "SWI &400C0",
                "LDR R1,&8028", "MOV PC,R14",
            ),
            listing.take(10),
        )
        assertEquals(0x12345678, words(assembly)[10])
        assertEquals("Hi", assembly.code.decodeToString(0x2C, 0x2E))
        assertEquals(0x8030, assembly.symbols["after"])
        assertEquals(0x8030, words(assembly)[12])
    }

    @Test
    fun floatingPointMatchesTheDisassembler() = roundTrip(
        same("ADFS F0,F1,F2"), same("MUFEQDZ F3,F4,#10"), same("RSFE F7,F6,#0.5"), "dvfsp f0, f1, #1" to "DVFSP F0,F1,#1",
        same("MVFPLS F0,F1"), same("MVFSP F0,F1"), same("ABSD F1,#2"), same("SQTEM F1,F2"), same("URDNESZ F0,F0"),
        // LS is a condition, but D isn't the end of one.
        same("ADFLSD F0,F0,F0"), same("SINCSE F0,F1"), "ADFHSS F0,F1,F2" to "ADFCSS F0,F1,F2",
        same("CMF F0,F1"), same("CMFEQ F0,#0"), same("CMFE F0,#0"), same("CMFEEQ F0,#0"), same("CNFEVS F1,F2"),
        same("FLTD F1,R2"), same("FLTMISP F1,R2"), same("FIX R0,F1"), same("FIXZ R0,F1"), same("FIXPLM R0,F1"), same("FIXP PC,F1"),
        same("WFS R0"), same("RFSNE R1"), same("WFC R2"), same("RFC R3"),
        "ADFS F0,F1,#0.50" to "ADFS F0,F1,#0.5", "ADFS F0,F1,#8/2" to "ADFS F0,F1,#4",
    )

    @Test
    fun floatingPointTransfersMatchTheDisassembler() = roundTrip(
        same("LDFS F0,[R1]"), "STFD F1,[R2,#8]!" to "STFD F1,[R2,#&8]!", "LDFE F2,[R13],#-12" to "LDFE F2,[R13],#-&C",
        "STFEQP F3,[R0,#-1020]" to "STFEQP F3,[R0,#-&3FC]", same("LDFD F4,&8100"),
        same("LFM F0,4,[R1]"), "SFMNE F6,2,[R1,#&18]!" to "SFMNE F6,2,[R1,#&18]!",
        "SFMFD F4,4,[R13]!" to "SFM F4,4,[R13,#-&30]!", "LFMFD F4,2,[R13]!" to "LFM F4,2,[R13],#&18",
        "SFMEA F0,1,[R0]!" to "SFM F0,1,[R0],#&C", "LFMEQEA F0,3,[R0]" to "LFMEQ F0,3,[R0,#-&24]",
        "LFMFD F0,3,[R0]" to "LFM F0,3,[R0]",
    )

    @Test
    fun floatingPointWords() {
        // As Acorn's FPEmulator has them, and with the numbers in the FPA10's order.
        val assembly = Assembler.assemble(
            """
                    RFC R9
                    SFMFD F4,4,[R13]!
                    MUFCSE F1,F1,#10
                    LDFD F0,tenth
            .tenth  EQUFD 0.1
                    EQUFS -1.5, 1E3, 7
            """.trimIndent(),
        )
        assertEquals(
            listOf(0xEE509110, 0xED2D420C, 0x2E19110F, 0xED1F8101, 0x3FB99999, 0x9999999A, 0xBFC00000, 0x447A0000, 0x40E00000)
                .map { it.toInt() },
            words(assembly),
        )
    }

    @Test
    fun immediatesAreRotatedBytes() {
        assertEquals(0x0FF, Assembler.encodeImmediate(0xFF))
        assertEquals(0x4FF, Assembler.encodeImmediate(0xFF000000.toInt()))
        assertEquals(0x1FF, Assembler.encodeImmediate(0xC000003F.toInt()))
        assertEquals(null, Assembler.encodeImmediate(0x101))
    }

    @Test
    fun mistakesNameTheLine() {
        fun error(source: String) = assertFailsWith<SourceError> { Assembler.assemble(source) }
        assertEquals(2, error("MOV R0,#1\nMOV R0,#&101").line)
        assertTrue(error("B nowhere").reason.contains("nowhere"))
        assertTrue(error("EQUB 1\nMOV R0,R1").reason.contains("ALIGN"))
        assertTrue(error("FROB R0").reason.contains("Not an instruction"))
        assertTrue(error("MUL R0,R0,R1").reason.contains("differ"))
        assertTrue(error("SWP R0,R1,R2").reason.contains("[Rn]"))
        assertTrue(error("SWI \"Wimp_Initialise\"").reason.contains("number"))
        assertTrue(error("LDR R0,[R1,#4096]").reason.contains("range"))
        assertTrue(error("ADF F0,F1,F2").reason.contains("precision"))
        assertTrue(error("ADFP F0,F1,F2").reason.contains("Not an instruction"))
        assertTrue(error("ADFS F0,F1,#6").reason.contains("isn't one of"))
        assertTrue(error("MVFS F0,F8").reason.contains("F8"))
        assertTrue(error("LDFS F0,[R1,#1024]").reason.contains("range"))
        assertTrue(error("LDFS F0,[R1,#2]").reason.contains("multiple of 4"))
        assertTrue(error("LFM F0,5,[R1]").reason.contains("1 to 4"))
        assertTrue(error("EQUFS 1E39").reason.contains("fit"))
    }
}
