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
class CandidateBar(c: Context, private val pick: (Int) -> Unit, private val hand: (String) -> Unit, private val expand: (Boolean) -> Unit, private val clip: () -> Unit, private val recent: () -> Unit, private val quiet: () -> Unit, private val settings: () -> Unit, private val undo: () -> Unit) : LinearLayout(c) {
    private var pal = Palette(c); private val dp = resources.displayMetrics.density
    private val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
    private val scroll = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(row, FrameLayout.LayoutParams(-2, -1)); isFillViewport = true }
    private val more = cell("▾", 18f) { open = !open }
    val grid = ScrollView(c).apply { setBackgroundColor(pal.bg); visibility = View.GONE }
    private val flow = Flow(c); private var cands: List<String> = emptyList()
    var open = false
        set(v) { field = v; more.text = if (v) "▴" else "▾"; expand(v); if (v) fillGrid() }

    private val clipBtn = ImageView(c).apply { setImageResource(R.drawable.ic_clip); setColorFilter(pal.sub); scaleType = ImageView.ScaleType.CENTER; contentDescription = "コピーの履歴"; setOnClickListener { clip() } }
    /** 直前の確定を取り消せるなら、その読み。押すとかなに戻る */
    var undoable: String? = null
    /** さっきコピーしたもの（あれば、打っていないときに出す） */
    var fresh: String? = null
    /** シークレット中は、打っている間も分かるように候補欄の色を変える */
    var quietOn = false; set(v) { if (field != v) { field = v; pal = Palette(context, v)
        setBackgroundColor(pal.bg); grid.setBackgroundColor(pal.bg); more.setTextColor(inkOnBar); tools.setTextColor(topSub); clipBtn.setColorFilter(topSub) } }
    /** 候補欄の地の上に書く字の色 */
    private val inkOnBar get() = if (quietOn) 0xFFFFFFFF.toInt() else pal.ink
    private val topSub get() = if (quietOn) 0xFFE0D2FF.toInt() else pal.sub
    private val topAccent get() = if (quietOn) 0xFFFFD866.toInt() else pal.accent
    /** 先読みの候補が出ている間も、左手・シークレット・設定のボタンを出せるようにする */
    private var toolsOpen = false
    private val tools = cell("⋯", 20f) { toolsOpen = !toolsOpen; last?.invoke() }.apply { tag = "tools"; contentDescription = "ボタンを出す"; setTextColor(pal.sub) }
    private var last: (() -> Unit)? = null

    init {
        addView(clipBtn, LayoutParams((42 * dp).toInt(), -1))
        setBackgroundColor(pal.bg); gravity = Gravity.CENTER_VERTICAL
        addView(tools, LayoutParams((40 * dp).toInt(), -1)); addView(scroll, LayoutParams(0, -1, 1f)); addView(more, LayoutParams((44 * dp).toInt(), -1)); grid.addView(flow)
    }

    private fun cell(s: String, size: Float, on: (() -> Unit)?) = TextView(context).apply {
        text = s; textSize = size; setTextColor(inkOnBar); gravity = Gravity.CENTER; maxLines = 1
        setPadding((13 * dp).toInt(), 0, (13 * dp).toInt(), 0); minWidth = (40 * dp).toInt()
        if (on != null) { isClickable = true; setOnClickListener { on() }; val a = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)); background = a.getDrawable(0); a.recycle() }
    }

    fun show(all: List<String>, now: String, secret: Boolean, strong: Int = -1) {
        if (all.isEmpty() || now == "-") toolsOpen = false
        last = { show(all, now, secret, strong) }
        tools.visibility = if (all.isEmpty() || now == "-" || secret) View.GONE else View.VISIBLE; tools.text = if (toolsOpen) "✕" else "⋯"
        val list = if (toolsOpen) emptyList() else all
        clipBtn.visibility = if (secret || now == "-" || list.isNotEmpty()) View.GONE else View.VISIBLE
        cands = list; row.removeAllViews(); scroll.scrollTo(0, 0)
        more.visibility = if (list.size > 4) View.VISIBLE else View.GONE
        if (now != "-") undoable?.let { y -> row.addView(cell(if (list.isNotEmpty()) "↩" else "↩ " + if (y.length > 6) y.take(6) + "…" else y, if (list.isNotEmpty()) 18f else 14f) { undo() }.apply { setTextColor(topAccent); tag = "undo"; contentDescription = "確定を取り消す" }, LayoutParams(-2, -1)) }
        if (list.isEmpty()) {
            if (open) open = false
            if (!secret && now != "-") fresh?.let { f -> row.addView(cell("貼り付け: " + f.trim().replace('\n', ' ').let { if (it.length > 12) it.take(12) + "…" else it }, 14f) { recent() }.apply { setTextColor(topAccent) }, LayoutParams(-2, -1)) }
            if (!secret && now != "-") for ((id, n) in listOf("left" to "左手", "both" to "両手", "right" to "右手")) row.addView(cell(n, 13f) { hand(id) }.apply {
                if (id == now) { setTextColor(topAccent) } else setTextColor(topSub)
            }, LayoutParams(-2, -1))
            if (!secret && now != "-") row.addView(cell(if (quietOn) "シークレット中" else "シークレット", 13f) { quiet() }.apply { tag = "quiet"
                if (quietOn) { setTextColor(topAccent); setTypeface(typeface, android.graphics.Typeface.BOLD) } else setTextColor(topSub)
            }, LayoutParams(-2, -1))
            if (!secret && now != "-") row.addView(cell("⚙", 18f) { settings() }.apply { tag = "settings"; contentDescription = "設定"; setTextColor(topSub) }, LayoutParams(-2, -1))
            return
        }
        list.forEachIndexed { i, s -> row.addView(cell(s, 18f) { pick(i) }.apply {
            setPadding((9 * dp).toInt(), 0, (9 * dp).toInt(), 0)
            if (i == strong) { setTextColor(topAccent); setTypeface(typeface, android.graphics.Typeface.BOLD) }  // 空白を押すとこれになる
        }, LayoutParams(-2, -1)) }
        if (open) fillGrid()
    }

    private fun fillGrid() {
        flow.removeAllViews(); grid.scrollTo(0, 0)
        cands.forEachIndexed { i, s -> flow.addView(cell(s, 19f) { pick(i) }.apply { setTextColor(pal.ink); background = GradientDrawable().apply { cornerRadius = 8 * dp; setColor(pal.key) } }) }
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
