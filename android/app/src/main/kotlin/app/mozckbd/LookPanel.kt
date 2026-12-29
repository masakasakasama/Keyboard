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

/** 候補の上に出す、辞書の画面 */
@SuppressLint("ViewConstructor")
class LookPanel(c: Context, private val prefs: Prefs, private val look: (String) -> List<Dict.Entry>?, private val copied: () -> String?, private val put: (String) -> Unit, private val register: () -> Unit, private val closed: () -> Unit, moved: (Int, Int, Int, Int) -> Unit) : LinearLayout(c) {
    private val dp = resources.displayMetrics.density; private var pal = Palette(c)
    private val soon = Runnable { fill() }
    val field = InnerField(c, { removeCallbacks(soon); postDelayed(soon, 120) }, { first?.let(put) }, moved)
    private var first: String? = null
    private val list = LinearLayout(c).apply { orientation = VERTICAL }
    private val scroll = ScrollView(c).apply { addView(list) }
    init { orientation = VERTICAL; visibility = View.GONE; isClickable = true }

    private fun round(col: Int) = GradientDrawable().apply { cornerRadius = 9 * dp; setColor(col) }
    private fun chip(s: String, t: String, f: () -> Unit) = TextView(context).apply { text = s; tag = t; textSize = 13f; gravity = Gravity.CENTER; setTextColor(pal.ink); background = round(pal.func); val p = (10 * dp).toInt(); setPadding(p, 0, p, 0); isClickable = true; setOnClickListener { f() } }
    fun open(start: String) {
        pal = Palette(context, prefs.quiet); setBackgroundColor(pal.bg); removeAllViews(); val m = (3 * dp).toInt()
        fun mp(w: Int, g: Float = 0f) = LayoutParams(w, -1, g).apply { setMargins(m, m, m, m) }
        field.setTextColor(pal.ink); field.setHintTextColor(pal.sub); field.textSize = 17f; field.background = round(pal.key).apply { setStroke((1.5f * dp).toInt(), pal.accent) }; field.setPadding((12 * dp).toInt(), 0, (8 * dp).toInt(), 0); field.hintText = "日本語か英語を打つ"
        addView(LinearLayout(context).apply {
            addView(field, mp(0, 1f))
            if (copied() != null) addView(chip("コピーした語", "lookCopy") { copied()?.let { field.set(it.trim().take(60)); moved0() } }, mp(-2))
            addView(chip("✕", "lookClose") { close() }.apply { contentDescription = "辞書を閉じる" }, mp((44 * dp).toInt()))
        }, LayoutParams(-1, (48 * dp).toInt()))
        addView(scroll, LayoutParams(-1, (150 * dp).toInt()))
        visibility = View.VISIBLE; field.set(start); fill()
    }
    var moved0: () -> Unit = {}
    fun close() { if (visibility == View.VISIBLE) { visibility = View.GONE; removeCallbacks(soon); list.removeAllViews(); closed() } }

    private fun fill() {
        if (visibility != View.VISIBLE) return
        list.removeAllViews(); scroll.scrollTo(0, 0); first = null; val q = field.buf.toString().trim(); val m = (3 * dp).toInt()
        fun say(s: String) = list.addView(TextView(context).apply { text = s; textSize = 14f; setTextColor(if (prefs.quiet) 0xFFFFFFFF.toInt() else pal.sub); setPadding(3 * m, 2 * m, 3 * m, 2 * m) })
        if (q.isEmpty()) { say("意味を調べます。右の言葉を押すと、文章に入ります。") }
        else {
            val r = look(q); if (r == null) { say("辞書を準備しています…"); postDelayed(soon, 500); return }
            if (r.isEmpty()) say("「${q.take(20)}」は見つかりませんでした。")
            first = r.firstOrNull()?.put
            for (e in r) list.addView(LinearLayout(context).apply {
                background = round(pal.key); setPadding(3 * m, 2 * m, 2 * m, 2 * m)
                addView(TextView(context).apply { textSize = 14f; setTextColor(pal.ink); tag = "lookText"
                    val h = if (e.english) e.put + "\n" else ""; val s = SpannableStringBuilder(h + e.text); val n = if (e.english) e.put.length else e.text.indexOf('\n').let { if (it < 0) e.text.length else it }
                    s.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, n, 0); s.setSpan(android.text.style.RelativeSizeSpan(1.15f), 0, n, 0); text = s }, LayoutParams(0, -2, 1f))
                addView(chip(e.put.let { if (it.length > 14) it.take(13) + "…" else it }, "lookPut") { put(e.put) }.apply { minHeight = (36 * dp).toInt(); setTextColor(pal.accent) }, LayoutParams(-2, -2))
            }, LayoutParams(-1, -2).apply { setMargins(m, 0, m, m) })
        }
        list.addView(LinearLayout(context).apply { addView(chip("＋ 単語を登録する", "lookAdd") { register() }.apply { minHeight = (38 * dp).toInt() }, LayoutParams(-2, -2).apply { setMargins(m, m, m, m) }) })
    }
}
