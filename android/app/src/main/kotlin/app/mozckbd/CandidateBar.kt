package app.mozckbd

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** 上がアイコンの行、下が候補（1段か2段）。候補を広げた一覧も持つ。打っていないときは、左手・両手・右手の切り替えを出す。 */
@SuppressLint("ViewConstructor")
class CandidateBar(c: Context, private val pick: (Int) -> Unit, private val hand: (String) -> Unit, private val expand: (Boolean) -> Unit, private val clip: () -> Unit, private val recent: () -> Unit, private val quiet: () -> Unit, private val settings: () -> Unit, private val undo: () -> Unit) : LinearLayout(c) {
    private var pal = Palette(c); private val dp = resources.displayMetrics.density
    private val row = Rows(c)
    /** 候補の段数。高さは段数だけで決まり、候補の数では変わらない */
    var lines = 1; set(v) { if (field != v) { field = v; row.lines = v; look0 = null; words.layoutParams = words.layoutParams.apply { height = (wordsHeight(v) * dp).toInt() } } }
    private var rowAnchor: Anchor? = null
    private val scroll = object : HorizontalScrollView(c) {
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            rowAnchor?.let { scrollTo(restore(it, row) { v -> v.left }, 0) }
            rowAnchor = null
        }
    }.apply { isHorizontalScrollBarEnabled = false; addView(row, FrameLayout.LayoutParams(-2, -1)); isFillViewport = true }
    /** 自動入力の候補（パスワードなど）。普通の候補が無いときだけ出す */
    var chips: List<View> = emptyList(); set(v) {
        field = v; chipRow.removeAllViews(); chipScroll.scrollTo(0, 0)
        for (x in v) { (x.parent as? ViewGroup)?.removeView(x); chipRow.addView(x, LayoutParams(-2, -2).apply { marginEnd = (6 * dp).toInt() }) }
        chipsShown()
    }
    private val chipRow = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding((6 * dp).toInt(), 0, 0, 0) }
    private val chipScroll: HorizontalScrollView = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; visibility = View.GONE; tag = "autofill"; addView(chipRow, FrameLayout.LayoutParams(-2, -1))
        viewTreeObserver.addOnPreDrawListener { for (i in 0 until chipRow.childCount) Autofill.clip(this, chipRow.getChildAt(i)); true } }
    private fun chipsShown() { val on = chips.isNotEmpty() && cands.isEmpty() && !lookOn; chipScroll.visibility = if (on) View.VISIBLE else View.GONE; scroll.visibility = if (on) View.GONE else View.VISIBLE }
    private val words = LinearLayout(c)
    /** 候補の行をたたむ（貼り付けの一覧を、アイコンのすぐ下から出す） */
    var folded = false; set(v) { if (field != v) { field = v; words.visibility = if (v) View.GONE else View.VISIBLE } }
    private val more = cell("▾", 18f) { open = !open }
    private var gridAnchor: Anchor? = null
    val grid: ScrollView = object : ScrollView(c) {
        override fun dispatchTouchEvent(e: MotionEvent): Boolean = holdDuring(e) { super.dispatchTouchEvent(e) }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            gridAnchor?.let { scrollTo(0, restore(it, flow) { v -> v.top }) }
            gridAnchor = null
        }
    }.apply { setBackgroundColor(pal.bg); visibility = View.GONE }
    private val flow = Flow(c); private var cands: List<String> = emptyList()
    var open = false
        set(v) { if (field != v) { field = v; more.text = if (v) "▴" else "▾"; expand(v); if (v) fillGrid() else gridAnchor = null } }

    // 打っていないときは、候補の左にいつも小さく並べる
    private fun icon(res: Int, name: String, t: String, f: () -> Unit) = ImageView(context).apply { setImageResource(res); setColorFilter(pal.sub); scaleType = ImageView.ScaleType.CENTER; contentDescription = name; tag = t; setOnClickListener { f() } }
    private val clipBtn = icon(R.drawable.ic_clip, "コピーの履歴", "clip") { clip() }
    private val quietBtn = icon(R.drawable.ic_secret, "シークレット", "quiet") { quiet() }
    private val handBtn = icon(R.drawable.ic_both, "左手・両手・右手", "tools") { toolsOpen = !toolsOpen; last?.invoke() }
    var calc: () -> Unit = {}; var look: () -> Unit = {}; var translate: () -> Unit = {}
    private val calcBtn = icon(R.drawable.ic_calc, "電卓", "calc") { calc() }
    private val lookBtn = icon(R.drawable.ic_dict, "辞書", "look") { look() }
    private val trBtn = icon(R.drawable.ic_translate, "翻訳", "translate") { translate() }
    var emoji: () -> Unit = {}
    private val emojiBtn = icon(R.drawable.ic_emoji, "絵文字", "emojiTop") { emoji() }
    var canTranslate = false
    var stepBack: () -> Unit = {}
    private val backBtn = icon(R.drawable.ic_undo, "戻す", "stepBack") { stepBack() }
    var showBack = false
    /** 英語の配列には絵文字のキーが無いので、ここに出す */
    var showEmoji = false
    /** 辞書か翻訳を開いている */
    var lookOn = false; set(v) { field = v; paint(); chipsShown() }
    private val icons = listOf(backBtn, clipBtn, quietBtn, handBtn, calcBtn, lookBtn, emojiBtn, trBtn)
    private val gear = cell("⚙", 17f) { toolsOpen = false; settings() }.apply { tag = "settings"; contentDescription = "設定" }
    private val extra = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }  // 確定の取り消し・貼り付け・左右の選択
    private var side = "both"
    private fun paint() { clipBtn.setColorFilter(topSub); quietBtn.setColorFilter(if (quietOn) topAccent else topSub); handBtn.setColorFilter(if (toolsOpen) topAccent else topSub); calcBtn.setColorFilter(topSub); lookBtn.setColorFilter(if (lookOn) topAccent else topSub); trBtn.setColorFilter(topSub); emojiBtn.setColorFilter(topSub); backBtn.setColorFilter(topSub); gear.setTextColor(topSub) }
    /** 直前の確定を取り消せるなら、その読み。押すとかなに戻る */
    var undoable: String? = null
    var editUndo = false // 確定済み文字の削除直後は、再編集の候補と一緒に取消を表示
    var correctionNotice: String? = null
    private var correctionIndex = -1
    private val correctionColor get() = if (pal.dark) 0xFFFF9E9E.toInt() else 0xFFB91C1C.toInt()
    /** さっきコピーしたもの（あれば、打っていないときに出す） */
    var fresh: String? = null
    /** シークレット中は、打っている間も分かるように候補欄の色を変える */
    var quietOn = false; set(v) { if (field != v) { field = v; pal = Palette(context, v)
        setBackgroundColor(pal.bg); grid.setBackgroundColor(pal.bg); more.setTextColor(inkOnBar); paint() } }
    /** 候補欄の地の上に書く字の色 */
    private val inkOnBar get() = pal.ink
    private val topSub get() = pal.sub
    private val topAccent get() = pal.accent
    /** 左手・両手・右手と設定を選んでいる */
    private var toolsOpen = false
    private var last: (() -> Unit)? = null

    companion object {
        /** 長い候補どうしは、1番目と同じ所を … にして、違う所だけを見せる */
        fun differing(first: String, s: String): String {
            if (s == first || s.length <= 6) return s
            var p = first.commonPrefixWith(s).length; var q = first.commonSuffixWith(s).length.coerceAtMost(minOf(first.length, s.length) - p)
            if (p < 4) p = 0 else p -= 1; if (q < 4) q = 0 else q -= 1
            if (p > 0 && s[p].isLowSurrogate()) p--; if (q > 0 && s[s.length - q].isLowSurrogate()) q--
            return (if (p > 0) "…" else "") + s.substring(p, s.length - q) + if (q > 0) "…" else ""
        }
        const val TOOLS = 28; fun wordsHeight(lines: Int) = if (lines > 1) 30 * lines else 36 }  // 行の高さ
    init {
        setBackgroundColor(pal.bg); orientation = VERTICAL
        addView(LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL
            for (v in icons) addView(v, LayoutParams((38 * dp).toInt(), -1))
            addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; addView(extra, FrameLayout.LayoutParams(-2, -1)) }, LayoutParams(0, -1, 1f))
            addView(gear, LayoutParams((44 * dp).toInt(), -1))
        }, LayoutParams(-1, (TOOLS * dp).toInt()))
        addView(words.apply { addView(scroll, LayoutParams(0, -1, 1f)); addView(chipScroll, LayoutParams(0, -1, 1f)); addView(more, LayoutParams((40 * dp).toInt(), -1)) }, LayoutParams(-1, (wordsHeight(1) * dp).toInt()))
        grid.addView(flow)
        row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { moreShown() } }
    }

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        super.dispatchDraw(canvas)
        recordVisiblePresentation()
    }

    /** 描画された候補欄の世代を一度だけ記録する。 */
    internal fun recordVisiblePresentation() {
        // 実際に候補欄が描画されたときだけ数える。別ウィンドウの pre-draw や
        // 未表示の候補で表示回数を増やさない。
        if (presentationPending && !waiting && !folded && asking == null &&
            (scroll.visibility == View.VISIBLE && scroll.width > 0 ||
                grid.visibility == View.VISIBLE && grid.height > 0)
        ) {
            presentationPending = false
            onPresented(cands.size, shownContext)
        }
    }

    private fun cell(s: String, size: Float, on: (() -> Unit)?) = TextView(context).apply {
        text = s; textSize = size; setTextColor(inkOnBar); gravity = Gravity.CENTER; maxLines = 1
        setPadding((13 * dp).toInt(), 0, (13 * dp).toInt(), 0); minWidth = (40 * dp).toInt()
        if (on != null) { isClickable = true; setOnClickListener { on() }; val a = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)); background = a.getDrawable(0); a.recycle() }
    }

    fun show(list: List<String>, now: String, secret: Boolean, strong: Int = -1, corrected: Int = -1, candidateContext: Any? = null) {
        val typing = now == "-"; if (!typing) side = now
        if (typing || secret) toolsOpen = false
        last = { show(list, now, secret, strong, corrected, candidateContext) }
        for (v in icons + gear) v.visibility = if (secret) View.INVISIBLE else if (v === trBtn && !canTranslate || v === emojiBtn && !showEmoji || v === backBtn && !showBack) View.GONE else View.VISIBLE  // パスワード欄では出さない（高さは変えない）
        handBtn.setImageResource(when (side) { "left" -> R.drawable.ic_left; "right" -> R.drawable.ic_right; else -> R.drawable.ic_both }); paint()
        extra.removeAllViews()
        fun put(t: String, c: Int, f: () -> Unit) = cell(t, 13f, f).apply { setPadding((10 * dp).toInt(), 0, (10 * dp).toInt(), 0); setTextColor(c) }.also { extra.addView(it, LayoutParams(-2, -1)) }
        if (!secret) {
            if (toolsOpen) for ((id, n) in listOf("left" to "左手", "both" to "両手", "right" to "右手")) put(n, if (id == side) topAccent else topSub) { toolsOpen = false; hand(id) }
            else if (!typing || editUndo) {
                undoable?.let { y -> put(correctionNotice?.let { "↩ " + it.take(34) } ?: ("↩ " + if (y.length > 6) y.take(6) + "…" else y), if (correctionNotice != null) correctionColor else topAccent) { undo() }.apply { tag = "undo"; contentDescription = "確定を取り消す" } }
                if (!typing) fresh?.let { f -> put("貼り付け: " + f.trim().replace('\n', ' ').let { if (it.length > 9) it.take(9) + "…" else it }, topAccent) { recent() } }
            }
        }
        if (waiting) { later = null; return }
        if (holding && !secret) { later = { words(list, strong, corrected, candidateContext) }; return }
        later = null
        words(list, strong, corrected, candidateContext)
    }
    /** 次の候補を計算している間。今の並びを見せたまま、押しても何もしない（一瞬消えてちらつくのを防ぐ） */
    var waiting = false
    var onPresented: (Int, Any?) -> Unit = { _, _ -> }
    var onPicked: (Int, Any?) -> Unit = { _, _ -> }
    private var presentationPending = false
    private var holding = false
    private var later: (() -> Unit)? = null
    private var look0: List<Any?>? = null
    private var shownContext: Any? = null

    override fun dispatchTouchEvent(e: MotionEvent): Boolean = holdDuring(e) { super.dispatchTouchEvent(e) }
    private inline fun holdDuring(e: MotionEvent, dispatch: () -> Boolean): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) holding = true
        val handled = dispatch()
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) post { settle() }
        if (e.actionMasked == MotionEvent.ACTION_DOWN && !handled) settle()
        return handled
    }
    private fun settle() { holding = false; val f = later; later = null; f?.invoke() }
    /** 見えている字で選ぶ。押している間に並びが変わっていても、別の候補にはならない */
    private fun tap(i: Int, fromGrid: Boolean = false) {
        val s = cands.getOrNull(i); if (s == null || waiting) return
        val context = shownContext
        settle()
        if (shownContext != context) return
        val j = if (cands.getOrNull(i) == s) i else cands.indexOf(s)
        if (j < 0) return
        if (fromGrid) open = false
        onPicked(i, context)
        pick(j)
    }

    private data class Anchor(val text: String?, val offset: Int, val position: Int)
    private fun anchor(
        group: ViewGroup, position: Int, viewportSize: Int, incoming: Set<String>,
        start: (View) -> Int, end: (View) -> Int
    ): Anchor? {
        if (position == 0) return null
        val index = cands.indices.asSequence()
            .filter { it < group.childCount && cands[it] in incoming }
            .filter {
                val child = group.getChildAt(it)
                end(child) > position && start(child) < position + viewportSize
            }
            .minByOrNull { start(group.getChildAt(it)) }
        if (index == null) return Anchor(null, 0, position)
        return Anchor(cands[index], position - start(group.getChildAt(index)), position)
    }
    private fun restore(anchor: Anchor, group: ViewGroup, start: (View) -> Int): Int {
        val text = anchor.text ?: return anchor.position
        val index = cands.indexOf(text)
        if (index < 0) return anchor.position
        val child = group.getChildAt(index) ?: return anchor.position
        return start(child) + anchor.offset
    }

    private fun words(list: List<String>, strong: Int, corrected: Int, candidateContext: Any?) {
        val appearance = listOf(list, strong, corrected, inkOnBar, pal.bg, candidateContext)
        if (appearance == look0 && row.childCount == list.size) return
        val sameContext = shownContext == candidateContext && (candidateContext != null || cands == list)
        if (sameContext) {
            if (scroll.scrollX != 0 || open && grid.scrollY != 0) {
                val incoming = list.toHashSet()
                rowAnchor = rowAnchor ?: anchor(row, scroll.scrollX, scroll.width, incoming, { it.left }, { it.right })
                if (open) gridAnchor = gridAnchor ?: anchor(flow, grid.scrollY, grid.height, incoming, { it.top }, { it.bottom })
            }
        } else {
            rowAnchor = null
            gridAnchor = null
            scroll.scrollTo(0, 0)
        }
        if (list != cands || shownContext != candidateContext) { presentationPending = list.isNotEmpty(); invalidate() }
        closeAsk()
        look0 = appearance
        shownContext = candidateContext
        cands = list
        correctionIndex = corrected
        chipsShown()
        // 前の部品を使い回す（1打鍵ごとに作り直すと、そのぶん遅れる）
        while (row.childCount > list.size) row.removeViewAt(row.childCount - 1)
        while (row.childCount < list.size) { val i = row.childCount; row.addView(cell("", 18f) { tap(i) }.apply { setOnLongClickListener { ask(i) }; setPadding((9 * dp).toInt(), 0, (9 * dp).toInt(), 0); ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }) }
        val labels = list.mapIndexed { i, s ->
            val cell = row.getChildAt(i) as TextView
            if (i > 0 && cell.paint.measureText(s) > wide * .5f) differing(list[0], s) else s
        }
        val repeatedLabels = labels.groupingBy { it }.eachCount().filterValues { it > 1 }
        val fullLabels = list.toHashSet()
        list.forEachIndexed { i, s -> (row.getChildAt(i) as TextView).apply {
            val label = labels[i]
            val t = if (label in repeatedLabels || label in fullLabels || label.length >= s.length) s else label
            if (text.toString() != t) text = t
            contentDescription = if (t == s) null else s
            val on = i == strong; setTextColor(if (!on) inkOnBar else if (i == corrected) correctionColor else topAccent)  // 空白を押すとこれになる
            typeface = if (on) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        } }
        moreShown()
        if (list.isEmpty()) { if (open) open = false; return }
        if (open) fillGrid()
    }

    /** 候補を長押ししたとき、本当に消すかをその場で聞く */
    var forget: (Int) -> Unit = {}
    private var asking: View? = null
    private fun closeAsk() { val a = asking ?: return; asking = null; words.removeView(a); scroll.visibility = View.VISIBLE; more.visibility = View.INVISIBLE; moreShown(); chipsShown() }
    private fun ask(i: Int): Boolean {
        val s = cands.getOrNull(i); if (s == null || waiting) return false
        val candidateContext = shownContext
        closeAsk(); if (open) open = false
        val a = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; tag = "forget"
            addView(cell("「$s」の記憶を消す？", 15f, null).apply { gravity = Gravity.CENTER_VERTICAL; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }, LayoutParams(0, -1, 1f))
            addView(cell("消す", 16f) { closeAsk(); settle(); val j = if (cands.getOrNull(i) == s) i else cands.indexOf(s); if (j >= 0 && !waiting && shownContext == candidateContext) forget(j) }.apply { tag = "forgetYes"; setTextColor(correctionColor); typeface = android.graphics.Typeface.DEFAULT_BOLD }, LayoutParams(-2, -1))
            addView(cell("やめる", 16f) { closeAsk() }.apply { tag = "forgetNo" }, LayoutParams(-2, -1)) }
        asking = a; scroll.visibility = View.GONE; more.visibility = View.GONE; words.addView(a, 0, LayoutParams(0, -1, 1f))
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); return true
    }

    private val wide get() = if (scroll.width > 0) scroll.width else resources.displayMetrics.widthPixels - (40 * dp).toInt()
    /** 入りきらないときだけ、広げる印を出す。場所は空けておき、候補の並びは動かさない */
    private fun moreShown() { if (asking != null) return; more.visibility = if (open || cands.isNotEmpty() && row.width > scroll.width && scroll.width > 0) View.VISIBLE else View.INVISIBLE }
    /** 広げた一覧。選んだら閉じてキーに戻る（次の候補は候補欄に出す） */
    private fun fillGrid() {
        flow.removeAllViews(); if (gridAnchor == null) grid.scrollTo(0, 0)
        cands.forEachIndexed { i, s -> flow.addView(cell(s, 19f) { tap(i, fromGrid = true) }.apply { setOnLongClickListener { ask(i) }; setTextColor(if (i == correctionIndex) correctionColor else pal.ink); background = GradientDrawable().apply { cornerRadius = 8 * dp; setColor(pal.key) } }) }
    }

    /**
     * 候補の並び。1段なら横に続ける。2段なら、見えている幅に上の段、下の段の順に詰め、残りは横に送った先へ同じように並べる。
     * 段の右に空きが残ったら、後ろの短い候補で埋める。見えている幅より長い候補だけ、真ん中を … にする（広げた一覧では全部見える）
     */
    private class Rows(c: Context) : ViewGroup(c) {
        var lines = 1; set(v) { field = v; requestLayout() }
        private var page = 0
        override fun onMeasure(ws: Int, hs: Int) {
            page = MeasureSpec.getSize(ws).takeIf { it > 0 } ?: (parent as? View)?.measuredWidth?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            val h = MeasureSpec.getSize(hs); setMeasuredDimension(run(h, false).coerceAtLeast(page), h)
        }
        private fun run(h: Int, put: Boolean): Int {
            val lh = h / lines; val used = ArrayList<Int>(); var end = 0   // used: 段ごとに、どこまで埋まったか（ページ×段）
            for (i in 0 until childCount) {
                val v = getChildAt(i)
                if (!put) v.measure(MeasureSpec.makeMeasureSpec(page, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(lh, MeasureSpec.EXACTLY))
                val w = v.measuredWidth
                val r = if (lines == 1) 0 else used.indexOfFirst { it + w <= page }.let { if (it < 0) used.size else it }
                while (used.size <= r) used += 0
                val x = r / lines * page + used[r]; val y = r % lines * lh
                if (put) v.layout(x, y, x + w, y + lh)
                used[r] += w; end = maxOf(end, x + w)
            }
            return end
        }
        override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { run(b - t, true) }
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
