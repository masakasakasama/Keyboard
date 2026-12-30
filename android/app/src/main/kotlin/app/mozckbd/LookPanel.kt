package app.mozckbd

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Selection
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** キーボードの中の入力欄。ここに打っている間は、アプリの欄ではなくこの欄に文字が入る */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility", "AppCompatCustomView")
class InnerField(c: Context, private val changed: () -> Unit, private val enter: () -> Unit, private val moved: (Int, Int, Int, Int) -> Unit) : TextView(c) {
    val buf = SpannableStringBuilder().also { Selection.setSelection(it, 0) }
    private var depth = 0; private val line = Paint()
    var hintText = ""
    val ic = object : BaseInputConnection(this, true) {
        override fun getEditable() = buf
        override fun beginBatchEdit(): Boolean { depth++; return true }
        override fun endBatchEdit(): Boolean { if (depth > 0) depth--; if (depth == 0) sync(); return depth > 0 }
        private fun done(b: Boolean) = b.also { if (depth == 0) sync() }
        override fun commitText(t: CharSequence, p: Int) = done(super.commitText(t.toString().replace('\n', ' '), p))
        override fun setComposingText(t: CharSequence, p: Int) = done(super.setComposingText(t, p))
        override fun setSelection(a: Int, b: Int) = done(super.setSelection(a, b))
        override fun deleteSurroundingText(a: Int, b: Int) = done(super.deleteSurroundingText(a, b))
        override fun deleteSurroundingTextInCodePoints(a: Int, b: Int) = done(super.deleteSurroundingTextInCodePoints(a, b))
        override fun getExtractedText(r: ExtractedTextRequest?, f: Int) = ExtractedText().apply { text = buf.toString(); selectionStart = Selection.getSelectionStart(buf); selectionEnd = Selection.getSelectionEnd(buf) }
        override fun performEditorAction(a: Int): Boolean { enter(); return true }
        override fun sendKeyEvent(e: KeyEvent): Boolean {
            if (e.action != KeyEvent.ACTION_DOWN) return true
            val p = Selection.getSelectionEnd(buf)
            when (e.keyCode) {
                KeyEvent.KEYCODE_DEL -> if (p > 0) { val k = Character.charCount(Character.codePointBefore(buf, p)); buf.delete(p - k, p) }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (p > 0) Selection.setSelection(buf, p - 1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (p < buf.length) Selection.setSelection(buf, p + 1)
            }
            return done(true)
        }
    }
    init {
        setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_UP && buf.isNotEmpty()) { val old = Selection.getSelectionEnd(buf); val at = getOffsetForPosition(e.x, e.y).coerceIn(0, buf.length); Selection.setSelection(buf, at); sync(); moved(old, at, BaseInputConnection.getComposingSpanStart(buf), BaseInputConnection.getComposingSpanEnd(buf)) }; true }
        gravity = Gravity.CENTER_VERTICAL; maxLines = 3
    }
    fun set(s: String) { BaseInputConnection.removeComposingSpans(buf); buf.replace(0, buf.length, s); Selection.setSelection(buf, buf.length); sync() }
    private var was = ""
    private fun sync() { text = SpannableStringBuilder(buf); hint = hintText; invalidate(); if (was != buf.toString()) { was = buf.toString(); changed() } }
    override fun onDraw(cv: Canvas) {
        super.onDraw(cv); val l = layout ?: return
        val p = Selection.getSelectionEnd(buf).coerceIn(0, l.text.length); val n = l.getLineForOffset(p); val x = totalPaddingLeft + l.getPrimaryHorizontal(p); val y = totalPaddingTop
        line.color = currentTextColor; line.strokeWidth = 2 * resources.displayMetrics.density; cv.drawLine(x, y + l.getLineTop(n).toFloat(), x, y + l.getLineBottom(n).toFloat(), line)
    }
}

/** 候補の上に出す、意味調べと翻訳の画面 */
@SuppressLint("ViewConstructor")
class LookPanel(c: Context, private val prefs: Prefs, private val host: Host) : LinearLayout(c) {
    interface Host {
        /** 辞書を引く。まだ準備中なら null */
        fun look(q: String): List<Dict.Entry>?
        fun copied(): String?
        fun put(s: String)
        fun register()
        fun updater()
        /** ブラウザで新しい更新アプリを取る */
        fun newUpdater()
        fun closed()
        /** 欄の中身を外から入れ替えた */
        fun replaced()
        fun moved(old: Int, now: Int, from: Int, to: Int)
    }
    private val dp = resources.displayMetrics.density; private var pal = Palette(c)
    /** 翻訳の画面を開いている */
    var translating = false; private set
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val soon = Runnable { fill() }
    val field = InnerField(c, { main.removeCallbacks(soon); main.postDelayed(soon, if (translating) 450 else 120) }, { first?.let(host::put) }, host::moved)
    private var first: String? = null
    private val tr = Translator(c) { s, t -> translated(s, t) }
    private val list = LinearLayout(c).apply { orientation = VERTICAL }
    private val scroll = ScrollView(c).apply { addView(list) }
    init { orientation = VERTICAL; visibility = View.GONE; isClickable = true }

    private val m get() = (3 * dp).toInt()
    private fun round(col: Int) = GradientDrawable().apply { cornerRadius = 9 * dp; setColor(col) }
    private fun chip(s: String, t: String, on: Boolean = false, f: () -> Unit) = TextView(context).apply { text = s; tag = t; textSize = 13f; gravity = Gravity.CENTER; setTextColor(if (on) pal.onAccent else pal.ink); background = round(if (on) pal.accent else pal.func); val p = (12 * dp).toInt(); setPadding(p, 0, p, 0); isClickable = true; setOnClickListener { f() } }
    fun open(start: String, translate: Boolean) {
        translating = translate
        pal = Palette(context, prefs.quiet); setBackgroundColor(pal.bg)
        field.setTextColor(pal.ink); field.setHintTextColor(pal.sub); field.textSize = 17f; field.background = round(pal.key).apply { setStroke((1.5f * dp).toInt(), pal.accent) }; field.setPadding((12 * dp).toInt(), 0, (8 * dp).toInt(), 0)
        build(); visibility = View.VISIBLE; field.set(start); fill()
    }
    private fun build() {
        removeAllViews(); val m = m
        fun mp(w: Int, g: Float = 0f) = LayoutParams(w, -1, g).apply { setMargins(m, m, m, m) }
        field.hintText = if (translating) "日本語か英語を打つと、もう一方に訳します" else "日本語か英語を打つ"
        fun tab(on: Boolean) { if (translating != on) { translating = on; tr.close(); build(); field.set(field.buf.toString()); host.replaced(); fill() } }
        addView(LinearLayout(context).apply {
            addView(chip("意味", "tabLook", !translating) { tab(false) }, mp(-2)); if (Translator.available(context)) addView(chip("翻訳", "tabTranslate", translating) { tab(true) }, mp(-2))
            addView(View(context), LayoutParams(0, 1, 1f))
            if (host.copied() != null) addView(chip("コピーした文", "lookCopy") { host.copied()?.let { field.set(it.trim().take(if (translating) MAX else 60)); host.replaced() } }, mp(-2))
            addView(chip("✕", "lookClose") { close() }.apply { contentDescription = "閉じる" }, mp((44 * dp).toInt()))
        }, LayoutParams(-1, (42 * dp).toInt()))
        addView(field, LayoutParams(-1, -2).apply { setMargins(m, m, m, m) }); field.minHeight = (42 * dp).toInt()
        addView(scroll, LayoutParams(-1, (if (translating) 120 * dp else 145 * dp).toInt()))
    }
    fun close() { if (visibility == View.VISIBLE) { visibility = View.GONE; main.removeCallbacks(soon); tr.close(); list.removeAllViews(); host.closed() } }

    private fun say(s: String) = list.addView(TextView(context).apply { text = s; textSize = 14f; setTextColor(if (prefs.quiet) 0xFFFFFFFF.toInt() else pal.sub); setPadding(3 * m, 2 * m, 3 * m, 2 * m) })
    private fun wide(s: String, t: String, f: () -> Unit) = list.addView(LinearLayout(context).apply { addView(chip(s, t, false, f).apply { minHeight = (38 * dp).toInt() }, LayoutParams(-2, -2).apply { setMargins(m, m, m, m) }) })
    private fun fill() {
        if (visibility != View.VISIBLE) return
        val q = field.buf.toString().trim()
        if (translating) {
            if (q.isNotEmpty() && q.length <= MAX) { if (list.findViewWithTag<View>("trText") == null) { list.removeAllViews(); say("訳しています…") }; tr.ask(q); return }
            list.removeAllViews(); first = null; say(if (q.isEmpty()) "訳は「入力」を押すと文章に入ります。訳すのはこの端末の中だけで、どこにも送りません。" else "長すぎます。${MAX}文字までにしてください。"); return
        }
        list.removeAllViews(); scroll.scrollTo(0, 0); first = null
        if (q.isEmpty()) say("意味を調べます。右の言葉を押すと、文章に入ります。")
        else {
            val r = host.look(q); if (r == null) { say("辞書を準備しています…"); main.postDelayed(soon, 500); return }
            if (r.isEmpty()) say("「${q.take(20)}」は見つかりませんでした。")
            first = r.firstOrNull()?.put
            for (e in r) card(SpannableStringBuilder((if (e.english) e.put + "\n" else "") + e.text).also { s -> val n = if (e.english) e.put.length else e.text.indexOf('\n').let { if (it < 0) e.text.length else it }
                s.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, n, 0); s.setSpan(android.text.style.RelativeSizeSpan(1.15f), 0, n, 0) }, "lookText", e.put.let { if (it.length > 14) it.take(13) + "…" else it }, "lookPut", e.put, 14f)
        }
        wide("＋ 単語を登録する", "lookAdd") { host.register() }
    }
    private fun card(s: CharSequence, t: String, b: String, bt: String, put: String, size: Float) = list.addView(LinearLayout(context).apply {
        background = round(pal.key); setPadding(3 * m, 2 * m, 2 * m, 2 * m)
        addView(TextView(context).apply { textSize = size; setTextColor(pal.ink); tag = t; text = s }, LayoutParams(0, -2, 1f))
        addView(chip(b, bt) { host.put(put) }.apply { minHeight = (40 * dp).toInt(); setTextColor(pal.accent) }, LayoutParams(-2, -2))
    }, LayoutParams(-1, -2).apply { setMargins(m, 0, m, m) })

    private fun translated(st: Translator.State, t: String) {
        if (visibility != View.VISIBLE || !translating || field.buf.isBlank()) return
        list.removeAllViews(); first = null
        when (st) {
            Translator.State.WAIT -> say("初めて使う準備をしています（1回だけ）…")
            Translator.State.ERROR -> { say("訳せませんでした。${if ("空き" in t) t else ""}"); wide("もう一度", "trAgain") { fill() } }
            Translator.State.MISSING -> if (Translator.oldUpdater(context)) { say("翻訳を入れるには、先に更新アプリを新しくします。下を押すとブラウザが開くので、ダウンロードしたファイルを開いて「更新」を押してください。その後、更新アプリに「翻訳を追加する」が出ます。"); wide("新しい更新アプリを取る", "trNew") { host.newUpdater() } }
                else { say("翻訳は、大きいので別に入れる形です（約75MB、最初の1回だけ）。更新アプリの「翻訳を追加する」を押してください。"); if (Translator.installed(context, Translator.UPDATER)) wide("更新アプリを開く", "trGet") { host.updater() } }
            Translator.State.DONE -> { first = t; card(t, "trText", "入力", "trPut", t, 16f); say("機械の訳なので、間違うことがあります。") }
        }
    }
    companion object { const val MAX = 1000 }
}
