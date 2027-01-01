package app.mozckbd

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

enum class Layout(val kind: String) { KANA("kana"), ROMAJI("romaji"), ENGLISH("english"), SYMBOL("symbol"), NUMBER("symbol");
    /** 数字と記号の画面。指の学習も予測もしない */
    val sym get() = this == SYMBOL || this == NUMBER
    /** 電卓と同じ、横5列の画面 */
    val pad get() = this == KANA || this == NUMBER
}

/** 1つのキー。chars は [中央, 左, 上, 右, 下]（フリック）。act があれば機能キー。 */
class Key(val id: String, val label: String, val col: Float, val row: Int, val w: Float = 1f, val chars: List<String> = emptyList(), val act: String? = null, val repeat: Boolean = false, val alts: List<String> = emptyList(), val h: Float = 1f) {
    val rect = RectF()
}

/** 空白キーを滑らせたとき、カーソルが1字動く距離 */
private const val SLIDE_DP = 8f
/** 上下に1行動く距離 */
private const val ROW_DP = 24f

class Palette(c: Context, secret: Boolean = false) {
    val dark = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    /** シークレット中の色。暗い画面は、利用者が見本から選んだもの（真っ黒の地に、紫のふちと改行）。明るい画面は、うすい紫 */
    private val s = if (!secret) null else if (dark) intArrayOf(0xFF050507.toInt(), 0xFF1A191F.toInt(), 0xFF0C0B10.toInt(), 0xFFF3F0FA.toInt(), 0xFFAFA6C4.toInt(), 0xFFB79CF2.toInt(), 0xFF1E1040.toInt())
        else intArrayOf(0xFFE2D8F5.toInt(), 0xFFFBF9FF.toInt(), 0xFFC9BBE7.toInt(), 0xFF23133F.toInt(), 0xFF5A4488.toInt(), 0xFF6B3FC4.toInt(), 0xFFFFFFFF.toInt())
    /** キーのふち。0 なら無し */
    val edge = if (secret && dark) 0xFF4B3F6B.toInt() else 0
    val bg = s?.get(0) ?: c.getColor(if (dark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_100)
    val key = s?.get(1) ?: c.getColor(if (dark) android.R.color.system_neutral1_700 else android.R.color.system_neutral1_0)
    val func = s?.get(2) ?: c.getColor(if (dark) android.R.color.system_neutral2_800 else android.R.color.system_neutral2_200)
    val ink = s?.get(3) ?: c.getColor(if (dark) android.R.color.system_neutral1_50 else android.R.color.system_neutral1_900)
    val sub = s?.get(4) ?: c.getColor(if (dark) android.R.color.system_neutral2_300 else android.R.color.system_neutral2_600)
    val accent = s?.get(5) ?: c.getColor(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
    val onAccent = s?.get(6) ?: c.getColor(if (dark) android.R.color.system_accent1_800 else android.R.color.system_accent1_0)
}

@SuppressLint("ViewConstructor")
class KeyboardView(c: Context, private val prefs: Prefs, private val listener: Listener) : View(c) {
    interface Listener {
        /** x, y は英語の打ち間違い修正に使う指の位置（キー幅が単位。無いときは -1） */
        fun onText(s: String, x: Float, y: Float)
        fun onAction(a: String)
    }

    var layout = Layout.KANA
        set(v) { if (field != v) { flush(); flicks.values.forEach { it.discard() }; field = v; page = 0; marked = false; keys = make(v); place(); prev.clear() }; invalidate() }
    /** 英字のキーボードをドイツ語の配列（QWERTZ と ä ö ü ß）にする */
    var german = false; set(v) { if (field != v) { flush(); field = v; keys = make(layout); place(); prev.clear(); invalidate() } }
    private val wideRow get() = german && layout == Layout.ENGLISH
    private val kind get() = if (wideRow) "german" else layout.kind
    var padSwitch = false                                       // かなから開いた数字。電卓型と横並びを切り替えられる
    var jaSymbols = false                                       // 記号の画面を日本語から開いた
    /** メールの欄なら "@"、URL の欄なら "/"。空白の両側を、コンマと ? の代わりに、これと . にする */
    var extra = ""; set(v) { if (field != v) { field = v; if (layout == Layout.ENGLISH) { flush(); keys = make(layout); place() } } }
    // 数字の欄など、記号の画面のままにする
    var stay = false; set(v) { if (v && !field) touchOverlap.clear(); field = v }
    private var marked = false                                  // 記号の画面で何か打った
    var composing = false; set(v) { if (field != v) { field = v; invalidate() } }
    private var page = 0                                        // 記号の画面の1枚目・2枚目
    var shift = 0; set(v) { field = v; invalidate() }          // 0 なし / 1 次の1字 / 2 固定
    var enterLabel = "↵"; set(v) { field = v; invalidate() }
    var jaLetters = true; set(v) { if (field != v) { field = v; if (layout.sym) { flush(); keys = make(layout); place() } } }   // 記号の画面から戻る先が日本語か
    var spaceLabel = "空白"; set(v) { field = v; invalidate() }
    /** 今の操作のもとになった、指を離した時刻。長押しの繰り返しなどでは 0 */
    var touchedAt = 0L
    var quiet = false; set(v) { if (v && !field) { discardFlicks(); touchOverlap.clear() }; field = v } // 学習だけしない（当たり判定の補正は使う）
    // パスワード欄。学習も予測もしない
    var secret = false; set(v) { if (v && !field) { discardFlicks(); touchOverlap.clear() }; field = v }
    private var pal = Palette(c)
    /** シークレット中の色にする */
    var tint = false; set(v) { if (field != v) { field = v; pal = Palette(context, v); invalidate() } }
    private val dp = resources.displayMetrics.density
    private var strip = stripOn(context, prefs)   // 数字の段があるか。keys を作る前に決める（後だと、最初に開いたとき数字が出ない）
    private var keys = make(layout)
    private val models = HashMap<String, TouchModel>()
    private val flicks = HashMap<String, FlickProfile>()
    private val touchOverlap = TouchOverlap()
    private val counters = HashMap<String, InputCounters>()
    private var statsGeneration = prefs.statsGen
    private var gen = prefs.touchGen
    private val priors = HashMap<String, KeyPrior>()
    private val prev = ArrayList<String>()
    private val main = Handler(Looper.getMainLooper())
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    private inner class Press(val key: Key, val x: Float, val y: Float, val since: Long, val overlap: Boolean) {
        val useOverlap get() = overlap && prefs.hand == "both"
        val flickLevel = prefs.flickSensitivity
        val flickDistance = InputLevels.flickDp(flickLevel) * dp
        var peak = 0f
        var slide = false
        var ready = false
        var fromY = y
        var atY = y
        var down = false
        var from = x
        var at = x
        var dir = 0
        var dx = 0f
        var dy = 0f
        var alt = -1
        var hold: Runnable? = null
        var repeated = false
        var tick: Runnable? = null
    }
    private val presses = LinkedHashMap<Int, Press>()

    // ---- 配列 ----
    /** 言語の切り替え。どの配列でも、いちばん下の左端に置く。記号の画面では、同じ場所が「文字に戻る」になる */
    private fun lang(label: String, w: Float = 1.25f) = f("abc", label, 0f, 3, w)
    /** 上の数字の段。記号の画面では、別の記号を出す（切り替えても、下のキーの位置が動かないように、どの画面にも置く） */
    private fun make(l: Layout): List<Key> = build(l) + if (!strip) emptyList() else (if (l == Layout.NUMBER) "+-*/=%#:,." else "1234567890").mapIndexed { i, c ->
        val w = if (l.pad) .5f else if (wideRow) 1.1f else 1f; Key(c.toString(), c.toString(), i * w, -1, w, listOf(c.toString())) }
    /** 設定や画面の向きが変わったら、数字の段を出し入れする */
    fun sync() { val on = stripOn(context, prefs); if (on != strip) { strip = on; flush(); keys = make(layout); requestLayout(); place() } }
    private fun build(l: Layout): List<Key> = when (l) {
        // 左列 戻す ← 123（テンキー） ABC（絵文字は上のアイコンの行）、右列 ⌫ → 空白 改行
        Layout.KANA -> listOf(f("undo", "戻す", 0f, 0), f("slideL", "←", 0f, 1, repeat = true), f("pad", "123", 0f, 2), lang("ABC", 1f)) + listOf(
            k("あ", 1f, 0, "あいうえお"), k("か", 2f, 0, "かきくけこ"), k("さ", 3f, 0, "さしすせそ"),
            k("た", 1f, 1, "たちつてと"), k("な", 2f, 1, "なにぬねの"), k("は", 3f, 1, "はひふへほ"),
            k("ま", 1f, 2, "まみむめも"), k("や", 2f, 2, "や「ゆ」よ"), k("ら", 3f, 2, "らりるれろ"),
            Key("゛", "゛゜小", 1f, 3, act = "mod"), k("わ", 2f, 3, "わをんー〜"), Key("、", "、。？！", 3f, 3, chars = listOf("、", "。", "？", "！", "…"))) + right()
        // 123：電卓の並びの数字。記号はフリックで出す。123 を押したのと同じ場所で文字に戻り、左下はどの画面でも言語の切り替え
        Layout.NUMBER -> listOf(f("flat", "横並び", 0f, 0), f("slideL", "←", 0f, 1, repeat = true), f("abc", if (jaLetters) "あいう" else "ABC", 0f, 2), f("lang", if (jaLetters) "ABC" else "あいう", 0f, 3)) + listOf(
            n("1☆♪→", 1f, 0), n("2¥$€", 2f, 0), n("3%°#", 3f, 0), n("4○＊・", 1f, 1), n("5+×÷", 2f, 1), n("6<=>", 3f, 1),
            n("7「」：", 1f, 2), n("8〒々〆", 2f, 2), n("9^|\\", 3f, 2), n("()[]", 1f, 3, "()[]"), n("0〜…", 2f, 3), n(".,-/", 3f, 3, ".,-/")) + right()
        Layout.ROMAJI -> (row("qwertyuiop", 0, 0f) + row("asdfghjkl", 1, 0f) + Key("-", "ー", 9f, 1, chars = listOf("-")) + f("left", "◀", 0f, 2, 1.5f, true) + row("zxcvbnm", 2, 1.5f) + f("back", "⌫", 8.5f, 2, 1.5f, true) +
            lang("ABC") + f("sym", "123", 1.25f, 3, 1.25f) + f("emoji", "😀", 2.5f, 3, 1.25f) + Key(",", "、", 3.75f, 3, chars = listOf("、")) + f("space", "空白", 4.75f, 3, 2f) + Key(".", "。", 6.75f, 3, chars = listOf("。")) + f("enter", "↵", 7.75f, 3, 2.25f))
            .map { Key(it.id, it.label, it.col, it.row, it.w, it.chars, it.act, it.repeat) }
        // 下の段は英語と同じ場所。上の3段は、横を11に分ける
        Layout.ENGLISH -> if (german) row("qwertzuiopü", 0, 0f) + row("asdfghjklöä", 1, 0f) + f("shift", "⇧", 0f, 2, 1.5f) + row("yxcvbnmß", 2, 1.5f) + f("back", "⌫", 9.5f, 2, 1.5f, true) + bottom().map { Key(it.id, it.label, it.col * 1.1f, it.row, it.w * 1.1f, it.chars, it.act, it.repeat, it.alts) }
            else row("qwertyuiop", 0, 0f) + row("asdfghjkl", 1, .5f) + f("shift", "⇧", 0f, 2, 1.5f) + row("zxcvbnm", 2, 1.5f) + f("back", "⌫", 8.5f, 2, 1.5f, true) + bottom()
        // 123 と #+=。日本語（ローマ字）から開いたときは、？ ！ などを全角にする（半角の ? は出さない）
        Layout.SYMBOL -> when {
            // 数字が上の段にあるときは、そのぶん記号を1段多く出す
            page == 0 -> row(if (!strip) "1234567890" else if (jaSymbols) "［］｛｝#%^*+=" else "[]{}#%^*+=", 0, 0f) + row(if (jaSymbols) "-/：@（）「」¥&" else "-/:;()¥&@\"", 1, 0f)
            strip -> row("§°±×÷≠≈†…–", 0, 0f) + row(if (jaSymbols) "_；｜～＜＞『』【】" else "_\\|~<>$€£•", 1, 0f)
            else -> row(if (jaSymbols) "［］｛｝#%^*+=" else "[]{}#%^*+=", 0, 0f) + row(if (jaSymbols) "_；｜～＜＞『』【】" else "_\\|~<>$€£•", 1, 0f)
        } + (if (jaSymbols) "。、？！・" else ".,?!'").mapIndexed { i, c -> Key(c.toString(), c.toString(), 1.5f + i * 1.4f, 2, 1.4f, listOf(c.toString()), alts = ALTS[c]?.map { it.toString() } ?: emptyList()) } +
            f("more", if (page == 0) "#+=" else "123", 0f, 2, 1.5f) + f("back", "⌫", 8.5f, 2, 1.5f, true) +
            // 文字の画面と同じ並び・同じ幅。切り替えても、地球・絵文字・空白の位置は動かない
            f("lang", if (jaLetters) "ABC" else "あいう", 0f, 3, 1.25f) + f("abc", if (jaLetters) "あいう" else "ABC", 1.25f, 3, 1.25f) + f("emoji", "😀", 2.5f, 3, if (jaLetters) 1.25f else 1.1f) + (if (padSwitch) listOf(f("pad", "電卓型", 3.75f, 3, 1.35f), f("space", "空白", 5.1f, 3, 2.65f)) else if (jaLetters) listOf(f("space", "空白", 3.75f, 3, 4f)) else listOf(f("space", "空白", 3.6f, 3, 4.15f))) + f("enter", "↵", 7.75f, 3, 2.25f)
    }
    private fun bottom(): List<Key> {
        // ふつうの欄は , と ? を空白の左に並べる。URL・メールの欄は空白の両側
        val plain = extra.isEmpty()
        val punctuation = if (plain) {
            side(",", listOf("'", ".", "\"", "-"), 2.5f, .75f) + side("?", listOf("!", ".", ":"), 3.25f, .75f)
        } else {
            side(extra, listOf("_", "-"), 2.5f) + side(".", listOf(".com", ".jp", ","), 6.65f)
        }
        return listOf(lang("あいう"), f("sym", "123", 1.25f, 3, 1.25f)) + punctuation +
            // ふつうの欄は , と ? を細くして、空白を広くする
            if (plain) listOf(f("space", "space", 4f, 3, 3.75f), f("enter", "↵", 7.75f, 3, 2.25f))
            else listOf(f("space", "space", 3.6f, 3, 3.05f), f("enter", "↵", 7.75f, 3, 2.25f))
    }
    /** 空白の横の記号。長押しでほかの記号 */
    private fun side(c: String, alts: List<String>, col: Float, w: Float = 1.1f) = listOf(Key(c, c, col, 3, w, listOf(c), alts = alts))
    private fun right() = listOf(f("back", "⌫", 4f, 0, repeat = true), f("slideR", "→", 4f, 1, repeat = true), f("space", "空白", 4f, 2), f("enter", "↵", 4f, 3))
    /** 数字のキー。s は [中央, 左, 上, 右]。無い向きは中央の字 */
    private fun n(s: String, col: Float, r: Int, label: String = s.take(1)) = Key(s.take(1), label, col, r, chars = List(5) { (s.getOrNull(it) ?: s[0]).toString() })
    private fun k(id: String, col: Float, r: Int, s: String) = Key(id, id, col, r, chars = s.map { it.toString() })
    private fun f(id: String, label: String, col: Float, r: Int, w: Float = 1f, repeat: Boolean = false) = Key(id, label, col, r, w, act = id, repeat = repeat)
    private fun row(s: String, r: Int, from: Float) = s.mapIndexed { i, ch -> Key(ch.toString(), ch.toString(), from + i, r, chars = listOf(ch.toString()), alts = ALTS[ch]?.map { it.toString() } ?: emptyList()) }

    override fun onMeasure(ws: Int, hs: Int) = setMeasuredDimension(MeasureSpec.getSize(ws), (totalHeight(context, prefs) * dp).toInt())
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = place()
    override fun onConfigurationChanged(n: Configuration?) { pal = Palette(context, tint); invalidate() }

    /** 片手のときは、その手の側に寄せて幅を狭める */
    fun place() {
        touchOverlap.clear()
        if (width == 0) return
        val cols = if (layout.pad) 5f else if (wideRow) 11f else 10f
        val one = prefs.hand != "both"; val w = width * prefs.wide / 100f * if (one) .84f else 1f
        val x0 = when (prefs.hand) { "right" -> width - w; "left" -> 0f; else -> (width - w) / 2 }
        val u = (w - 6 * dp) / cols; val rh = (height - 8 * dp) / if (strip) 4 + STRIP else 4f; val y0 = 4 * dp + if (strip) STRIP * rh else 0f
        for (k in keys) k.rect.set(x0 + 3 * dp + k.col * u, if (k.row < 0) 4 * dp else y0 + k.row * rh, x0 + 3 * dp + (k.col + k.w) * u, if (k.row < 0) y0 else y0 + (k.row + k.h) * rh)
        invalidate()
    }

    override fun onDraw(cv: Canvas) {
        fill.color = pal.bg; cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)  // 拡大表示のため切り抜きを外してあるので、自分の範囲だけ塗る
        val gap = (if (layout.pad) 3 else 2.5f).toFloat() * dp
        for (k in keys) {
            val p = presses.values.lastOrNull { it.key === k }
            val r = RectF(k.rect).apply { inset(gap, gap + dp) }
            if (moving && k.act != "space") {   // カーソルを動かしている間は、iPhone と同じくキーの字を消して薄くする
                fill.color = if (k.act == null || k.act == "mod") pal.key else pal.func; fill.alpha = 90; cv.drawRoundRect(r, 9 * dp, 9 * dp, fill); fill.alpha = 255; edge(cv, r, 9 * dp, 130); continue
            }
            fill.color = when { p != null -> pal.accent; k.act == "enter" -> pal.accent; k.act != null && k.act != "mod" -> pal.func; else -> pal.key }
            cv.drawRoundRect(r, 9 * dp, 9 * dp, fill)
            val lit = p != null || k.act == "enter"; if (!lit) edge(cv, r, 9 * dp)
            text.color = if (lit) pal.onAccent else pal.ink
            val s = when {
                p != null && k.chars.isNotEmpty() -> cased(k.chars[p.dir.coerceAtMost(k.chars.size - 1)])
                k.act == "enter" -> enterLabel
                k.act == "mod" && !composing -> "^_^"
                p != null && p.dir == 2 && k.id == "abc" -> "☆123"
                k.act == "space" -> if (moving) "カーソル" else spaceLabel
                k.act == "shift" -> if (shift == 2) "⇪" else "⇧"
                else -> cased(k.label)
            }
            if (k.act == "shift" && shift > 0) text.color = pal.accent
            if (k.alts.isNotEmpty() && k.alts[0].length == 1 && k.act == null && p == null && layout == Layout.ENGLISH && !(strip && k.alts[0][0].isDigit())) {  // 長押しで出る字を小さく示す
                val c = text.color; text.color = pal.sub; text.textSize = 10.5f * dp; cv.drawText(k.alts[0], r.right - 7 * dp, r.top + 11.5f * dp, text); text.color = c
            }
            val subs = if (layout == Layout.NUMBER && k.act == null && k.label.length == 1 && p == null) k.chars.drop(1).filter { it != k.chars[0] }.joinToString("") else ""
            if (subs.isNotEmpty()) {  // フリックで出るものを小さく示す
                val c = text.color; text.color = pal.sub; text.textSize = 11f * dp; cv.drawText(subs, r.centerX(), if (k.act != null) r.top + 14 * dp else r.bottom - 7 * dp, text); text.color = c; if (k.act == null) r.offset(0f, -5 * dp) else r.offset(0f, 5 * dp)
            }
            if ((k.id == "lang" || k.id == "abc" && !layout.sym) && p == null) { globe(cv, r.centerX(), r.top + 13 * dp); r.offset(0f, 8 * dp) }
            if (k.act == "space" && tint && !moving) {   // 色だけに頼らず、字でも示す
                val c = text.color; text.color = if (p != null) pal.onAccent else if (pal.dark) pal.accent else pal.sub; text.textSize = 9.5f * dp; cv.drawText("シークレット", r.centerX(), r.bottom - 6 * dp, text); text.color = c; r.offset(0f, -5 * dp)
            }
            val big = k.act == null && s.length == 1
            text.textSize = (if (k.row < 0) 18f else if (big) (if (p != null) 27f else 23f) else if (s.length == 1) 20f else 14f) * dp
            val tw = text.measureText(s); if (tw > r.width() - 4 * dp) text.textSize *= (r.width() - 4 * dp) / tw  // せまくしても、はみ出さない
            cv.drawText(s, r.centerX(), r.centerY() - (text.ascent() + text.descent()) / 2, text)
        }
        if (!layout.pad) for (p in presses.values) if (p.key.act == null) drawPopup(cv, p)
        menu?.let { m ->   // 地球の長押しで出る、言語の一覧
            fill.color = pal.key; fill.setShadowLayer(5 * dp, 0f, dp, 0x66000000); cv.drawRoundRect(m, 12 * dp, 12 * dp, fill); fill.clearShadowLayer(); edge(cv, m, 12 * dp)
            for ((i, l) in LANGS.withIndex()) {
                val r = item(m, i); val on = i == (if (at >= 0) at else now())
                if (on) { fill.color = if (at >= 0) pal.accent else pal.func; r.inset(3 * dp, 3 * dp); cv.drawRoundRect(r, 9 * dp, 9 * dp, fill) }
                text.color = if (on && at >= 0) pal.onAccent else pal.ink; text.textSize = 17 * dp
                cv.drawText(l.second, r.centerX(), r.centerY() - (text.ascent() + text.descent()) / 2, text)
            }
        }
    }
    // ---- 言語の一覧 ----
    /** 開いている一覧の場所。at は指のある行（-1 はどこでもない） */
    private var menu: RectF? = null
    private var at = -1
    val menuOpen get() = menu != null
    private fun now() = if (!(if (layout.sym) !jaLetters else layout == Layout.ENGLISH)) 0 else if (german) 2 else 1
    private fun item(m: RectF, i: Int) = (m.height() / LANGS.size).let { RectF(m.left, m.top + it * i, m.right, m.top + it * (i + 1)) }
    private fun pickAt(x: Float, y: Float) = menu?.let { m -> LANGS.indices.firstOrNull { item(m, it).contains(x, y) } } ?: -1
    private fun isGlobe(k: Key) = k.id == "lang" || k.id == "abc" && !layout.sym
    private fun openMenu(k: Key) {
        val h = minOf(46 * dp * LANGS.size, k.rect.top - 4 * dp); val b = k.rect.top - 2 * dp
        menu = RectF(k.rect.left + 2 * dp, b - h, k.rect.left + 142 * dp, b).also { if (it.right > width - 4 * dp) it.offset(width - 4 * dp - it.right, 0f) }; at = -1
        if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); invalidate()
    }
    private fun closeMenu(i: Int) { menu = null; at = -1; invalidate(); if (i >= 0) listener.onAction("lang:" + LANGS[i].first) }
    /** 画面テスト用：一覧の行の中心 */
    fun menuCenter(i: Int) = item(menu!!, i).let { it.centerX() to it.centerY() }
    /** 言語の切り替えの印（地球） */
    private fun globe(cv: Canvas, x: Float, y: Float) {
        val r = 5.5f * dp; line.color = pal.sub; line.strokeWidth = 1.1f * dp
        cv.drawCircle(x, y, r, line); cv.drawOval(x - r * .45f, y - r, x + r * .45f, y + r, line); cv.drawLine(x - r, y, x + r, y, line)
    }
    private fun edge(cv: Canvas, r: RectF, c: Float, alpha: Int = 255) {
        if (pal.edge == 0) return
        line.color = pal.edge; line.alpha = alpha; line.strokeWidth = 1.2f * dp; val h = .6f * dp
        cv.drawRoundRect(r.left + h, r.top + h, r.right - h, r.bottom - h, c, c, line)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private fun cell(p: Press) = p.key.rect.width().coerceAtLeast(30 * dp)
    private fun altLeft(p: Press) = (p.key.rect.centerX() - cell(p) / 2).coerceIn(4 * dp, (width - 4 * dp - cell(p) * p.key.alts.size).coerceAtLeast(4 * dp))
    /** 押したキーの拡大表示と、長押しで出る記号・アクセント文字 */
    private fun drawPopup(cv: Canvas, p: Press) {
        val k = p.key; val h = k.rect.height() * .95f; val bottom = k.rect.top + 2 * dp
        val open = p.alt >= 0; val n = if (open) k.alts.size else 1; val w = if (open) cell(p) else k.rect.width() + 10 * dp
        val left = if (open) altLeft(p) else (k.rect.centerX() - w / 2).coerceIn(0f, width - w)
        fill.color = pal.key; fill.setShadowLayer(4 * dp, 0f, dp, 0x55000000); cv.drawRoundRect(left, bottom - h, left + w * n, bottom, 9 * dp, 9 * dp, fill); fill.clearShadowLayer(); edge(cv, RectF(left, bottom - h, left + w * n, bottom), 9 * dp)
        for (i in 0 until n) {
            val on = open && i == p.alt
            if (on) { fill.color = pal.accent; cv.drawRoundRect(left + w * i + 2 * dp, bottom - h + 2 * dp, left + w * (i + 1) - 2 * dp, bottom - 2 * dp, 7 * dp, 7 * dp, fill) }
            text.color = if (on) pal.onAccent else pal.ink; text.textSize = (if (open) 23 else 29) * dp
            cv.drawText(cased(if (open) k.alts[i] else k.chars[0]), left + w * (i + .5f), bottom - h / 2 - (text.ascent() + text.descent()) / 2, text)
        }
    }
    private fun cased(s: String) = if (layout == Layout.ENGLISH && shift > 0) (if (s == "ß") (if (shift == 2) "ẞ" else s) else s.uppercase()) else s

    // ---- 指の動き ----
    private fun model(): TouchModel {
        if (gen != prefs.touchGen) { models.clear(); flicks.clear(); gen = prefs.touchGen }
        return models.getOrPut(prefs.hand + "." + kind) { TouchModel().apply { load(prefs.touch(prefs.hand, kind)) } }
    }
    private fun flickModel(): FlickProfile {
        if (gen != prefs.touchGen) { models.clear(); flicks.clear(); gen = prefs.touchGen }
        return flicks.getOrPut(prefs.hand) { FlickProfile(prefs.flick(prefs.hand)) }
    }
    private fun learnFlick() = layout == Layout.KANA && prefs.flickAdaptive && !secret && !quiet && !stay
    private fun count(v: InputCounters, kind: String = this.kind) {
        if (statsGeneration != prefs.statsGen) { counters.clear(); statsGeneration = prefs.statsGen }
        if (!prefs.inputStats || secret || quiet || stay || layout.sym) return
        val group = "${prefs.hand}.$kind"
        counters[group] = (counters[group] ?: InputCounters()) + v
        if (counters.values.sumOf { it.keys + it.deletes + it.candidates + it.words } >= 20) saveCounters()
    }
    fun countCandidate() = count(InputCounters(candidates = 1))
    fun englishEvent(event: EnglishInputEvent) {
        if (secret || quiet || stay) return
        when (event) {
            EnglishInputEvent.WORD -> count(InputCounters(words = 1), kind)
            EnglishInputEvent.FIX -> count(InputCounters(fixes = 1), kind)
            EnglishInputEvent.CONTEXT_FIX -> count(InputCounters(contextFixes = 1), kind)
            EnglishInputEvent.UNDO -> count(InputCounters(undoFixes = 1), kind)
            EnglishInputEvent.CONTEXT_UNDO -> { count(InputCounters(undoFixes = 1, contextUndo = 1), kind); prefs.observeContext(false) }
            EnglishInputEvent.CONTEXT_ACCEPTED -> prefs.observeContext(true)
        }
    }
    fun discardFlicks() = flicks.values.forEach { it.discard() }
    fun saveCounters() {
        for ((group, value) in counters) prefs.addCounters(value, statsGeneration, group)
        counters.clear(); statsGeneration = prefs.statsGen
    }
    private fun prior(): ((String) -> Float)? {
        if (prefs.keyPower == 0 || secret || layout.sym) return null
        return priors.getOrPut(kind) { KeyPrior(context.assets.open(kind + ".tsv").bufferedReader().readLines().asSequence()) }.after(prev)
    }

    /** 画面の座標から、どのキーを押したことにするかを決める */
    fun hit(x: Float, y: Float): Key {
        val t = keys.map { TouchModel.Target(it.id, it.rect.centerX(), it.rect.centerY(), it.rect.width(), it.rect.height(), it.act == null || it.act == "mod") }
        val r = model().resolve(x, y, t, prior(), prefs.personal && !secret, prefs.keyPower)
        return keys[t.indexOf(r)].also { if (!secret && !quiet && !layout.sym) model().typed(r, x, y) }
    }

    private fun updateFlick(p: Press, event: MotionEvent, index: Int) {
        p.dx = event.getX(index) - p.x
        p.dy = event.getY(index) - p.y
        if (learnFlick() && p.key.act == null) {
            val distanceLevel = if (prefs.autoTune && event.getToolType(index) == MotionEvent.TOOL_TYPE_FINGER)
                p.flickLevel else 0
            if (distanceLevel != 0) {
                for (history in 0 until event.historySize) {
                    val dx = event.getHistoricalX(index, history) - p.x
                    val dy = event.getHistoricalY(index, history) - p.y
                    p.peak = maxOf(p.peak, hypot(dx, dy))
                }
                p.peak = maxOf(p.peak, hypot(p.dx, p.dy))
            }
            p.dir = flickModel().direction(p.dx, p.dy, p.flickDistance, true, prefs.autoTune, distanceLevel, p.useOverlap)
        } else {
            p.dir = FlickProfile.baseline(p.dx, p.dy, p.flickDistance)
        }
    }

    private fun overlappingFingerX(event: MotionEvent): Float? {
        if (event.actionMasked != MotionEvent.ACTION_POINTER_DOWN || event.pointerCount != 2) return null
        val other = 1 - event.actionIndex
        val p = presses[event.getPointerId(other)] ?: return null
        if (event.eventTime - p.since !in 1L..120L || event.getToolType(other) != MotionEvent.TOOL_TYPE_FINGER ||
            p.key.act != null || p.key.row < 0 || p.alt >= 0 || !p.key.rect.contains(p.x, p.y) ||
            !p.key.rect.contains(event.getX(other), event.getY(other))) return null
        return event.getX(other)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex; val id = e.getPointerId(i)
        if (menu != null) {   // 指をすべらせて離すか、いちど離してから選ぶ。外を押せば閉じる
            val held = presses.values.lastOrNull()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { at = pickAt(e.x, e.y); if (at < 0) closeMenu(-1); invalidate() }
                MotionEvent.ACTION_MOVE -> { at = pickAt(e.x, e.y); invalidate() }
                MotionEvent.ACTION_UP -> { val n = pickAt(e.x, e.y); flush(); if (n >= 0) closeMenu(n) else if (held == null || !held.key.rect.contains(e.x, e.y)) closeMenu(-1) else invalidate() }
                MotionEvent.ACTION_CANCEL -> { flush(); closeMenu(-1) }
            }
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val otherX = overlappingFingerX(e)
                for (o in presses.keys.toList()) release(o)  // 前の指を離す前に次を押しても、順番どおりに入れる
                val x = e.getX(i); val y = e.getY(i)
                val k = hit(x, y)
                val track = learnFlick() && prefs.autoTune && prefs.hand == "both" &&
                    e.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER
                if (!track) touchOverlap.clear()
                val overlap = if (track && k.act == null && k.row >= 0 && k.rect.contains(x, y)) {
                    val opposite = otherX != null && abs(x - otherX) >= k.rect.width() * 1.7f &&
                        (x < width / 2f) != (otherX < width / 2f)
                    touchOverlap.record(e.eventTime, opposite)
                } else false
                val p = Press(k, x, y, e.eventTime, overlap); presses[id] = p
                if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (k.act == "space") p.hold = Runnable { if (presses[id] === p && !p.slide) { p.ready = true; if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); shown() } }.also { main.postDelayed(it, 330) }
                if (k.act == "space") p.tick = object : Runnable {  // 画面の端まで滑らせたら、押している間ずっと動かす
                    var n = 0
                    override fun run() {
                        if (p.slide) { if (p.at < 14 * dp) step(-1) else if (p.at > width - 14 * dp) step(1) else if (p.down && p.atY > height - 10 * dp && ++n % 3 == 0) stepY(1) }   // 下の端では、ゆっくり下へ
                        main.postDelayed(this, 65)
                    }
                }.also { main.postDelayed(it, 80) }
                if (k.act == null && k.alts.isNotEmpty()) p.hold = Runnable { p.alt = 0; if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); invalidate() }.also { main.postDelayed(it, 330) }
                if (isGlobe(k)) p.hold = Runnable { if (p.dir == 0 && presses[id] === p) openMenu(k) }.also { main.postDelayed(it, 400) }
                if (k.repeat) { fire(k, 0); p.repeated = true; p.tick = object : Runnable { var n = 0; override fun run() { fire(k, 0); main.postDelayed(this, if (k.act == "back") InputLevels.eraseMs(n++) else 55L) } }.also { main.postDelayed(it, 420) } }
            }
            MotionEvent.ACTION_MOVE -> for (n in 0 until e.pointerCount) presses[e.getPointerId(n)]?.let { p ->
                if (p.alt >= 0) p.alt = ((p.key.rect.centerX() + e.getX(n) - p.x - altLeft(p)) / cell(p)).toInt().coerceIn(0, p.key.alts.size - 1)
                if (p.key.act == "space") {  // 空白キーを横に滑らせると、カーソルが動く
                    p.at = e.getX(n); p.atY = e.getY(n)
                    // 速く打って指が流れただけなら、空白のまま
                    if (!p.slide && abs(p.at - p.x) > (if (p.ready) SLIDE_DP.toInt() else if (e.eventTime - p.since < 130) 44 else 16) * dp) { p.slide = true; p.from = p.at; p.fromY = p.atY; prev.clear(); shown(); step(if (p.at > p.x) 1 else -1) }
                    if (!p.slide && e.eventTime - p.since >= 130 && abs(p.atY - p.y) > ROW_DP * dp) { p.slide = true; p.from = p.at; p.fromY = p.y; prev.clear(); shown() }
                    while (p.slide && abs(p.at - p.from) >= SLIDE_DP * dp) { val d = if (p.at > p.from) 1 else -1; p.from += d * SLIDE_DP * dp; p.fromY += (p.atY - p.fromY) * .3f; p.down = false; step(d) }   // 横に動かすときの上下のぶれは数えない
                    while (p.slide && abs(p.atY - p.fromY) >= ROW_DP * dp) { val d = if (p.atY > p.fromY) 1 else -1; p.fromY += d * ROW_DP * dp; p.from = p.at; p.down = d > 0; stepY(d) }
                }
                if (p.key.chars.size == 5 || p.key.id == "abc" && layout == Layout.KANA) updateFlick(p, e, n)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                presses[id]?.let { p ->
                    if (p.alt < 0 && (p.key.chars.size == 5 || p.key.id == "abc" && layout == Layout.KANA))
                        updateFlick(p, e, i)
                }
                touchedAt = e.eventTime; release(id, e.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER); touchedAt = 0
            }
            MotionEvent.ACTION_CANCEL -> { touchOverlap.clear(); flush() }
        }
        invalidate()
        return true
    }
    private fun release(id: Int, fingerUp: Boolean = false) {
        val p = presses.remove(id) ?: return; if (p.slide || p.ready) shown()
        p.tick?.let(main::removeCallbacks)
        p.hold?.let(main::removeCallbacks)
        if (p.alt >= 0) { count(InputCounters(keys = 1)); if (learnFlick()) flickModel().neutral(); if (!secret && !quiet && !layout.sym) model().deleted(); val c = cased(p.key.alts[p.alt]); prev.clear(); if (shift == 1) shift = 0; listener.onText(c, -1f, -1f) }
        else if (p.key.id == "abc" && p.dir == 2) listener.onAction("sym")  // ABC を上へフリックすると ☆123
        else if (!p.repeated && !p.slide) {
            if (p.key.act == null) {
                val adjusted = if (layout == Layout.KANA && p.dir != FlickProfile.baseline(p.dx, p.dy, p.flickDistance)) 1L else 0L
                count(InputCounters(keys = 1, adjusted = adjusted, flicks = if (layout == Layout.KANA && p.dir != 0 && p.key.chars.size == 5) 1 else 0))
                if (learnFlick()) {
                    if (p.key.chars.size == 5) {
                        val rect = p.key.rect
                        val centered = abs(p.x - rect.centerX()) <= rect.width() * .3f &&
                            abs(p.y - rect.centerY()) <= rect.height() * .3f
                        val level = if (fingerUp && centered) p.flickLevel else 0
                        flickModel().typed(p.dx, p.dy, p.flickDistance, p.dir, prefs.autoTune, level, p.peak, p.useOverlap)
                    } else flickModel().neutral()
                }
            }
            fire(p.key, p.dir, p.x, p.y)
        }
    }
    private fun flush() { presses.values.forEach { it.tick?.let(main::removeCallbacks); it.hold?.let(main::removeCallbacks) }; presses.clear(); shown() }

    // ---- 空白キーでのカーソル移動 ----
    /** 空白を長押しするか滑らせて、カーソルを動かしている間 */
    val moving get() = presses.values.any { it.slide || it.ready }
    var onMoving: (Boolean) -> Unit = {}
    private var told = false
    private fun shown() { if (told != moving) { told = moving; onMoving(told) }; invalidate() }
    private fun stepY(d: Int) { discardFlicks(); listener.onAction(if (d < 0) "slideU" else "slideD"); if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

    private fun step(d: Int) { discardFlicks(); listener.onAction(if (d < 0) "slideL" else "slideR"); if (prefs.haptic) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    private var shiftAt = 0L
    private fun fire(k: Key, dir: Int, x: Float = 0f, y: Float = 0f) {
        if (k.act != null) {
            when (k.act) { "back" -> { count(InputCounters(deletes = 1)); if (learnFlick() && flickModel().deleted(prefs.autoTune)) count(InputCounters(flickRejected = 1)); if (!quiet) model().deleted(); prev.removeLastOrNull() }; "mod" -> prev.add("゛"); "rev", "left", "right", "slideL", "slideR" -> { discardFlicks(); prev.clear() }; "more" -> { page = 1 - page; keys = make(layout); place(); return }; "shift" -> {  // 1回で次の1字、すばやく2回で固定
                    val t = SystemClock.uptimeMillis(); shift = if (shift == 2) 0 else if (t - shiftAt < 350) 2 else 1 - shift; shiftAt = t; return
                }; else -> prev.clear() }
            listener.onAction(k.act)
            if (k.act == "space" && layout == Layout.SYMBOL && marked && !stay) listener.onAction("abc")  // iPhone と同じく、記号の後の空白で文字に戻る
        } else {
            val c = cased(k.chars[dir.coerceAtMost(k.chars.size - 1)])
            prev.add(if (layout == Layout.KANA) c else k.id)
            if (prev.size > 8) prev.removeAt(0)
            if (shift == 1) shift = 0   // 先に戻す。次も大文字にするかは、受け取った側が決める
            if (layout == Layout.ENGLISH && k.id[0].isLetter()) {
                val (ox, oy) = if (prefs.personal && !secret) model().shiftOf(k.id) else 0f to 0f; val u = keys[0].rect
                listener.onText(c, (x - u.left) / u.width() - ox, ((y - u.top) / u.height() - oy) * 1.4f)
            } else listener.onText(c, -1f, -1f)
            if (layout == Layout.SYMBOL) { marked = true; if (c == "'" && !stay) listener.onAction("abc") }
        }
    }

    // ---- 指のずれの学習 ----
    fun confirmTouches() {
        if (!secret && !quiet) {
            model().confirmed()
            if (learnFlick()) flickModel().confirmed(prefs.autoTune) else discardFlicks()
        }
    }
    fun startField() { touchOverlap.clear(); menu = null; at = -1; prev.clear(); models.values.forEach { it.discard() }; flicks.values.forEach { it.discard() } }
    fun saveTouches() {
        saveCounters()
        if (gen != prefs.touchGen) { models.clear(); flicks.clear(); gen = prefs.touchGen; return }
        for ((n, m) in models) { val (h, l) = n.split('.'); prefs.saveTouch(h, l, m.save()) }
        for ((h, m) in flicks) prefs.saveFlick(h, m.save())
    }
    companion object {
        val LANGS = listOf("ja" to "日本語", "en" to "English", "de" to "Deutsch")
        /** キーの高さ。横向きでは、打っている欄が隠れないように低くする */
        private const val STRIP = .76f   // 数字の段の高さ（ふつうのキーに対して）
        private fun stripOn(c: Context, p: Prefs) = p.numRow && c.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        /** キーボード全体の高さ（dp） */
        fun totalHeight(c: Context, p: Prefs) = keyHeight(c, p) * (4 + if (stripOn(c, p)) STRIP else 0f) + 8
        fun keyHeight(c: Context, p: Prefs) = if (c.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) minOf(p.height, 38) else p.height
        /** 長押しで出る字。1つ目はキーの右上に小さく出す */
        private val ALTS = mapOf('q' to "1", 'w' to "2", 'e' to "3èéêë", 'r' to "4", 't' to "5", 'y' to "6ÿ", 'u' to "7ùúûü", 'i' to "8ìíîï", 'o' to "9òóôöø", 'p' to "0",
            'a' to "@àáâäãå", 's' to "#ß", 'd' to "$", 'f' to "&", 'g' to "*", 'h' to "(", 'j' to ")", 'k' to "'", 'l' to "\"",
            'z' to "%", 'x' to "-", 'c' to "+ç", 'v' to "=", 'b' to "/", 'n' to ";ñ", 'm' to ":",
            '¥' to "$€£", '-' to "–—", '/' to "\\|", '(' to "[{<", ')' to "]}>", '"' to "“”", '\'' to "‘’`", '~' to "^°", '*' to "×÷", '?' to "¿？", '!' to "¡！", '～' to "〜…", '：' to ":；", '；' to "・※", '「' to "『【［", '」' to "』】］", '・' to "…※●■★", '。' to ".", '、' to ",", '%' to "％‰", '@' to "＠", '.' to "…", ',' to "、", '※' to "→←↑↓", '&' to "＆", '=' to "≠≒", '+' to "±", '（' to "｛〈《", '）' to "｝〉》")
    }
    /** 画面テスト用：キーの中心 */
    fun center(id: String) = keys.first { it.id == id }.rect.let { it.centerX() to it.centerY() }
}
