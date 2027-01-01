// SPDX-License-Identifier: BSD-3-Clause

package slop.cpu

/**
 * ARM2, ARM250 and ARM3 disassembly in the syntax of Acorn's assemblers and
 * BASIC V: `MOVS PC,R14`, `LDMFD R13!,{R0-R3,PC}^`, `SWI &4001F`, hex with `&`.
 * Floating point instructions are listed whether there is an FPA or not, as
 * RISC OS makes up for one that is missing: `MUFD F0,F1,#10`.
 *
 * It reads memory through [peek], a word at a time, which must have no side
 * effects. [swiNames] names SWI numbers, and [labels] the addresses that
 * branches and PC-relative loads go to.
 */
class Disassembler(
    private val peek: (Int) -> Int,
    private val swiNames: (Int) -> String? = { null },
    private val labels: (Int) -> String? = { null },
) {
    /** A listing from [start] to [end] inclusive, one word a line: `03800000  EA00010E  B &3800440`. */
    fun listing(start: Int, end: Int): String = buildString {
        var address = start and 3.inv()
        while (address <= end) {
            val word = peek(address)
            append(hex8(address)).append("  ").append(hex8(word)).append("  ").append(disassemble(word, address))
            append('\n')
            address += 4
        }
    }.trimEnd()

    fun disassemble(instruction: Int, address: Int): String = Companion.disassemble(instruction, address, swiNames, labels)

    /** The instruction at [address]. */
    fun instruction(address: Int): DisassembledInstruction {
        val a = address and Arm2.PC_MASK
        val word = peek(a)
        return DisassembledInstruction(a, word, disassemble(word, a), target(word, a))
    }

    /** [count] instructions from [address] on. */
    fun instructions(address: Int, count: Int): List<DisassembledInstruction> =
        (0 until count).map { instruction(address + 4 * it) }

    companion object {
        private val SHIFTS = listOf("LSL", "LSR", "ASR", "ROR")

        fun register(index: Int): String = when (index) {
            15 -> "PC"
            else -> "R$index"
        }

        private fun hex(value: Int): String = "&" + value.toUInt().toString(16).uppercase()

        /** Where [instruction] at [address] branches or loads from, PC-relative; null for anything else. */
        fun target(instruction: Int, address: Int): Int? = when ((instruction ushr 25) and 7) {
            5 -> (address + 8 + ((instruction shl 8) shr 6)) and 0x03FFFFFC
            2 -> if ((instruction ushr 16) and 0xF == 15 && instruction and (1 shl 24) != 0 && instruction and (1 shl 21) == 0) {
                val offset = instruction and 0xFFF
                (address + 8 + if (instruction and (1 shl 23) != 0) offset else -offset) and 0x03FFFFFF
            } else {
                null
            }
            // LDF and STF.
            6 -> if (FpaOperation.decode(instruction)?.kind == FpaKind.TRANSFER && (instruction ushr 16) and 0xF == 15 &&
                instruction and (1 shl 24) != 0 && instruction and (1 shl 21) == 0
            ) {
                val offset = (instruction and 0xFF) * 4
                (address + 8 + if (instruction and (1 shl 23) != 0) offset else -offset) and Arm2.PC_MASK
            } else {
                null
            }
            else -> null
        }

        fun disassemble(
            instruction: Int,
            address: Int,
            swiNames: (Int) -> String? = { null },
            labels: (Int) -> String? = { null },
        ): String {
            val code = ArmCondition.entries[instruction ushr 28]
            val condition = if (code == ArmCondition.AL) "" else code.name
            val operation = ArmInstructionSet.decode(instruction)
            if (operation == null) FpaOperation.decode(instruction)?.let {
                return floatingPoint(instruction, it, condition, address, labels)
            }
            if (operation == null) return when (instruction ushr 25 and 7) {
                6 -> "LDC/STC$condition (coprocessor)"
                7 -> if (instruction and 0x10 != 0) registerTransfer(instruction, condition) else "CDP$condition (coprocessor)"
                else -> "Undefined " + hex(instruction)
            }
            val name = operation.name + condition
            return when (operation.kind) {
                ArmKind.DATA, ArmKind.COMPARE, ArmKind.MOVE -> dataProcessing(instruction, name, operation.kind)
                ArmKind.MULTIPLY -> multiply(instruction, name, accumulate = operation == ArmOperation.MLA)
                ArmKind.SWAP -> swap(instruction, name)
                ArmKind.TRANSFER -> transfer(instruction, name, address, labels)
                ArmKind.BLOCK -> block(instruction, name, load = operation == ArmOperation.LDM)
                ArmKind.BRANCH -> {
                    val target = (address + 8 + ((instruction shl 8) shr 6)) and Arm2.PC_MASK
                    "$name " + (labels(target) ?: hex(target))
                }
                ArmKind.SOFTWARE_INTERRUPT -> {
                    val number = instruction and 0xFFFFFF
                    "$name " + (swiNames(number) ?: hex(number))
                }
            }
        }

        /** `MRC CP15,0,R0,C2,C0`: coprocessor, operation, the ARM's register and the coprocessor's two; a last operation if not 0. */
        private fun registerTransfer(instruction: Int, condition: String): String {
            val name = if (instruction and (1 shl 20) != 0) "MRC" else "MCR"
            fun field(shift: Int, mask: Int = 0xF) = (instruction ushr shift) and mask
            val last = if (field(5, 7) != 0) ",${field(5, 7)}" else ""
            return "$name$condition CP${field(8)},${field(21, 7)},${register(field(12))},C${field(16)},C${field(0)}$last"
        }

        private val ROUNDINGS = listOf("", "P", "M", "Z")

        private fun floatingPoint(
            instruction: Int,
            operation: FpaOperation,
            condition: String,
            address: Int,
            labels: (Int) -> String?,
        ): String {
            fun field(shift: Int) = (instruction ushr shift) and 7
            val name = operation.name + condition
            val precision = FpaOperation.precision(instruction)?.letter ?: ""
            val rounding = ROUNDINGS[(instruction ushr 5) and 3]
            val rd = register((instruction ushr 12) and 0xF)
            val last = if (instruction and 8 != 0) "#" + FpaOperation.CONSTANTS[field(0)] else "F${field(0)}"
            return when (operation.kind) {
                FpaKind.DYADIC -> "$name$precision$rounding F${field(12)},F${field(16)},$last"
                FpaKind.MONADIC -> "$name$precision$rounding F${field(12)},$last"
                FpaKind.COMPARE -> "$name F${field(16)},$last"
                FpaKind.FLOAT -> "$name$precision$rounding F${field(16)},$rd"
                FpaKind.FIX -> "$name$rounding $rd,$last"
                FpaKind.STATUS -> "$name $rd"
                FpaKind.TRANSFER, FpaKind.MULTIPLE -> {
                    val size = (if (instruction and (1 shl 22) != 0) 2 else 0) or (if (instruction and (1 shl 15) != 0) 1 else 0)
                    val start = if (operation.kind == FpaKind.TRANSFER) {
                        "$name${"SDEP"[size]} F${field(12)},"
                    } else {
                        "$name F${field(12)},${if (size == 0) 4 else size},"
                    }
                    start + (target(instruction, address)?.let { labels(it) ?: hex(it) } ?: coprocessorAddress(instruction))
                }
            }
        }

        /** The address of an LDC or STC: `[R0,#&8]!` or `[R0],#-&8`. */
        private fun coprocessorAddress(instruction: Int): String {
            val rn = register((instruction ushr 16) and 0xF)
            val offset = (instruction and 0xFF) * 4
            val sign = if (instruction and (1 shl 23) != 0) "" else "-"
            val offsetText = if (offset == 0) "" else ",#$sign${hex(offset)}"
            val writeBack = instruction and (1 shl 21) != 0
            return if (instruction and (1 shl 24) != 0) "[$rn$offsetText]${if (writeBack) "!" else ""}" else "[$rn]$offsetText"
        }

        private fun operand2(instruction: Int): String {
            if (instruction and (1 shl 25) != 0) {
                val rotate = ((instruction ushr 8) and 0xF) * 2
                return "#" + hex((instruction and 0xFF).rotateRight(rotate))
            }
            return shiftedRegister(instruction)
        }

        private fun shiftedRegister(instruction: Int): String {
            val rm = register(instruction and 0xF)
            val type = (instruction ushr 5) and 3
            if (instruction and 0x10 != 0) return "$rm,${SHIFTS[type]} ${register((instruction ushr 8) and 0xF)}"
            val amount = (instruction ushr 7) and 0x1F
            return when {
                amount == 0 && type == 0 -> rm
                amount == 0 && type == 3 -> "$rm,RRX"
                amount == 0 -> "$rm,${SHIFTS[type]} #32"
                else -> "$rm,${SHIFTS[type]} #$amount"
            }
        }

        private fun dataProcessing(instruction: Int, name: String, kind: ArmKind): String {
            val s = instruction and (1 shl 20) != 0
            val rn = register((instruction ushr 16) and 0xF)
            val rdIndex = (instruction ushr 12) and 0xF
            val rd = register(rdIndex)
            return when (kind) {
                ArmKind.COMPARE -> {
                    // TSTP and friends write the status: Rd is R15.
                    val p = if (rdIndex == 15) "P" else ""
                    "$name$p $rn,${operand2(instruction)}"
                }
                ArmKind.MOVE -> "$name${if (s) "S" else ""} $rd,${operand2(instruction)}"
                else -> "$name${if (s) "S" else ""} $rd,$rn,${operand2(instruction)}"
            }
        }

        private fun multiply(instruction: Int, name: String, accumulate: Boolean): String {
            val s = if (instruction and (1 shl 20) != 0) "S" else ""
            val rd = register((instruction ushr 16) and 0xF)
            val rn = register((instruction ushr 12) and 0xF)
            val rs = register((instruction ushr 8) and 0xF)
            val rm = register(instruction and 0xF)
            return "$name$s $rd,$rm,$rs" + if (accumulate) ",$rn" else ""
        }

        private fun swap(instruction: Int, name: String): String {
            val byte = if (instruction and (1 shl 22) != 0) "B" else ""
            val rn = register((instruction ushr 16) and 0xF)
            val rd = register((instruction ushr 12) and 0xF)
            return "$name$byte $rd,${register(instruction and 0xF)},[$rn]"
        }

        private fun transfer(instruction: Int, mnemonic: String, address: Int, labels: (Int) -> String?): String {
            val byte = if (instruction and (1 shl 22) != 0) "B" else ""
            val pre = instruction and (1 shl 24) != 0
            val up = instruction and (1 shl 23) != 0
            val writeBack = instruction and (1 shl 21) != 0
            val rnIndex = (instruction ushr 16) and 0xF
            val rn = register(rnIndex)
            val rd = register((instruction ushr 12) and 0xF)
            val t = if (!pre && writeBack) "T" else ""
            val name = mnemonic + byte + t
            val sign = if (up) "" else "-"
            if (instruction and (1 shl 25) == 0) {
                val offset = instruction and 0xFFF
                if (rnIndex == 15 && pre && !writeBack) {
                    val target = (address + 8 + if (up) offset else -offset) and 0x03FFFFFF
                    return "$name $rd,${labels(target) ?: hex(target)}"
                }
                val offsetText = if (offset == 0) "" else ",#$sign${hex(offset)}"
                return if (pre) "$name $rd,[$rn$offsetText]${if (writeBack) "!" else ""}" else "$name $rd,[$rn]$offsetText"
            }
            val offsetText = ",$sign${shiftedRegister(instruction)}"
            return if (pre) "$name $rd,[$rn$offsetText]${if (writeBack) "!" else ""}" else "$name $rd,[$rn]$offsetText"
        }

        private fun block(instruction: Int, mnemonic: String, load: Boolean): String {
            val pre = instruction and (1 shl 24) != 0
            val up = instruction and (1 shl 23) != 0
            val rnIndex = (instruction ushr 16) and 0xF
            val mode = (if (up) "I" else "D") + (if (pre) "B" else "A")
            // R13 gets the stack names: LDMFD and STMFD.
            val stackMode = when {
                rnIndex != 13 -> mode
                load -> mapOf("IA" to "FD", "IB" to "ED", "DA" to "FA", "DB" to "EA")[mode]!!
                else -> mapOf("DB" to "FD", "DA" to "ED", "IB" to "FA", "IA" to "EA")[mode]!!
            }
            val name = mnemonic + stackMode
            val writeBack = if (instruction and (1 shl 21) != 0) "!" else ""
            val hat = if (instruction and (1 shl 22) != 0) "^" else ""
            return "$name ${register(rnIndex)}$writeBack,{${registerList(instruction and 0xFFFF)}}$hat"
        }

        private fun registerList(list: Int): String {
            val parts = mutableListOf<String>()
            var i = 0
            while (i < 16) {
                if (list and (1 shl i) == 0) {
                    i++
                    continue
                }
                var j = i
                while (j < 15 && list and (1 shl (j + 1)) != 0) j++
                parts += when {
                    j == i -> register(i)
                    j == i + 1 -> register(i) + "," + register(j)
                    else -> register(i) + "-" + register(j)
                }
                i = j + 1
            }
            return parts.joinToString(",")
        }
    }
}

/** One instruction: its [address], the [word], its [text], and where it branches or loads from, if it does. */
data class DisassembledInstruction(val address: Int, val word: Int, val text: String, val target: Int?) {
    override fun toString(): String = hex8(address) + "  " + hex8(word) + "  " + text
}
