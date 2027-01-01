package app.mozckbd

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeyboardPunctuationTest {
    @Test fun englishAndGermanPutBothPunctuationKeysLeftOfSpace() {
        val context = RuntimeEnvironment.getApplication()
        val keyboard = KeyboardView(context, Prefs(context).apply { keyPower = 0 }, object : KeyboardView.Listener {
            override fun onText(s: String, x: Float, y: Float) {}
            override fun onAction(a: String) {}
        })
        keyboard.layout = Layout.ENGLISH
        keyboard.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY), 0)
        keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)

        fun alternatives(key: String) = keyboard.center(key).let { (x, y) -> keyboard.hit(x, y).alts }

        for (german in listOf(false, true)) {
            keyboard.german = german
            keyboard.extra = ""
            val space = keyboard.center("space")
            val comma = keyboard.center(",")
            val question = keyboard.center("?")
            assertTrue(comma.first < question.first && question.first < space.first)
            assertEquals(listOf("!", ".", ":"), alternatives("?"))
            assertEquals(listOf("'", ".", "\"", "-"), alternatives(","))
            for (extra in listOf("@", "/")) {
                keyboard.extra = extra
                assertTrue(keyboard.center(extra).first < keyboard.center("space").first)
                assertTrue(keyboard.center("space").first < keyboard.center(".").first)
                assertEquals(listOf("_", "-"), alternatives(extra))
                assertEquals(listOf(".com", ".jp", ","), alternatives("."))
            }
        }
    }
}
