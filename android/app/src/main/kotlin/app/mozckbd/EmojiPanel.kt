package app.mozckbd

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView

/** 絵文字の一覧。下の見出しで種類を選び、押すと入る。先頭は最近使ったもの。 */
@SuppressLint("ViewConstructor")
class EmojiPanel(c: Context, private val prefs: Prefs, private val put: (String) -> Unit, private val back: () -> Unit, private val shown: (Boolean) -> Unit = {}, private val search: () -> Unit = {}) : LinearLayout(c) {
    private var pal = Palette(c); private val dp = resources.displayMetrics.density
    /** 見出し TAB 絵文字を空白区切り。端末の文字に無い絵文字は出さない */
    private val groups by lazy {
        val p = Paint()
        c.assets.open("emoji.tsv").bufferedReader().readLines().filter { it.isNotEmpty() }.map { l -> val (h, e) = l.split('\t'); h to e.split(' ').filter(p::hasGlyph) }
    }
    private var at = 0; private var list: List<String> = emptyList()
    private val tabs = LinearLayout(c)
    private val adapter = object : BaseAdapter() {
        override fun getCount() = list.size
        override fun getItem(i: Int) = list[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, v: View?, g: ViewGroup): View = ((v as? TextView) ?: TextView(context).apply { textSize = 25f; gravity = Gravity.CENTER; setTextColor(pal.ink); minHeight = (45 * dp).toInt() }).apply { text = list[i] }
    }
    val grid = GridView(c).apply {
        numColumns = 8; isVerticalScrollBarEnabled = false
        setOnItemClickListener { _, _, i, _ -> list.getOrNull(i)?.let { e -> put(e); if (!prefs.quiet) prefs.emojiRecent = (listOf(e) + prefs.emojiRecent.filter { it != e }).take(40) } }
    }

    private fun key(s: String, d: String, f: () -> Unit) = TextView(context).apply { text = s; textSize = 14f; gravity = Gravity.CENTER; setTextColor(pal.ink); contentDescription = d; background = GradientDrawable().apply { cornerRadius = 9 * dp; setColor(pal.func) }; setOnClickListener { f() } }
    private val searchKey = key("絵文字を検索", "絵文字を検索", search).apply { tag = "emojiSearch" }
    private val ends = listOf(key("戻る", "絵文字を閉じる") { close() }, key("⌫", "1つ消す") { back() })

    init {
        orientation = VERTICAL; setBackgroundColor(pal.bg); visibility = View.GONE; isClickable = true
        addView(searchKey, LayoutParams(-1, (42 * dp).toInt()).apply {
            val m = (3 * dp).toInt()
            setMargins(m, m, m, m)
        })
        addView(grid, LayoutParams(-1, 0, 1f)); grid.adapter = adapter
        addView(LinearLayout(c).apply { addView(ends[0], end(56)); addView(tabs, LayoutParams(0, -1, 1f)); addView(ends[1], end(56)) }, LayoutParams(-1, (44 * dp).toInt()))
    }
    private fun end(w: Int) = LayoutParams((w * dp).toInt(), -1).apply { val m = (3 * dp).toInt(); setMargins(m, m, m, m) }

    fun open() { pal = Palette(context, prefs.quiet); setBackgroundColor(pal.bg); for (b in ends + searchKey) { b.setTextColor(pal.ink); (b.background as GradientDrawable).setColor(pal.func) }; visibility = View.VISIBLE; shown(true); show(if (prefs.emojiRecent.isEmpty()) 1 else 0) }
    fun close() { if (visibility == View.VISIBLE) { visibility = View.GONE; shown(false) } }
    private fun show(i: Int) {
        at = i; list = if (i == 0) prefs.emojiRecent else groups[i - 1].second
        tabs.removeAllViews()
        for ((n, h) in (listOf("🕘") + groups.map { it.first }).withIndex()) tabs.addView(TextView(context).apply {
            text = h; textSize = 18f; gravity = Gravity.CENTER; setTextColor(if (n == at) pal.accent else pal.sub); alpha = if (n == at) 1f else .55f; tag = "emoji$n"
            setOnClickListener { show(n) }
        }, LayoutParams(0, -1, 1f))
        adapter.notifyDataSetChanged(); grid.setSelection(0)
    }
}
