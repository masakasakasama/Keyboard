package app.mozckbd

import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FlickDistanceViewTest {
    @Test fun distanceLearningUsesCompletedFingerGesturesAndLeavesGeometryAlone() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = Prefs(context).apply {
            hand = "both"
            flickSensitivity = 5
            flickAdaptive = true
            autoTune = true
            haptic = false
            keyPower = 0
            inputStats = false
        }
        val typed = mutableListOf<String>()
        val keyboard = KeyboardView(context, prefs, object : KeyboardView.Listener {
            override fun onText(s: String, x: Float, y: Float) { typed.add(s) }
            override fun onAction(a: String) {}
        })
        keyboard.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY), 0)
        keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)
        val center = keyboard.center("あ")
        val dp = context.resources.displayMetrics.density
        val pointer = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        fun send(action: Int, dx: Float) {
            val position = MotionEvent.PointerCoords().apply {
                x = center.first + dx * dp
                y = center.second
                pressure = 1f
                size = 1f
            }
            val event = MotionEvent.obtain(
                0L, 0L, action, 1, arrayOf(pointer), arrayOf(position),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            try { keyboard.onTouchEvent(event) } finally { event.recycle() }
        }
        fun gesture(dx: Float, end: Int = MotionEvent.ACTION_UP) {
            send(MotionEvent.ACTION_DOWN, 0f)
            send(MotionEvent.ACTION_MOVE, dx)
            send(end, dx)
        }

        repeat(24) {
            gesture(19f)
            gesture(3f, MotionEvent.ACTION_CANCEL)
        }
        keyboard.confirmTouches()
        gesture(14f)
        assertEquals("あ", typed.last())

        repeat(24) { gesture(3f) }
        keyboard.confirmTouches()
        gesture(14f)
        assertEquals("え", typed.last())
        assertEquals("both", prefs.hand)
        assertEquals(center, keyboard.center("あ"))

        prefs.autoTune = false
        gesture(14f)
        assertEquals("あ", typed.last())
    }
}
