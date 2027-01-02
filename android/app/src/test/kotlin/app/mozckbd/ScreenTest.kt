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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    val conn by lazy { object : BaseInputConnection(field, true) { override fun getEditable() = field.text; 
        private var kept = 0; private var depth = 0
        override fun beginBatchEdit(): Boolean { if (depth++ == 0) kept = field.selectionEnd; return true }
        override fun endBatchEdit(): Boolean { depth--; return depth > 0 }
        override fun getExtractedText(r: android.view.inputmethod.ExtractedTextRequest?, f: Int) = android.view.inputmethod.ExtractedText().apply { text = field.text; selectionStart = field.selectionStart; selectionEnd = if (oldAnswers && depth > 0) kept else field.selectionEnd }
         override fun sendKeyEvent(e: android.view.KeyEvent) = if (e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT || e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {  // 画面に付いていない EditText は矢印キーで動かないので、代わりに動かす
            if (e.action == android.view.KeyEvent.ACTION_DOWN) field.setSelection((field.selectionEnd + if (e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1).coerceIn(0, field.length())); true } else if (e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP || e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {   // 上下は、本物の入力欄が使うのと同じ計算で動かす
            if (e.action == android.view.KeyEvent.ACTION_DOWN) { val l = android.text.StaticLayout.Builder.obtain(field.text, 0, field.length(), android.text.TextPaint().apply { textSize = 40f }, 900).build()
                if (e.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP) android.text.Selection.moveUp(field.text, l) else android.text.Selection.moveDown(field.text, l) }; true } else if (e.action == android.view.KeyEvent.ACTION_DOWN) field.onKeyDown(e.keyCode, e) else field.onKeyUp(e.keyCode, e); override fun commitContent(i: android.view.inputmethod.InputContentInfo, f: Int, o: android.os.Bundle?): Boolean { sent = i; return true } } }
    val info = EditorInfo()
    var oldAnswers = false
    var sent: android.view.inputmethod.InputContentInfo? = null
    override fun hostConnection() = conn
    override fun hostInfo() = info
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenTest {
    private lateinit var s: TestService; private lateinit var root: View; private lateinit var kb: KeyboardView
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun all(v: View): List<View> = listOf(v) + if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    /** 画面に付いていないので isShown の代わりに、親まで見えているかを見る */
    private fun View.isShown0(): Boolean { var v: View? = this; while (v != null) { if (v.visibility != View.VISIBLE) return false; v = v.parent as? View }; return true }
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
        fun flickUp(id: String) = tap(id, dy = -90f)
        // 確定の取り消しと、空白キーの滑らせ
        val d1 = s.resources.displayMetrics.density
        fun slide(dx: Float, ms: Long = 200) { lay(); val (x, y) = kb.center("space"); ev(MotionEvent.ACTION_DOWN, x, y); MotionEvent.obtain(0, ms, MotionEvent.ACTION_MOVE, x + dx * d1, y, 0).also { kb.dispatchTouchEvent(it) }; idle(); ev(MotionEvent.ACTION_UP, x + dx * d1, y); idle() }
        open(plain); tap("か", dx = -90f); tap("や", dy = 90f); tap("゛"); tap("あ", dy = -90f); tap("は"); tap("space"); tap("enter"); assertEquals("今日は", text); shot("4b_undo")
        all(root).first { it.tag == "undo" }.performClick(); idle(); assertEquals("きょうは", text); shot("4c_undone"); tap("enter"); assertEquals("きょうは", text)
        slide(-17f); assertEquals("きょうは", text); assertEquals(3, s.field.selectionEnd); s.field.setSelection(1); slide(17f); assertEquals(2, s.field.selectionEnd)
        // 打っている途中の文字の中でも動く。書き込み中に古い位置を返す入力欄（Claude アプリなど）でもずれない
        for (old in listOf(false, true)) { s.oldAnswers = old
            open(plain); s.field.setText("朝。"); s.field.setSelection(2); tap("あ"); tap("か"); tap("さ"); slide(-17f); assertEquals("左へ1つ $old", 4, s.field.selectionEnd); slide(-17f); assertEquals(3, s.field.selectionEnd); tap("slideR"); assertEquals(4, s.field.selectionEnd)
            slide(-17f); assertEquals(3, s.field.selectionEnd); tap("た"); assertEquals("朝。あたかさ", text); assertEquals(4, s.field.selectionEnd); tap("back"); assertEquals("朝。あかさ", text); assertEquals(3, s.field.selectionEnd); tap("slideR"); tap("slideR"); assertEquals(5, s.field.selectionEnd); tap("enter"); assertEquals("朝。あかさ", text) }
        s.oldAnswers = false
        open(plain); shot("1b_settings"); assertEquals("設定", all(root).first { it.tag == "settings" }.contentDescription); all(root).first { it.tag == "emojiTop" }.performClick(); idle(); (all(root).first { it is EmojiPanel } as EmojiPanel).let { assertEquals(View.VISIBLE, it.visibility); it.close() }
        // 打っている途中に戻って文字を入れる（◀キーと、文字の中のタップ）
        open(plain); s.field.setText("朝。"); s.field.setSelection(2); tap("あ"); tap("か"); slide(-17f); tap("さ"); assertEquals("朝。あさか", text); assertEquals(4, s.field.selectionEnd)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); s.field.setSelection(3); s.onUpdateSelection(4, 4, 3, 3, 2, 5); idle(); tap("た"); assertEquals("朝。あたさか", text); tap("enter"); assertEquals("朝。あたさか", text)
        // 隙間・端を押しても必ず何かが反応する
        for (x in 0..1235 step 7) for (y in 0 until kb.height step 7) kb.hit(x.toFloat(), y.toFloat())
        // 英字・ローマ字・記号
        open(plain); tap("abc"); open(plain); assertEquals("英語で終えたら英語で始まる", Layout.ENGLISH, kb.layout); tap("h"); tap("i"); assertEquals("hi", text.lowercase()); tap("space")
        val e2 = System.currentTimeMillis() + 60000; while (!English.ready && System.currentTimeMillis() < e2) Thread.sleep(100)
        assertTrue("英語の準備", English.ready)
        for (c in "tomor") tap(c.toString()); shot("5_english")
        for (c in "ow") tap(c.toString()); tap("space"); println("英語: $text"); assertEquals("hi tomorrow ", text.lowercase()); shot("5b_next")
        // 押している間の拡大表示と、長押し
        fun hold(id: String, dx: Float, name: String) { lay(); val (x, y) = kb.center(id); ev(MotionEvent.ACTION_DOWN, x, y); shot(name + "_press"); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)); ev(MotionEvent.ACTION_MOVE, x + dx, y); shot(name + "_hold"); ev(MotionEvent.ACTION_UP, x + dx, y); idle() }
        hold("e", 130f, "5c"); println("長押し: $text"); assertTrue(text, text.endsWith("è")); tap("back")
        hold("h", 0f, "5d"); assertTrue(text, text.endsWith("("))
        tap("shift"); tap("shift"); tap("a"); tap("b"); assertTrue(text, text.endsWith("AB")); tap("shift"); tap("c"); assertTrue(text, text.endsWith("ABc")); shot("5e")
        // 予測変換の強さ
        for (p in listOf(0, 2, 5, 10)) {
            Prefs(s).ahead = p; Prefs(s).english = false; open(plain); if (kb.layout == Layout.ENGLISH) tap("abc")
            fun words() = all(root).filterIsInstance<android.widget.TextView>().filter { it.isShown0() }.map { it.text.toString() }
            if (p == 5) { assertTrue("何も書いていない欄では出さない", words().none { it.length > 2 && it.any { c -> c in 'ぁ'..'ゖ' } && it != "あいう" }); shot("19_start"); all(root).first { it.tag == "tools" }.performClick(); idle(); assertTrue("左右の選択が出る", "左手" in words()); all(root).first { it.tag == "tools" }.performClick(); idle() }
            tap("か", dx = -90f); tap("や", dy = 90f); tap("゛"); tap("あ", dy = -90f); if (p == 5) shot("19_typing"); tap("は"); tap("space"); tap("enter"); assertEquals("今日は", text); println("強さ$p " + words().take(12)); shot("19_ahead$p")
            if (p == 0) assertTrue("続きを出さない", words().none { it == "は" || it == "朝から" }) else { val b = all(root).first { it is CandidateBar }
                fun next() = all(b).filterIsInstance<android.widget.TextView>().firstOrNull { it.isShown0() && it.text.length > 1 && it.text.all { c -> c in 'ぁ'..'ゖ' || c in '一'..'鿿' } }
                repeat(100) { if (next() == null) { Thread.sleep(20); idle() } }
                val w = checkNotNull(next()) { "先読み候補が届かない" }; val t = w.text.toString(); assertTrue("長い文は出さない $t", t.length <= 8); w.performClick(); idle(); assertEquals("今日は$t", text)
                s.onStartInputView(s.info, false); idle(); println("開き直し " + words().take(8)) }
        }
        // 文が終わった後も、続きが見つからない言葉の後も、候補とアイコンを残す
        Prefs(s).ahead = 10; open(plain); tap("た"); tap("な"); tap("、", dy = -90f); tap("enter"); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); shot("20_after")
        assertTrue("文の後は関係のない言葉を出さない", (all(root).first { it is CandidateBar } as CandidateBar).let { b -> all(b).filterIsInstance<android.widget.TextView>().none { it.isShown0() && it.text in listOf("お疲れ様です", "了解です", "今日は") } }); for (t in listOf("clip", "quiet", "tools")) assertEquals(View.VISIBLE, all(root).first { it.tag == t }.visibility)
        // 確定済みの文字を選び直すと、変換候補が出て、選ぶと入れ替わる
        run {
            fun wait() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
            fun shown() = all((all(root).first { it is CandidateBar })).filterIsInstance<android.widget.TextView>().filter { it.isShown0() }
            fun select(t: String, a: Int, b: Int) { s.field.setText(t); s.field.setSelection(t.length); wait(); s.field.setSelection(a, b); s.onUpdateSelection(t.length, t.length, a, b, -1, -1); wait() }
            open(plain); select("明日かってにおくんなよ", 2, 11); shot("20_again"); assertEquals("選んだだけでは書き換えない", "明日かってにおくんなよ", text)
            val v = shown().firstOrNull { it.text == "勝手に送んなよ" }; assertTrue("選び直しの候補", v != null); v!!.performClick(); idle(); assertEquals("明日勝手に送んなよ", text)
            select("それはかえる", 3, 6); tap("space"); shot("20_again2"); assertTrue(text, text.startsWith("それは") && text != "それはかえる"); tap("enter"); assertTrue(text, text.startsWith("それは"))
            select("それはかえる", 3, 6); tap("あ"); tap("enter"); assertEquals("それはあ", text)
            open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD); select("かえる", 0, 3); assertTrue("パスワード欄では出さない", shown().none { it.text == "帰る" })
        }
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        // 送信した後の2文目も大文字で始まる（文頭の指定が無い欄でも、欄の作り直しが無くても）
        run { val m = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; open(m); if (kb.layout != Layout.ENGLISH) tap("abc"); assertEquals("1文目", 1, kb.shift); tap("h"); tap("i"); tap("space"); assertEquals("Hi ", text); assertEquals(0, kb.shift)
            s.field.setText(""); s.onUpdateSelection(3, 3, 0, 0, -1, -1); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); assertEquals("送信の後", 1, kb.shift); tap("o"); tap("k"); assertEquals("Ok", text); tap("abc") }
        // 即座に2通目を打っても、前の単語は持ち越さず、文頭は大文字。
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        for (c in "hello") tap(c.toString())
        s.field.setText("") // ホスト側の送信、選択通知も待たない
        tap("a"); assertEquals("送信直後", "A", text)
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        for (c in "hello") tap(c.toString())
        tap("space"); tap("back")
        assertTrue("削除後の候補復元", all(root).any { it is android.widget.TextView && it.text.toString().contains("hello", true) })
        tap("s"); tap("space"); assertEquals("Hellos ", text)
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        s.field.setText("Hello world today"); s.field.setSelection(11)
        tap("back")
        assertEquals("Hello worl today", text)
        val world = all(root).first { it is android.widget.TextView && it.text.toString().equals("world", true) }
        world.performClick(); idle(); assertEquals("途中の候補で後ろの文章を壊さない", "Hello world today", text)
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        s.field.setText("Hello world today"); s.field.setSelection(11)
        tap("back"); assertEquals("Hello worl today", text)
        checkNotNull(all(root).firstOrNull { it.tag == "undo" }) { "削除後に予測と取消を同時に表示する" }.performClick(); idle()
        assertEquals("削除の取消で後続を保つ", "Hello world today", text)
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        s.field.setText("one two three"); s.field.setSelection(4, 7)
        tap("back"); assertEquals("one  three", text)
        checkNotNull(all(root).firstOrNull { it.tag == "undo" }) { "選択削除後に取消を表示する" }.performClick(); idle()
        assertEquals("選択削除を取り消す", "one two three", text)
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        s.field.setText("Use whatsapp now"); s.field.setSelection(4, 12)
        s.onUpdateSelection(16, 16, 4, 12, -1, -1)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        assertEquals("英単語の選択だけでは書き換えない", "Use whatsapp now", text)
        val selectedWordCandidate = checkNotNull(all(root).filterIsInstance<android.widget.TextView>().firstOrNull { it.isShown0() && it.text.toString() == "WhatsApp" }) { "確定済み英単語の候補がない" }
        selectedWordCandidate.performClick(); idle(); assertEquals("選択範囲のみ入れ替える", "Use WhatsApp now", text)
        fun offered(all0: String, a: Int, b: Int): List<String> { s.field.setText(all0); s.field.setSelection(a, b); s.onUpdateSelection(all0.length, all0.length, a, b, -1, -1); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(800)); lay(); return all(root).filterIsInstance<android.widget.TextView>().filter { it.isShown0() }.map { it.text.toString() } }
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        assertTrue("欄の全部を選んでも出す", "WhatsApp" in offered("whatsapp", 0, 8)); shot("49_reselect")
        assertTrue("日本語とくっついた語", "WhatsApp" in offered("今日はwhatsappです", 3, 11))
        Prefs(s).quiet = true; open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        assertTrue("シークレット中も出す", "WhatsApp" in offered("Use whatsapp now", 4, 12)); Prefs(s).quiet = false; open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        checkNotNull(all(root).firstOrNull { it.tag == "undo" }) { "再選択の取消がない" }.performClick(); idle()
        assertEquals("再選択の取消", "Use whatsapp now", text)
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        for (c in "yes cuz i'd like to ") {
            if (c == ' ') tap("space") else if (c == '\'') { tap("sym"); tap("'") } else tap(c.toString())
        }
        assertEquals("口語を壊さない", "Yes cuz I'd like to ", text)
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        kb.saveTouches()
        val beforeStats = Prefs(s).counters("both.english")
        for (c in "i will meat you ") {
            if (c == ' ') tap("space") else tap(c.toString())
        }
        assertEquals("後続語から再変換", "I will meet you ", text)
        assertTrue("修正表示", all(root).any { it is android.widget.TextView && it.text.toString().contains("meat → meet") })
        all(root).first { it.tag == "undo" }.performClick(); idle()
        assertEquals("I will meat you ", text)
        kb.saveTouches()
        val afterStats = Prefs(s).counters("both.english")
        assertEquals(beforeStats.contextFixes + 1, afterStats.contextFixes)
        assertEquals(beforeStats.contextUndo + 1, afterStats.contextUndo)
        assertTrue(afterStats.keys > beforeStats.keys)

        // アプリの送信ボタンで欄が空になったら、打ちかけの語を書き戻さない（欄の作り直しがある場合と、ない場合）
        for (again in listOf(true, false)) for (en in listOf(true, false)) {
            open(plain); if ((kb.layout == Layout.ENGLISH) != en) tap("abc")
            for (c in if (en) listOf("h", "e", "l") else listOf("あ", "か")) tap(c)
            s.field.setText(""); if (again) s.onStartInputView(s.info, true); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); assertEquals("", text)
            tap(if (en) "a" else "さ"); assertEquals("送信の後 $again $en", if (en) "a" else "さ", text.lowercase()); tap("enter")
        }
        open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
        tap("sym"); shot("6_symbol"); tap("'"); assertEquals("' の後は文字に戻る", Layout.ENGLISH, kb.layout); for (x in "dont") tap(x.toString()); tap("sym"); tap("?"); assertTrue("123 を押しても直る $text", text.endsWith("on't?")); shot("5f"); tap("abc"); for (x in "cant") tap(x.toString()); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); assertTrue("送信ボタンの前に直る $text", text.endsWith("an't")); tap("enter"); assertTrue("改行で直る", text.endsWith("an't\n")); tap("sym"); tap("1"); tap("space"); assertEquals(Layout.ENGLISH, kb.layout); tap("sym"); tap("1"); tap("["); assertTrue(text, text.endsWith("1[")); tap("more"); shot("6_symbol2"); tap("more"); tap("-")
        // 絵文字
        all(root).first { it.tag == "emojiTop" }.performClick(); idle(); val eg = all(root).first { it is EmojiPanel } as EmojiPanel; assertEquals(View.VISIBLE, eg.visibility); shot("17_emoji"); eg.grid.performItemClick(eg.grid.getChildAt(0), 0, 0); assertTrue(text.endsWith("😀")); eg.close(); assertEquals(listOf("😀"), Prefs(s).emojiRecent)
        // 横幅をせばめる
        Prefs(s).wide = 70; kb.place(); shot("18_narrow"); Prefs(s).wide = 100; kb.place()
        tap("abc"); tap("abc")
        // 日本語から開いた記号は全角。数字の後の「：」だけは時刻なので半角
        flickUp("abc"); assertEquals(Layout.NUMBER, kb.layout); shot("6_number"); tap("7", dy = 90f); tap("1"); tap("2"); assertTrue(text, text.endsWith("12")); tap("7", dx = -90f); assertTrue(text, text.endsWith("「")); tap("1"); tap("7", dx = 90f); assertTrue(text, text.endsWith("1:")); tap("0", dy = 90f); assertTrue(text, text.endsWith("0"))
        tap("flat"); assertEquals(Layout.SYMBOL, kb.layout); shot("6_flat"); tap("8"); assertTrue(text, text.endsWith("8")); tap("more"); tap("more"); tap("abc"); assertEquals(Layout.KANA, kb.layout)
        flickUp("abc"); assertEquals("最後に使ったほうで開く", Layout.SYMBOL, kb.layout); tap("pad"); assertEquals(Layout.NUMBER, kb.layout); tap("abc"); assertEquals(Layout.KANA, kb.layout)
        // 回転キーの位置から、最後に使った横並びに関係なく数字テンキーを直接開く。
        open(plain); shot("1c_idle"); Prefs(s).flatNum = true
        tap("あ", dy = -90f); tap("pad"); assertEquals(Layout.NUMBER, kb.layout)
        assertEquals("未確定のかなを消さない", "う", text)
        assertTrue(kb.center("1").first < kb.center("2").first && kb.center("2").first < kb.center("3").first)
        assertTrue(kb.center("1").second < kb.center("4").second && kb.center("4").second < kb.center("7").second)
        tap("1"); tap("2"); assertEquals("う12", text); tap("abc"); assertEquals(Layout.KANA, kb.layout)
        // 同じ10dpの移動は低感度ではタップ、高感度では右フリックになる。中央値は既存と同じ。
        for ((sensitivity, want) in listOf(1 to "あ", 5 to "あ", 10 to "え")) {
            Prefs(s).flickSensitivity = sensitivity; open(plain)
            tap("あ", dx = 10 * s.resources.displayMetrics.density)
            assertEquals("フリック感度$sensitivity", want, text)
        }
        Prefs(s).flickSensitivity = 5
        // Mozc の変換中は内部の読みが半角になる。取り消しや途中編集でも全角の？を維持する。
        open(plain)
        tap("あ", dx = -90f); tap("あ", dx = -90f); tap("、", dy = -90f)
        assertEquals("いい？", text); tap("space"); tap("back")
        assertEquals("変換を取り消しても全角", "いい？", text)
        tap("、", dy = -90f); tap("た"); tap("enter")
        assertEquals("続けて打って確定しても全角", "いい？？た", text)
        // 確定で漢字にする。カーソルが途中なら、後ろは消さずに残す
        fun kana(w: String) = w.forEach { ch -> val rows = listOf("あ" to "あいうえお", "か" to "かきくけこ", "さ" to "さしすせそ", "た" to "たちつてと", "な" to "なにぬねの", "は" to "はひふへほ", "ま" to "まみむめも", "ら" to "らりるれろ"); val (id, r) = rows.first { ch in it.second }
            when (r.indexOf(ch)) { 0 -> tap(id); 1 -> tap(id, dx = -90f); 2 -> tap(id, dy = -90f); 3 -> tap(id, dx = 90f); else -> tap(id, dy = 90f) } }
        for (old in listOf(false, true)) { s.oldAnswers = old
            open(plain); kana("おつかれさまてす"); tap("enter"); println("確定: $text"); assertTrue(text, text.startsWith("お疲れ")); assertTrue(text, !text.contains("\n"))
            open(plain); s.field.setText("朝。"); s.field.setSelection(2); kana("あたらしいさかな"); repeat(3) { slide(-17f) }; if (!old) shot("21_middle"); tap("enter"); assertEquals("前だけ確定 $old", "朝。新しいさかな", text); assertEquals(5, s.field.selectionEnd)
            tap("た"); assertEquals("朝。新しいたさかな", text); assertEquals(6, s.field.selectionEnd); tap("back"); tap("back"); assertEquals("朝。新しいさかな", text); repeat(3) { slide(17f) }; tap("enter"); assertEquals("朝。新しいさかな", text) }
        s.oldAnswers = false
        // 言語の切り替えは、どの配列でも左下の同じ場所。打ちかけの文字は消さない
        open(plain); val spot = kb.width / 20f
        fun corner() { lay(); val y = kb.height * 7 / 8f; ev(MotionEvent.ACTION_DOWN, spot, y); ev(MotionEvent.ACTION_UP, spot, y); idle() }
        for (ro in listOf(false, true)) { Prefs(s).qwertyJa = ro; open(plain); val ja = if (ro) Layout.ROMAJI else Layout.KANA; assertEquals(ja, kb.layout)
            val back = if (ro) null else kb.center("pad"); if (!ro) kana("あか"); corner(); assertEquals(Layout.ENGLISH, kb.layout); if (!ro) assertEquals("あか", text); tap("sym"); assertEquals("return", kb.enterLabel); corner(); assertEquals("記号からも、左下は言語の切り替え", ja, kb.layout); corner(); assertEquals(Layout.ENGLISH, kb.layout); tap("sym"); tap("abc"); assertEquals("記号からは英語に戻る", Layout.ENGLISH, kb.layout); tap("h"); tap("i"); corner(); assertEquals(ja, kb.layout); assertTrue(text, text.lowercase().endsWith("hi")); tap(if (ro) "sym" else "pad"); if (!ro) assertEquals("同じ場所で戻る", back, kb.center("abc")); tap("abc"); assertEquals("数字からは日本語に戻る", ja, kb.layout) }
        Prefs(s).qwertyJa = false; open(plain)
        // 電卓：答えを文章に入れる
        fun press(t: String) { lay(); all(root).first { it.tag == t && it.isShown0() }.performClick(); idle() }
        fun texts() = all(root).filter { it.isShown0() }.filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        open(plain); kana("あ"); press("calc"); assertEquals("あ", text); for (k in "1 2 0 0 × 3".split(' ')) press("calc$k"); shot("22_calc"); assertTrue(texts().toString(), "3,600" in texts() && "1,200×3" in texts()); press("calc入力"); assertEquals("あ3,600", text); assertTrue(texts().none { it == "入力" })
        // 言葉に合う絵文字
        open(plain); kana("ありか"); tap("゛"); kana("とう"); assertEquals("ありがとう", text); shot("23_emoji"); assertTrue(texts().toString(), "🙏" in texts())
        fun again(l: Int): Int { Prefs(s).emojiLevel = l; tap("back"); kana("う"); shot("23_emoji$l"); return texts().count(EmojiWords::isEmoji) }
        val n = (0..3).map(::again); println("絵文字の段階ごとの数 $n"); assertEquals(0, n[0]); assertEquals(1, n[1]); assertTrue(n.toString(), n[2] > n[1] && n[3] >= n[2]); Prefs(s).emojiLevel = 2
        // ここからは項目ごとに試し、1つ失敗しても残りを試す
        fun until(w: String) { val t = System.currentTimeMillis() + 15000; while (texts().none { w in it } && System.currentTimeMillis() < t) { Thread.sleep(50); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) }; assertTrue(texts().toString(), texts().any { w in it }) }
        val bad = ArrayList<Throwable>()
        fun part(name: String, f: () -> Unit) { Prefs(s).qwertyJa = false; Prefs(s).english = false; try { f(); println("項目 OK: $name") } catch (t: Throwable) { println("項目 NG: $name $t " + t.stackTrace.firstOrNull { "ScreenTest" in it.toString() }); shot("ng_" + bad.size); bad += t; try { open(plain) } catch (_: Throwable) {} } }
        // 辞書：欄に打った文字は、アプリには入らない
        part("辞書") {
        open(plain); s.field.setText("朝。"); s.field.setSelection(2); press("look"); kana("たへ"); tap("゛"); kana("る"); assertEquals("朝。", text)
        until("to eat"); shot("24_dict"); tap("back"); tap("back"); tap("back"); assertEquals("朝。", text); kana("いぬ"); until("dog"); press("lookPut"); assertEquals("朝。dog", text); assertTrue(all(root).none { it is LookPanel && it.visibility == View.VISIBLE })
        press("look"); tap("abc"); for (c in "meet") tap(c.toString()); until("出会う"); shot("24_dict_en"); assertEquals("朝。dog", text); press("lookClose"); assertEquals("朝。dog", text); tap("a"); assertEquals("閉じた後はアプリに入る", "朝。doga", text.lowercase()); tap("abc")
        }
        // 翻訳：追加アプリが無いときは案内し、あるときは訳を文章に入れる（相手は偽物。訳の中身は翻訳アプリ側で確かめる）
        val picked = ArrayList<Int>()
        part("翻訳") {
        fun pack(p: String) = shadowOf(s.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = p; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = p } })
        Translator.offer = false; open(plain); assertTrue(all(root).none { it.tag == "translate" && it.isShown0() }); Translator.offer = true
        open(plain); s.field.setText("朝。"); s.field.setSelection(2); press("translate"); kana("いぬ"); until("翻訳を追加する"); shot("25_translate_missing"); press("lookClose")
        shadowOf(s.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = Translator.UPDATER; longVersionCode = 2; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = Translator.UPDATER } })
        press("translate"); kana("いぬ"); until("先に更新アプリを"); shot("25_translate_old"); while (shadowOf(s).nextStartedActivity != null) {}; press("trNew"); assertEquals("ブラウザで新しい更新アプリを取る", Translator.UPDATER_APK, shadowOf(s).nextStartedActivity.dataString); if (all(root).any { it.tag == "lookClose" && it.isShown0() }) press("lookClose")
        pack(Translator.PKG); val asked = ArrayList<String>(); var fail = false
        val fake = android.os.Messenger(android.os.Handler(Looper.getMainLooper()) { m -> val d = m.data; val to = m.replyTo; asked += d.getString("to") + ":" + d.getString("text")
            to.send(android.os.Message.obtain(null, 1, m.arg1, 0).apply { data = android.os.Bundle().apply { putString("wait", "1") } })
            to.send(android.os.Message.obtain(null, 1, m.arg1, 0).apply { data = android.os.Bundle().apply { if (fail) putString("error", "x") else putString("text", if (d.getString("to") == "en") "A dog is here." else "犬がいます。") } }); true })
        val sa = shadowOf(org.robolectric.RuntimeEnvironment.getApplication()); sa.setComponentNameAndServiceForBindService(android.content.ComponentName(Translator.PKG, Translator.PKG + ".TranslateService"), fake.binder)
        press("translate"); kana("いぬ"); until("A dog is here."); assertEquals("朝。", text); assertTrue(asked.toString(), asked.last() == "en:いぬ"); shot("26_translate"); press("trPut"); assertEquals("朝。A dog is here.", text)
        press("translate"); tap("abc"); for (c in "dog") tap(c.toString()); until("犬がいます。"); assertTrue(asked.toString(), asked.last().startsWith("ja:")); press("tabLook"); until("犬"); assertFalse(texts().any { it == "犬がいます。" }); press("tabTranslate"); until("犬がいます。"); fail = true; tap("s"); until("訳せませんでした"); fail = false; press("trAgain"); until("犬がいます。"); shot("26_translate_en"); press("lookClose"); tap("abc"); assertEquals("朝。A dog is here.", text)
        s.field.setSelection(2, s.field.length()); press("translate"); until("犬がいます。"); assertEquals("選んだ文を訳す", "ja:A dog is here.", asked.last()); press("trPut"); assertEquals("選んだ文と入れ替わる", "朝。犬がいます。", text)
        }
        // 登録した単語
        part("登録した単語") {
        Prefs(s).words = listOf("めあど" to "taro@example.com"); open(plain); kana("めあ"); tap("た", dy = 90f); tap("゛"); assertEquals("めあど", text); assertTrue(texts().toString(), "taro@example.com" in texts()); Prefs(s).words = emptyList(); open(plain)
        }
        // 記号の画面に切り替えても、地球・絵文字・空白の位置は動かない。英語にしたら日本語の候補を残さない
        part("記号の画面に切り替えても、地球・絵文字・空白の位") {
        for (en in listOf(true, false)) { Prefs(s).qwertyJa = true; Prefs(s).english = en; open(plain); val at = listOf("abc", "sym", "enter").map { kb.center(it) }
            tap("sym"); lay(); assertEquals(at, listOf("lang", "abc", "enter").map { kb.center(it) }); shot("27_symbol_$en"); tap("abc"); assertEquals(if (en) Layout.ENGLISH else Layout.ROMAJI, kb.layout); tap("sym"); tap("lang"); assertEquals(if (en) Layout.ROMAJI else Layout.ENGLISH, kb.layout) }
        Prefs(s).qwertyJa = false; Prefs(s).english = false; open(plain); kana("かき"); tap("enter"); assertTrue(texts().toString(), "ました" in texts()); tap("abc"); assertEquals(Layout.ENGLISH, kb.layout); assertTrue(texts().toString(), "ました" !in texts()); assertEquals("space", kb.spaceLabel); assertEquals("return", kb.enterLabel); tap("abc")
        }
        // 英語の候補を選んだ後、123 から ? を打っても空白を残さない
        part("英語の候補を選んだ後、123 から ? を打って") {
        open(plain); tap("abc"); for (c in "hello") tap(c.toString()); tap("space"); tap("sym"); tap("?"); assertEquals("hello?", text.lowercase()); tap("abc"); tap("abc"); Prefs(s).english = false
        }
        // ^_^：顔文字
        part("^_^") {
        open(plain); tap("゛"); shot("1d_faces"); all(root).first { it is android.widget.TextView && it.text == "(^^)" }.performClick(); idle(); assertEquals("(^^)", text)
        Prefs(s).qwertyJa = true; open(plain); tap("sym"); shot("6_symbol_ja"); tap("？"); assertEquals("？", text); tap("more"); shot("6_symbol2_ja"); tap("『"); assertEquals("？『", text); tap("abc"); assertEquals(Layout.ROMAJI, kb.layout)
        open(plain); for (c in "nihon") tap(c.toString()); assertEquals("にほn", text); tap("space"); assertEquals("日本", text); shot("7_romaji"); tap("enter")
        Prefs(s).qwertyJa = false
        }
        // 自動入力の候補：パスワード欄でも出し、普通の欄では打ち始めたら引っこめる（候補の部品は偽物。本物は端末の自動入力が描く）
        part("自動入力") {
            val x = s.resources.getXml(R.xml.method); while (x.next() != org.xmlpull.v1.XmlPullParser.START_TAG) {}; assertTrue("対応の印", x.getAttributeBooleanValue("http://schemas.android.com/apk/res/android", "supportsInlineSuggestions", false))
            val q = s.onCreateInlineSuggestionsRequest(android.os.Bundle()); assertEquals(6, q.maxSuggestionCount); val st = q.inlinePresentationSpecs[0].style; assertTrue(st.toString(), androidx.autofill.inline.UiVersions.getVersions(st).contains(androidx.autofill.inline.UiVersions.INLINE_UI_VERSION_1))
            val bar = all(root).first { it is CandidateBar } as CandidateBar; val h0 = root.also { lay() }.measuredHeight
            fun chip(t: String) = android.widget.TextView(s).apply { text = t; textSize = 15f; setPadding(36, 0, 36, 0); gravity = android.view.Gravity.CENTER; height = 108; background = s.getDrawable(R.drawable.chip) }
            fun on() = all(root).first { it.tag == "autofill" }.isShown0()
            open(plain or InputType.TYPE_TEXT_VARIATION_PASSWORD); assertFalse(on()); bar.chips = listOf(chip("taro@example.com"), chip("パスワード")); assertTrue(on()); shot("28_autofill"); assertEquals("高さは変えない", h0, root.measuredHeight)
            open(plain); assertTrue(on()); kana("あ"); assertFalse(on()); assertTrue("あ" in texts()); tap("back"); assertTrue(on()); press("look"); assertFalse(on()); press("lookClose"); assertTrue(on()); s.onStartInput(s.info, false); assertFalse(on()); open(plain)
        }
        part("数字の段と候補欄") {
            Prefs(s).english = false; Prefs(s).qwertyJa = false; open(plain); lay(); val tall = root.measuredHeight; shot("32_num_kana"); tap("1"); tap("0"); assertEquals("10", text); kana("し"); tap("゛"); println("10じ: " + texts().take(12)); tap("back"); tap("back"); tap("back")
            kana("たい"); tap("back"); tap("back"); for (l in listOf("abc", "sym", "abc")) { tap(l); lay(); assertEquals("高さは同じ", tall, root.measuredHeight) }; tap("5"); assertTrue(text, text.endsWith("5")); shot("32_num_english"); tap("sym"); shot("32_num_symbol")
            tap("abc"); tap("abc"); Prefs(s).numRow = false; open(plain); lay(); assertTrue(root.measuredHeight < tall); shot("32_num_off"); Prefs(s).numRow = true; open(plain); lay(); assertEquals(tall, root.measuredHeight)
            // 同じ候補なら、送った位置を保つ。押している間は並びを変えず、見えていた字が入る
            val b = CandidateBar(s, { picked += it }, {}, {}, {}, {}, {}, {}, {}); org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get().setContentView(b, android.view.ViewGroup.LayoutParams(1236, -2)); idle(); fun lb() { b.measure(View.MeasureSpec.makeMeasureSpec(1236, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); b.layout(0, 0, b.measuredWidth, b.measuredHeight); idle() }
            fun cells() = all(b).filterIsInstance<android.widget.TextView>().filter { it.isShown0() && it.text.startsWith("候補") }
            val long = (1..20).map { "候補の言葉$it" }; b.show(long, "-", false); lb(); val sc = cells()[0].parent.parent as android.widget.HorizontalScrollView; sc.scrollTo(300, 0); b.show(long.toList(), "-", false); assertEquals("送った位置を保つ", 300, sc.scrollX)
            b.show(long.reversed(), "-", false); assertEquals("変わったら先頭", 0, sc.scrollX); lb(); b.show(listOf("候補A", "候補B"), "-", false); lb(); assertEquals(2, cells().size); val mark = { all(b).filterIsInstance<android.widget.TextView>().first { it.text == "▾" }.visibility }; lb(); assertEquals("入りきるなら印を出さない", View.INVISIBLE, mark()); b.lines = 2; b.show(long.take(6), "-", false); lb(); lb(); assertEquals("2段に入りきる", if (cells().maxOf { it.right } <= sc.width) View.INVISIBLE else View.VISIBLE, mark()); b.show(long, "-", false); lb(); lb(); assertEquals(View.VISIBLE, mark()); b.lines = 1; b.show(listOf("候補A", "候補B"), "-", false); lb()
            val y = b.height - 20f; fun be(a: Int) = MotionEvent.obtain(0, 0, a, 20f, y, 0).let { b.dispatchTouchEvent(it) }
            be(MotionEvent.ACTION_DOWN); b.show(listOf("候補C", "候補A"), "-", false); assertEquals("押している間は変えない", "候補A", cells()[0].text.toString()); be(MotionEvent.ACTION_UP); idle(); assertEquals("見えていた字が入る", listOf(1), picked); assertEquals("候補C", cells()[0].text.toString())
        }
        part("途中に戻って打つ英語") {
            Prefs(s).english = true
            for (way in listOf("空白", "候補")) {
                open(plain); if (kb.layout != Layout.ENGLISH) tap("abc")
                // 空白の前に戻って空白から打つ／空白が2つある間で打って候補を選ぶ。カーソルが動いたことは、実機と同じように知らせる
                val at = if (way == "空白") 6 else 7; s.field.setText(if (way == "空白") "I like today" else "I like  today"); s.field.setSelection(at)
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600)); s.onUpdateSelection(0, 0, at, at, -1, -1); idle()
                assertEquals("途中は小文字 $way", 0, kb.shift)
                if (way == "空白") tap("space"); tap("i"); tap("t")
                if (way == "空白") tap("space") else { val l = all(all(root).first { it is CandidateBar }).filterIsInstance<android.widget.TextView>(); (l.firstOrNull { it.text.toString() == "“it”" } ?: throw AssertionError("候補 " + l.map { it.text })).performClick() }; idle()
                assertEquals("空白は1つ $way", "I like it today", text); assertEquals(10, s.field.selectionEnd)
            }
            Prefs(s).english = false
        }
        part("英語の後の日本語") {
            fun eng(w: String) { Prefs(s).english = true; open(plain); if (kb.layout != Layout.ENGLISH) tap("abc"); for (x in w) tap(if (x == ' ') "space" else x.toString()) }
            Prefs(s).qwertyJa = false; eng("hello "); val h = text; assertTrue(h, h.endsWith(" ")); tap("abc"); kana("は"); assertEquals("空白を詰める", h.trimEnd() + "は", text); tap("enter")
            eng("hello "); tap("abc"); tap("、"); tap("enter"); assertEquals("記号でも", h.trimEnd() + "、", text)
            eng("hello "); tap("abc"); tap("space"); kana("は"); assertEquals("自分で打った空白は残す", h.trimEnd() + "は", text.replace(Regex("[ 　]"), "")); assertTrue("空白がある $text", text.length > h.trimEnd().length + 1); tap("enter")
            eng("hello "); tap("abc"); tap("5"); assertEquals("数字の前は残す", h + "5", text)
            eng("hello "); tap("abc"); tap("abc"); tap("b"); assertTrue("英語に戻ったら残す $text", text.lowercase() == "hello b")
        }
        part("ドイツ語と言語の一覧") {
            fun long(id: String, n: Int, slide: Boolean) { lay(); val (x, y) = kb.center(id); ev(MotionEvent.ACTION_DOWN, x, y); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(450)); assertTrue("一覧が開く", kb.menuOpen)
                if (n < 0) { ev(MotionEvent.ACTION_UP, x, y); return }
                val (mx, my) = kb.menuCenter(n); if (slide) { ev(MotionEvent.ACTION_MOVE, mx, my); shot("34_menu_$id$n") } else { ev(MotionEvent.ACTION_UP, x, y); assertTrue("離しても開いたまま", kb.menuOpen); ev(MotionEvent.ACTION_DOWN, mx, my) }; ev(MotionEvent.ACTION_UP, mx, my); idle(); assertFalse(kb.menuOpen) }
            Prefs(s).english = false; Prefs(s).qwertyJa = false; open(plain); assertEquals(Layout.KANA, kb.layout); val low = kb.center("abc").second
            long("abc", 2, true); assertEquals(Layout.ENGLISH, kb.layout); assertTrue(kb.german)
            val until = System.currentTimeMillis() + 60000; while (!English.ready && System.currentTimeMillis() < until) { Thread.sleep(100); idle() }; assertTrue("ドイツ語の準備", English.ready)
            lay(); assertEquals("地球の高さは同じ", low, kb.center("abc").second, 1f); assertTrue("QWERTZ", kb.center("z").second < kb.center("y").second); for (c in "äöüß") kb.center(c.toString()); shot("34_german")
            for (c in "ich") tap(c.toString()); tap("space"); for (c in "gehe") tap(c.toString()); tap("space"); for (c in "nach") tap(c.toString()); tap("space"); for (c in "hause") tap(c.toString()); shot("34_german_word"); tap("space"); assertEquals("Ich gehe nach Hause ", text)
            for (c in "für") tap(c.toString()); tap("space"); for (c in "bzw") tap(c.toString()); tap("sym"); tap("."); tap("space"); assertEquals("Ich gehe nach Hause für bzw. ", text); assertEquals(Layout.ENGLISH, kb.layout); assertEquals("略語の後は小文字", 0, kb.shift); shot("34_german_next")
            tap("abc"); assertEquals("短く押すと日本語", Layout.KANA, kb.layout); tap("abc"); assertTrue("最後に使った英字に戻る", kb.german && kb.layout == Layout.ENGLISH)
            tap("sym"); long("lang", 1, false); assertEquals(Layout.ENGLISH, kb.layout); assertFalse(kb.german); assertFalse(Prefs(s).german); lay(); assertTrue("QWERTY", kb.center("y").second < kb.center("z").second); shot("34_english_again")
            open(plain); for (c in "teh") tap(c.toString()); tap("space"); assertEquals("The ", text)
            long("abc", -1, false); assertTrue(kb.menuOpen); val (kx, ky) = kb.center("p"); ev(MotionEvent.ACTION_DOWN, kx, ky); ev(MotionEvent.ACTION_UP, kx, ky); assertFalse("外を押すと閉じる", kb.menuOpen); assertEquals("The ", text)
            long("abc", 0, false); assertEquals(Layout.KANA, kb.layout); tap("abc", 0f, -90f); assertTrue("上へのフリックは記号のまま", kb.layout.sym); open(plain)
        }
        part("名前と略語の大文字") {
            Prefs(s).english = true; open(plain); if (kb.layout != Layout.ENGLISH) tap("abc"); for (x in "psm") tap(x.toString()); idle(); shot("43_caps"); tap("space"); for (x in "whatsapp") tap(x.toString()); tap("space"); assertTrue(text, text.endsWith("PSM WhatsApp ")); Prefs(s).english = false
        }
        part("戻すキーで何回でも戻る") {
            open(plain); if (kb.layout == Layout.ENGLISH) tap("abc")
            s.field.setText("今日は雨です"); s.field.setSelection(6); repeat(3) { tap("back") }; assertEquals("今日は", text)
            tap("undo"); assertEquals("続けて消した分はまとめて戻す", "今日は雨です", text); assertEquals(6, s.field.selectionEnd)
            open(plain); tap("あ"); tap("enter"); tap("か"); tap("enter"); assertEquals("あか", text)
            tap("undo"); assertEquals("あ", text); tap("undo"); assertEquals("", text); tap("undo"); assertEquals("", text)
            tap("さ"); tap("undo"); assertEquals("打っている途中のものは消す", "", text)
        }
        part("アプリの貼り付けを戻す") {
            // キーボードを通らない貼り付け：本文が変わって、位置の知らせだけが来る
            fun appPaste(add: String) { val at = s.field.selectionEnd; s.field.text.insert(at, add); s.field.setSelection(at + add.length); s.onUpdateSelection(at, at, at + add.length, at + add.length, -1, -1); idle() }
            fun prepare(t: String) { open(plain); s.field.setText(t); s.field.setSelection(t.length); s.onStartInputView(s.info, false); idle() }
            prepare("件名: "); if (kb.layout != Layout.KANA) tap("abc")
            appPaste("打ち合わせ"); assertEquals("件名: 打ち合わせ", text); tap("undo"); assertEquals("件名: ", text)
            appPaste("一"); s.onStartInput(s.info, true); idle(); tap("undo"); assertEquals("入力欄の再開の後も戻せる", "件名: ", text)
            prepare("Hi "); if (kb.layout != Layout.ENGLISH) tap("abc")
            appPaste("there"); fun back() { lay(); all(root).first { it.tag == "stepBack" && it.isShown0() }.performClick(); idle() }
            back(); assertEquals("英語でも貼り付けを戻す", "Hi ", text)
            for (c in "you") tap(c.toString()); tap("space"); assertEquals("Hi you ", text); back(); assertEquals("英語で打った語を戻す", "Hi ", text)
            tap("back"); assertEquals("Hi", text); back(); assertEquals("英語で消した字を戻す", "Hi ", text)
            tap("abc"); Prefs(s).english = false
        }
        part("数字も含めた予測") {
            fun seen() = all(all(root).first { it is CandidateBar }).filterIsInstance<android.widget.TextView>().filter { it.isShown0() && it.parent.javaClass.name.endsWith("Rows") }
            Prefs(s).english = true; open(plain); if (kb.layout != Layout.ENGLISH) tap("abc"); s.field.setText("on the "); s.field.setSelection(7); tap("2"); idle(); shot("45_num"); assertTrue(seen().any { it.text.toString() == "2nd" })
            tap("m"); tap("d"); idle(); shot("45_num_typo"); assertEquals("on the 2md", text); tap("space"); assertEquals("on the 2nd ", text)
            tap("3"); idle(); tap("r"); idle()
            // 候補は後から出るので、出るまで待つ。出なければ、何が出ていたかを残す
            fun cand(name: String): android.widget.TextView {
                val limit = System.currentTimeMillis() + 15000
                while (seen().none { it.text.toString() == name } && System.currentTimeMillis() < limit) { Thread.sleep(50); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) }
                return seen().firstOrNull { it.text.toString() == name } ?: throw AssertionError("候補「$name」が出ない: 本文=$text 候補=${seen().map { it.text }}")
            }
            cand("3rd").performClick(); idle(); assertEquals("on the 2nd 3rd ", text); tap("back"); tap("back"); idle(); assertEquals("on the 2nd 3r", text); tap("d"); tap("space"); assertEquals("on the 2nd 3rd ", text)
            Prefs(s).english = false; open(plain); if (kb.layout == Layout.ENGLISH) tap("abc"); tap("3"); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)); lay(); shot("45_num_ja"); cand("時").performClick(); idle(); assertEquals("3時", text)
        }
        part("空白でのカーソル移動の速さ") {
            open(plain); s.field.setText("あいうえおかきくけこ"); s.field.setSelection(10); lay(); val d = s.resources.displayMetrics.density; val (x, y) = kb.center("space")
            fun mv(dx: Float) = MotionEvent.obtain(0, 200, MotionEvent.ACTION_MOVE, x + dx * d, y, 0).also { kb.dispatchTouchEvent(it) }
            ev(MotionEvent.ACTION_DOWN, x, y); mv(-17f); mv(-49.5f); ev(MotionEvent.ACTION_UP, x - 49.5f * d, y); idle(); assertEquals("8dp で1字", 5, s.field.selectionEnd)
        }
        part("左右のボタンと、空白での上下の移動") {
            val d = s.resources.displayMetrics.density; val multi = plain or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            open(multi); lay(); fun at(id: String) = kb.center(id)
            assertEquals("← は た の段", at("た").second, at("slideL").second, 1f); assertEquals("→ は は の段", at("は").second, at("slideR").second, 1f); assertTrue(at("slideL").first < at("た").first && at("slideR").first > at("は").first)
            assertEquals("空白は ら の段", at("ら").second, at("space").second, 1f); assertEquals("改行は右下", at("わ").second, at("enter").second, 1f); shot("46_arrows")
            s.field.setText("あいう\nかきく\nさしす"); s.field.setSelection(5); tap("slideL"); assertEquals(4, s.field.selectionEnd); tap("slideR"); tap("slideR"); assertEquals(6, s.field.selectionEnd); tap("slideL")
            val (x, y) = at("space"); fun mv(dx: Float, dy: Float, ms: Long = 200) { MotionEvent.obtain(0, ms, MotionEvent.ACTION_MOVE, x + dx * d, y + dy * d, 0).also { kb.dispatchTouchEvent(it) }; idle() }
            fun wait(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))
            val bar = all(root).first { it is CandidateBar }
            ev(MotionEvent.ACTION_DOWN, x, y); assertFalse(kb.moving); wait(340); assertTrue("長押しで移動の表示", kb.moving); assertTrue(bar.alpha < 1f); shot("46_moving"); mv(0f, -26f); assertEquals("上の行へ", 1, s.field.selectionEnd); mv(0f, 1f); assertEquals("下へ戻る", 5, s.field.selectionEnd); mv(0f, 25f); assertEquals("さらに下", 9, s.field.selectionEnd); mv(-9f, 25f); assertEquals("続けて左", 8, s.field.selectionEnd)
            ev(MotionEvent.ACTION_UP, x, y); assertFalse(kb.moving); assertEquals(1f, bar.alpha); assertEquals("空白は入らない", "あいう\nかきく\nさしす", text)
            s.field.setSelection(11); ev(MotionEvent.ACTION_DOWN, x, y); wait(340); ev(MotionEvent.ACTION_UP, x, y); assertEquals("動かさなければ空白", "あいう\nかきく\nさしす　", text); assertFalse(kb.moving)
            s.field.setText("あ\nい"); s.field.setSelection(1); ev(MotionEvent.ACTION_DOWN, x, y); mv(0f, -100f); assertEquals("上の端で止まる", 0, s.field.selectionEnd); ev(MotionEvent.ACTION_UP, x, y)
            kana("か"); ev(MotionEvent.ACTION_DOWN, x, y); mv(0f, -60f); ev(MotionEvent.ACTION_UP, x, y); assertTrue("打っている途中は動かない", text.startsWith("か")); tap("back")
            open(plain); lay(); val pad = at("pad"); tap("pad"); lay(); assertEquals("123 と同じ場所で戻る", pad, at("abc")); shot("46_pad"); tap("abc"); assertEquals(Layout.KANA, kb.layout)
            Prefs(s).english = true; open(multi); if (kb.layout != Layout.ENGLISH) tap("abc"); lay(); s.field.setText("abc\ndef"); s.field.setSelection(5); val (ex, ey) = at("space"); ev(MotionEvent.ACTION_DOWN, ex, ey); wait(340); shot("46_moving_en"); MotionEvent.obtain(0, 400, MotionEvent.ACTION_MOVE, ex, ey - 26 * d, 0).also { kb.dispatchTouchEvent(it) }; idle(); ev(MotionEvent.ACTION_UP, ex, ey); assertEquals(1, s.field.selectionEnd); Prefs(s).english = false; open(plain)
        }
        part("打った直後のカーソル移動と古い通知") {
            Prefs(s).english = false; open(plain)
            kana("あかさ"); s.field.setSelection(1)
            s.onUpdateSelection(3, 3, 1, 1, 0, 3)
            // 直前の書き込みの古い通知が遅れて届いても、いまの位置を戻さない。
            s.onUpdateSelection(1, 1, 3, 3, 0, 3)
            tap("た"); assertEquals("あたかさ", text); assertEquals(2, s.field.selectionEnd)
        }
        part("上のアイコンは、どの配列でも同じ") {
            fun icons(): String { idle(); lay(); return all(root).filter { it is android.widget.ImageView && it.tag in setOf("stepBack", "clip", "quiet", "tools", "calc", "look", "emojiTop", "translate") && it.isShown0() }.joinToString { v -> val p = IntArray(2); v.getLocationInWindow(p); "${v.tag}@${p[0]}" } }
            open(plain); if (kb.layout == Layout.ENGLISH) tap("abc"); val ja = icons(); println("アイコン: $ja"); shot("48_icons_ja"); assertTrue(ja, "stepBack" in ja && "emojiTop" in ja)
            tap("abc"); assertEquals(Layout.ENGLISH, kb.layout); assertEquals("英語", ja, icons()); shot("48_icons_en"); tap("sym"); assertEquals("記号", ja, icons()); tap("abc"); if (kb.layout == Layout.ENGLISH) tap("abc"); assertEquals(Layout.KANA, kb.layout)
        }
        part("かっこの間にカーソル") {
            fun pick(w: String) { idle(); all(all(root).first { it is CandidateBar }).filterIsInstance<android.widget.TextView>().first { it.isShown0() && it.text.toString() == w && it.parent.javaClass.name.endsWith("Rows") }.performClick(); idle() }
            for (old in listOf(false, true)) { s.oldAnswers = old; open(plain); s.field.setText("これです"); s.field.setSelection(2); kana("かつ"); tap("゛"); kana("こ"); println("かっこ: $text"); if (!old) shot("47_pair"); pick("（）"); assertEquals("これ（）です", text); assertEquals(3, s.field.selectionEnd)
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); kana("あ"); tap("enter"); assertEquals("これ（あ）です", text); tap("slideR"); assertEquals(5, s.field.selectionEnd) }; s.oldAnswers = false
        }
        part("前後の言葉で同音語を選ぶ") {
            open(plain); kana("おれにあうき"); tap("や", dy = -90f); tap("゛"); kana("うし"); tap("゛"); tap("わ", dy = -90f); kana("ある"); assertEquals("おれにあうきゅうじんある", text); idle(); shot("41_homophone"); tap("space"); tap("enter"); assertEquals("俺に合う求人ある", text)
            open(plain); kana("あつくてのめない"); assertEquals("あつくてのめない", text); idle(); shot("42_stem"); tap("space"); tap("enter"); assertEquals("熱くて飲めない", text)
        }
        part("候補の長押しで記憶を消す") {
            fun bar() = all(root).first { it is CandidateBar } as CandidateBar
            fun cell(w: String) = all(bar()).filterIsInstance<android.widget.TextView>().first { it.isShown0() && it.text.toString() == w && it.parent.javaClass.name.endsWith("Rows") }
            fun btn(t: String) = all(bar()).firstOrNull { it.tag == t }
            open(plain); kana("きかい"); idle(); lay(); val w = listOf("機械", "機会").first { x -> all(bar()).filterIsInstance<android.widget.TextView>().filter { it.parent?.javaClass?.name?.endsWith("Rows") == true }.first().text.toString() != x }
            cell(w).performClick(); idle(); open(plain); kana("きかい"); idle(); lay(); assertEquals(w, all(bar()).filterIsInstance<android.widget.TextView>().first { it.parent?.javaClass?.name?.endsWith("Rows") == true }.text.toString())
            assertTrue(cell(w).performLongClick()); idle(); lay(); shot("44_forget"); btn("forgetNo")!!.performClick(); idle(); assertNull(btn("forget")); assertEquals("きかい", text)
            cell(w).performLongClick(); idle(); btn("forgetYes")!!.performClick(); idle(); assertNull(btn("forget")); assertEquals("きかい", text)
            assertTrue(all(bar()).filterIsInstance<android.widget.TextView>().first { it.parent?.javaClass?.name?.endsWith("Rows") == true }.text.toString() != w)
            cell(w).performLongClick(); idle(); kana("た"); idle(); assertNull("打ち続けたら閉じる", btn("forget"))
        }
        part("候補の2段") {
            Prefs(s).english = false; Prefs(s).twoRows = false; open(plain); lay(); val one = root.measuredHeight; kana("かい"); lay(); assertEquals(one, root.measuredHeight); shot("33_rows1")
            fun cells() = all(all(root).first { it is CandidateBar }).filterIsInstance<android.widget.TextView>().filter { it.isShown0() && it.parent.javaClass.name.endsWith("Rows") }
            assertEquals("1段", 1, cells().map { it.top }.distinct().size); val size = cells()[0].textSize; val key = kb.center("あ"); val rh = kb.center("た").second - key.second
            Prefs(s).twoRows = true; open(plain); lay(); val two = root.measuredHeight; assertEquals("少しだけ高い", ((CandidateBar.wordsHeight(2) - CandidateBar.wordsHeight(1)) * s.resources.displayMetrics.density).toInt(), two - one); kana("かい"); lay(); shot("33_rows2")
            assertEquals("候補が出ても高さは同じ", two, root.measuredHeight); assertEquals("2段", 2, cells().map { it.top }.distinct().size); assertEquals("字の大きさは同じ", size, cells()[0].textSize); assertEquals("キーの大きさは同じ", rh, kb.center("た").second - kb.center("あ").second, 1f)
            val w = (cells()[0].parent.parent as View).width; val seen = cells().filter { it.right <= w }; println("見える候補 " + seen.map { it.text }); assertEquals("1番目は左上", 0, seen[0].left + seen[0].top); assertTrue("幅を超えない", cells().all { it.width <= w }); assertTrue("重ならない", cells().groupBy { it.top }.values.all { r -> r.sortedBy { it.left }.zipWithNext().all { (a, b) -> a.right <= b.left } })
            val c = seen.first { it.top > 0 }; val t = c.text.toString(); c.performClick(); idle(); assertEquals("下の段も選べる", t, text)
            open(plain); kana("かい"); val bar = all(root).first { it is CandidateBar } as CandidateBar; all(bar).first { it is android.widget.TextView && it.text == "▾" }.performClick(); idle(); assertEquals("一覧が開く", View.VISIBLE, bar.grid.visibility); shot("33_grid")
            val g = all(bar.grid).filterIsInstance<android.widget.TextView>().last(); val gt = g.text.toString(); g.performClick(); idle(); assertEquals("一覧から選べる", gt, text); assertEquals("選んだら一覧を閉じる", View.GONE, bar.grid.visibility); assertFalse(bar.open); shot("33_grid_after")
            open(plain); kana("あしたはともたちとえきまえのみせにいくからひるのめしはいらない"); lay(); shot("33_rows_long"); run { val v = cells().filter { it.right <= w }; println("長いとき " + v.map { it.text }); assertTrue("同じ見た目の候補を並べない", v.map { it.text.toString() }.distinct().size == v.size); assertTrue("空きを短い候補で埋める", v.size >= 4) }
            assertEquals("…よやくと…", CandidateBar.differing("俺のアカウントから予約とキャンセルやって", "俺のアカウントからよやくとキャンセルやって").replace("らよ", "よ")); assertEquals("短い違い", "明日は雨", CandidateBar.differing("明日は晴れ", "明日は雨"))
            open(plain); tap("abc"); for (x in "mor") tap(x.toString()); lay(); shot("33_rows_en"); assertEquals("英語でも高さは同じ", two, root.measuredHeight); assertEquals("英語も2段", 2, cells().map { it.top }.distinct().size); open(plain); tap("abc")
            press("clip"); lay(); assertEquals("貼り付けの一覧でも同じ", two, root.measuredHeight); shot("33_rows_clip"); press("clip"); all(root).first { it.tag == "emojiTop" }.performClick(); idle(); lay(); assertEquals("絵文字でも同じ", two, root.measuredHeight); shot("33_rows_emoji"); open(plain)
        }
        // 欄の種類に合わせた配列、横向きの高さ、速い空白
        part("欄の種類") {
            open(InputType.TYPE_CLASS_PHONE); assertEquals(Layout.NUMBER, kb.layout); tap("0"); tap("9"); assertEquals("09", text); shot("29_phone"); open(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD); assertEquals(Layout.NUMBER, kb.layout); tap("1"); assertEquals("1", text)
            open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); for (k in listOf("a", "@", "b", ".", "c")) tap(k); assertEquals("a@b.c", text); shot("29_email")
            open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI); tap("a"); tap("."); tap("b"); tap("/"); assertEquals("a.b/", text.lowercase()); shot("29_url")
            // 英語の空白の両側に , と ?。絵文字は上の行
            open(plain); tap("abc"); tap("h"); tap("i"); tap(","); assertEquals("Hi,", text); tap("space"); for (c in "im") tap(c.toString()); tap("space"); for (c in "ok") tap(c.toString()); tap("?"); assertEquals("Hi, I'm OK?", text); hold(",", 0f, "30b"); assertTrue(text, text.endsWith("'")); tap("back"); assertEquals(Layout.ENGLISH, kb.layout); shot("30_english"); press("emojiTop"); assertEquals(View.VISIBLE, all(root).first { it is EmojiPanel }.visibility); (all(root).first { it is EmojiPanel } as EmojiPanel).close(); tap("abc"); assertTrue("かなでも絵文字は上の行", all(root).first { it.tag == "emojiTop" }.isShown0())
            // , ? ! の後は、次の字の前に空白が入る。? の後は大文字
            open(plain); tap("abc"); for (c in "hello") tap(c.toString()); tap(","); assertEquals("Hello,", text); tap("h"); assertEquals("Hello, h", text); tap("i"); tap("?"); assertEquals(1, kb.shift); shot("31_gap"); tap("a"); assertEquals("Hello, hi? A", text)
            open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI); tap("a"); tap("sym"); tap("?"); if (kb.layout != Layout.ENGLISH) tap("abc"); tap("b"); assertEquals("a?b", text.lowercase()); Prefs(s).english = false
            // シークレットを切り替えたら、開いている貼り付けの一覧の表示も変わる
            lay(); val h1 = root.measuredHeight; press("clip")
            fun note() = texts().any { it.startsWith("シークレット中") }
            assertFalse(note()); shot("30_clips"); assertEquals("高さは変えない", h1, root.measuredHeight); press("quiet"); assertTrue(note()); press("quiet"); assertFalse(note()); press("clip")
            // 覚えないよう頼まれた欄でも、押し間違いの補正は使う
            s.info.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING; open(plain); assertFalse(kb.secret); assertTrue(kb.quiet); s.info.imeOptions = 0
            open(plain); tap("abc"); tap("a"); slide(30f, 60); assertEquals("速く打つと空白", "a ", text.lowercase()); Prefs(s).english = false
        }
        // コピーの履歴：文字、画像、見せない印つき、画像を受け取れない欄
        val cm = s.getSystemService(android.content.ClipboardManager::class.java); val clips = Clips.get(s)
        fun waitFor(f: () -> Boolean) { val t = System.currentTimeMillis() + 10000; while (!f() && System.currentTimeMillis() < t) { Thread.sleep(20); idle() }; assertTrue(f()) }
        // セキュアフォルダのものを混ぜない：許可がない・通常の画面が前にない間は、残さない
        fun copy(clip: android.content.ClipData) {
            val prefs = Prefs(s)
            val enabled = prefs.clips
            prefs.clips = false
            try {
                cm.setPrimaryClip(clip)
                // Robolectric は経過時間を入れるので、実機と同じ時計の時刻に直す。
                org.robolectric.util.ReflectionHelpers.setField(
                    cm.primaryClip!!.description, "mTimeStamp", maxOf(System.currentTimeMillis(), prefs.lastClip + 1)
                )
            } finally {
                prefs.clips = enabled
            }
            clips.catchUp()
        }
        fun copyText(t: String) = copy(android.content.ClipData.newPlainText("", t))
        val ops = shadowOf(s.getSystemService(android.app.AppOpsManager::class.java)); val usage = shadowOf(s.getSystemService(android.app.usage.UsageStatsManager::class.java))
        fun usageMode(m: Int) = ops.setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), s.packageName, m)
        fun front(type: Int) = usage.addEvent(org.robolectric.shadows.ShadowUsageStatsManager.EventBuilder.buildEvent().setTimeStamp(System.currentTimeMillis()).setEventType(type).setPackage("com.example").setClass("Main").build())
        usageMode(android.app.AppOpsManager.MODE_IGNORED); open(plain); copyText("kyoka-nashi"); Thread.sleep(300); idle(); assertTrue(clips.unsure); assertEquals(0, clips.items.size)
        all(root).first { it.contentDescription == "コピーの履歴" }.performClick(); idle(); shot("12_unsure"); all(root).first { it.contentDescription == "コピーの履歴" }.performClick(); idle()
        usageMode(android.app.AppOpsManager.MODE_ALLOWED); assertFalse(clips.unsure); copyText("secure-folder"); Thread.sleep(300); idle(); assertEquals(0, clips.items.size)
        fun later() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
        front(android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED); later(); front(android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED); later()
        copyText("secure-folder-2"); Thread.sleep(300); idle(); assertEquals("通常の画面が退いた後", 0, clips.items.size)
        later(); front(android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED); later(); open(plain); Thread.sleep(300); idle(); assertEquals("戻って開いても取り込まない", 0, clips.items.size)
        copy(android.content.ClipData(android.content.ClipDescription("", arrayOf("image/png")), android.content.ClipData.Item(android.net.Uri.parse("content://150@media/external/images/media/3")))); Thread.sleep(300); idle(); assertEquals(0, clips.items.size)
        open(plain); copy(android.content.ClipData.newPlainText("", "東京都千代田区1-1")); waitFor { clips.items.size == 1 }
        run {   // キーボードの貼り付けも「戻す」で戻る
            open(plain); if (kb.layout != Layout.KANA) tap("abc"); s.field.setText("宛先: "); s.field.setSelection(4); s.onStartInputView(s.info, false); idle(); lay()
            all(root).filterIsInstance<android.widget.TextView>().first { it.isShown0() && it.text.toString().startsWith("貼り付け: ") }.performClick(); idle()
            assertEquals("宛先: 東京都千代田区1-1", text); tap("undo"); assertEquals("キーボードの貼り付けを戻す", "宛先: ", text); open(plain)
        }
        val pic = Bitmap.createBitmap(600, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF7799CC.toInt()) }; val png = java.io.ByteArrayOutputStream().also { pic.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val pu = android.net.Uri.parse("content://media/external/images/media/7"); shadowOf(s.contentResolver).registerInputStream(pu, png.inputStream())
        copy(android.content.ClipData(android.content.ClipDescription("", arrayOf("image/png")), android.content.ClipData.Item(pu))); waitFor { clips.items.size == 2 && clips.items[0].isImage }
        copy(android.content.ClipData.newPlainText("", "himitsu").apply { description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) } }); Thread.sleep(200); idle(); assertEquals(2, clips.items.size)
        s.info.contentMimeTypes = arrayOf("image/*"); open(plain); shot("12_fresh")
        fun card(id: String) = all(root).first { it.tag == id }
        all(root).first { it.contentDescription == "コピーの履歴" }.performClick(); waitFor { (card(clips.items[0].id) as android.widget.ImageView).drawable != null }; shot("13_clips")
        val image = clips.items[0]; card(image.id).performClick(); assertEquals("content://app.mozckbd.clips/" + image.id, s.sent?.contentUri.toString())
        org.junit.Assert.assertArrayEquals(png, clips.file(image).readBytes())
        all(root).first { it.contentDescription == "コピーの履歴" }.performClick(); idle(); card(clips.items[1].id).performClick(); assertEquals("東京都千代田区1-1", text)
        checkNotNull(all(root).firstOrNull { it.tag == "undo" }) { "貼り付け後に取消を表示する" }.performClick(); idle(); assertEquals("貼り付けの取消", "", text)
        s.sent = null; s.info.contentMimeTypes = null; all(root).first { it.contentDescription == "コピーの履歴" }.performClick(); idle(); card(image.id).performClick(); assertEquals(null, s.sent); assertEquals("app.mozckbd.clips", cm.primaryClip!!.getItemAt(0).uri.authority)
        // 種類が書かれていない画像も、中身を見て入れる（Galaxy のスクショなど）。読めないときは理由を出す
        val pic2 = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFCC7799.toInt()) }; val png2 = java.io.ByteArrayOutputStream().also { pic2.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val pu2 = android.net.Uri.parse("content://com.example.shot/9"); shadowOf(s.contentResolver).registerInputStream(pu2, png2.inputStream())
        copy(android.content.ClipData(android.content.ClipDescription("", arrayOf("text/uri-list")), android.content.ClipData.Item(pu2))); waitFor { clips.items.size == 3 && clips.items[0].isImage }
        clips.remove(clips.items[0]); waitFor { clips.items.size == 2 }
        shadowOf(s.contentResolver).registerInputStreamSupplier(android.net.Uri.parse("content://com.example.shot/10")) { throw SecurityException("no") }
        copy(android.content.ClipData(android.content.ClipDescription("", arrayOf("image/png")), android.content.ClipData.Item(android.net.Uri.parse("content://com.example.shot/10")))); waitFor { clips.problem != null }
        all(root).first { it.contentDescription == "コピーの履歴" }.performClick(); idle(); shot("16_clip_problem"); all(root).first { it.contentDescription == "コピーの履歴" }.performClick(); idle()
        // シークレット：学習もコピーの履歴も増えない
        s.info.contentMimeTypes = arrayOf("image/*"); open(plain); kb.saveTouches(); val t0 = Prefs(s).sp.all.filterKeys { it.startsWith("touch.") || it == "enWords" }; val privateStats = Prefs(s).counters()
        fun quiet() { all(root).first { it.tag == "quiet" }.performClick(); idle() }
        quiet(); assertTrue(Prefs(s).quiet); shot("14_quiet"); tap("か", dx = -90f); tap("や", dy = 90f); tap("゛"); tap("space"); shot("15_quiet_typing"); tap("enter")
        copy(android.content.ClipData.newPlainText("", "nokosanai")); Thread.sleep(200); idle(); assertEquals(2, clips.items.size)
        open(plain); kb.saveTouches(); assertEquals(t0, Prefs(s).sp.all.filterKeys { it.startsWith("touch.") || it == "enWords" }); assertEquals(privateStats, Prefs(s).counters()); quiet(); assertEquals(false, Prefs(s).quiet)
        clips.remove(image); waitFor { clips.items.size == 1 && !clips.file(image).exists() }; clips.clear(); waitFor { clips.items.isEmpty() }
        part("絵文字検索の入力先を分離する") {
            Prefs(s).english = true; Prefs(s).german = false; open(plain)
            s.field.setText("Hello "); s.field.setSelection(text.length)
            all(root).first { it.tag == "emojiTop" }.performClick(); idle()
            all(root).first { it.tag == "emojiSearch" }.performClick(); idle()
            val search = all(root).filterIsInstance<EmojiSearchPanel>().single()
            assertEquals(View.VISIBLE, search.visibility)
            for (c in "cat") tap(c.toString())
            assertEquals("Hello ", text)
            assertEquals("cat", search.field.buf.toString().lowercase())
            val result = all(search).first { it.tag == "emojiSearchResult" && (it as android.widget.TextView).text == "🐱" }
            shot("17_emoji_search"); result.performClick(); idle()
            assertEquals("Hello 🐱", text); assertEquals(View.GONE, search.visibility)
            all(root).first { it.tag == "emojiTop" }.performClick(); idle()
            all(root).first { it.tag == "emojiSearch" }.performClick(); idle()
            search.field.ic.commitText("Katze", 1)
            assertTrue(all(search).any { it.tag == "emojiSearchResult" && (it as android.widget.TextView).text == "🐱" })
            search.field.set("ねこ")
            assertTrue(all(search).any { it.tag == "emojiSearchResult" && (it as android.widget.TextView).text == "🐱" })
            all(search).first { it.tag == "emojiSearchClose" }.performClick(); idle()
            assertEquals("Hello 🐱", text); assertTrue(search.field.buf.isEmpty())
            Prefs(s).english = false; open(plain)
        }
        // 片手
        Prefs(s).hand = "right"; open(plain); kb.place(); shot("8_right"); Prefs(s).hand = "both"; kb.place()
        // パスワード欄：候補なし・英字・指の学習なし
        kb.saveTouches(); val before = Prefs(s).sp.all.filterKeys { it.startsWith("touch.") }
        open(plain or InputType.TYPE_TEXT_VARIATION_PASSWORD); for (c in "abc") tap(c.toString()); assertEquals("abc", text); tap("space"); for (c in "teh") tap(c.toString()); tap("space"); assertEquals("abc teh ", text); shot("9_password"); tap("space"); tap("space"); assertTrue(text, text.startsWith("abc teh  "))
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
        fun toggle() { all(root).first { it.tag == "quiet" }.performClick(); idle() }
        toggle(); shot("10_dark_quiet"); kana("あつくて"); idle(); shot("10_dark_quiet_typing"); tap("abc"); idle(); shot("10_dark_quiet_en"); val (qx, qy) = kb.center("space"); ev(MotionEvent.ACTION_DOWN, qx, qy); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(340)); shot("10_dark_quiet_moving"); ev(MotionEvent.ACTION_CANCEL, qx, qy); tap("abc"); toggle(); assertEquals(false, Prefs(s).quiet); open(plain)
        Prefs(s).keyPower = 5; Prefs(s).ahead = 10; Prefs(s).flickSensitivity = 5
        fun settings(page: String? = null) = Robolectric.buildActivity(SettingsActivity::class.java, android.content.Intent().apply { if (page != null) putExtra("page", page) }).setup().get().also { root = it.window.decorView }
        fun shows(t: String) = all(root).any { it is android.widget.TextView && t in it.text.toString() }
        for (night in listOf("+night", "+notnight")) { RuntimeEnvironment.setQualifiers(night)
            for (g in listOf(null, "touch", "convert", "layout", "look", "learn", "stats", "copy", "words", "manage")) { settings(g); shot("11_${g ?: "home"}_${night.drop(1)}") } }
        val home = settings(); assertTrue("最初の画面にはスイッチやつまみを置かない", all(root).none { it is android.widget.Switch || it is android.widget.SeekBar }); assertTrue(shows("フリック感度 5・押し間違い補正 5")); assertTrue(shows("予測変換 10・候補 2段"))
        all(root).first { it.tag == "go-touch" }.performClick(); assertEquals("touch", shadowOf(home).nextStartedActivity.getStringExtra("page"))
        fun bar(id: String, min: Int, value: Int) { val b = all(root).first { it.tag == id } as android.widget.SeekBar; assertEquals(min, b.min); assertEquals(10, b.max); assertEquals(value, b.progress); assertEquals("$value / 10", (all(root).first { it.tag == "$id-value" } as android.widget.TextView).text.toString()); assertTrue((all(root).first { it.tag == "$id-effect" } as android.widget.TextView).text.isNotEmpty()) }
        val touchPage = settings("touch"); bar("flickSensitivity", 1, 5); bar("keyPower", 0, 5); assertTrue(all(root).any { it is EditText })
        all(root).first { it.tag == "title" }.performClick(); assertTrue("戻る", touchPage.isFinishing)
        settings("convert"); bar("ahead", 0, 10); assertTrue("例が出る", shows("この端末でかかった時間"))
        (all(root).first { it is android.widget.Switch && it.text.contains("漢字") } as android.widget.Switch).performClick(); assertEquals(false, Prefs(s).enterKanji); Prefs(s).enterKanji = true
        settings("look"); assertTrue(all(root).any { it.tag == "height" } && all(root).any { it.tag == "wide" }); all(root).first { it.tag == "pick-left" }.performClick(); assertEquals("left", Prefs(s).hand); Prefs(s).hand = "both"
        settings("words"); (all(root).first { it.tag == "yomi" } as EditText).setText("メアド"); (all(root).first { it.tag == "word" } as EditText).setText("taro@example.com"); all(root).first { it is android.widget.TextView && it.text == "登録する" }.performClick(); assertEquals(listOf("めあど" to "taro@example.com"), Prefs(s).words); assertTrue(shows("taro@example.com")); shot("11_words_added"); Prefs(s).words = emptyList()
        settings("layout"); all(root).first { it.tag == "pick-romaji" }.performClick(); assertTrue(Prefs(s).qwertyJa); Prefs(s).qwertyJa = false
        part("最初に開いたとき") {
            Prefs(s).numRow = true; val v = s.onCreateInputView(); val k = all(v).first { it is KeyboardView } as KeyboardView
            v.measure(View.MeasureSpec.makeMeasureSpec(1236, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); v.layout(0, 0, 1236, v.measuredHeight)
            for (c in '0'..'9') assertTrue("数字 $c が上の段にある", k.center(c.toString()).second < k.center("あ").second)
            fun bar(shown: Boolean) = android.view.WindowInsets.Builder().setInsets(android.view.WindowInsets.Type.navigationBars(), android.graphics.Insets.of(0, 0, 0, if (shown) 144 else 0)).setInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars(), android.graphics.Insets.of(0, 0, 0, 144)).setVisible(android.view.WindowInsets.Type.navigationBars(), shown).build()
            for (on in listOf(true, false)) { v.dispatchApplyWindowInsets(bar(on)); assertEquals("操作バーのぶん上がる $on", 144, v.paddingBottom) }
        }
        run { RuntimeEnvironment.setQualifiers("w915dp-h412dp-land-xxhdpi"); val v = s.onCreateInputView(); v.measure(View.MeasureSpec.makeMeasureSpec(2745, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); println("横向きの高さ ${v.measuredHeight / 3}dp"); assertTrue("横向きは画面の6割まで", v.measuredHeight / 3 < 247) }
        bad.firstOrNull()?.let { throw AssertionError("失敗した項目 ${bad.size}", it) }
    }
}
