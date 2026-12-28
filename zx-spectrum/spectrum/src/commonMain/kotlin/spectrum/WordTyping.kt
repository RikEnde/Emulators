// SPDX-License-Identifier: BSD-3-Clause

package spectrum

/**
 * Lets a person type BASIC's words in full, as `print`, where the ROM wants one
 * key for each. The ROM itself stays as it is: this watches for three places in it.
 *
 * - When it looks at the keyboard, a flag tells it that a letter is a letter.
 * - When it draws the cursor, another flag makes that an L and not a K.
 * - When a line is finished and about to be checked, [Keywords.shorten] makes the
 *   words in it what the keys would have given.
 *
 * SYMBOL SHIFT and extended mode still give their words. What a program asks for
 * with INPUT is left alone.
 */
internal class WordTyping(private val machine: SpectrumMachine) {
    /** Another ROM may have something else in these places. */
    private val fits = romHas(KEYBOARD, 0xCD, 0x8E, 0x02) &&
        romHas(CURSOR_LETTER, 0xCB, 0x56, 0x28, 0x0B) &&
        romHas(LINE_FINISHED, 0xCD, 0x17, 0x1B)

    private fun romHas(address: Int, vararg code: Int) = code.indices.all { machine.peek(address + it) == code[it] }

    /** Call this before each instruction. */
    fun beforeStep(pc: Int) {
        when (pc) {
            KEYBOARD -> if (fits) setFlag(LETTER_KEYS)
            CURSOR_LETTER -> if (fits) setFlag(LETTER_CURSOR)
            LINE_FINISHED -> if (fits) shortenLine()
        }
    }

    private fun setFlag(bit: Int) = machine.poke(FLAGS, machine.peek(FLAGS) or bit)

    /** Shortens the line in the editor, and moves what is in memory after it down. */
    private fun shortenLine() {
        val start = machine.peekWord(E_LINE)
        val memoryEnd = machine.peekWord(STKEND)
        val end = (start until memoryEnd).firstOrNull { machine.peek(it) == ENTER } ?: return
        val line = Keywords.Line((start until end).map(machine::peek), machine.peekWord(K_CUR) - start)
        val short = Keywords.shorten(line)
        val saved = line.codes.size - short.codes.size
        if (saved == 0 && short.codes == line.codes) return
        short.codes.forEachIndexed { n, code -> machine.poke(start + n, code) }
        for (address in end until memoryEnd) machine.poke(address - saved, machine.peek(address))
        // The system variables that point into memory after the line, as the ROM itself does when it takes something out.
        for (variable in POINTERS step 2) {
            val pointer = machine.peekWord(variable)
            if (pointer >= end) pokeWord(variable, pointer - saved)
        }
        pokeWord(K_CUR, start + short.cursor)
    }

    private fun pokeWord(address: Int, value: Int) {
        machine.poke(address, value and 0xFF)
        machine.poke(address + 1, value shr 8)
    }

    private companion object {
        /** The routine KEYBOARD, which the interrupt calls. */
        const val KEYBOARD = 0x02BF

        /** In OUT-CURS, which draws the cursor: BIT 2,(FLAGS) is about to choose between K and L. */
        const val CURSOR_LETTER = 0x18FA

        /** In MAIN-EXEC: the editor is done, and CALL LINE-SCAN is next. */
        const val LINE_FINISHED = 0x12B4

        const val FLAGS = 0x5C3B
        const val LETTER_CURSOR = 0x04
        const val LETTER_KEYS = 0x08

        const val E_LINE = 0x5C59
        const val K_CUR = 0x5C5B
        const val STKEND = 0x5C65

        /** From VARS to STKEND. */
        val POINTERS = 0x5C4B..STKEND

        const val ENTER = 0x0D
    }
}
