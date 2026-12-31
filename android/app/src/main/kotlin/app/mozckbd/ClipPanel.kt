package app.mozckbd

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** コピーしたものの一覧。押すと貼り付け、長押しで1つ消す。 */
@SuppressLint("ViewConstructor")
class ClipPanel(c: Context, private val clips: Clips, private val paste: (Clips.Item) -> Unit, private val secretOff: () -> Unit, private val shotsOn: () -> Unit) : ScrollView(c) {
    private val pal = Palette(c); private val dp = resources.displayMetrics.density
    private val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private var sure = false

    init { setBackgroundColor(pal.bg); visibility = View.GONE; isClickable = true; addView(box) }

    private fun round(color: Int) = GradientDrawable().apply { cornerRadius = 9 * dp; setColor(color) }
    private fun label(s: String, size: Float, color: Int = pal.ink) = TextView(context).apply { text = s; textSize = size; setTextColor(color); val p = (10 * dp).toInt(); setPadding(p, p, p, p) }

    var shown: (Boolean) -> Unit = {}
    fun open() { sure = false; shown(true); visibility = View.VISIBLE; fill(); scrollTo(0, 0) }
    fun close() { shown(false); visibility = View.GONE; box.removeAllViews() }

    fun fill() {
        if (visibility != View.VISIBLE) return
        box.removeAllViews(); val m = (3 * dp).toInt()
        val items = clips.items
        box.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("押すと貼り付け・長押しで消す（3時間で自動削除）", 12f, pal.sub), LinearLayout.LayoutParams(0, -2, 1f))
            if (items.isNotEmpty()) addView(label(if (sure) "本当に全部消す" else "全部消す", 13f, pal.accent).apply { setOnClickListener { if (sure) clips.clear() else { sure = true; fill() } } })
        })
        // 記録が止まっている理由と、その場で直すボタン
        if (clips.secret) box.addView(notice("シークレット中なので、コピーもスクショも記録していません。", "終了する") { secretOff(); fill() })
        else if (clips.unsure) box.addView(notice("セキュアフォルダのものを混ぜないため、記録を止めています。「使用状況へのアクセス」でFudeをオンにしてください。", "許可する") {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        else if (!clips.shotsOn) box.addView(notice("スクショはまだ記録していません。", "オンにする") { shotsOn() })
        clips.problem?.let { box.addView(notice(it, "写真を許可") { shotsOn() }) }
        if (items.isEmpty()) box.addView(label("まだ何もありません。文字や画像をコピーすると、ここに残ります。", 14f))
        for (pair in items.chunked(2)) box.addView(LinearLayout(context).apply {
            for (i in pair) addView(card(i), LinearLayout.LayoutParams(0, (78 * dp).toInt(), 1f).apply { setMargins(m, m, m, m) })
            if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(m, m, m, m) })
        })
    }

    private fun notice(s: String, button: String, f: () -> Unit) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL; background = round(pal.func)
        addView(label(s, 13f), LinearLayout.LayoutParams(0, -2, 1f))
        addView(label(button, 14f, pal.accent).apply { tag = "notice"; setTypeface(typeface, android.graphics.Typeface.BOLD); setOnClickListener { f() } })
    }

    private fun card(i: Clips.Item): View {
        val v = if (i.isImage) ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; contentDescription = "画像"; clips.thumb(i, (180 * dp).toInt()) { setImageBitmap(it) } }
        else label(i.text!!.trim().take(200), 14f).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END }
        return v.apply { tag = i.id; background = round(pal.key); setOnClickListener { if (i in clips.items) paste(i) else fill() }; setOnLongClickListener { clips.remove(i); true } }
    }
}
