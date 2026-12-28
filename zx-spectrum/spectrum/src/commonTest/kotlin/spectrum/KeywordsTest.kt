// SPDX-License-Identifier: BSD-3-Clause

package spectrum

import kotlin.test.Test
import kotlin.test.assertEquals

class KeywordsTest {
    /** [text] shortened, with each word shown in square brackets. */
    private fun short(text: String): String {
        val once = Keywords.shorten(Keywords.Line(text.map { it.code }, text.length))
        assertEquals(once.codes, Keywords.shorten(once).codes, "Shortening it again changes nothing")
        assertEquals(once.codes.size, once.cursor, "The cursor stays at the end")
        return once.codes.joinToString("") { if (it >= Keywords.FIRST) "[${Keywords.words[it - Keywords.FIRST]}]" else it.toChar().toString() }
    }

    @Test
    fun findsWordsInCapitalsOrNot() {
        assertEquals("10[PRINT]\"hi\"", short("10 print \"hi\""))
        assertEquals("[PRINT]a;b", short("PRINT a;b"))
        assertEquals("[RUN]", short("run"))
        assertEquals("10[FOR]n=1[TO]10[STEP]2:[NEXT]n", short("10 for n=1 to 10 step 2: next n"))
        assertEquals("[IF]a$=\"x\"[AND]b[THEN][GO TO]10", short("if a$=\"x\" and b then go to 10"))
    }

    @Test
    fun leavesStringsAndRemarksAlone() {
        assertEquals("[PRINT]\"print to\";a", short("print \"print to\";a"))
        assertEquals("[PRINT]\"say \"\"to\"\" \"", short("print \"say \"\"to\"\" \""))
        assertEquals("[PRINT]\"not closed to", short("print \"not closed to"))
        assertEquals("10[REM]go to the  end", short("10 rem go to the  end"))
    }

    @Test
    fun takesWordsWrittenTogetherOrShortened() {
        assertEquals("[GO TO]10", short("goto10"))
        assertEquals("[GO SUB]10", short("GoSub 10"))
        assertEquals("[OPEN #]4,\"s\"", short("open#4,\"s\""))
        assertEquals("[DEF FN]a(x)=x", short("def fn a(x)=x"))
        assertEquals("[FOR]n=1[TO]10", short("for n=1to10"))
        assertEquals("[CONTINUE]", short("cont"))
        assertEquals("[RANDOMIZE]", short("randomise"))
    }

    @Test
    fun leavesNamesThatOnlyLookLikeWords() {
        assertEquals("[LET]score=total+line1", short("let score=total+line1"))
        assertEquals("[LET]printer=list", short("let printer=list"))
        assertEquals("[LET]a=1e5+2E-3", short("let a=1e5+2E-3"))
    }

    @Test
    fun knowsTheOnesWithSymbols() {
        assertEquals("[IF]a[<=]b[OR]a[>=]c[OR]a[<>]d<e", short("if a<=b or a>=c or a<>d<e"))
        assertEquals("[LET]a$=[CHR$]65+[STR$]5+[INKEY$]+[VAL$]\"b$\"", short("let a$=chr$ 65+str$ 5+inkey$+val$ \"b$\""))
        assertEquals("[PRINT][VAL]\"5\"", short("print val \"5\""))
    }

    @Test
    fun coloursAndDataCanComeLaterInAStatement() {
        assertEquals("[PRINT][INK]2;[PAPER]6;\"a\"", short("print ink 2; paper 6;\"a\""))
        assertEquals("[SAVE]\"a\"[DATA]n()", short("save \"a\" data n()"))
    }

    @Test
    fun theCursorStaysWithWhatItWasAt() {
        val text = "10 print \"hi\";abc"
        fun cursor(at: Int) = Keywords.shorten(Keywords.Line(text.map { it.code }, at)).cursor
        assertEquals(0, cursor(0))
        assertEquals(text.length - 6, cursor(text.length))
        assertEquals(cursor(text.length) - 3, cursor(text.length - 3))
    }
}
