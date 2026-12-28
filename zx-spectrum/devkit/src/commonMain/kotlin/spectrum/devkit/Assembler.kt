// SPDX-License-Identifier: BSD-3-Clause

package spectrum.devkit

import slop.cpu.Z80Form
import slop.cpu.Z80OperandKind
import slop.cpu.Z80Opcodes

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
    val labels: Set<String>,
    val lines: List<AssembledLine>,
)

/**
 * A Z80 assembler in the usual syntax, Zilog's:
 *
 * ```
 * print   EQU $10
 *         ORG $8000
 * start:  LD HL,text
 * loop:   LD A,(HL)
 *         OR A
 *         RET Z
 *         RST print
 *         INC HL
 *         JR loop
 * text:   DEFB "HELLO", 13, 0
 * ```
 *
 * - A label starts the line, as `loop:` or `loop`, on a line of its own or
 *   before a statement. It can't be the name of an instruction, a directive, a
 *   register or a condition.
 * - `name EQU expression`, or `name = expression`, sets a constant.
 * - `ORG` sets where code goes. It can come again, to start another block.
 * - `DEFB` (or `DB`, `DEFM`, `DM`) stores bytes and strings, `DEFW` (`DW`)
 *   words with the low byte first, and `DEFS` (`DS`) a number of zeros, or of
 *   the byte after it: `DEFS 10,$FF`.
 * - An operand in brackets is memory or a port. Otherwise operands are
 *   expressions; see [Expression].
 * - Labels are case sensitive, and nothing else is.
 * - `;` starts a comment.
 * - The undocumented instructions are there too, as `SLL B` and `LD A,IXH`.
 *
 * Labels can be used before they are defined, but not in an `ORG` or `DEFS`.
 */
object Assembler {
    private const val MAX_PASSES = 16

    private val LABEL = Regex("""([A-Za-z_][A-Za-z0-9_]*)\s*:""")
    private val ASSIGNMENT = Regex("""([A-Za-z_][A-Za-z0-9_]*)\s*:?(?:\s+EQU\s+|\s*=)(.*)""", RegexOption.IGNORE_CASE)
    private val WORD = Regex("""[A-Za-z_][A-Za-z0-9_]*(?=\s|$)""")
    private val INDEXED = Regex("""\(\s*(I[XY])\s*(?:([+-].*))?\)""", RegexOption.IGNORE_CASE)
    private val DIRECTIVES = setOf("ORG", "EQU", "DEFB", "DB", "DEFM", "DM", "DEFW", "DW", "DEFS", "DS")

    /** Registers, conditions and the like, as in `HL`, `(HL)` and `NZ`. They can't be labels. */
    private val RESERVED: Set<String> = Z80Opcodes.operations.flatMap(Z80Opcodes::forms).flatMap { it.operands }
        .filter { it.kind == Z80OperandKind.FIXED }.map { it.text }.toSet()

    private fun isStatement(word: String) = word.uppercase().let { it in Z80Opcodes.operations || it in DIRECTIVES }

    /** @throws SourceError for the first mistake found. */
    fun assemble(source: String): Assembly {
        val statements = source.lines().withIndex()
            .map { (index, line) -> index + 1 to withoutComment(index + 1, line) }
            .filter { it.second.isNotEmpty() }
        // The syntax alone decides how long an instruction is, so the first pass
        // finds every label. More work out constants that depend on others further on.
        var pass = Pass(null, strict = false).apply { run(statements) }
        for (count in 2..MAX_PASSES) {
            if (pass.guesses == 0) break
            val next = Pass(pass, strict = false).apply { run(statements) }
            if (next.guesses >= pass.guesses) break
            pass = next
        }
        return Pass(pass, strict = true).apply { run(statements) }.result()
    }

    private fun withoutComment(number: Int, line: String): String = try {
        line.substring(0, find(line) { char, _ -> char == ';' } ?: line.length).trim()
    } catch (e: IllegalArgumentException) {
        throw SourceError(number, e.message ?: "Syntax error")
    }

    /** One time through the source. Each has the names of the [previous] one, and a [strict] one doesn't accept unknown names. */
    private class Pass(private val previous: Pass?, private val strict: Boolean) {
        private val names = mutableMapOf<String, Int>()
        private val definedAt = mutableMapOf<String, Int>()

        /** The names with a value that isn't certain yet. */
        private val uncertain = mutableSetOf<String>()

        /** How many expressions weren't certain. */
        var guesses = 0
            private set
        private val memory = IntArray(0x10000) { -1 }
        private val labels = mutableSetOf<String>()
        private val lines = mutableListOf<AssembledLine>()
        private var line = 0

        /** Where the next byte goes, and where this statement started; null before the first ORG. */
        private var address: Int? = null
        private var here: Int? = null

        fun run(statements: List<Pair<Int, String>>) {
            for ((number, text) in statements) {
                line = number
                here = address
                try {
                    statement(text)
                } catch (e: IllegalArgumentException) {
                    throw SourceError(line, e.message ?: "Syntax error")
                }
            }
        }

        fun result(): Assembly {
            val start = memory.indexOfFirst { it >= 0 }
            if (start < 0) throw SourceError(maxOf(line, 1), "Nothing was assembled")
            val end = memory.indexOfLast { it >= 0 } + 1
            val code = ByteArray(end - start) { memory[start + it].coerceAtLeast(0).toByte() }
            return Assembly(start, code, names.toMap(), labels, lines)
        }

        private fun statement(text: String) {
            ASSIGNMENT.matchEntire(text)?.let { match ->
                val expression = Expression(match.groupValues[2], ::lookup)
                val name = match.groupValues[1]
                certain(expression)
                if (expression.unknown.isNotEmpty()) uncertain += name
                return define(name, expression.value)
            }
            var rest = text
            while (true) {
                val label = LABEL.matchAt(rest, 0) ?: break
                label(label.groupValues[1])
                rest = rest.substring(label.range.last + 1).trim()
            }
            WORD.matchAt(rest, 0)?.value?.takeIf { rest == text && !isStatement(it) }?.let { word ->
                val after = rest.substring(word.length).trim()
                val next = WORD.matchAt(after, 0)?.value
                require(after.isEmpty() || next != null && isStatement(next)) { "There is no instruction $word" }
                label(word)
                rest = after
            }
            if (rest.isEmpty()) return
            val word = rest.takeWhile { Expression.isNameChar(it) }
            val operands = rest.substring(word.length).trim().let { if (it.isEmpty()) emptyList() else split(it) }
            when (val name = word.uppercase()) {
                "ORG" -> address = known(name, operands.singleOrNull()).also {
                    require(it in 0..0xFFFF) { "ORG must be from \$0000 to \$FFFF, not ${hex(it)}" }
                }
                "DEFB", "DB", "DEFM", "DM" -> data(name, operands, bytes = 1)
                "DEFW", "DW" -> data(name, operands, bytes = 2)
                "DEFS", "DS" -> {
                    require(operands.size in 1..2) { "$name needs a number of bytes" }
                    val count = known(name, operands[0])
                    require(count in 0..0x10000) { "$name can't be ${hex(count)} bytes" }
                    val fill = if (operands.size == 2) number(operands[1], -0x80..0xFF) else 0
                    repeat(count) { emit(fill) }
                }
                in Z80Opcodes.operations -> instruction(name, operands, rest)
                else -> throw IllegalArgumentException("There is no instruction ${word.ifEmpty { rest }}")
            }
        }

        private fun label(name: String) {
            define(name, requireNotNull(here) { Expression.NO_ORG })
            labels += name
        }

        private fun define(name: String, value: Int) {
            require(!isStatement(name) && name.uppercase() !in RESERVED) { "$name can't be a name, as it means something already" }
            definedAt[name]?.let { throw IllegalArgumentException("$name is already defined, on line $it") }
            definedAt[name] = line
            names[name] = value
        }

        private fun lookup(name: String): Int? = when (name) {
            "$" -> here
            in names -> names[name].takeIf { name !in uncertain }
            else -> previous?.let { pass -> pass.names[name].takeIf { name !in pass.uncertain } }
        }

        /** Counts an expression that isn't certain, or refuses it in the last pass. */
        private fun certain(expression: Expression): Boolean {
            val name = expression.unknown.firstOrNull() ?: return true
            require(!strict) { "No such label or constant: $name" }
            guesses++
            return false
        }

        /** The value of [text], or 0 as long as it isn't certain. */
        private fun number(text: String, range: IntRange): Int {
            val expression = Expression(text, ::lookup)
            if (!certain(expression)) return 0
            require(expression.value in range) { "$text is ${hex(expression.value)}, which doesn't fit" }
            return expression.value
        }

        /** The value of [text], for what decides where the code after it goes. */
        private fun known(name: String, text: String?): Int {
            requireNotNull(text) { "$name needs one number" }
            val expression = Expression(text, ::lookup)
            require(expression.unknown.isEmpty()) { "$name can't use ${expression.unknown.first()}: define it before this line" }
            return expression.value
        }

        private fun emit(byte: Int) {
            val at = requireNotNull(address) { Expression.NO_ORG }
            require(at <= 0xFFFF) { "The code runs past \$FFFF" }
            require(memory[at] < 0) { "There is code at ${hex(at)} already" }
            memory[at] = byte and 0xFF
            address = at + 1
        }

        private fun data(name: String, operands: List<String>, bytes: Int) {
            require(operands.isNotEmpty()) { "$name needs a value" }
            for (operand in operands) {
                val quote = operand.firstOrNull()?.takeIf { it == '"' || it == '\'' }
                if (bytes == 1 && quote != null && operand.length > 3 && operand.last() == quote || operand == "\"\"") {
                    // A quote in a string is written twice.
                    val text = operand.substring(1, operand.length - 1)
                    if (quote.toString() !in text.replace("$quote$quote", "")) {
                        Characters.codes(text.replace("$quote$quote", "$quote")).forEach(::emit)
                        continue
                    }
                }
                val value = number(operand, if (bytes == 1) -0x80..0xFF else -0x8000..0xFFFF)
                emit(value)
                if (bytes == 2) emit(value shr 8)
            }
        }

        private fun instruction(name: String, written: List<String>, text: String) {
            val operands = usual(name, written)
            val form = Z80Opcodes.forms(name).firstOrNull { fits(it, operands) }
            requireNotNull(form) { "There is no instruction $text" }
            val at = requireNotNull(here) { Expression.NO_ORG }
            var displacement = 0
            var number = 0
            for ((operand, kind) in operands.zip(form.operands.map { it.kind })) {
                when (kind) {
                    Z80OperandKind.INDEXED -> {
                        val offset = INDEXED.matchEntire(operand)!!.groupValues[2]
                        if (offset.isNotEmpty()) displacement = number("0$offset", -0x80..0x7F)
                    }
                    Z80OperandKind.BYTE -> number = number(operand, -0x80..0xFF)
                    Z80OperandKind.WORD -> number = number(operand, -0x8000..0xFFFF)
                    Z80OperandKind.AT_BYTE -> number = number(operand, 0..0xFF)
                    Z80OperandKind.AT_WORD -> number = number(operand, 0..0xFFFF)
                    Z80OperandKind.RELATIVE -> {
                        val target = Expression(operand, ::lookup)
                        if (certain(target)) {
                            number = target.value - (at + form.size)
                            require(!strict || number in -0x80..0x7F) { "$operand is too far for $name: $number bytes, not -128 to 127" }
                        }
                    }
                    Z80OperandKind.FIXED, Z80OperandKind.NUMBER -> {}
                }
            }
            lines += AssembledLine(at, form.size, line)
            form.encode(displacement, number).forEach(::emit)
        }

        /** Other ways to write the same: `SUB A,B` for `SUB B`, `JP HL` for `JP (HL)`, and `EX AF,AF`. */
        private fun usual(name: String, operands: List<String>): List<String> {
            val first = operands.firstOrNull()?.uppercase()
            return when {
                name in listOf("SUB", "AND", "XOR", "OR", "CP") && operands.size == 2 && first == "A" -> operands.drop(1)
                name == "JP" && operands.size == 1 && first in listOf("HL", "IX", "IY") -> listOf("($first)")
                name == "EX" && operands.size == 2 && operands.all { it.equals("AF", ignoreCase = true) } -> listOf("AF", "AF'")
                else -> operands
            }
        }

        private fun fits(form: Z80Form, operands: List<String>): Boolean =
            form.operands.size == operands.size && form.operands.zip(operands).all { (wanted, operand) ->
                val name = operand.filterNot { it.isWhitespace() }.uppercase()
                val index = INDEXED.matchEntire(operand)?.takeIf { inBrackets(operand) }?.groupValues?.get(1)?.uppercase()
                val free = name !in RESERVED && index == null
                when (wanted.kind) {
                    Z80OperandKind.FIXED -> name == wanted.text
                    Z80OperandKind.NUMBER -> free && known(form.operation, operand) == wanted.number
                    Z80OperandKind.INDEXED -> index == wanted.text
                    Z80OperandKind.AT_BYTE, Z80OperandKind.AT_WORD -> free && inBrackets(operand)
                    Z80OperandKind.BYTE, Z80OperandKind.WORD, Z80OperandKind.RELATIVE -> free && !inBrackets(operand)
                }
            }
    }

    /** The brackets that open [text] close at its end. */
    private fun inBrackets(text: String): Boolean =
        text.startsWith("(") && find(text) { char, depth -> char == ')' && depth == 0 } == text.length - 1

    /** [text] at the commas outside brackets and strings. */
    private fun split(text: String): List<String> {
        val parts = mutableListOf<String>()
        var start = 0
        while (true) {
            val rest = text.substring(start)
            val comma = find(rest) { char, depth -> char == ',' && depth == 0 }
            val part = rest.substring(0, comma ?: rest.length).trim()
            require(part.isNotEmpty()) { "Something is missing next to a comma" }
            parts += part
            start += (comma ?: return parts) + 1
        }
    }

    /**
     * Where [found] is first true in [text], outside strings, for a character and
     * how deep in brackets it is. A quote starts a string if there is another
     * after it, except in AF'.
     */
    private fun find(text: String, found: (Char, Int) -> Boolean): Int? {
        var depth = 0
        var at = 0
        while (at < text.length) {
            val char = text[at]
            if (char == '"' || char == '\'' && !text.substring(0, at).endsWith("AF", ignoreCase = true)) {
                val end = text.indexOf(char, at + 1)
                require(end >= 0) { "A string has no end" }
                at = end + 1
                continue
            }
            if (char == '(') depth++
            if (char == ')') depth--
            if (found(char, depth)) return at
            at++
        }
        return null
    }

    private fun hex(value: Int): String =
        if (value < 0) "-$" + (-value.toLong()).toString(16).uppercase() else "$" + value.toString(16).uppercase()
}
