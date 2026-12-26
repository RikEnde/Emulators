// SPDX-FileCopyrightText: 2026 The Arcslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

import arcslop.archimedes.ArcMachine
import arcslop.archimedes.ArcModel
import arcslop.archimedes.Cmos
import arcslop.archimedes.Memc
import arcslop.devkit.Devkit
import java.io.File
import java.io.IOException

/**
 * The OS ROM (© Acorn): RISC OS 3.11, 2 MiB. The build copies
 * roms/riscos311.rom into the jar; --roms DIR reads it from a directory.
 */
class Roms(val os: ByteArray) {
    /**
     * A machine of [model], with [ramSize] in place of its own if given. A
     * model with a hard disc fitted starts with one configured: blank CMOS
     * RAM gets RISC OS's defaults with it, and CMOS RAM from a machine without
     * one gets it added. A model without the controller has any configured
     * hard discs taken out, so that it shows no drive :4.
     */
    fun newMachine(model: ArcModel, ramSize: Int?, cmos: ByteArray?): ArcMachine {
        var data = cmos
        if (model.hardDisc) {
            val fresh = data == null || data.drop(0x10).all { it == 0.toByte() }
            data = if (fresh) Cmos.defaults(os, model) else data!!
            if (Cmos.hardDiscs(data) == 0) data = Cmos.withHardDiscs(data, 1)
        } else if (!model.hardDiscController && data != null && Cmos.isValid(data) && Cmos.hardDiscs(data) > 0) {
            data = Cmos.withHardDiscs(data, 0)
        }
        return ArcMachine(os, ramSize ?: model.ramSize, data, model.hardDiscController)
    }

    companion object {
        const val NAME = "riscos311.rom"
        private const val RESOURCES = "/arcslop/roms/"

        fun load(directory: File?): Roms {
            val bytes = if (directory == null) {
                val stream = Roms::class.java.getResourceAsStream(RESOURCES + NAME)
                    ?: throw IOException("The built-in $NAME is missing from the jar")
                stream.use { it.readBytes() }
            } else {
                val file = File(directory, NAME)
                if (!file.isFile) throw IOException("Missing ${file.absolutePath}")
                if (file.length() > Memc.ROM_SIZE) throw IOException("${file.absolutePath} is larger than 2 MiB")
                file.readBytes()
            }
            if (bytes.size !in listOf(0x80000, 0x100000, 0x200000)) {
                throw IOException("The ROM must be 512 KiB, 1 MiB or 2 MiB, not ${bytes.size} bytes")
            }
            return Roms(bytes)
        }
    }
}

/** Where Run Program starts browsing: programs/ here, or the disc directory. */
fun defaultProgramDirectory(): File = File("programs").takeIf { it.isDirectory }?.absoluteFile ?: defaultDiscDirectory()

/** Where Save State As and Load State start: ~/Documents, or home. */
fun defaultStateDirectory(): File {
    val home = File(System.getProperty("user.home"))
    return File(home, "Documents").takeIf { it.isDirectory } ?: home
}

/** Where Insert Disc starts browsing: discs/ here, or beside the jar. */
fun defaultDiscDirectory(): File {
    val here = File("discs")
    if (here.isDirectory) return here.absoluteFile
    val jar = runCatching { File(Roms::class.java.protectionDomain.codeSource.location.toURI()).parentFile }.getOrNull()
    val beside = jar?.let { File(it, "discs") }
    return if (beside?.isDirectory == true) beside else File(".").absoluteFile
}

/**
 * The addresses of [breakpoints], hex or labels in [labels] (a label wins
 * where a name could be either).
 * @throws IllegalArgumentException for one that is neither.
 */
fun resolveBreakpoints(breakpoints: List<String>, labels: Map<String, Int>): List<Int> = breakpoints.map { text ->
    labels[text] ?: Devkit.hexAddress(text)
        ?: throw IllegalArgumentException("--break $text: not a hex address" + if (labels.isEmpty()) "" else " or a label in the program")
}

/** Names the debugger gives addresses: the hardware vectors, the chips, and [program]'s labels. */
fun debuggerLabels(program: Map<String, Int> = emptyMap()): Map<Int, String> =
    ARC_LABELS + program.entries.associate { (name, address) -> address to name }

private val ARC_LABELS = mapOf(
    0x00 to "ResetVector", 0x04 to "UndefinedVector", 0x08 to "SwiVector", 0x0C to "PrefetchAbortVector",
    0x10 to "DataAbortVector", 0x14 to "AddressExceptionVector", 0x18 to "IrqVector", 0x1C to "FiqVector",
    Memc.IOC_BASE to "IOC", Memc.VIDC_BASE to "VIDC", Memc.MEMC_REGISTERS to "MEMC", Memc.ROM_HIGH to "ROM",
)
