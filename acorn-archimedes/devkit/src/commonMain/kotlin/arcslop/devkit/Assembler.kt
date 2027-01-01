// SPDX-License-Identifier: BSD-3-Clause

package arcslop.devkit

import slop.cpu.ArmCondition
import slop.cpu.ArmKind
import slop.cpu.ArmOperation
import slop.cpu.FpaKind
import slop.cpu.FpaOperation

/** One instruction of an [Assembly]: its [address] and [size] in bytes, and the source [line] (from 1) it is on. */
data class AssembledLine(val address: Int, val size: Int, val line: Int)

/**
 * Machine code from [Assembler.assemble]: [code] runs from [start]. [symbols]
 * are its labels and constants, and [labels] the names of the labels among them.
 * [lines] has every instruction in source order, for a debugger; data has none.
 */
class Assembly(
    val start: Int,
    val code: ByteArray,
    val symbols: Map<String, Int>,
    val labels: Set<String> = emptySet(),
    val lines: List<AssembledLine> = emptyList(),
) {
    /** The address after the last byte. */
    val end: Int get() = start + code.size
}

/**
 * An ARM2 assembler for the syntax of BBC BASIC V's inline assembler, so code
 * moves between a BASIC program's `[ ... ]` and a source file unchanged:
 *
 * ```
 *         P% = &8000
 * .start  ADR R0, text
 *         SWI "OS_Write0"
 *         SWI "OS_NewLine"
 *         SWI "OS_Exit"
 * .text   EQUS "Hello" : EQUB 0
 *         ALIGN
 * ```
 *
 * - `.name` is a label, at the address in P%. It can share a line with an instruction.
 * - `name = expression` sets a constant, and `P% = expression` sets where code
 *   goes next. P% starts at &8000, where RISC OS runs an application.
 * - `:` separates statements. `;` or `\` starts a comment, which runs to the
 *   end of the line (in BASIC it stops at the next `:`).
 * - The ARM2's instructions: data processing (with `S`, and `P` on TST, TEQ,
 *   CMP and CMN), MUL and MLA, LDR and STR (with `B` and `T`), LDM and STM
 *   (IA, IB, DA, DB or FD, ED, FA, EA, with `!` and `^`), B, BL and SWI, each
 *   with a condition. ADR puts an address in a register with one ADD or SUB
 *   from PC. SWP (with `B`) is there for the ARM250 and ARM3; on an ARM2 it is
 *   undefined.
 * - The floating point instructions, which need an FPA10 or RISC OS's
 *   FPEmulator: LDF and STF, with a precision (S, D, E or P); LFM and SFM,
 *   which may have FD or EA; arithmetic, with a precision (S, D or E) and
 *   perhaps a rounding (P, M or Z), as in `ADFEQDZ F0,F1,#0.5`; FLT and FIX;
 *   CMF, CNF, CMFE and CNFE; WFS, RFS, WFC and RFC. No other coprocessor's.
 * - Registers are R0-R15, PC, and LR and SP for R14 and R13; and F0-F7.
 * - Operands are BASIC expressions; see [Expression]. `SWI "OS_WriteC"`
 *   names an operating system SWI; `X` in front sets the X bit.
 * - `EQUB`, `EQUW`, `EQUD` and `EQUS` (or `DCB`, `DCW`, `DCD` and `DCS`)
 *   store 1, 2 and 4 bytes, and a string. Each can take a list separated by
 *   commas, which BASIC's can't. `ALIGN` moves P% on to a word boundary.
 * - `EQUFS` and `EQUFD` (or `DCFS` and `DCFD`) store floating point numbers of
 *   4 and 8 bytes, as LDFS and LDFD load them. Only these take a fraction,
 *   which must be a plain number such as `-1.5E-3`.
 * - `OPT` is accepted and ignored: there is no listing, and every pass is checked.
 *
 * Mnemonics and register names may be any case; labels are case sensitive.
 * Several passes, as in BASIC with `FOR pass = 0 TO 2 STEP 2`, so a label can
 * be used before it is defined. Unlike BASIC, each name can be set once (P%
 * apart), and every mistake is an error with its line number.
 */
object Assembler {
    /** Where code goes if the source doesn't set P%: where RISC OS runs an application. */
    const val DEFAULT_START = 0x8000

    /**
     * @throws SourceError for the first mistake found.
     */
    fun assemble(source: String): Assembly {
        val statements = split(source)
        var pass = Pass(null, strict = false).apply { run(statements) }
        for (count in 2..MAX_PASSES) {
            if (pass.unresolvedUses == 0) break
            val next = Pass(pass, strict = false).apply { run(statements) }
            if (next.unresolvedUses >= pass.unresolvedUses) break
            pass = next
        }
        return Pass(pass, strict = true).apply { run(statements) }.result()
    }

    private const val MAX_PASSES = 16
    private const val ADDRESS_LIMIT = 0x4000000

    private class Statement(val line: Int, val text: String)

    /** Every statement in [source], in order, without comments. */
    private fun split(source: String): List<Statement> {
        val statements = mutableListOf<Statement>()
        for ((index, line) in source.lines().withIndex()) {
            var inString = false
            var start = 0
            fun add(end: Int) {
                val text = line.substring(start, end).trim()
                if (text.isNotEmpty()) statements += Statement(index + 1, text)
            }
            var i = 0
            while (i < line.length) {
                val c = line[i]
                when {
                    c == '"' -> inString = !inString
                    inString -> {}
                    c == ':' -> { add(i); start = i + 1 }
                    c == '\\' || c == ';' -> break
                }
                i++
            }
            add(i)
        }
        return statements
    }

    // ---------------------------------------------------------------- mnemonics

    // Try BL before B, so BLEQ is BL EQ; BLE still falls back to B LE.
    private val MNEMONICS = ArmOperation.entries.sortedByDescending { it.name.length }

    // Likewise CMFE before CMF, whose condition may be EQ.
    private val FPA_MNEMONICS = FpaOperation.entries.sortedByDescending { it.name.length }

    private val CONDITIONS = ArmCondition.entries.associateBy { it.name } +
        mapOf("HS" to ArmCondition.CS, "LO" to ArmCondition.CC)

    /** Block transfer modes as (pre-index, up) for loads; stores mirror the stack names. */
    private val LOAD_MODES = mapOf(
        "IA" to (false to true), "IB" to (true to true), "DA" to (false to false), "DB" to (true to false),
        "FD" to (false to true), "ED" to (true to true), "FA" to (false to false), "EA" to (true to false),
    )
    private val STORE_MODES = mapOf(
        "IA" to (false to true), "IB" to (true to true), "DA" to (false to false), "DB" to (true to false),
        "FD" to (true to false), "ED" to (false to false), "FA" to (true to true), "EA" to (false to true),
    )

    /** An instruction's mnemonic taken apart: `LDMNEFD` is LDM, condition NE, suffix FD. */
    private class Decoded(val operation: ArmOperation?, val condition: ArmCondition, val suffix: String)

    /** The same for one of the FPA's; [bits] are what the condition and the suffix make of it. */
    private class DecodedFpa(val operation: FpaOperation, val bits: Int, val suffix: String)

    private fun decodeFpa(word: String): DecodedFpa? {
        for (operation in FPA_MNEMONICS) {
            if (!word.startsWith(operation.name)) continue
            val rest = word.substring(operation.name.length)
            val condition = CONDITIONS.entries.firstOrNull { rest.startsWith(it.key) }
            // MVFPL is no more than a condition, but MVFPLS is one with a precision.
            for ((name, code) in listOfNotNull(condition?.toPair(), "" to ArmCondition.AL)) {
                val suffix = rest.substring(name.length)
                val bits = fpaSuffix(operation.kind, suffix) ?: continue
                return DecodedFpa(operation, (code.ordinal shl 28) or operation.instruction or bits, suffix)
            }
        }
        return null
    }

    /** The bits for the precision and rounding in [suffix], or null if it can't be one. */
    private fun fpaSuffix(kind: FpaKind, suffix: String): Int? {
        fun rounding(text: String): Int? = "PMZ".indexOf(text).takeIf { text.length <= 1 && (text == "" || it >= 0) }
            ?.let { if (text == "") 0 else (it + 1) shl 5 }
        return when (kind) {
            FpaKind.DYADIC, FpaKind.MONADIC, FpaKind.FLOAT -> {
                val precision = "SDE".indexOf(suffix.take(1)).takeIf { suffix != "" && it >= 0 } ?: return null
                rounding(suffix.drop(1))?.let { it or ((precision and 1) shl 7) or ((precision shr 1) shl 19) }
            }
            FpaKind.FIX -> rounding(suffix)
            FpaKind.COMPARE, FpaKind.STATUS -> 0.takeIf { suffix == "" }
            FpaKind.TRANSFER -> "SDEP".indexOf(suffix).takeIf { suffix.length == 1 && it >= 0 }?.let(::fpaSize)
            FpaKind.MULTIPLE -> 0.takeIf { suffix in setOf("", "FD", "EA") }
        }
    }

    /** X and Y: the precision of LDF and STF, or the count of LFM and SFM. */
    private fun fpaSize(size: Int) = ((size and 1) shl 15) or ((size shr 1) shl 22)

    private fun decode(word: String): Decoded? {
        // ADR has no opcode of its own. The distance from PC decides between ADD and SUB.
        if (word.startsWith("ADR")) {
            val condition = if (word == "ADR") ArmCondition.AL else CONDITIONS[word.drop(3)] ?: return null
            return Decoded(null, condition, "")
        }
        for (mnemonic in MNEMONICS) {
            if (!word.startsWith(mnemonic.name)) continue
            var rest = word.substring(mnemonic.name.length)
            var condition = ArmCondition.AL
            CONDITIONS.entries.firstOrNull { rest.startsWith(it.key) }?.let { (name, code) ->
                // A condition, unless the letters are the suffix on their own (LDMEA, LDMFA).
                if (suffixAllowed(mnemonic.kind, rest.substring(name.length)) || !suffixAllowed(mnemonic.kind, rest)) {
                    condition = code
                    rest = rest.substring(name.length)
                }
            }
            if (suffixAllowed(mnemonic.kind, rest)) return Decoded(mnemonic, condition, rest)
            // BASIC also takes the S before the condition: ADDSEQ.
            if (mnemonic.kind in setOf(ArmKind.DATA, ArmKind.MOVE, ArmKind.MULTIPLY) && rest.startsWith("S")) {
                CONDITIONS[rest.substring(1)]?.let { return Decoded(mnemonic, it, "S") }
            }
        }
        return null
    }

    private fun suffixAllowed(kind: ArmKind, suffix: String): Boolean = when (kind) {
        ArmKind.DATA, ArmKind.MOVE, ArmKind.MULTIPLY -> suffix == "" || suffix == "S"
        ArmKind.COMPARE -> suffix == "" || suffix == "S" || suffix == "P"
        ArmKind.SWAP -> suffix == "" || suffix == "B"
        ArmKind.TRANSFER -> suffix in setOf("", "B", "T", "BT", "TB")
        ArmKind.BLOCK -> suffix in LOAD_MODES
        ArmKind.BRANCH, ArmKind.SOFTWARE_INTERRUPT -> suffix == ""
    }

    // ---------------------------------------------------------------- passes

    /**
     * One pass over the source. Each after the first gets the one before, for
     * the names further on. A [strict] pass reports any name that is still unknown.
     */
    private class Pass(private val previous: Pass?, private val strict: Boolean) {
        val names = mutableMapOf<String, Int>()
        private val definedAt = mutableMapOf<String, Int>()
        val unresolved = mutableSetOf<String>()
        private var pc = DEFAULT_START

        /** Expressions that used a name not yet known. */
        var unresolvedUses = 0
            private set

        private val memory = HashMap<Int, Int>()
        private val labels = mutableSetOf<String>()
        private val lines = mutableListOf<AssembledLine>()
        private var line = 0

        fun run(statements: List<Statement>) {
            for (statement in statements) {
                line = statement.line
                try {
                    statement(statement.text)
                } catch (e: IllegalArgumentException) {
                    throw SourceError(line, e.message ?: "Syntax error")
                }
            }
        }

        fun result(): Assembly {
            if (memory.isEmpty()) throw SourceError(line, "Nothing was assembled")
            val start = memory.keys.min()
            val end = memory.keys.max() + 1
            val code = ByteArray(end - start) { (memory[start + it] ?: 0).toByte() }
            return Assembly(start, code, names.filterKeys { it != "P%" }, labels, lines)
        }

        private fun statement(text: String) {
            var rest = text
            while (rest.startsWith('.')) {
                val name = rest.drop(1).takeWhile { Expression.isNameChar(it) }
                    .let { if (rest.getOrNull(it.length + 1) == '%') "$it%" else it }
                if (name.isEmpty() || !Expression.isNameStart(name[0])) throw IllegalArgumentException("Bad label name after '.'")
                define(name, pc, resolved = true)
                labels += name
                rest = rest.drop(1 + name.length).trimStart()
            }
            if (rest.isEmpty()) return
            ASSIGNMENT.matchEntire(rest)?.let { match ->
                assign(match.groupValues[1], match.groupValues[2])
                return
            }
            val word = rest.takeWhile { it.isLetter() }.uppercase()
            val operand = rest.substring(word.length).trim()
            when (word) {
                "EQUB", "DCB" -> data(1, operand, word)
                "EQUW", "DCW" -> data(2, operand, word)
                "EQUD", "DCD" -> data(4, operand, word)
                "EQUFS", "DCFS", "EQUFD", "DCFD" -> floats(double = word.endsWith("D"), operand, word)
                "EQUS", "DCS" -> string(operand, word)
                "ALIGN" -> {
                    if (operand.isNotEmpty()) throw IllegalArgumentException("ALIGN takes no operand")
                    pc = (pc + 3) and 3.inv()
                }
                // OPT sets BASIC's listing and error options; often from a loop variable.
                "OPT" -> {}
                else -> {
                    val decoded = decode(word)
                    val floating = if (decoded == null) decodeFpa(word) else null
                    if (decoded == null && floating == null) {
                        val needsPrecision = decodeFpa(word + "S") != null
                        throw IllegalArgumentException(
                            if (needsPrecision) "$word needs a precision: S, D or E" else "Not an instruction: $rest",
                        )
                    }
                    if (pc and 3 != 0) throw IllegalArgumentException("An instruction at ${hex(pc)}, which isn't a word boundary: put ALIGN before it")
                    val at = pc
                    emitWord(if (decoded != null) instruction(decoded, operand) else floatingPoint(floating!!, operand))
                    lines += AssembledLine(at, 4, line)
                }
            }
        }

        private fun assign(name: String, expression: String) {
            val value = Expression(expression, ::lookup)
            val number = value.number()
            if (name == "P%") {
                // Code can't move between passes, so P% must be known in the first.
                if (value.unresolved) {
                    throw IllegalArgumentException("P% can't use ${value.unknownNames.first()}: set it before this line")
                }
                if (number !in 0 until ADDRESS_LIMIT) throw IllegalArgumentException("P% must be from &0 to &3FFFFFF, not ${hex(number)}")
                pc = number
                return
            }
            if (value.unresolved) {
                if (strict) unknown(value)
                unresolvedUses++
            }
            define(name, number, resolved = !value.unresolved)
        }

        private fun define(name: String, value: Int, resolved: Boolean) {
            if (name == "P%") throw IllegalArgumentException("P% can't be a label")
            definedAt[name]?.let { throw IllegalArgumentException("$name is already defined, on line $it") }
            definedAt[name] = line
            names[name] = value
            if (!resolved) unresolved += name
            val before = previous?.names?.get(name)
            if (before != null && before != value && name !in previous!!.unresolved) {
                throw IllegalArgumentException("$name moved from ${hex(before)} to ${hex(value)} between passes")
            }
        }

        private fun lookup(name: String): Int? = when {
            name == "P%" -> pc
            name in names -> names[name].takeIf { name !in unresolved }
            // A name further on, as the pass before found it.
            else -> previous?.let { pass -> pass.names[name].takeIf { name !in pass.unresolved } }
        }

        private fun unknown(value: Expression): Nothing =
            throw IllegalArgumentException("No such label or constant: ${value.unknownNames.first()}")

        /**
         * Works out [text], and whether it was known. A value that isn't known
         * yet is 0, which every operand accepts, so a guess can't be reported
         * as out of range; a strict pass reports the unknown name instead.
         */
        private fun evaluate(text: String): Pair<Int, Boolean> {
            if (text.isBlank()) throw IllegalArgumentException("Missing a value")
            val value = Expression(text, ::lookup)
            val number = value.number()
            if (!value.unresolved) return number to true
            if (strict) unknown(value)
            unresolvedUses++
            return 0 to false
        }

        private fun emit(byte: Int) {
            if (pc !in 0 until ADDRESS_LIMIT) throw IllegalArgumentException("The code runs past &3FFFFFF")
            if (memory.put(pc, byte and 0xFF) != null) throw IllegalArgumentException("${hex(pc)} is assembled twice")
            pc++
        }

        private fun emitWord(word: Int) = repeat(4) { emit(word ushr (8 * it)) }

        private fun data(bytes: Int, operand: String, word: String) {
            if (operand.isBlank()) throw IllegalArgumentException("$word needs a value")
            val (min, max) = when (bytes) {
                1 -> -0x80L to 0xFFL
                2 -> -0x8000L to 0xFFFFL
                else -> Int.MIN_VALUE.toLong() to 0xFFFFFFFFL
            }
            for (item in splitTopLevel(operand)) {
                val (value, _) = evaluate(item)
                if (value.toLong() !in min..max) throw IllegalArgumentException("${hex(value)} doesn't fit in $word")
                repeat(bytes) { emit(value ushr (8 * it)) }
            }
        }

        private fun string(operand: String, word: String) {
            if (operand.isBlank()) throw IllegalArgumentException("$word needs a string")
            for (item in splitTopLevel(operand)) {
                val value = Expression(item, ::lookup)
                val text = value.string()
                if (value.unresolved) {
                    if (strict) unknown(value)
                    unresolvedUses++
                }
                text.forEach { emit(it.code) }
            }
        }

        /** Numbers as the FPA has them in memory: a double's sign and exponent are in its first word. */
        private fun floats(double: Boolean, operand: String, word: String) {
            if (operand.isBlank()) throw IllegalArgumentException("$word needs a value")
            for (item in splitTopLevel(operand)) {
                val isDecimal = DECIMAL.matches(item)
                if (double) {
                    val value = if (isDecimal) item.toDouble() else evaluate(item).first.toDouble()
                    if (value.isInfinite()) throw IllegalArgumentException("$item doesn't fit in $word")
                    emitWord((value.toRawBits() ushr 32).toInt())
                    emitWord(value.toRawBits().toInt())
                } else {
                    val value = if (isDecimal) item.toFloat() else evaluate(item).first.toFloat()
                    if (value.isInfinite()) throw IllegalArgumentException("$item doesn't fit in $word")
                    emitWord(value.toRawBits())
                }
            }
        }

        // ------------------------------------------------------------ instructions

        private fun instruction(decoded: Decoded, operand: String): Int {
            val condition = decoded.condition.ordinal shl 28
            val operation = decoded.operation
            val parts = if (operand.isEmpty()) emptyList() else splitTopLevel(operand)
            val name = operation?.name ?: "ADR"
            fun need(count: Int, form: String) {
                if (parts.size != count) throw IllegalArgumentException("$name needs $form")
            }
            val s = if (decoded.suffix == "S") 1 shl 20 else 0
            return condition or (operation?.bits ?: 0) or when (operation?.kind) {
                ArmKind.MOVE -> {
                    if (parts.size < 2) throw IllegalArgumentException("$name needs Rd, operand")
                    s or (register(parts[0]) shl 12) or operand2(parts.drop(1))
                }
                ArmKind.COMPARE -> {
                    if (parts.size < 2) throw IllegalArgumentException("$name needs Rn, operand")
                    // The S bit is always set; P writes the result to the PSR through R15.
                    val rd = if (decoded.suffix == "P") 15 shl 12 else 0
                    (1 shl 20) or (register(parts[0]) shl 16) or rd or operand2(parts.drop(1))
                }
                ArmKind.DATA -> {
                    if (parts.size < 3) throw IllegalArgumentException("$name needs Rd, Rn, operand")
                    s or (register(parts[0]) shl 12) or (register(parts[1]) shl 16) or
                        operand2(parts.drop(2))
                }
                ArmKind.MULTIPLY -> {
                    val accumulate = operation == ArmOperation.MLA
                    if (accumulate) need(4, "Rd, Rm, Rs, Rn") else need(3, "Rd, Rm, Rs")
                    val rd = register(parts[0])
                    val rm = register(parts[1])
                    if (rd == 15) throw IllegalArgumentException("$name can't write to PC")
                    if (rd == rm) throw IllegalArgumentException("$name needs Rd and Rm to differ (R$rd)")
                    val rn = if (accumulate) register(parts[3]) shl 12 else 0
                    s or (rd shl 16) or rn or (register(parts[2]) shl 8) or rm
                }
                ArmKind.SWAP -> {
                    need(3, "Rd, Rm, [Rn]")
                    val base = parts[2]
                    if (!base.startsWith('[') || !base.endsWith(']')) throw IllegalArgumentException("$name needs Rd, Rm, [Rn]")
                    val byte = if (decoded.suffix == "B") 1 shl 22 else 0
                    byte or (register(base.substring(1, base.length - 1)) shl 16) or (register(parts[0]) shl 12) or register(parts[1])
                }
                ArmKind.TRANSFER -> transfer(decoded, operand)
                ArmKind.BLOCK -> block(decoded, operand)
                ArmKind.BRANCH -> {
                    need(1, "an address")
                    val (target, known) = evaluate(parts[0])
                    val offset = if (known) target - (pc + 8) else 0
                    if (offset and 3 != 0) throw IllegalArgumentException("$name to ${hex(target)}, which isn't a word boundary")
                    if (offset !in -0x2000000 until 0x2000000) throw IllegalArgumentException("$name to ${hex(target)} is out of range")
                    (offset shr 2) and 0xFFFFFF
                }
                ArmKind.SOFTWARE_INTERRUPT -> {
                    if (operand.isEmpty()) throw IllegalArgumentException("SWI needs a number or a name")
                    swiNumber(operand)
                }
                null -> { // ADR
                    need(2, "Rd, address")
                    val (target, known) = evaluate(parts[1])
                    val offset = if (known) target - (pc + 8) else 0
                    val (opcode, magnitude) = if (offset >= 0) ArmOperation.ADD to offset else ArmOperation.SUB to -offset
                    val immediate = encodeImmediate(magnitude)
                        ?: throw IllegalArgumentException("ADR can't reach ${hex(target)} with one instruction (${hex(offset)} from PC)")
                    (1 shl 25) or opcode.bits or (15 shl 16) or (register(parts[0]) shl 12) or immediate
                }
            }
        }

        /** The second operand of a data processing instruction, from its parts after the registers. */
        private fun operand2(parts: List<String>): Int {
            val first = parts[0]
            if (first.startsWith('#')) {
                if (parts.size > 1) throw IllegalArgumentException("Unexpected ${parts[1]} after an immediate value")
                val (value, _) = evaluate(first.substring(1))
                return (1 shl 25) or (encodeImmediate(value)
                    ?: throw IllegalArgumentException("#${hex(value)} can't be made by rotating 8 bits"))
            }
            return when (parts.size) {
                1 -> register(first)
                2 -> register(first) or shift(parts[1], allowRegister = true)
                else -> throw IllegalArgumentException("Too many operands: ${parts.joinToString(",")}")
            }
        }

        /** A shift such as `LSL #3`, `ASR R2` or `RRX`, as bits 4-11. */
        private fun shift(text: String, allowRegister: Boolean): Int {
            val upper = text.uppercase()
            if (upper == "RRX") return 3 shl 5
            val type = SHIFTS[upper.take(3)] ?: throw IllegalArgumentException("Not a shift: $text")
            val amount = text.substring(3).trim()
            if (!amount.startsWith('#')) {
                if (!allowRegister) throw IllegalArgumentException("Only a constant shift here, as in LSL #2")
                return (register(amount) shl 8) or (type shl 5) or 0x10
            }
            val (value, known) = evaluate(amount.substring(1))
            val n = if (known) value else 1
            val encoded = when (type) {
                0 -> n.takeIf { it in 0..31 }
                1, 2 -> n.takeIf { it in 1..32 }?.let { it and 31 }
                else -> n.takeIf { it in 1..31 }
            } ?: throw IllegalArgumentException("${text.take(3).uppercase()} #$n is out of range")
            return (encoded shl 7) or (type shl 5)
        }

        private fun transfer(decoded: Decoded, operand: String): Int {
            val byte = if ('B' in decoded.suffix) 1 shl 22 else 0
            val translate = 'T' in decoded.suffix
            val comma = topLevelComma(operand) ?: throw IllegalArgumentException("${decoded.operation?.name} needs Rd, address")
            val rd = register(operand.substring(0, comma).trim()) shl 12
            val address = operand.substring(comma + 1).trim()
            val base = byte or rd
            if (!address.startsWith('[')) {
                // An address: PC-relative.
                if (translate) throw IllegalArgumentException("T needs post-indexing, as in [Rn],#4")
                val (target, known) = evaluate(address)
                val offset = if (known) target - (pc + 8) else 0
                if (offset !in -4095..4095) throw IllegalArgumentException("${hex(target)} is out of range of PC (${hex(offset)})")
                return base or (1 shl 24) or (15 shl 16) or upAndOffset(offset)
            }
            val close = address.indexOf(']')
            if (close < 0) throw IllegalArgumentException("Missing ']'")
            val inside = splitTopLevel(address.substring(1, close))
            val after = address.substring(close + 1).trim()
            val rn = register(inside[0]) shl 16
            if (inside.size == 1 && (after.isEmpty() || after == "!") && !translate) {
                // [Rn] is [Rn,#0]; [Rn]! is the same with write-back.
                return base or (1 shl 24) or (1 shl 23) or rn or (if (after == "!") 1 shl 21 else 0)
            }
            if (inside.size == 1) {
                // Post-indexed: [Rn], offset. T is post-indexing with W set.
                if (!after.startsWith(',')) throw IllegalArgumentException("Unexpected '$after'")
                val offset = splitTopLevel(after.substring(1))
                return base or rn or (if (translate) 1 shl 21 else 0) or offset(offset)
            }
            if (translate) throw IllegalArgumentException("T needs post-indexing, as in [Rn],#4")
            val writeBack = when (after) {
                "" -> 0
                "!" -> 1 shl 21
                else -> throw IllegalArgumentException("Unexpected '$after'")
            }
            return base or (1 shl 24) or rn or writeBack or offset(inside.drop(1))
        }

        /** A transfer's offset: `#expression`, or `{+|-}Rm{,shift #n}`; with its U, I and offset bits. */
        private fun offset(parts: List<String>): Int {
            val first = parts[0]
            if (first.startsWith('#')) {
                if (parts.size > 1) throw IllegalArgumentException("Unexpected ${parts[1]} after an offset")
                val (value, _) = evaluate(first.substring(1))
                if (value !in -4095..4095) throw IllegalArgumentException("Offset ${hex(value)} is out of range (at most 4095)")
                return upAndOffset(value)
            }
            val negative = first.startsWith('-')
            val rm = register(first.removePrefix("-").removePrefix("+").trim())
            val shift = when (parts.size) {
                1 -> 0
                2 -> shift(parts[1], allowRegister = false)
                else -> throw IllegalArgumentException("Too many operands")
            }
            return (1 shl 25) or (if (negative) 0 else 1 shl 23) or shift or rm
        }

        private fun upAndOffset(offset: Int): Int = if (offset >= 0) (1 shl 23) or offset else -offset

        private fun block(decoded: Decoded, operand: String): Int {
            val load = decoded.operation == ArmOperation.LDM
            val (pre, up) = (if (load) LOAD_MODES else STORE_MODES)[decoded.suffix]!!
            val comma = topLevelComma(operand) ?: throw IllegalArgumentException("${decoded.operation?.name} needs Rn, {registers}")
            var base = operand.substring(0, comma).trim()
            val writeBack = base.endsWith('!')
            if (writeBack) base = base.dropLast(1).trim()
            var list = operand.substring(comma + 1).trim()
            val hat = list.endsWith('^')
            if (hat) list = list.dropLast(1).trim()
            if (!list.startsWith('{') || !list.endsWith('}')) throw IllegalArgumentException("Registers go in braces, as in {R0-R3,PC}")
            var bits = 0
            for (item in list.substring(1, list.length - 1).split(',')) {
                val range = item.trim()
                if (range.isEmpty()) throw IllegalArgumentException("Missing a register in $list")
                val dash = range.indexOf('-')
                val (from, to) = if (dash < 0) register(range).let { it to it } else register(range.substring(0, dash)) to register(range.substring(dash + 1))
                if (to < from) throw IllegalArgumentException("Bad register range $range")
                for (r in from..to) bits = bits or (1 shl r)
            }
            if (bits == 0) throw IllegalArgumentException("No registers in $list")
            return (if (pre) 1 shl 24 else 0) or (if (up) 1 shl 23 else 0) or (if (hat) 1 shl 22 else 0) or
                (if (writeBack) 1 shl 21 else 0) or (register(base) shl 16) or bits
        }

        private fun register(text: String): Int {
            val name = text.trim().uppercase()
            REGISTER_NAMES[name]?.let { return it }
            val (value, known) = evaluate(text)
            if (known && value !in 0..15) throw IllegalArgumentException("Not a register: $text")
            return value and 15
        }

        // ------------------------------------------------------------ floating point

        private fun floatingPoint(decoded: DecodedFpa, operand: String): Int {
            val name = decoded.operation.name
            val parts = if (operand.isEmpty()) emptyList() else splitTopLevel(operand)
            fun need(count: Int, form: String) {
                if (parts.size != count) throw IllegalArgumentException("$name needs $form")
            }
            return decoded.bits or when (decoded.operation.kind) {
                FpaKind.DYADIC -> {
                    need(3, "Fd, Fn, operand")
                    (floatRegister(parts[0]) shl 12) or (floatRegister(parts[1]) shl 16) or floatOperand(parts[2])
                }
                FpaKind.MONADIC -> {
                    need(2, "Fd, operand")
                    (floatRegister(parts[0]) shl 12) or floatOperand(parts[1])
                }
                FpaKind.COMPARE -> {
                    need(2, "Fn, operand")
                    (floatRegister(parts[0]) shl 16) or floatOperand(parts[1])
                }
                FpaKind.FLOAT -> {
                    need(2, "Fn, Rd")
                    (floatRegister(parts[0]) shl 16) or (register(parts[1]) shl 12)
                }
                FpaKind.FIX -> {
                    need(2, "Rd, operand")
                    (register(parts[0]) shl 12) or floatOperand(parts[1])
                }
                FpaKind.STATUS -> {
                    need(1, "Rd")
                    register(parts[0]) shl 12
                }
                FpaKind.TRANSFER -> {
                    if (parts.size < 2) throw IllegalArgumentException("$name needs Fd, address")
                    (floatRegister(parts[0]) shl 12) or coprocessorAddress(parts.drop(1).joinToString(","))
                }
                FpaKind.MULTIPLE -> {
                    if (parts.size < 3) throw IllegalArgumentException("$name needs Fd, count, address")
                    val (value, known) = evaluate(parts[1])
                    val count = if (known) value else 1
                    if (count !in 1..4) throw IllegalArgumentException("$name moves 1 to 4 registers, not $count")
                    val address = parts.drop(2).joinToString(",")
                    (floatRegister(parts[0]) shl 12) or fpaSize(count and 3) or
                        if (decoded.suffix == "") coprocessorAddress(address) else floatStack(decoded, count, address)
                }
            }
        }

        /** `[Rn]` or `[Rn]!` of LFM and SFM on a stack, whose offset is the size of the registers. */
        private fun floatStack(decoded: DecodedFpa, count: Int, address: String): Int {
            val writeBack = address.endsWith('!')
            val base = address.removeSuffix("!").trim()
            if (!base.startsWith('[') || !base.endsWith(']')) {
                throw IllegalArgumentException("${decoded.operation.name}${decoded.suffix} needs an address such as [R13]!")
            }
            val rn = register(base.substring(1, base.length - 1)) shl 16
            // FD stores below the stack pointer and loads from it on; EA is the other way about.
            val below = (decoded.suffix == "FD") == (decoded.operation == FpaOperation.SFM)
            return rn or when {
                below -> (1 shl 24) or (if (writeBack) 1 shl 21 else 0) or 3 * count
                writeBack -> (1 shl 23) or (1 shl 21) or 3 * count
                else -> (1 shl 24) or (1 shl 23)
            }
        }

        /** The address of a coprocessor's transfer: `[Rn]`, `[Rn,#n]`, `[Rn,#n]!`, `[Rn],#n`, or one near PC. */
        private fun coprocessorAddress(address: String): Int {
            fun offset(value: Int, known: Boolean): Int {
                if (known && value and 3 != 0) throw IllegalArgumentException("Offset ${hex(value)} isn't a multiple of 4")
                if (value !in -1020..1020) throw IllegalArgumentException("Offset ${hex(value)} is out of range (at most 1020)")
                return if (value >= 0) (1 shl 23) or (value shr 2) else -value shr 2
            }
            fun offset(text: String): Int {
                if (!text.startsWith('#')) throw IllegalArgumentException("Only a constant offset here, as in [R0,#8]")
                val (value, known) = evaluate(text.substring(1))
                return offset(value, known)
            }
            if (!address.startsWith('[')) {
                val (target, known) = evaluate(address)
                return (1 shl 24) or (15 shl 16) or offset(if (known) target - (pc + 8) else 0, known)
            }
            val close = address.indexOf(']')
            if (close < 0) throw IllegalArgumentException("Missing ']'")
            val inside = splitTopLevel(address.substring(1, close))
            val after = address.substring(close + 1).trim()
            val rn = register(inside[0]) shl 16
            if (inside.size > 2) throw IllegalArgumentException("Too many operands")
            if (inside.size == 1 && after.startsWith(',')) return rn or (1 shl 21) or offset(after.substring(1).trim())
            val writeBack = when (after) {
                "" -> 0
                "!" -> 1 shl 21
                else -> throw IllegalArgumentException("Unexpected '$after'")
            }
            return (1 shl 24) or rn or writeBack or if (inside.size == 2) offset(inside[1]) else 1 shl 23
        }

        private fun floatRegister(text: String): Int =
            FLOAT_REGISTER.matchEntire(text)?.let { it.groupValues[1].toInt() }
                ?: throw IllegalArgumentException("Not a floating point register: $text")

        /** The last operand: a register, or one of the constants there are. */
        private fun floatOperand(text: String): Int {
            if (!text.startsWith('#')) return floatRegister(text)
            val value = text.substring(1).trim()
            val constant = FpaOperation.CONSTANTS.indexOf(value)
            // Not one as it stands, but it may come to one: a name, or 0.50.
                .takeIf { it >= 0 }
                ?: (if (DECIMAL.matches(value)) value.toDouble() else evaluate(value).first.toDouble())
                    .let { number -> FpaOperation.CONSTANTS.indexOfFirst { it.toDouble() == number } }
            if (constant < 0) throw IllegalArgumentException("$text isn't one of #${FpaOperation.CONSTANTS.joinToString(", #")}")
            return 8 or constant
        }

        /** A SWI's number: an expression, or a name in quotes, perhaps plus an expression: `"OS_WriteI"+ASC"A"`. */
        private fun swiNumber(operand: String): Int {
            val text = operand.trim()
            if (text.startsWith('"')) {
                val close = text.indexOf('"', 1)
                if (close < 0) throw IllegalArgumentException("Missing closing \"")
                val name = text.substring(1, close)
                val base = Swis.number(name) ?: throw IllegalArgumentException("SWI \"$name\" isn't one the devkit knows: use its number")
                val rest = text.substring(close + 1).trim()
                if (rest.isEmpty()) return base
                if (!rest.startsWith('+')) throw IllegalArgumentException("Unexpected '$rest' after the SWI name")
                return checkSwi(base + evaluate(rest.substring(1)).first)
            }
            // BASIC wants the name in quotes; without them, take it if it is a known SWI and not a label.
            Swis.number(text)?.takeIf { lookup(text) == null }?.let { return it }
            return checkSwi(evaluate(text).first)
        }

        private fun checkSwi(number: Int): Int {
            if (number !in 0..0xFFFFFF) throw IllegalArgumentException("SWI ${hex(number)} is out of range")
            return number
        }
    }

    private val ASSIGNMENT = Regex("""([A-Za-z_`][A-Za-z0-9_`]*%?)\s*=(?!=)(.*)""")
    private val SHIFTS = mapOf("LSL" to 0, "ASL" to 0, "LSR" to 1, "ASR" to 2, "ROR" to 3)
    private val FLOAT_REGISTER = Regex("[Ff]([0-7])")
    private val DECIMAL = Regex("""[+-]?(\d+(\.\d*)?|\.\d+)([Ee][+-]?\d+)?""")
    private val REGISTER_NAMES: Map<String, Int> = buildMap {
        for (r in 0..15) put("R$r", r)
        put("PC", 15)
        put("LR", 14)
        put("SP", 13)
    }

    /** [value] as an 8-bit constant rotated right by an even amount, in bits 0-11; null if it can't be. */
    internal fun encodeImmediate(value: Int): Int? {
        for (rotate in 0 until 16) {
            val unrotated = value.rotateLeft(rotate * 2)
            if (unrotated and 0xFF.inv() == 0) return (rotate shl 8) or unrotated
        }
        return null
    }

    /** Where the first comma outside brackets, braces and strings is in [text]. */
    private fun topLevelComma(text: String): Int? {
        var depth = 0
        var inString = false
        for ((i, c) in text.withIndex()) {
            when {
                c == '"' -> inString = !inString
                inString -> {}
                c == '(' || c == '[' || c == '{' -> depth++
                c == ')' || c == ']' || c == '}' -> depth--
                c == ',' && depth == 0 -> return i
            }
        }
        return null
    }

    /** [text] split at each comma outside brackets, braces and strings, each part trimmed. */
    private fun splitTopLevel(text: String): List<String> {
        val parts = mutableListOf<String>()
        var rest = text
        while (true) {
            val comma = topLevelComma(rest) ?: break
            parts += rest.substring(0, comma).trim()
            rest = rest.substring(comma + 1)
        }
        parts += rest.trim()
        return parts
    }

    private fun hex(value: Int): String =
        if (value < 0) "-&" + (-value.toLong()).toString(16).uppercase() else "&" + value.toString(16).uppercase()
}

/** The operating system's SWI names, for `SWI "OS_WriteC"`: RISC OS 3.11's kernel's own list. */
object Swis {
    private val OS = listOf(
        "WriteC", "WriteS", "Write0", "NewLine", "ReadC", "CLI", "Byte", "Word", "File", "Args", "BGet", "BPut",
        "GBPB", "Find", "ReadLine", "Control", "GetEnv", "Exit", "SetEnv", "IntOn", "IntOff", "CallBack", "EnterOS",
        "BreakPt", "BreakCtrl", "UnusedSWI", "UpdateMEMC", "SetCallBack", "Mouse", "Heap", "Module", "Claim",
        "Release", "ReadUnsigned", "GenerateEvent", "ReadVarVal", "SetVarVal", "GSInit", "GSRead", "GSTrans",
        "BinaryToDecimal", "FSControl", "ChangeDynamicArea", "GenerateError", "ReadEscapeState",
        "EvaluateExpression", "SpriteOp", "ReadPalette", "ServiceCall", "ReadVduVariables", "ReadPoint", "UpCall",
        "CallAVector", "ReadModeVariable", "RemoveCursors", "RestoreCursors", "SWINumberToString",
        "SWINumberFromString", "ValidateAddress", "CallAfter", "CallEvery", "RemoveTickerEvent", "InstallKeyHandler",
        "CheckModeValid", "ChangeEnvironment", "ClaimScreenMemory", "ReadMonotonicTime", "SubstituteArgs",
        "PrettyPrint", "Plot", "WriteN", "AddToVector", "WriteEnv", "ReadArgs", "ReadRAMFsLimits",
        "ClaimDeviceVector", "ReleaseDeviceVector", "DelinkApplication", "RelinkApplication", "HeapSort",
        "ExitAndDie", "ReadMemMapInfo", "ReadMemMapEntries", "SetMemMapEntries", "AddCallBack", "ReadDefaultHandler",
        "SetECFOrigin", "SerialOp", "ReadSysInfo", "Confirm", "ChangedBox", "CRC", "ReadDynamicArea", "PrintChar",
        "ChangeRedirection", "RemoveCallBack", "FindMemMapEntries", "SetColour",
    )

    /** OS_WriteI: SWI &100 + the character, written `OS_WriteI` for &100. */
    const val WRITE_I = 0x100

    /** The X bit: errors come back with V set instead of being raised. */
    const val X_BIT = 0x20000

    /** The number of SWI [name], such as `OS_WriteC` or `XOS_Byte`; null if it isn't known. */
    fun number(name: String): Int? {
        val x = name.startsWith("X")
        val base = if (x) name.substring(1) else name
        if (!base.startsWith("OS_")) return null
        val number = when (val rest = base.substring(3)) {
            "WriteI" -> WRITE_I
            else -> OS.indexOf(rest).takeIf { it >= 0 } ?: return null
        }
        return if (x) number or X_BIT else number
    }

    /** The name of SWI [number], for the kernel's own; null for others. */
    fun name(number: Int): String? {
        val x = if (number and X_BIT != 0) "X" else ""
        val base = number and X_BIT.inv()
        return when {
            base in OS.indices -> "${x}OS_${OS[base]}"
            base in WRITE_I until WRITE_I + 0x100 -> "${x}OS_WriteI+${base - WRITE_I}"
            else -> null
        }
    }
}
