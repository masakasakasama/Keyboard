package app.mozckbd

import org.junit.Assert.*
import org.junit.Test

class EnglishReselectionTest {
    private class SelectionEditor(var range: SelectedRange?) : Editor {
        val replacements = mutableListOf<String>()
        override fun selectedRange() = range
        override fun replaceSelected(snapshot: SelectedRange, replacement: String): Boolean {
            if (snapshot != range) return false
            replacements += replacement
            range = null
            return true
        }
        override fun before(n: Int) = range?.before.orEmpty().takeLast(n)
        override fun commit(text: String) = error("Unexpected ordinary commit: $text")
        override fun compose(text: CharSequence, focus: IntRange?, caret: Int) =
            error("Unexpected composing edit: $text")
    }

    private val range = SelectedRange(4, 12, "whatsapp", "Use ", " now.")

    private fun composer(editor: Editor) = EnglishComposer(editor, object : EnglishComposer.Store {
        override var enWords = ""
        override val enFix = true
        override val contextFix = true
    }, {}, {})

    @Test fun replacesOnlyTheSelectedWordAfterChoosingACandidate() {
        val editor = SelectionEditor(range)
        val composer = composer(editor)
        assertTrue(composer.reselect(range.text))
        assertEquals(-1, composer.strong)
        assertTrue(editor.replacements.isEmpty())
        composer.pick(composer.cands.indexOf("WhatsApp"))
        assertEquals(listOf("WhatsApp"), editor.replacements)
        assertTrue(composer.cands.isEmpty())
    }

    @Test fun rejectsAStaleSelectionAndDiscardsCandidatesOnMove() {
        val editor = SelectionEditor(range)
        val composer = composer(editor)
        assertTrue(composer.reselect(range.text))
        editor.range = range.copy(start = 24, end = 32)
        composer.pick(composer.cands.indexOf("WhatsApp"))
        assertTrue(editor.replacements.isEmpty())

        editor.range = range
        assertTrue(composer.reselect(range.text))
        composer.moved()
        assertTrue(composer.cands.isEmpty())
        composer.pick(0)
        assertTrue(editor.replacements.isEmpty())
    }

    @Test fun rejectsPartialWordsAndProtectedFields() {
        val editor = SelectionEditor(range.copy(before = "use-"))
        val composer = composer(editor)
        assertFalse(composer.reselect(range.text))
        editor.range = range.copy(after = ".com")
        assertFalse(composer.reselect(range.text))
        editor.range = range
        composer.noFix = true
        assertFalse(composer.reselect(range.text))
        composer.noFix = false
        composer.plain = true
        assertFalse(composer.reselect(range.text))
    }

    @Test fun offersCandidatesInQuietAndLightFieldsNextToJapaneseAndWithSpaces() {
        val editor = SelectionEditor(range)
        val composer = composer(editor)
        composer.learn = false; composer.light = true
        assertTrue(composer.reselect(range.text))
        editor.range = range.copy(before = "今日は", after = "です")
        assertTrue(composer.reselect(range.text))
        editor.range = SelectedRange(3, 13, " whatsapp ", "Use", "now.")
        assertTrue(composer.reselect(" whatsapp "))
        composer.pick(composer.cands.indexOf("WhatsApp"))
        assertEquals(listOf(" WhatsApp "), editor.replacements)
    }

    @Test fun promotesOnlyAConfidentExactSingleOmission() {
        val choices = listOf(English.Choice("running", 2.0), English.Choice("runic", 2.0))
        assertEquals("running", preferredEnglishOmission("runing", choices) { if (it == "running") 4.0 else 8.0 })
        assertNull(preferredEnglishOmission("runing", choices) { 4.0 })
        assertNull(preferredEnglishOmission("Runing", choices) { if (it == "running") 4.0 else 8.0 })
        assertNull(preferredEnglishOmission("runng", choices) { if (it == "running") 4.0 else 8.0 })
    }
}
