package com.tabletaide.ide.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorTextTest {
    /** Simulates pressing Enter at the | marker and returns the result with the caret marked. */
    private fun enter(marked: String): String {
        val at = marked.indexOf('|')
        val old = marked.removeRange(at, at + 1)
        val new = old.substring(0, at) + "\n" + old.substring(at)
        val edit = autoIndent(old, new, at + 1) ?: TextEdit(new, at + 1)
        return edit.text.substring(0, edit.cursor) + "|" + edit.text.substring(edit.cursor)
    }

    @Test
    fun autoIndent_followsBlocks() {
        assertEquals("    a\n    |", enter("    a|"))
        assertEquals("if x {\n    |", enter("if x {|"))
        assertEquals("  f {\n      |\n  }", enter("  f {|}"))
        assertEquals("a\n|", enter("a|"))
        assertEquals("\n|a", enter("|a"))
    }

    @Test
    fun autoIndent_leavesPastesAlone() {
        assertNull(autoIndent("  a", "  a\nb", 5))
        assertNull(autoIndent("", "x", 1))
    }

    @Test
    fun lines_areLocated() {
        assertArrayEquals(intArrayOf(0, 2, 3), lineStarts("a\n\nb"))
        assertArrayEquals(intArrayOf(0), lineStarts(""))
        assertEquals(3, lineStartOffset("a\n\nb", 3))
        assertEquals(3, lineStartOffset("a\n\nb", 99))
        assertEquals(0, lineStartOffset("a", 0))
    }

    @Test
    fun find_ignoresCase_andDoesNotOverlap() {
        assertEquals(listOf(0, 2), findMatches("aAaA", "aa"))
        assertEquals(emptyList<Int>(), findMatches("abc", ""))
    }

    @Test
    fun shiftLines_roundTrips() {
        val text = "a\n  b\n\nc"
        val inShift = shiftLines(text, 0, text.length, outdent = false)
        assertEquals("    a\n      b\n\n    c", inShift.text)
        assertEquals(text, shiftLines(inShift.text, inShift.start, inShift.end, outdent = true).text)
    }

    @Test
    fun shiftLines_skipsLineAfterTrailingNewline_andHandlesEmptyText() {
        assertEquals("    a\nb", shiftLines("a\nb", 0, 2, outdent = false).text)
        assertEquals(SelectionEdit("", 0, 0), shiftLines("", 0, 0, outdent = true))
        assertEquals(SelectionEdit("a", 0, 0), shiftLines("    a", 2, 2, outdent = true))
    }

    @Test
    fun save_neverOverwritesOutsideChangesSilently() {
        assertEquals(SaveDecision.Write, saveDecision("old", "mine", "old", conflicted = false))
        assertEquals(SaveDecision.Reload, saveDecision("theirs", "old", "old", conflicted = false))
        assertEquals(SaveDecision.Conflict, saveDecision("theirs", "mine", "old", conflicted = false))
        assertEquals(SaveDecision.Write, saveDecision("theirs", "mine", "old", conflicted = true))
        assertEquals(SaveDecision.AlreadySaved, saveDecision("mine", "mine", "old", conflicted = false))
        assertEquals(SaveDecision.Write, saveDecision(null, "mine", "old", conflicted = false))
    }

    @Test
    fun codeFences_split_includingUnclosedOnes() {
        assertEquals(
            listOf(ChatSegment("hi", false), ChatSegment("  x", true), ChatSegment("bye", false)),
            splitCodeFences("hi\n```kt\n  x\n```\nbye"),
        )
        assertEquals(listOf(ChatSegment("x", true)), splitCodeFences("```\nx"))
    }

    private fun kinds(path: String, text: String) =
        tokenize(text, SyntaxLanguages.forPath(path)!!).map { it.kind to text.substring(it.start, it.end) }

    @Test
    fun tokenizer_handlesCommentsAndStrings() {
        assertEquals(
            listOf(
                TokenKind.Keyword to "val",
                TokenKind.Text to "\"a // \\\" b\"",
                TokenKind.Comment to "// end",
            ),
            kinds("A.kt", "val x = \"a // \\\" b\" // end"),
        )
        assertEquals(listOf(TokenKind.Comment to "/* open"), kinds("A.kt", "/* open"))
        assertEquals(listOf(TokenKind.Comment to "# note"), kinds("a.py", "x # note"))
        assertEquals(emptyList<Any>(), kinds("a.yml", "a#b"))
        assertNull(SyntaxLanguages.forPath("README.md"))
    }

    @Test
    fun tokenizer_handlesMarkup() {
        assertEquals(
            listOf(TokenKind.Tag to "<a", TokenKind.Text to "\"1\"", TokenKind.Tag to ">", TokenKind.Tag to "</a", TokenKind.Tag to ">"),
            kinds("a.xml", "<a b=\"1\">text's</a>"),
        )
    }

    @Test
    fun tokenizer_survivesAnyPrefix_withOrderedInBoundsTokens() {
        val sample = "<a b='\"\"\" /* `x \\\n # -- 1.2.3 0xF <!-- fun Foo \"un\nterminated \\"
        for (path in listOf("a.kt", "a.js", "a.py", "a.sh", "a.yml", "a.json", "a.css", "a.sql", "a.xml")) {
            for (end in 0..sample.length) {
                val text = sample.substring(0, end)
                var last = 0
                tokenize(text, SyntaxLanguages.forPath(path)!!).forEach {
                    assertTrue("$path/$end $it", it.start >= last && it.end > it.start && it.end <= text.length)
                    last = it.end
                }
            }
        }
    }
}
