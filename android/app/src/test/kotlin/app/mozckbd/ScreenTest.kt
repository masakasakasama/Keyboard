package app.mozckbd

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 入力欄を持たせたキーボード。実際のタッチの動きをそのまま送る。 */
class TestService : KbdService() {
    val field by lazy { EditText(this) }
    val conn by lazy { object : BaseInputConnection(field, true) { override fun getEditable() = field.text; override fun sendKeyEvent(e: android.view.KeyEvent) = if (e.action == android.view.KeyEvent.ACTION_DOWN) field.onKeyDown(e.keyCode, e) else field.onKeyUp(e.keyCode, e) } }
    val info = EditorInfo()
    override fun getCurrentInputConnection() = conn
    override fun getCurrentInputEditorInfo() = info
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenTest {
    private lateinit var s: TestService; private lateinit var root: View; private lateinit var kb: KeyboardView
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun all(v: View): List<View> = listOf(v) + if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun lay() { idle(); root.measure(View.MeasureSpec.makeMeasureSpec(1236, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); root.layout(0, 0, 1236, root.measuredHeight); idle() }
    private fun shot(name: String) {
        lay(); val b = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888); root.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun ev(a: Int, x: Float, y: Float) = MotionEvent.obtain(0, 0, a, x, y, 0).also { kb.dispatchTouchEvent(it) }
    private fun tap(id: String, dx: Float = 0f, dy: Float = 0f) { lay(); val (x, y) = kb.center(id); ev(MotionEvent.ACTION_DOWN, x, y); if (dx != 0f || dy != 0f) ev(MotionEvent.ACTION_MOVE, x + dx, y + dy); ev(MotionEvent.ACTION_UP, x + dx, y + dy); idle() }
    private val text get() = s.field.text.toString()
    private fun open(type: Int, first: Boolean = false) { s.info.inputType = type; s.field.inputType = type; s.field.setText(""); s.onStartInputView(s.info, false); idle() }

    @Test fun 画面で打つ() {
        s = Robolectric.buildService(TestService::class.java).create().get()
        root = s.onCreateInputView(); kb = all(root).first { it is KeyboardView } as KeyboardView; Prefs(s).haptic = false
        val end = System.currentTimeMillis() + 60000; while (!Mozc.ready && System.currentTimeMillis() < end) { Thread.sleep(100); idle() }
        assertTrue("エンジンの準備", Mozc.ready)
        val plain = InputType.TYPE_CLASS_TEXT
        open(plain); shot("1_kana")
        // きょうは = か+左, や゛ではなく や+下→小, あ+上, は
        tap("か", dx = -90f); tap("や", dy = 90f); tap("゛"); tap("あ", dy = -90f); tap("は")
        assertEquals("きょうは", text); shot("2_typing")
        tap("space"); println("変換: $text"); assertEquals("今日は", text); shot("3_converted")
        tap("enter"); assertEquals("今日は", text); shot("4_next")
        tap("back"); assertEquals("今日", text)
        // 打っている途中に戻って文字を入れる（◀キーと、文字の中のタップ）
        open(plain); s.field.setText("朝。"); s.field.setSelection(2); tap("あ"); tap("か"); tap("left"); tap("さ"); assertEquals("朝。あさか", text); assertEquals(4, s.field.selectionEnd)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); s.field.setSelection(3); s.onUpdateSelection(4, 4, 3, 3, 2, 5); idle(); tap("た"); assertEquals("朝。あたさか", text); tap("enter"); assertEquals("朝。あたさか", text)
        // 隙間・端を押しても必ず何かが反応する
        for (x in 0..1235 step 7) for (y in 0 until kb.height step 7) kb.hit(x.toFloat(), y.toFloat())
        // 英字・ローマ字・記号
        open(plain); tap("abc"); tap("h"); tap("i"); assertEquals("hi", text.lowercase()); tap("space")
        val e2 = System.currentTimeMillis() + 60000; while (!English.ready && System.currentTimeMillis() < e2) Thread.sleep(100)
        assertTrue("英語の準備", English.ready)
        for (c in "tomor") tap(c.toString()); shot("5_english")
        for (c in "ow") tap(c.toString()); tap("space"); println("英語: $text"); assertEquals("hi tomorrow ", text.lowercase()); shot("5b_next")
        // 押している間の拡大表示と、長押し
        fun hold(id: String, dx: Float, name: String) { lay(); val (x, y) = kb.center(id); ev(MotionEvent.ACTION_DOWN, x, y); shot(name + "_press"); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)); ev(MotionEvent.ACTION_MOVE, x + dx, y); shot(name + "_hold"); ev(MotionEvent.ACTION_UP, x + dx, y); idle() }
        hold("e", 130f, "5c"); println("長押し: $text"); assertTrue(text, text.endsWith("è")); tap("back")
        hold("h", 0f, "5d"); assertTrue(text, text.endsWith("("))
        tap("shift"); tap("shift"); tap("a"); tap("b"); assertTrue(text, text.endsWith("AB")); tap("shift"); tap("c"); assertTrue(text, text.endsWith("ABc")); shot("5e")
        tap("sym"); shot("6_symbol"); tap("1"); tap("abc"); tap("abc")
        Prefs(s).qwertyJa = true; open(plain); for (c in "nihon") tap(c.toString()); assertEquals("にほn", text); tap("space"); assertEquals("日本", text); shot("7_romaji"); tap("enter")
        Prefs(s).qwertyJa = false
        // 片手
        Prefs(s).hand = "right"; open(plain); kb.place(); shot("8_right"); Prefs(s).hand = "both"; kb.place()
        // パスワード欄：候補なし・英字・指の学習なし
        kb.saveTouches(); val before = Prefs(s).sp.all.filterKeys { it.startsWith("touch.") }
        open(plain or InputType.TYPE_TEXT_VARIATION_PASSWORD); for (c in "abc") tap(c.toString()); assertEquals("abc", text); tap("space"); for (c in "teh") tap(c.toString()); tap("space"); assertEquals("abc teh ", text); shot("9_password")
        kb.saveTouches(); assertEquals(before, Prefs(s).sp.all.filterKeys { it.startsWith("touch.") })
        s.onFinishInputView(true)
        // 操作バーの分だけ下を空ける
        root.dispatchApplyWindowInsets(android.view.WindowInsets.Builder().setInsets(android.view.WindowInsets.Type.systemBars(), android.graphics.Insets.of(0, 0, 0, 72)).build()); assertEquals(72, root.paddingBottom)
        // キーボードが動いていない間に頼まれた消去も、次に開いたときに行う
        Prefs(s).wipeMozc = 5; open(plain); assertEquals(5, Prefs(s).wipeDone)
        // 権限
        val p = s.packageManager.getPackageInfo("app.mozckbd", android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions
        println("権限: ${p?.toList()}"); assertTrue(p == null || p.none { "INTERNET" in it })
        RuntimeEnvironment.setQualifiers("+night"); root = s.onCreateInputView(); kb = all(root).first { it is KeyboardView } as KeyboardView; open(plain); shot("10_dark")
        val act = Robolectric.buildActivity(SettingsActivity::class.java).setup().get(); root = act.window.decorView; shot("11_settings")
    }
}
