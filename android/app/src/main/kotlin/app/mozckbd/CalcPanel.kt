package app.mozckbd

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** 電卓の画面。「入力」で答えを文章に入れる */
@SuppressLint("ViewConstructor")
class CalcPanel(c: Context, private val prefs: Prefs, private val put: (String) -> Unit, private val shown: (Boolean) -> Unit) : LinearLayout(c) {
    private val dp = resources.displayMetrics.density
    private var expr = ""
    private lateinit var line: TextView; private lateinit var answer: TextView
    init { orientation = VERTICAL; visibility = View.GONE; isClickable = true }

    fun open() { build(); visibility = View.VISIBLE; shown(true); update() }
    fun close() { if (visibility == View.VISIBLE) { visibility = View.GONE; removeAllViews(); shown(false) } }

    private fun build() {
        removeAllViews(); val pal = Palette(context, prefs.quiet); setBackgroundColor(pal.bg); val m = (2.5f * dp).toInt()
        val onBar = if (prefs.quiet && !pal.dark) 0xFFFFFFFF.toInt() else pal.ink
        fun key(s: String, bg: Int, ink: Int, size: Float, f: () -> Unit) = TextView(context).apply { text = s; textSize = size; gravity = Gravity.CENTER; setTextColor(ink); tag = "calc$s"; background = GradientDrawable().apply { cornerRadius = 9 * dp; setColor(bg) }; isClickable = true; setOnClickListener { if (prefs.haptic) performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); f() } }
        fun cell(w: Float) = LayoutParams(0, -1, w).apply { setMargins(m, m, m, m) }
        line = TextView(context).apply { textSize = 15f; setTextColor(onBar); alpha = .7f; gravity = Gravity.END; maxLines = 1; tag = "calcLine" }
        answer = TextView(context).apply { textSize = 27f; setTextColor(onBar); gravity = Gravity.END; maxLines = 1; tag = "calcAnswer"; setTypeface(typeface, android.graphics.Typeface.BOLD); setAutoSizeTextTypeUniformWithConfiguration(14, 27, 1, android.util.TypedValue.COMPLEX_UNIT_SP) }
        addView(LinearLayout(context).apply {
            addView(key("戻る", pal.func, pal.ink, 14f) { close() }, cell(1f))
            addView(LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, (10 * dp).toInt(), 0); addView(line, LayoutParams(-1, (20 * dp).toInt())); addView(answer, LayoutParams(-1, (36 * dp).toInt())) }, cell(2f))
            addView(key("入力", pal.accent, pal.onAccent, 17f) { Calc.eval(expr)?.let { put(Calc.format(it)); expr = ""; close() } }, cell(1f))
        }, LayoutParams(-1, (62 * dp).toInt()))
        for (r in listOf("C ⌫ % ÷", "7 8 9 ×", "4 5 6 −", "1 2 3 +", "0 00 . =")) addView(LinearLayout(context).apply {
            for (k in r.split(' ')) addView(key(k, if (k[0].isDigit() || k == ".") pal.key else pal.func, pal.ink, 21f) { expr = Calc.press(expr, k); update() }, cell(1f))
        }, LayoutParams(-1, 0, 1f))
    }
    private fun update() { val v = Calc.eval(expr); line.text = expr.takeLast(28).let { if (it.length < expr.length) "…$it" else it }.replace(Regex("[0-9]+(?=\\.|[^0-9.]|$)(?<![.][0-9]{0,15})")) { it.value.reversed().chunked(3).joinToString(",").reversed() }; answer.text = v?.let(Calc::format) ?: if (expr.trim('−').isEmpty()) "0" else "計算できません" }
}
