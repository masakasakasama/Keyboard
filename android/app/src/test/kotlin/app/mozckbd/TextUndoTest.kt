package app.mozckbd

import org.junit.Assert.*
import org.junit.Test

class TextUndoTest {
    @Test fun deletionUsesWholeCodePointAndKeepsContext() {
        val u = deletionUndo(SelectedRange(3, 3, "", "a😀", "b"))!!
        assertEquals("😀", u.removed)
        assertEquals(1, u.caret)
        assertEquals("a", u.before)
        assertEquals("b", u.after)
    }
    @Test fun selectedDeletionKeepsOriginalText() {
        val u = deletionUndo(SelectedRange(4, 7, "two", "one ", " three"))!!
        assertEquals("two", u.removed)
        assertEquals(4, u.caret)
        assertEquals("", u.inserted)
        assertNull(deletionUndo(SelectedRange(0, 0, "", "", "x")))
    }
}
