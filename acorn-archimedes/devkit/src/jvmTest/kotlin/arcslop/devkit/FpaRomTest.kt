// SPDX-License-Identifier: BSD-3-Clause

package arcslop.devkit

import arcslop.archimedes.ArcModel
import arcslop.archimedes.FloppyDisc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The FPA10 against the FPEmulator in RISC OS 3.11's ROM: one program run with
 * and without the chip. That FPEmulator, 2.87, can't finish what the chip
 * leaves to it, so everything here is something the chip does itself. It also
 * gets the sign of a difference of 0 wrong, so no two numbers in a row are equal.
 */
class FpaRomTest {
    @Test
    fun theFpaDoesWhatFpemulatorDoes() {
        val instructions = buildList {
            for (precision in "SDE") for (rounding in listOf("", "P", "M", "Z")) {
                for (operation in listOf("ADF", "SUF", "RSF", "MUF", "DVF", "RDF")) add("$operation$precision$rounding F0,F1,F2")
                for (operation in listOf("MVF", "MNF", "ABS")) add("$operation$precision$rounding F0,F1")
                add("DVF$precision$rounding F0,F2,#3")
                add("MUF$precision$rounding F0,F2,#0")
                add("FLT$precision$rounding F0,R9")
                add("FIX$rounding R4,F1")
            }
            add("CMF F1,F2")
            add("CNF F1,F2")
            add("STFS F1,[R11]")
            add("STFD F1,[R11]")
            add("LDFS F0,[R7]")
            add("LDFD F0,[R7]")
        }
        val source = """
            pairs   = 12
            time    = &20000                 ; and the results after it
                    MOV R8,#4                ; the time that this many rounds take
                    B begin
            .numbersAt EQUD numbers          ; too far off for ADR
            .begin  SWI "OS_ReadMonotonicTime"
                    MOV R6,R0
            .again  MOV R12,#time
                    ADD R12,R12,#4
                    LDR R7,numbersAt
                    MOV R10,#pairs
            .pair   LDFD F1,[R7]
                    LDFD F2,[R7,#8]
                    LDR R9,[R7,#4]
            ${instructions.joinToString("\n") { test(it) }}
                    ADD R7,R7,#8
                    SUBS R10,R10,#1
                    BNE pair
                    SUBS R8,R8,#1
                    BNE again
                    SWI "OS_ReadMonotonicTime"
                    SUB R0,R0,R6
                    MOV R1,#time
                    STR R0,[R1]
                    ADR R0,command
                    SWI "OS_CLI"
                    SWI "OS_Exit"
            .command EQUS "Save ADFS::0.${'$'}.Out 20000 +${(4 + RESULT_BYTES * PAIRS * instructions.size).toString(16)}" : EQUB 0
                    ALIGN
            .numbers EQUFD 1, 3, -0.1, 12345.678, -2.5, -2.25, 1E9, 0.7, 65535.5, 17.25, 1E-7, -3E8, 0.5
        """.trimIndent()
        val program = Program(Adfs.typedFile("Sums", Adfs.TYPE_ABSOLUTE, Assembler.assemble(source).code))
        val (software, hardware) = listOf(false, true).map { run(program, fpa = it) }
        val differences = (0 until PAIRS * instructions.size).mapNotNull { i ->
            fun result(words: List<Int>) = words.subList(1 + i * RESULT_WORDS, 1 + (i + 1) * RESULT_WORDS)
                .joinToString(" ") { "%08X".format(it) }
            val name = "${instructions[i % instructions.size]}, pair ${i / instructions.size}"
            if (result(software) == result(hardware)) null else "$name: ${result(software)} but with the FPA10 ${result(hardware)}"
        }
        assertEquals("", differences.joinToString("\n"))
        assertEquals(listOf(0x4001, Int.MIN_VALUE, 0), hardware.subList(1, 4), "1 + 3 = 4")
        println("Floating point sums: ${software[0]} cs with FPEmulator, ${hardware[0]} with the FPA10")
        assertTrue(hardware[0] * 4 < software[0], "${hardware[0]} cs, and ${software[0]} without the FPA10")
    }

    /**
     * Stores F0 as an extended number, the flags, R4, FPSR, and what [instruction]
     * put at R11. FPSR goes without its system ID, and without its inexact flag,
     * as this FPEmulator sets that for exact sums too, such as 1 + 3.
     */
    private fun test(instruction: String) = """
            MOV R4,#0 : MOV R5,#0
            WFS R5 : MVFE F0,#0
            ADD R11,R12,#24
            STMIA R11,{R4,R5}
            $instruction
            MOV R3,PC
            AND R3,R3,#&F0000000
            RFS R5
            BIC R5,R5,#&FF000000
            BIC R5,R5,#&10
            STFE F0,[R12],#12
            STMIA R12!,{R3,R4,R5}
            ADD R12,R12,#8
    """.trimIndent()

    /** Runs [program] on an A5000 and returns the words of what it saves. */
    private fun run(program: Program, fpa: Boolean): List<Int> {
        val machine = desktop(ArcModel.A5000, fpa)
        val disc = FloppyDisc.fromImage(Devkit.disc(listOf(program)))
        machine.fdc.drives[0] = disc
        machine.command(program.runCommand)
        machine.runForSeconds(15.0)
        machine.savePicture("fpa-$fpa")
        val out = assertIs<AdfsFile>(assertNotNull(Adfs.read(disc.toImage()).root["Out"], "the program saved no Out"))
        return out.data.toList().chunked(4) { bytes -> bytes.foldRight(0) { byte, word -> (word shl 8) or (byte.toInt() and 0xFF) } }
    }

    private companion object {
        const val PAIRS = 12
        const val RESULT_WORDS = 8
        const val RESULT_BYTES = 4 * RESULT_WORDS
    }
}
