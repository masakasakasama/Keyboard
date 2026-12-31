package app.mozckbd

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/** キーの上に出す絵文字検索。検索語はキーボード内の入力欄で受け取る。 */
@SuppressLint("ViewConstructor")
class EmojiSearchPanel(
    c: Context,
    private val prefs: Prefs,
    private val put: (String) -> Unit,
    private val closed: () -> Unit,
    moved: (Int, Int, Int, Int) -> Unit
) : LinearLayout(c) {
    private val dp = resources.displayMetrics.density
    private var pal = Palette(c)
    private var matches: List<String> = emptyList()
    val field = InnerField(c, { fill() }, { pickFirst() }, moved).apply {
        tag = "emojiSearchField"
        hintText = "日本語・English・Deutsch"
        textSize = 17f
        setSingleLine(true)
        setPadding(px(12), 0, px(8), 0)
    }
    private val closeButton = TextView(c).apply {
        text = "閉じる"
        tag = "emojiSearchClose"
        gravity = Gravity.CENTER
        setPadding(px(12), 0, px(12), 0)
        setOnClickListener { close() }
    }
    private val status = TextView(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        textSize = 14f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setPadding(px(8), 0, px(8), 0)
    }
    private val results = LinearLayout(c)
    private val scroll = HorizontalScrollView(c).apply {
        isHorizontalScrollBarEnabled = false
        addView(results, FrameLayout.LayoutParams(-2, -1))
    }

    init {
        orientation = VERTICAL
        visibility = View.GONE
        isClickable = true
        setPadding(px(4), px(4), px(4), 0)
        addView(LinearLayout(c).apply {
            addView(field, LayoutParams(0, -1, 1f))
            addView(closeButton, LayoutParams(-2, -1).apply { marginStart = px(4) })
        }, LayoutParams(-1, px(48)))
        addView(status, LayoutParams(-1, px(48)))
        addView(scroll, LayoutParams(-1, px(48)))
    }

    private fun px(value: Int) = (value * dp + .5f).toInt()
    private fun round(color: Int) = GradientDrawable().apply {
        cornerRadius = px(9).toFloat()
        setColor(color)
    }

    fun open() {
        if (visibility == View.VISIBLE) return
        pal = Palette(context, prefs.quiet)
        setBackgroundColor(pal.bg)
        field.setTextColor(pal.ink)
        field.setHintTextColor(pal.sub)
        field.background = round(pal.key).apply { setStroke(px(1), pal.accent) }
        closeButton.setTextColor(pal.ink)
        closeButton.background = round(pal.func)
        status.setTextColor(pal.sub)
        visibility = View.VISIBLE
        field.set("")
        fill()
    }

    fun close() {
        if (visibility != View.VISIBLE) return
        visibility = View.GONE
        field.set("")
        matches = emptyList()
        results.removeAllViews()
        closed()
    }

    fun pickFirst(): Boolean {
        val first = matches.firstOrNull() ?: return false
        return pick(first)
    }

    private fun pick(emoji: String): Boolean {
        if (visibility != View.VISIBLE || emoji !in matches) return false
        if (!prefs.quiet) prefs.emojiRecent = (listOf(emoji) + prefs.emojiRecent.filter { it != emoji }).take(40)
        close()
        put(emoji)
        return true
    }

    private fun fill() {
        if (visibility != View.VISIBLE) return
        val query = field.buf.toString().trim()
        matches = if (query.isEmpty()) emptyList() else EmojiSearch.find(context, query)
        results.removeAllViews()
        scroll.scrollTo(0, 0)
        status.visibility = if (matches.isEmpty()) View.VISIBLE else View.GONE
        scroll.visibility = if (matches.isEmpty()) View.GONE else View.VISIBLE
        if (matches.isEmpty()) {
            status.text = if (query.isEmpty()) "絵文字の名前を入力" else "絵文字が見つかりません"
            return
        }
        for (emoji in matches) {
            results.addView(TextView(context).apply {
                text = emoji
                tag = "emojiSearchResult"
                textSize = 25f
                gravity = Gravity.CENTER
                setTextColor(pal.ink)
                background = round(pal.key)
                setOnClickListener { pick(emoji) }
            }, LayoutParams(px(48), -1).apply { marginEnd = px(4) })
        }
    }
}
