package app.mozckbd

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** 候補の横1列と、それを広げた一覧。打っていないときは、左手・両手・右手の切り替えを出す。 */
@SuppressLint("ViewConstructor")
class CandidateBar(c: Context, private val pick: (Int) -> Unit, private val hand: (String) -> Unit, private val expand: (Boolean) -> Unit, private val clip: () -> Unit, private val recent: () -> Unit, private val quiet: () -> Unit, private val emoji: () -> Unit, private val settings: () -> Unit, private val undo: () -> Unit) : LinearLayout(c) {
    private val pal = Palette(c); private val dp = resources.displayMetrics.density
    private val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
    private val scroll = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(row, FrameLayout.LayoutParams(-2, -1)); isFillViewport = true }
    private val more = cell("▾", 18f) { open = !open }
    val grid = ScrollView(c).apply { setBackgroundColor(pal.bg); visibility = View.GONE }
    private val flow = Flow(c); private var cands: List<String> = emptyList()
    var open = false
        set(v) { field = v; more.text = if (v) "▴" else "▾"; expand(v); if (v) fillGrid() }

    private val clipBtn = ImageView(c).apply { setImageResource(R.drawable.ic_clip); setColorFilter(pal.sub); scaleType = ImageView.ScaleType.CENTER; contentDescription = "コピーの履歴"; setOnClickListener { clip() } }
    private val emojiBtn = TextView(c).apply { text = "😀"; textSize = 19f; gravity = Gravity.CENTER; setTextColor(pal.ink); contentDescription = "絵文字"; setOnClickListener { emoji() } }
    /** 直前の確定を取り消せるなら、その読み。押すとかなに戻る */
    var undoable: String? = null
    /** さっきコピーしたもの（あれば、打っていないときに出す） */
    var fresh: String? = null
    /** シークレット中は、打っている間も分かるように候補欄の色を変える */
    var quietOn = false; set(v) { if (field != v) { field = v; setBackgroundColor(if (v) pal.func else pal.bg) } }

    init {
        addView(clipBtn, LayoutParams((42 * dp).toInt(), -1))
        addView(emojiBtn, LayoutParams((42 * dp).toInt(), -1))
        setBackgroundColor(pal.bg); gravity = Gravity.CENTER_VERTICAL
        addView(scroll, LayoutParams(0, -1, 1f)); addView(more, LayoutParams((44 * dp).toInt(), -1)); grid.addView(flow)
    }

    private fun cell(s: String, size: Float, on: (() -> Unit)?) = TextView(context).apply {
        text = s; textSize = size; setTextColor(pal.ink); gravity = Gravity.CENTER; maxLines = 1
        setPadding((13 * dp).toInt(), 0, (13 * dp).toInt(), 0); minWidth = (40 * dp).toInt()
        if (on != null) { isClickable = true; setOnClickListener { on() }; val a = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)); background = a.getDrawable(0); a.recycle() }
    }

    fun show(list: List<String>, now: String, secret: Boolean, strong: Int = -1) {
        clipBtn.visibility = if (secret || now == "-") View.GONE else View.VISIBLE
        emojiBtn.visibility = if (secret || now == "-" || list.isNotEmpty()) View.GONE else View.VISIBLE
        cands = list; row.removeAllViews(); scroll.scrollTo(0, 0)
        more.visibility = if (list.size > 4) View.VISIBLE else View.GONE
        if (now != "-") undoable?.let { y -> row.addView(cell("↩ " + if (y.length > 6) y.take(6) + "…" else y, 14f) { undo() }.apply { setTextColor(pal.accent); tag = "undo"; contentDescription = "確定を取り消す" }, LayoutParams(-2, -1)) }
        if (list.isEmpty()) {
            if (open) open = false
            if (!secret && now != "-") fresh?.let { f -> row.addView(cell("貼り付け: " + f.trim().replace('\n', ' ').let { if (it.length > 12) it.take(12) + "…" else it }, 14f) { recent() }.apply { setTextColor(pal.accent) }, LayoutParams(-2, -1)) }
            if (!secret && now != "-") for ((id, n) in listOf("left" to "左手", "both" to "両手", "right" to "右手")) row.addView(cell(n, 13f) { hand(id) }.apply {
                if (id == now) { setTextColor(pal.accent) } else setTextColor(pal.sub)
            }, LayoutParams(-2, -1))
            if (!secret && now != "-") row.addView(cell(if (quietOn) "シークレット中" else "シークレット", 13f) { quiet() }.apply { tag = "quiet"
                if (quietOn) { setTextColor(pal.accent); setTypeface(typeface, android.graphics.Typeface.BOLD) } else setTextColor(pal.sub)
            }, LayoutParams(-2, -1))
            if (!secret && now != "-") row.addView(cell("⚙", 18f) { settings() }.apply { tag = "settings"; contentDescription = "設定"; setTextColor(pal.sub) }, LayoutParams(-2, -1))
            return
        }
        list.forEachIndexed { i, s -> row.addView(cell(s, 18f) { pick(i) }.apply {
            if (i == strong) { setTextColor(pal.accent); setTypeface(typeface, android.graphics.Typeface.BOLD) }  // 空白を押すとこれになる
        }, LayoutParams(-2, -1)) }
        if (open) fillGrid()
    }

    private fun fillGrid() {
        flow.removeAllViews(); grid.scrollTo(0, 0)
        cands.forEachIndexed { i, s -> flow.addView(cell(s, 19f) { pick(i) }.apply { background = GradientDrawable().apply { cornerRadius = 8 * dp; setColor(pal.key) } }) }
    }

    /** 左から詰めて折り返す */
    private class Flow(c: Context) : ViewGroup(c) {
        private val g = (5 * resources.displayMetrics.density).toInt(); private val h = (44 * resources.displayMetrics.density).toInt()
        private fun run(w: Int, put: Boolean): Int {
            var x = g; var y = g
            for (i in 0 until childCount) {
                val v = getChildAt(i); v.measure(MeasureSpec.makeMeasureSpec(w - 2 * g, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
                if (x + v.measuredWidth + g > w && x > g) { x = g; y += h + g }
                if (put) v.layout(x, y, x + v.measuredWidth, y + h)
                x += v.measuredWidth + g
            }
            return y + h + g
        }
        override fun onMeasure(ws: Int, hs: Int) { val w = MeasureSpec.getSize(ws); setMeasuredDimension(w, run(w, false)) }
        override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { run(r - l, true) }
    }
}
