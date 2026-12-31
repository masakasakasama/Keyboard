package app.mozckbd

import android.content.ClipData
import android.content.ClipboardManager
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClipsTest {
    @Test fun expiredHistoryIsDeletedAndCatchUpPreservesCopyTime() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = Prefs(app).apply { mainOnly = false }
        val dir = File(app.filesDir, "clips").apply { mkdirs() }
        val index = File(dir, "index.json")
        val image = File(dir, "iexpired").apply { writeText("saved image bytes") }
        val old = System.currentTimeMillis() - Clips.RETENTION_MILLIS - 60_000
        index.writeText(JSONArray(listOf(
            JSONObject().put("id", "texpired").put("text", "expired text").put("time", old),
            JSONObject().put("id", image.name).put("mime", "image/png").put("time", old)
        )).toString())

        val clips = Clips.get(app)
        assertTrue(clips.items.isEmpty())
        await { !image.exists() }
        assertEquals(0, JSONArray(index.readText()).length())

        val cm = app.getSystemService(ClipboardManager::class.java)
        fun copyWhileKeyboardIsClosed(text: String, time: Long) {
            prefs.clips = false
            try {
                cm.setPrimaryClip(ClipData.newPlainText("", text))
                ReflectionHelpers.setField(cm.primaryClip!!.description, "mTimeStamp", time)
            } finally {
                prefs.clips = true
            }
            clips.catchUp()
        }
        copyWhileKeyboardIsClosed("old copy", old)
        assertEquals("old copy", cm.primaryClip!!.getItemAt(0).text)
        val recent = System.currentTimeMillis() - 60_000L
        copyWhileKeyboardIsClosed("recent copy", recent)
        await { clips.items.any { it.text == "recent copy" } }
        assertEquals(listOf("recent copy"), clips.items.map { it.text })
        assertEquals(recent, clips.items.single().time)
        assertFalse(index.readText().contains("old copy"))
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(10)
        assertTrue(condition())
    }
}
