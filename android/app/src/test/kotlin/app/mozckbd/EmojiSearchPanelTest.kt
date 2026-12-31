package app.mozckbd

import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmojiSearchPanelTest {
    @Test fun resultTapClosesSearchBeforeInserting() {
        val c = RuntimeEnvironment.getApplication()
        val prefs = Prefs(c)
        val events = mutableListOf<String>()
        val panel = EmojiSearchPanel(c, prefs, { events.add(it) }, { events.add("closed") }, { _, _, _, _ -> })
        panel.open()
        panel.field.ic.commitText("猫", 1)
        val result = panel.findViewWithTag<TextView>("emojiSearchResult")
        val expected = result.text.toString()
        assertTrue(events.isEmpty())

        result.performClick()

        assertEquals(listOf("closed", expected), events)
        assertEquals(expected, prefs.emojiRecent.first())
        assertEquals(View.GONE, panel.visibility)
        assertTrue(panel.field.buf.isEmpty())
    }

    @Test fun enterDoesNothingWithoutResultsAndSelectsCurrentResult() {
        val c = RuntimeEnvironment.getApplication()
        val prefs = Prefs(c).apply { quiet = true }
        val events = mutableListOf<String>()
        val panel = EmojiSearchPanel(c, prefs, { events.add(it) }, { events.add("closed") }, { _, _, _, _ -> })
        panel.open()
        assertFalse(panel.pickFirst())
        panel.field.ic.commitText("Katze", 1)
        val result = panel.findViewWithTag<TextView>("emojiSearchResult").text.toString()

        panel.field.ic.performEditorAction(EditorInfo.IME_ACTION_DONE)

        assertEquals(listOf("closed", result), events)
        assertTrue(prefs.emojiRecent.isEmpty())
    }
}
