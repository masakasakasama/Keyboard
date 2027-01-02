package app.mozckbd

import android.content.Context
import org.json.JSONObject
import java.io.File

/** 英語とドイツ語の候補を出すエンジン（stage1/english/en_engine.cc）への窓口 */
object English {
    data class Choice(val word: String, val distance: Double)
    class Out(val known: Boolean, val auto: String, val cands: List<String>, val complete: List<Choice>)
    /** いまはドイツ語か。エンジンは同じで、データと配列が違う */
    @Volatile var german = false
    @Volatile private var enReady = false
    @Volatile private var deReady = false
    val ready get() = if (german) deReady else enReady

    @JvmStatic private external fun nativeInit(path: ByteArray): Boolean
    @JvmStatic private external fun nativeEval(line: ByteArray, de: Boolean): ByteArray

    fun init(c: Context) { if (!enReady) load(Engine.unpack(c, "en", "en.kp")) }
    /** ドイツ語は、初めて使うときに読み込む */
    fun initGerman(c: Context) { if (!deReady) load(Engine.unpack(c, "de", "de.kp")) }
    @Synchronized fun load(lm: File) {
        val de = lm.inputStream().use { i -> i.skip(5); i.read() == 'G'.code }
        if (de) { if (!deReady) deReady = nativeInit(lm.path.toByteArray()) } else if (!enReady) enReady = nativeInit(lm.path.toByteArray())
    }

    // エンジンは1字を1バイトで扱うので、ドイツ語の ä ö ü ß は { | } ~ に置き換えて渡す（build_de.py と同じ）
    private const val DE = "äöüßÄÖÜẞ"; private const val AS = "{|}~[\\]^"
    private fun enc(s: String) = if (!german) s else String(CharArray(s.length) { val c = s[it]; val i = DE.indexOf(c); if (i >= 0) AS[i] else if (c in AS) ' ' else c })
    private fun dec(s: String) = if (!german) s else String(CharArray(s.length) { val i = AS.indexOf(s[it]); if (i >= 0) DE[i] else s[it] })
    fun letter(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || german && c in DE

    // チャットの省略語は書き換えず、言語モデルに渡す直前の文脈だけ標準語にする。
    private val CHAT_CONTEXT = Regex("(?i)\\b(cuz|coz|tho|thru)\\b")
    // エンジンは数字を知らないので、直前の数字は言葉にして渡す（in 10 → in ten）。後に days や people が来ると分かる
    private val COUNTED = Regex("(?<![\\p{L}\\p{N}.,:/$€£-])(\\d{1,3}) $")
    private fun counted(s: String) = COUNTED.replace(s) { (if (it.groupValues[1].trimStart('0') == "1") (if (german) "eine" else "one") else if (german) "drei" else if (it.groupValues[1].length == 1) "two" else "ten") + " " }
    private fun context(x: String) = if (german) counted(x) else CHAT_CONTEXT.replace(counted(x)) {
        when (it.value.lowercase()) { "cuz", "coz" -> "because"; "tho" -> "though"; else -> "through" }
    }
    private fun eval(vararg a: String) = JSONObject(String(nativeEval(a.joinToString("\t") { enc(it.replace('\t', ' ').replace('\n', ' ')) }.toByteArray(), german), Charsets.UTF_8))
    private fun words(o: JSONObject, k: String) = o.getJSONArray(k).let { a -> List(a.length()) { dec(a.getJSONArray(it).getString(0)) } }

    fun word(before: String, literal: String, pos: List<Pair<Float, Float>>): Out? {
        if (!ready) return null
        val o = eval("tap", context(before), literal, pos.joinToString(" ") { "%.3f %.3f".format(java.util.Locale.ROOT, it.first, it.second) })
        val a = o.getJSONArray("cands")
        val complete = (0 until a.length()).map { a.getJSONArray(it) }.filter { it.optInt(5) == 1 }
            .map { Choice(dec(it.getString(0)), it.getDouble(4)) }
        return Out(o.getBoolean("known"), dec(o.getString("auto")), words(o, "cands"), complete)
    }
    /** 前の文章の後に、その語が来る出にくさ */
    fun lm(before: String, w: String) = if (ready) eval("lm", context(before), w).getDouble("lm") else 0.0
    /** 空白の押し間違いで分かれた2語をつないだもの。つなぐべきでなければ null */
    fun join(before: String, a: String, b: String) = if (ready) eval("join", context(before), a, b).getString("join").let(::dec).ifEmpty { null } else null
    private val ROWS = listOf("qwertyuiop" to 0f, "asdfghjkl" to .5f, "zxcvbnm" to 1.5f)
    private val ROWS_DE = listOf("qwertzuiopü" to 0f, "asdfghjklöä" to 0f, "yxcvbnmß" to 1.5f)
    /** 各キーの真ん中を押したときの位置 */
    fun centers(w: String) = w.lowercase().map { c -> val rows = if (german) ROWS_DE else ROWS; val r = rows.indexOfFirst { c in it.first }; if (r < 0) -1f to -1f else rows[r].second + rows[r].first.indexOf(c) + .5f to (r + .5f) * 1.4f }
    fun next(before: String): List<String> = if (ready) words(eval("next", context(before)), "next") else emptyList()
}

/** 英語・ドイツ語を打っている間の状態。打った語は必ず候補の先頭に残し、いつでも元に戻せるようにする。 */
class EnglishComposer(private val ed: Editor, private val prefs: Store, private val changed: () -> Unit, private val onCommit: () -> Unit) {
    /** 覚えた語の保存先 */
    interface Store {
        var enWords: String
        val enFix: Boolean
        val contextFix: Boolean get() = true
        val contextMargin: Double get() = 0.0
    }
    var onAccuracy: (EnglishInputEvent) -> Unit = {}
    private var contextPending = false
    private fun metric(e: EnglishInputEvent) { if (learn && !plain && !noFix) onAccuracy(e) }
    private fun contextAccepted() {
        if (contextPending) metric(EnglishInputEvent.CONTEXT_ACCEPTED)
        contextPending = false
    }
    fun discardFeedback() { contextPending = false }

    /** 急がない計算を後に回す。画面では、空白を先に出してから次の語を考える */
    var defer: (() -> Unit) -> Unit = { it() }
    /** 次の語を考えている途中 */
    var waiting = false; private set
    private var turn = 0
    private val onChange = { turn++; waiting = false; changed() }
    private fun think() {
        turn++; waiting = true; val t = turn; changed()
        defer { if (t == turn) { cands = if (active) cands else follow(); onChange() } }
    }
    var plain = false      // 候補も修正もしない欄
    var noFix = false      // 候補は出すが、自動では直さない欄
    var light = false      // アプリが入力の補助を断っている欄。im → I'm のような ' と I だけは直す
    var learn = true
    var own: (String) -> List<String> = { emptyList() }     // 本人がよく書く続き
    var copied: (String) -> List<String> = { emptyList() }  // コピーした文にあった言葉
    var emoji: (String) -> List<String> = { emptyList() }   // 語に合う絵文字
    var emojiLevel = 2
    private fun mix(l: List<String>, e: List<String>, at: Int): List<String> { val n = when (emojiLevel) { 1 -> at + 2; 2 -> at; else -> at - 1 }; return l.take(n) + e.take(when (emojiLevel) { 0 -> 0; 1 -> 1; 2 -> 2; else -> 4 }) + l.drop(n) }
    var ahead = InputLevels.DEFAULT_POWER               // 予測変換の強さ（Composer と同じ）
    var usual: (String) -> List<String> = { emptyList() }   // 前の文章の後に、本人が書いたことのある続き
    private var word = ""
    private var num = ""                              // 打っている英字のすぐ前の数字（2nd の 2）。確定済みなので、書き換えない
    private val pos = ArrayList<Pair<Float, Float>>()
    private var before = ""
    var cands: List<String> = emptyList(); private set
    private var auto = ""
    private var doubt = false                         // 打ち間違いらしい語。わざわざ選ばないかぎり覚えない
    private var apos = false                          // 今の語は ' か I を補うだけで直る（im・dont・i）
    private var fixed: Pair<String, String>? = null   // 直前に自動で直した語（元, 直した後）
    private var autoSpace = false                     // 候補を選んだときに足した空白
    private var spaced = false                        // 直前の操作が空白
    private var editingExisting = false
    private var heldRange: SelectedRange? = null
    private var gap = false                           // 直前に , ? ! を打った。次に字を打ったら、先に空白を入れる
    private var picked = false                        // fixed は、候補を選んで変えた語（自動の直しではない）
    private var tried: Triple<String, String, Boolean>? = null  // 直前に自動で直した語: 前の文章, 打ったまま, その後に消したか
    /** 直したものを消して、同じ所に同じ綴りを打ち直した */
    private fun again() = tried?.let { it.third && it.first == before && it.second.equals(word, true) } == true
    private fun wantsGap() = gap && !plain && !noFix && GAP.containsMatchIn(ed.before(40))
    /** ? か ! の直後で、次の字の前に空白が入る（＝次は文の始め） */
    val gapCap get() = !active && wantsGap() && ed.before(1).let { it == "?" || it == "!" }
    private var choices: List<English.Choice> = emptyList()
    private data class Recent(val original: String, val chosen: String, val prefix: String, val choices: List<English.Choice>, var following: String, var count: Int = 0)
    private val recents = ArrayList<Recent>()
    var correctionNotice: String? = null
        private set
    private val de get() = English.german
    val active get() = word.isNotEmpty()
    val hasCommittedState get() = spaced || autoSpace || fixed != null || recents.isNotEmpty()

    /** 候補欄に出す字。打ったままの語は “ ” で囲む */
    val labels: List<String> get() = cands.mapIndexed { i, s -> if (active && i == 0) "“$s”" else s }
    /** 空白を押すと入る候補の番号 */
    val strong: Int get() = if (active) (if (auto.isEmpty() || word.length == 1 && !word.equals("i", true)) 0 else cands.indexOf(auto)) else -1

    fun reset() { gap = false; contextPending = false; word = ""; num = ""; pos.clear(); cands = emptyList(); auto = ""; fixed = null; autoSpace = false; spaced = false; editingExisting = false; heldRange = null; choices = emptyList(); recents.clear(); correctionNotice = null; back = ""; last = null; tried = null; picked = false; onChange() }
    /** 利用者がカーソルを動かした */
    fun moved() { gap = false; if (waiting || cands.isNotEmpty() || fixed != null || autoSpace || recents.isNotEmpty()) reset() }

    /** 確定済みの1語を選んだとき、入力欄を書き換えずに候補を出す。 */
    /** 選んだ語の候補を出す。自分で選ぶものなので、シークレット中や、勝手な直しを断る欄でも出す（覚えはしない） */
    fun reselect(selected: String): Boolean {
        if (heldRange != null) reset()
        if (active || plain || noFix || ahead == 0) return false
        val range = ed.selectedRange()?.takeIf {
            it.text == selected && it.end.toLong() - it.start == selected.length.toLong()
        } ?: return false
        // 前後の空白ごと選んでいても、中の語だけを見る
        val text = selected.trim(' ').replace('’', '\''); val lead = selected.takeWhile { it == ' ' }
        if (!isWholeReselectedWord(range.copy(text = text, before = range.before + lead,
                after = selected.drop(lead.length + text.length) + range.after), de)) return false
        val prefix = (range.before + lead).takeLast(80)
        val out = English.word(prefix, text, English.centers(text))
        val low = text.lowercase()
        val contractions = if (de) emptyList() else SHORT.filter {
            it.lowercase().replace("'", "").startsWith(low.replace("'", ""))
        }.take(3)
        val suggested = (listOfNotNull(Brands.name(low), Brands.maybe(low), out?.auto) +
            out?.cands.orEmpty() + contractions).filter { it != text && selectedWord(it, de) }.distinct()
        val right = followingWords(range.after.take(80))
        val ranked = if (English.ready && ahead >= 6) {
            val chunk = suggested.take(6)
            rankEnglishSuggestions(chunk, low, !de && out?.known == false, right) { word, next ->
                contextCost(prefix, word, next)
            } + suggested.drop(chunk.size)
        } else suggested
        if (ranked.isEmpty()) return false
        heldRange = range
        cands = ranked.take(InputLevels.english(ahead))
        onChange()
        return true
    }

    private fun followingWords(text: String): List<String> =
        text.takeWhile { it.isLetter() || it == ' ' || it == '\'' }
            .split(' ').filter(String::isNotEmpty).take(2)

    private fun contextCost(prefix: String, candidate: String, following: List<String>): Double {
        var context = prefix + candidate + " "
        var cost = English.lm(prefix, candidate)
        for (word in following) {
            val nextCost = English.lm(context, word)
            if (nextCost >= 90) return 100.0
            cost += nextCost
            context += word + " "
        }
        return cost
    }
    private fun reopen(): Boolean {
        if (plain || active) return false
        val b = ed.before(80)
        val prefix = TOKEN_AT_END.find(b)?.value ?: return false
        if (!ed.reopenBefore(prefix)) return false
        before = b.dropLast(prefix.length); word = prefix; num = Numbers.before(before)
        pos.clear(); pos.addAll(English.centers(prefix))
        editingExisting = true; recents.clear(); fixed = null; correctionNotice = null
        refresh(); return true
    }
    /** 既に確定した語の末尾を消したときも、残った綴りから候補を作り直す。 */
    fun afterDeletion() {
        if (heldRange != null) reset()
        if (plain || active) return
        recents.clear(); correctionNotice = null
        if (!reopen()) { cands = if (ed.before(1).endsWith(" ")) follow() else emptyList(); onChange() }
    }

    fun input(s: String, x: Float, y: Float) {
        if (heldRange != null) reset()
        contextAccepted()
        val letter = s.length == 1 && English.letter(s[0])
        if (plain) { ed.commit(s); return }
        spaced = false
        if (letter && !active && wantsGap()) ed.commit(" ")
        gap = s in GAPS
        if (letter || (s == "'" && active)) {
            if (!active) {
                before = ed.before(80); num = Numbers.before(before)
                // カーソルの前に確定済みの語が残っていれば、再編集として候補を復元する。
                if ((TOKEN_AT_END.containsMatchIn(before) || num.isEmpty() && before.lastOrNull()?.isDigit() == true) && !reopen()) {
                    fixed = null; autoSpace = false; cands = emptyList(); recents.clear(); ed.commit(s); onChange(); return
                }
            }
            fixed = null; autoSpace = false
            word += s; pos += x to y
            refresh()
        } else {
            val punct = s in PUNCT
            if (active) commitWord(if (punct) auto else "", s)
            else {
                closeUp(s)
                ed.commit(s); fixed = null; cands = emptyList(); recents.clear()
                if (s[0].isDigit() && !noFix && !light && ahead > 1) cands = Numbers.english(Numbers.before(ed.before(20)))
            }
            autoSpace = false; onChange()
        }
    }

    private fun refresh() {
        ed.compose(word, null)
        if (num.isNotEmpty()) { refreshNumber(); return }
        val o = English.word(before, word, pos)
        val own = users()
        val low = word.lowercase()
        val caps = word.length > 1 && word.all { it.isUpperCase() }
        fun fit(s: String) = if (caps) s.uppercase() else Brands.name(s) ?: if (word[0].isUpperCase()) s.replaceFirstChar { it.uppercase() } else s
        apos = o != null && o.auto.lowercase().let { it.replace("'", "") == low.replace("'", "") && (it != low || it == "i" || it.startsWith("i'")) }
        val slang = !de && low in COLLOQUIAL
        doubt = o != null && o.auto.isNotEmpty() && !slang
        choices = o?.complete ?: emptyList()
        // ' を補うだけの直しは、わざわざ元に戻した語でないかぎり行う
        val mineAlready = own.any { it.key.lowercase() == low && (it.value >= KEEP || !apos && !doubt) }
        auto = if (o == null || slang || editingExisting || !prefs.enFix || noFix || (light && !apos) || (caps && word.length > 1) || mineAlready || again()) "" else o.auto
        // WhatsApp のように、書き方の決まった名前。わざわざ元に戻した語は直さない
        val brand = Brands.name(low)
        if (brand != null) auto = if (brand == word || caps || editingExisting || !prefs.enFix || noFix || light || again() || own.any { it.key.equals(word, true) && it.value >= KEEP }) "" else brand
        val mine = own.entries.filter { it.key.length > word.length && it.key.lowercase().startsWith(low) && low.length > 1 }.sortedByDescending { it.value }.map { it.key }.take(2)
        val seen = o?.cands ?: emptyList()
        val joined = if (o == null || o.known || seen.any { it.lowercase().startsWith(low) }) null else join(low)
        if (brand == null && !slang && !editingExisting && joined != null && ' ' !in auto && (auto.isEmpty() || joined.first.substringAfter(' ').length > 4) && !light && !noFix && prefs.enFix && !mineAlready && !again() && joined.second) auto = fit(joined.first)
        // ' の付く形（I'm・don't・you're など）は、途中まで打ったところから出す
        val short = if (de) emptyList() else if (low.length > 1 || low == "i") SHORT.filter { val x = it.lowercase(); x != low && (x.startsWith(low) || x.replace("'", "").startsWith(low)) }.sortedByDescending { it.lowercase().substringBefore('\'') == low }.take(if (low == "i" || SHORT.any { it.lowercase().substringBefore('\'') == low }) 4 else 2) else emptyList()
        val lone = word.length == 1 && low != "i"   // 1字目では、空白を押したときの直し（s → a）を候補に目立たせない
        val base = (listOf(word) + listOf(auto).filter { it.isNotEmpty() && !lone } + listOfNotNull(joined?.first).map(::fit) + mine.map(::fit) + seen.take(1).map(::fit) + copied(word) + short.map(::fit) + seen.map(::fit)).distinct()
        // 本人が前にも続けて書いた言葉を、打ったままの語と自動の直しのすぐ後へ
        val u = if (InputLevels.ownFirst(ahead) && low.isNotEmpty()) usual(before).map { it.trim().substringBefore(' ').trimEnd('.', ',', '!', '?') }.filter { it.length > word.length && it.lowercase().startsWith(low) }.map(::fit).distinct().take(2) else emptyList()
        val head = if (auto.isEmpty() || lone) 1 else 2
        // 名前の候補（途中まで打ったもの、line → LINE のように普通の語でもあるもの）
        val names = if (caps || low.length < 2) emptyList() else listOfNotNull(Brands.maybe(low)) + (if (low.length > 2) Brands.starting(low).take(2) else emptyList())
        // 全部大文字（psm → PSM）。前に選んだものと、ほかに続きの無い略語らしい綴りは打ったままのすぐ後ろ、それ以外は最後
        val big = word.uppercase().takeIf { word.length > 1 && it != word && '\'' !in word && it.none { c -> c.isLowerCase() } }
        val bigFirst = big != null && auto.isEmpty() && (big in own || names.isEmpty() && base.none { it.length > word.length && it.lowercase().startsWith(low) }.let { alone -> val abbr = low.length >= 3 && low.none { c -> c in "aeiouyäöü" }; if (o?.known == true) abbr else alone && low.length <= 6 })
        val max = InputLevels.english(ahead)
        val line = (base.take(head) + listOfNotNull(big.takeIf { bigFirst }) + names + u + base.drop(head)).distinct()
        // 打ったまま・自動修正・名前の候補は固定。編集中の後ろの語も使い、
        // 残る普通の単語候補を少数だけ並べ替える。自動確定には反映しない。
        val pinned = head + (if (bigFirst) 1 else 0) + names.size
        val ranked = if (ahead >= 6 && low.length >= 3 && line.size - pinned >= 2 && learn && !plain && !noFix && !light && !caps && !slang && English.ready) {
            val right = ed.after(80).substringBefore('\n')
            // 再編集のときは、単語そのものの残りを文脈として二重に数えない。
            val rest = if (editingExisting) right.drop(TOKEN_AT_START.find(right)?.value?.length ?: 0) else right
            val following = followingWords(rest)
            val front = line.take(pinned)
            val chunk = line.drop(pinned).take(6)
            val ordered = rankEnglishSuggestions(chunk, low, !de && o?.known == false, following) { candidate, next ->
                contextCost(before, candidate, next)
            }
            front + ordered + line.drop(pinned + chunk.size)
        } else line
        val omission = if (ahead >= 4 && !de && learn && !plain && !noFix && !light &&
            !slang && brand == null && Brands.maybe(low) == null && !mineAlready && o?.known == false) {
            preferredEnglishOmission(word, choices) { English.lm(before, it) }
        } else null
        val suggestions = if (omission != null && omission !in ranked.take(pinned)) {
            ranked.take(pinned) + omission + ranked.drop(pinned).filter { it != omission }
        } else ranked
        cands = (if (big == null || suggestions.indexOf(big) in 0 until max) suggestions.take(max) else suggestions.take(max - 1) + big).let { mix(it, emoji(low), 3) }
        onChange()
    }

    /** 数字に続く英字（2nd・7pm・3 days） */
    private fun refreshNumber() {
        val o = if (word.length < 3) null else English.word("$before ", word, pos)
        val g = Numbers.english(num, word, o?.cands.orEmpty().take(3))
        apos = false; doubt = g.auto.isNotEmpty(); choices = emptyList()
        auto = if (editingExisting || !prefs.enFix || noFix || light || again() || word.any { it.isUpperCase() } || all()[(num + word).lowercase()]?.let { it >= KEEP } == true) "" else g.auto
        cands = g.cands.take(InputLevels.english(ahead)); onChange()
    }
    private fun commitNumber(full: String, tail: String) {
        val was = num + word; val out = full.drop(num.length); val w = word
        val stay = full == was && again(); if (stay) remember(was.lowercase(), KEEP)
        contextAccepted(); metric(EnglishInputEvent.WORD); if (full != was) metric(EnglishInputEvent.FIX)
        tried = if (full != was) Triple(before, w, false) else null; picked = false
        word = ""; num = ""; pos.clear(); auto = ""; cands = emptyList(); choices = emptyList(); editingExisting = false; recents.clear(); last = null; back = ""
        ed.commit(out + tail); if (tail == " ") oneSpace()
        fixed = if (full != was) was to full + tail else null
        correctionNotice = if (full != was) "$was → $full" else null
        onCommit()
    }

    /** 空白なしで続けて打ったもの（implanning → I'm planning）。後ろの語が打ち終わっていれば true */
    private fun join(low: String): Pair<String, Boolean>? {
        if (de) return null
        for (x in SHORT) {
            val a = x.lowercase().replace("'", "")
            for (h in listOf(a, x.lowercase())) if (low.startsWith(h) && low.length >= h.length + 3) {
                val rest = low.drop(h.length); val o = English.word("$before$x ", rest, pos.takeLast(rest.length)) ?: continue
                if (o.known) return "$x $rest" to true
                o.cands.firstOrNull { it.lowercase().startsWith(rest) }?.let { return "$x $it" to false }
            }
        }
        return null
    }

    private fun commitWord(fix: String, tail: String) {
        if (num.isNotEmpty()) { commitNumber(fix.ifEmpty { num + word }, tail); return }
        val w = word; var out = fix.ifEmpty { w }; val options = choices; val left = before
        val wasEditing = editingExisting
        val stay = again(); if (stay) { out = w; remember(w, KEEP) }   // 消して打ち直した＝直してほしくない
        val named = Brands.name(w) == out
        tried = if (out != w && (de || named || !out.equals(w, true))) Triple(left, w, false) else null; picked = false
        contextAccepted(); metric(EnglishInputEvent.WORD)
        if (out != w) metric(EnglishInputEvent.FIX)
        editingExisting = false; choices = emptyList()
        word = ""; pos.clear(); auto = ""; cands = emptyList()
        ed.commit(out + tail); if (tail == " ") oneSpace()
        fixed = if (if (de || named) out != w else !out.equals(w, true)) w to out + tail else null  // 英語で大文字にしただけのときは、戻す対象にしない
        if (out == w && !apos && !doubt && !wasEditing) remember(w, 1)
        back = ""
        correctionNotice = if (out != w) "$w → $out" else null
        // 空白を押すつもりのない所で空白になった（a out → about）
        val p = last; last = null
        if (p != null && !wasEditing && tail.isNotEmpty() && prefs.enFix && !noFix && !light && (left.endsWith(p.second + " ") || left.endsWith(p.second + " '")) && all()[w.lowercase()].let { it == null || it < KEEP }) {
            val q = if (left.endsWith("'")) "'" else ""   // did 't → didn't
            val was = "${p.second} $q$out$tail"; val one = English.join(left.dropLast(p.second.length + 1 + q.length), p.first, q + w)
            if (one != null && ed.before(was.length) == was && ed.replaceBefore(was, one + tail)) {
                fixed = "${p.first} $q$w" to one + tail; correctionNotice = "${p.first} $q$w → $one"; recents.clear(); back = ""; onCommit(); return
            }
        }
        if (!de && tail == " " && !wasEditing && ' ' !in out) last = w to out
        val revised = if (!wasEditing) reconsider(out, tail) else false
        if (!de && !revised && !wasEditing) lookBack(out, tail)
        if (!de && !revised && !wasEditing && tail == " " && learn && !plain && !noFix && !light &&
            prefs.enFix && prefs.contextFix && w.lowercase() !in COLLOQUIAL && users().none { it.key.equals(w, true) && it.value >= KEEP } && ' ' !in out) {
            if (out != w) recents.add(Recent(w, out, left, options, tail))
            else if (w.length >= 3 && w[0].isLowerCase() && options.any { it.word.equals(w, true) } &&
                options.any { !it.word.equals(w, true) && it.distance <= 8.0 }) {
                // 本物の単語同士のタイプミス (meat/meet 等) も強い後続文脈があるときだけ再評価。
                recents.add(Recent(w, out, left, options, tail))
            }
        }
        onCommit()
    }

    /** 次の語が決まってから、前の語の ' を補う（its going → it's going）。its・your・were などは、それだけでは決められない */
    private fun lookBack(w: String, tail: String) {
        if (!prefs.enFix || !prefs.contextFix || noFix || light || !learn || plain) return
        val m = PREV.find(before) ?: return; val p = m.groupValues[1]; val q = BACK[p.lowercase()] ?: return
        if (all()[p.lowercase()]?.let { it >= KEEP } == true) return
        val h = before.dropLast(p.length + 1)
        val d = English.lm(h, p) + English.lm("$h$p ", w) - English.lm(h, q) - English.lm("$h$q ", w)
        if (!(p.equals("your", true) && w == "welcome") && d < (if (p.lowercase() == "its") 3 else 2) + prefs.contextMargin) return
        val now = "$p $w$tail"; if (ed.before(now.length) != now) return
        val r = if (p[0].isUpperCase()) q.replaceFirstChar { it.uppercase() } else q
        if (!ed.replaceBefore(now, "$r $w$tail")) return
        fixed = now.dropLast(tail.length) to "$r $w$tail"; back = p.lowercase()
        correctionNotice = "$p → $r"
        recents.clear(); contextPending = true; metric(EnglishInputEvent.CONTEXT_FIX)
    }
    /** 直した語を最大2語先まで再評価する。辞書の前後のつながりと、元のタッチ候補を使う。
     * 画面の末尾が記録どおりのときだけ置き換える。利用者が編集した文章は書き換えない。 */
    private fun reconsider(w: String, tail: String): Boolean {
        if (recents.isEmpty()) return false
        if (!prefs.enFix || !prefs.contextFix || noFix || light || plain || !learn || w.any { !it.isLetter() && it != '\'' }) { recents.clear(); return false }
        // 1語だけ保持すると未解決の語が次の誤入力を隠す。最大2語を独立に見直す。
        val iterator = recents.iterator()
        while (iterator.hasNext()) {
            val r = iterator.next()
            r.following += w + tail; r.count++
            val expected = r.chosen + r.following
            if (ed.before(expected.length) != expected) { iterator.remove(); continue }
            if (reconsiderOne(r, expected, tail)) {
                // 前の語を変更したので、他の候補の左文脈は古くなっている。
                recents.clear(); return true
            }
            if (r.count >= 2 || tail != " ") iterator.remove()
        }
        return false
    }

    private fun reconsiderOne(r: Recent, expected: String, tail: String): Boolean {
        val suffix = TOKEN.findAll(r.following).map { it.value }.take(2).toList()
        fun modelWord(x: String) = COLLOQUIAL[x.lowercase()] ?: x
        fun costs(candidate: String): Pair<Double, Double>? {
            val model = modelWord(candidate)
            val first = English.lm(r.prefix, model)
            if (first >= 90) return null
            var context = r.prefix + model + " "; var right = 0.0
            for (x in suffix) {
                val token = modelWord(x); val cost = English.lm(context, token)
                if (cost >= 90) return null
                right += cost; context += token + " "
            }
            return first to right
        }
        val base = costs(r.chosen) ?: return false
        val wasCorrected = r.original != r.chosen
        val chosenDistance = r.choices.firstOrNull { it.word.equals(r.chosen, true) }?.distance
        val alternatives = listOf(English.Choice(r.original, 0.0)) + r.choices.filter {
            chosenDistance != null && it.distance <= chosenDistance + (if (wasCorrected) 2.0 else 8.0)
        }.take(3)
        val best = alternatives.distinctBy { it.word.lowercase() }.filterNot { it.word.equals(r.chosen, true) }.mapNotNull { c ->
            val cost = costs(c.word) ?: return@mapNotNull null
            val extra = if (c.word.equals(r.original, true)) 0.0 else if (wasCorrected) 2.0 else 1.0
            val touch = if (chosenDistance != null) (c.distance - chosenDistance).coerceIn(-3.0, if (wasCorrected) 3.0 else 8.0) else 0.0
            val gain = base.first + base.second - cost.first - cost.second - extra - touch
            // 後ろの語との合い方がはっきり違うか、前後を合わせて大きく違うときだけ
            if (base.second - cost.second >= (if (wasCorrected) 2.5 else if (gain >= 6 + prefs.contextMargin) 3.0 else 4.0) && gain >= (if (wasCorrected) 2.5 else 3.0) + prefs.contextMargin) c.word to gain else null
        }.maxByOrNull { it.second }
        if (best != null) {
            val replacement = best.first + r.following
            if (ed.replaceBefore(expected, replacement)) {
                fixed = expected.dropLast(tail.length) to replacement; back = r.chosen.lowercase()
                correctionNotice = "${r.chosen} → ${best.first}"
                contextPending = true; metric(EnglishInputEvent.CONTEXT_FIX)
                return true
            }
        }
        return false
    }
    private var back = ""
    private var last: Pair<String, String>? = null    // 直前に空白で終えた語（打ったまま, 入った形）
    /** 前の版で「覚えた語」に入ってしまった打ち間違いを取り除く */
    fun purge() {
        if (de) return
        val m = all(); val n = m.filter { (w, _) -> English.word("", w, English.centers(w))?.auto?.isEmpty() != false }
        if (n.size != m.size) prefs.enWords = n.entries.joinToString("\n") { "${it.key}\t${it.value}" }
    }

    /** 次に来やすい語。文は作らない */
    private fun follow(): List<String> {
        val b = ed.before(80); if (ahead == 0 || b.isBlank()) return emptyList()   // 何も書いていない欄では出さない
        val result = ((if (InputLevels.own(ahead)) own(b) else emptyList()) + English.next(b)).map { Brands.name(it) ?: it }.distinct().let { mix(it, emoji(b.trimEnd().takeLastWhile { c -> c.isLetter() }), 2) }
        return if (ahead == 1) result.take(3) else result
    }
    /** 何も打っていないときに、続きを出す */
    fun peek() {
        if (active || plain || waiting || ahead < 2 || cands.isNotEmpty()) return
        val b = ed.before(2); if (b.isNotEmpty() && b.last() != ' ' && b.last() !in ".!?\n") return
        cands = follow(); if (cands.isNotEmpty()) onChange()
    }

    /** 文の途中に戻って打ったとき、後ろに元からあった空白と二重にしない */
    private fun oneSpace() { if (ed.after(1) == " ") ed.deleteAfter(" ") }

    fun space() {
        if (heldRange != null) reset()
        contextAccepted(); gap = false
        if (active) { commitWord(auto, " "); spaced = true }
        else {
            val b = if (plain) "" else ed.before(3)
            val prev = last?.takeIf { !plain }
            val short = prev?.let { p -> SLIP[p.first.lowercase()]?.takeIf { spaced && prefs.enFix && !noFix && !light && ed.before(p.second.length + 1) == p.second + " " } }
            if (prev != null && short != null) {  // i␣␣ は in␣ の打ち間違い（n のつもりで空白）。この3つで文は終わらない
                val l = prev.second; ed.replaceBefore("$l ", (if (l == "I" && ed.before(80).dropLast(2).trimEnd().let { it.isEmpty() || it.last() in ".!?" }) "In" else short) + " "); spaced = false; last = null
            } else if (spaced && b.length >= 2 && b.endsWith(" ") && b[b.length - 2].isLetterOrDigit()) { ed.delete(1); ed.commit(". "); spaced = false }  // 空白2回でピリオド
            else { if (!autoSpace) ed.commit(" "); spaced = !autoSpace }
            fixed = null; recents.clear(); correctionNotice = null
        }
        autoSpace = false; cands = emptyList()
        if (plain) onChange() else think()
    }

    /** 候補の言葉について覚えたことを消し、候補を出し直す。消すものがあれば true */
    fun forget(w: String): Boolean {
        if (heldRange != null) reset()
        val m = all(); val n = m.filterKeys { !it.equals(w, true) }; val hit = n.size != m.size
        if (hit) prefs.enWords = n.entries.joinToString("\n") { "${it.key}\t${it.value}" }
        tried = null
        if (active) refresh() else { cands = follow(); onChange() }
        return hit
    }

    fun pick(i: Int) {
        val w = cands.getOrNull(i) ?: return
        heldRange?.let { range ->
            reset()
            val lead = range.text.takeWhile { it == ' ' }; val trail = range.text.takeLastWhile { it == ' ' }
            if (!plain && !noFix && ed.selectedRange() == range &&
                ed.replaceSelected(range, lead + w + trail)) onCommit()
            return
        }
        contextAccepted()
        if (!active && wantsGap()) ed.commit(" ")
        gap = false
        val own = active && i == 0
        val old = word; val replacing = editingExisting; var rest = ""
        if (replacing) {
            val suffix = TOKEN_AT_START.find(ed.after(80))?.value.orEmpty()
            if (suffix.isNotEmpty() && !ed.deleteAfter(suffix)) return
            rest = suffix
        }
        val next = ed.after(1)   // 後ろに空白があれば、足した空白と合わせて1つにする。, や . の前には足さない
        val tail = if (next.isNotEmpty() && next != " " && next != "\n" && (replacing || next in PUNCT)) "" else " "
        if (active && num.isNotEmpty()) {
            if (own && doubt) remember((num + word).lowercase(), KEEP)   // 打ったままをわざわざ選んだ
            commitNumber(w, tail); if (fixed != null) { picked = true; correctionNotice = null; tried = null }
            autoSpace = tail.isNotEmpty(); spaced = false; think(); return
        }
        val n = if (active) "" else Numbers.before(ed.before(20))
        if (n.isNotEmpty() && w.length > n.length && w.startsWith(n) && !autoSpace) {   // 数字の直後に出した 2nd・2 days
            ed.commit(w.drop(n.length) + tail); if (tail == " ") oneSpace(); onCommit()
            tried = null; fixed = null; picked = false; recents.clear(); correctionNotice = null
            autoSpace = tail.isNotEmpty(); spaced = false; cands = emptyList(); think(); return
        }
        if (!active && !autoSpace && ed.before(1).lastOrNull()?.isLetterOrDigit() == true) ed.commit(" ")
        word = ""; pos.clear(); auto = ""; fixed = null
        editingExisting = false; choices = emptyList()
        ed.commit(w + tail); if (tail == " ") oneSpace()
        if (old.isNotEmpty()) metric(EnglishInputEvent.WORD); onCommit()
        correctionNotice = if (old.isNotEmpty() && old != w) "$old → $w" else null
        tried = null; picked = false
        val changed = if (!replacing) reconsider(w, tail) else { recents.clear(); false }
        // 候補を選んで変わった語も、日本語と同じように ↩ で戻せる
        if (!changed && old.isNotEmpty() && !w.equals(old + rest, true)) { fixed = old + rest to w + tail; picked = true; correctionNotice = null }
        if (old.length > 1 && w != old && w == old.uppercase()) remember(w, 2)   // 選んだ大文字の形は、次から前に出す
        if (own) remember(w, if (apos || doubt) KEEP else 2)  // 打ったままの語をわざわざ選んだら、すぐ覚える
        autoSpace = tail.isNotEmpty(); spaced = false; cands = emptyList(); think()
    }

    /** 打っている途中なら1字消す。自動で直した直後なら、元の語に戻して覚える */
    fun backspace(): Boolean {
        if (heldRange != null) reset()
        tried = tried?.copy(third = true)
        gap = false; spaced = false; autoSpace = false; last = null; recents.clear(); correctionNotice = null
        if (active) {
            word = word.dropLast(1); pos.removeAt(pos.size - 1)
            if (active) refresh() else { cands = emptyList(); auto = ""; num = ""; editingExisting = false; ed.compose("", null); peek(); onChange() }
            return true
        }
        // 直した直後の ⌫ は、ふつうに1字消すだけ。元の語には、候補の上の ↩ で戻す
        fixed = fixed?.let { f -> if (ed.before(f.second.length) == f.second && !f.second.last().isLetterOrDigit()) f.first to f.second.dropLast(1) else null }
        if (fixed == null) contextPending = false
        if (cands.isNotEmpty()) { cands = emptyList(); onChange() }
        return false
    }

    /** 直した語を元に戻せるなら、その元の語 */
    val undoable get() = fixed?.first
    /** 直したものを、打ったままに戻す。1回戻した語は、次から直さない。
     * 次の語を見て直したもの（your → you're など）は、ふだん正しく使う語なので2回で覚える */
    fun undo() {
        val f = fixed ?: return; fixed = null
        if (ed.before(f.second.length) != f.second) { contextPending = false; onChange(); return }
        val tail = f.second.takeLastWhile { !it.isLetterOrDigit() }
        ed.delete(f.second.length); ed.commit(f.first + tail)
        tried = null
        if (picked) { picked = false; recents.clear(); correctionNotice = null; cands = emptyList(); onChange(); return }
        metric(if (contextPending) EnglishInputEvent.CONTEXT_UNDO else EnglishInputEvent.UNDO); contextPending = false
        if (back.isNotEmpty() && ' ' in f.first) remember(back, KEEP / 2) else if (back.isNotEmpty()) remember(f.first, KEEP / 2) else remember(f.first, KEEP)
        back = ""; recents.clear(); correctionNotice = null; cands = emptyList(); onChange()
    }

    /** 打ち終える（改行・送信・123・絵文字・言語の切り替え）。空白を打ったときと同じように直す */
    fun finish(keep: Boolean = false) { contextAccepted(); if (active) commitWord(auto, ""); heldRange = null; cands = emptyList(); recents.clear(); if (!keep) autoSpace = false; spaced = false; last = null; onChange() }
    /** , や ? の前の空白を詰める。候補の後に足した空白だけでなく、自分で打った空白1つも詰める */
    private fun closeUp(s: String) {
        if (s !in PUNCT || s in ":;)" && !autoSpace) return
        val b = ed.before(2); if (b.length == 2 && b[1] == ' ' && (b[0].isLetterOrDigit() || b[0] in "'\")")) ed.delete(1)
    }
    /** 記号の画面で打った字。候補の後に足した空白は詰める */
    fun symbol(s: String) {
        if (heldRange != null) reset()
        contextAccepted()
        closeUp(s); gap = s in GAPS
        ed.commit(s); fixed = null; recents.clear(); correctionNotice = null; autoSpace = false; spaced = false; cands = emptyList(); onChange()
    }
    /** 手が止まったら、' を補うだけの直しは先に画面に出す。アプリの送信ボタンは押される前に分からないため */
    fun settle() { if (active && auto.isNotEmpty() && !plain && !editingExisting && !noFix) ed.previewCorrection(auto.drop(num.length)) }

    // ---- 辞書にない語を覚える（2回使うか、わざわざ選んだら本物とみなす） ----
    // 1字打つたびに見るので、中身が変わったときだけ読み直す
    private var read: String? = null; private var known: Map<String, Int> = emptyMap(); private var used: Map<String, Int> = emptyMap()
    private fun all(): Map<String, Int> { val s = prefs.enWords; if (s != read) { known = s.split('\n').mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to (it[1].toIntOrNull() ?: 0) } }.toMap(LinkedHashMap()); used = known.filterValues { it >= 2 }; read = s }; return known }
    private fun users(): Map<String, Int> { all(); return used }
    private fun remember(w: String, n: Int) {
        if (!learn || plain || w.length < 2 || n < KEEP / 2 && English.word("", w, w.map { -1f to -1f })?.known != false) return
        val m = LinkedHashMap(all()); val c = (m.remove(w) ?: 0) + n; m[w] = c
        prefs.enWords = m.entries.toList().takeLast(2000).joinToString("\n") { "${it.key}\t${it.value}" }
    }

    companion object {
        /** よく使う順の、' の付く形 */
        private val SHORT = ("I'm don't it's I'll that's can't you're I've I'd didn't doesn't let's we're isn't there's they're he's what's she's won't you'll we'll wasn't couldn't haven't wouldn't you've aren't we've here's " +
            "shouldn't it'll they'll who's hasn't you'd weren't he'll she'll we'd they've hadn't they'd where's how's he'd she'd that'll ain't").split(' ')
        // 口語・チャットの正しい書き方を一般語の誤入力と決めつけない。評価時だけ標準語に置き換える。
        private val COLLOQUIAL = mapOf("cuz" to "because", "cos" to "because", "coz" to "because",
            "tho" to "though", "thru" to "through", "gonna" to "going", "wanna" to "want", "gotta" to "got",
            "kinda" to "kind", "sorta" to "sort", "y'all" to "you", "lol" to "laugh", "lmk" to "let", "idk" to "know", "tbh" to "honest")
        private val TOKEN = Regex("[A-Za-z]+(?:'[A-Za-z]+)*")
        private val TOKEN_AT_END_EN = Regex("[A-Za-z]+(?:'[A-Za-z]*)?$"); private val TOKEN_AT_END_DE = Regex("[A-Za-zÄÖÜäöüßẞ]+(?:'[A-Za-zÄÖÜäöüßẞ]*)?$")
        private val TOKEN_AT_END get() = if (English.german) TOKEN_AT_END_DE else TOKEN_AT_END_EN
        private val TOKEN_AT_START_EN = Regex("^[A-Za-z']+"); private val TOKEN_AT_START_DE = Regex("^[A-Za-zÄÖÜäöüßẞ']+")
        private val TOKEN_AT_START get() = if (English.german) TOKEN_AT_START_DE else TOKEN_AT_START_EN
        private val BACK = mapOf("its" to "it's", "were" to "we're", "well" to "we'll", "your" to "you're", "hell" to "he'll", "shell" to "she'll", "id" to "I'd", "ill" to "I'll")
        private val PREV = Regex("(?<![\\w'])(its|were|well|your|hell|shell|id|ill) $", RegexOption.IGNORE_CASE)
        private val SLIP = mapOf("i" to "in", "o" to "on", "a" to "an")
        private val GAPS = setOf(",", "?", "!")
        // 英単語や数字のすぐ後の , ? !。example.com/a?b や a@b, のような続きは対象にしない
        private val GAP = Regex("(^|\\s)[\"'(“]*[\\p{L}\\p{N}'’-]+[\"')”]*[,?!]+$")
        private const val KEEP = 100; private val PUNCT = setOf(".", ",", "!", "?", ":", ";", ")") }
}

/** 大文字の付け方が決まっているサービス・製品の名前 */
object Brands {
    // 普通の語と重ならないもの。空白で自動的にこの形へ直す
    private val SURE = ("WhatsApp YouTube YouTuber Facebook Instagram TikTok Twitter LinkedIn Snapchat Pinterest Reddit Tumblr Telegram WeChat KakaoTalk Viber Spotify Netflix Hulu Crunchyroll SoundCloud Shazam " +
        "Google Gmail Microsoft OneDrive OneNote SharePoint PowerPoint Dropbox iCloud iPhone iPad iPod iMac iOS iPadOS macOS MacBook AirPods AirPod AirTag AirDrop FaceTime iMessage CarPlay HomePod AppleCare " +
        "ChatGPT OpenAI DeepSeek GitHub GitLab Bitbucket JavaScript TypeScript PostgreSQL MySQL SQLite MongoDB GraphQL Kubernetes PyTorch TensorFlow NumPy Vercel Netlify Supabase Cloudflare WordPress Shopify HubSpot Salesforce ServiceNow Zendesk Atlassian Jira Trello Figma Canva Photoshop " +
        "PayPal PayPay eBay AliExpress AliPay Rakuten Mercari IKEA Walmart Airbnb TripAdvisor Expedia UberEats DoorDash Duolingo Grammarly Evernote Coursera Udemy Wikipedia Zoho LibreOffice OpenOffice VMware NVIDIA AMD Samsung Huawei Xiaomi OnePlus Nintendo PlayStation Xbox GeForce DuckDuckGo Firefox BitTorrent VirtualBox QuickTime LastPass NordVPN DeepL FedEx BMW HSBC SoftBank DoCoMo " +
        // 略語。別の語（url → Ural、vpn → von）に直されるのも防ぐ
        "PDF SQL HTML CSS URL USB FAQ PMP PSM PSPO CSV XML JSON HTTP HTTPS VPN DNS CPU GPU LLM SDK NFC GPS ATM PhD KPI ROI CEO CFO CTO SaaS DevOps LTE SSD HDD PNG JPG JPEG CRM ERP AWS GCP HBO API APK OCR OKR MVP SLA NDA UX UI QA IoT RPA DHL GDP GDPR IELTS TOEIC TOEFL JLPT MBA SSO OTP PC DVD HDMI").split(' ')
        .associateBy { it.lowercase() }
    // 普通の語でもあるもの。候補に出すだけで、勝手には直さない
    private val MAYBE = "LINE Slack Zoom Teams Discord Notion Signal Messenger Threads Steam Twitch Apple Amazon Meta Windows Android Chrome Safari Edge Bing Outlook Word Excel Access Claude Gemini Copilot Grok Perplexity Python Java Rust Swift Docker Linear Asana Miro Stripe Square Visa Suica Switch Oracle Intel Target Uber Tinder Bumble Lyft Bolt Wise Revolut Substack Medium Quora Yelp Pages Numbers Keynote Siri Alexa Galaxy Pixel Kindle Prime Ring Tesla Adobe".split(' ').associateBy { it.lowercase() }
    private val ALL = SURE.values.toList()
    /** iphones・whatsapp's も含む */
    fun name(w: String): String? {
        val l = w.lowercase(); SURE[l]?.let { return it }
        for (t in TAILS) if (l.endsWith(t)) SURE[l.dropLast(t.length)]?.let { return it + t }
        return null
    }
    private val TAILS = listOf("'s", "s")
    fun maybe(w: String) = MAYBE[w.lowercase()]
    fun starting(low: String) = ALL.filter { it.length > low.length && it.lowercase().startsWith(low) }
}

private val SELECTED_ENGLISH_WORD = Regex("[A-Za-z]+(?:'[A-Za-z]+)*")
private val SELECTED_GERMAN_WORD = Regex("[A-Za-zÄÖÜäöüßẞ]+(?:'[A-Za-zÄÖÜäöüßẞ]+)*")

private fun selectedWord(text: String, german: Boolean): Boolean =
    text.length in 1..32 && (if (german) SELECTED_GERMAN_WORD else SELECTED_ENGLISH_WORD).matches(text)

private fun isWholeReselectedWord(range: SelectedRange, german: Boolean): Boolean {
    if (!selectedWord(range.text, german)) return false
    // 日本語の字とくっついていても（今日はmeetingです）、英字の語としては切れている
    fun latin(c: Char?) = c != null && c < '\u0250' && c.isLetterOrDigit()
    fun joined(c: Char?) = c != null && (latin(c) || c in "'’_-@/")
    val left = range.before; val right = range.after
    return !joined(left.lastOrNull()) && !joined(right.firstOrNull()) &&
        !(left.endsWith('.') && latin(left.getOrNull(left.length - 2))) &&
        !(right.startsWith('.') && latin(right.getOrNull(1)))
}

private fun singleEnglishOmission(typed: String, candidate: String): Boolean =
    candidate.length == typed.length + 1 &&
        candidate.indices.any { candidate.removeRange(it, it + 1) == typed }

/** タッチ候補の中で1字だけ足した語が明確に合う場合、表示順にだけ使う。 */
internal fun preferredEnglishOmission(typed: String, complete: List<English.Choice>,
                                      cost: (String) -> Double): String? {
    if (typed.length !in 4..31 || typed.any { it !in 'a'..'z' }) return null
    val ranked = complete.asSequence().take(6).filter { choice ->
        choice.word.isNotEmpty() && choice.word.all { it in 'a'..'z' } &&
            choice.distance.isFinite() && choice.distance in 0.0..8.0
    }.distinctBy { it.word }.mapNotNull { choice ->
        val language = cost(choice.word)
        if (language.isFinite() && language < 90) choice.word to (language + 0.5 * choice.distance) else null
    }.sortedBy { it.second }.toList()
    val best = ranked.firstOrNull() ?: return null
    val next = ranked.getOrNull(1)
    if (next == null || next.second - best.second < 2.5) return null
    return best.first.takeIf { singleEnglishOmission(typed, it) }
}

/** 候補の順位だけを改善する。関係ない単語・既知語・自動確定の扱いは変えない。 */
internal fun rankEnglishSuggestions(words: List<String>, typed: String, missing: Boolean,
                                    right: List<String>, cost: (String, List<String>) -> Double): List<String> {
    if (words.size < 2 || typed.length < 3 || (!missing && right.isEmpty())) return words
    fun omitted(word: String) = singleEnglishOmission(typed, word.lowercase())
    val fixed = words.mapIndexed { i, w ->
        val eligible = w.all { it.isLetter() || it == '\'' } && (right.isNotEmpty() || missing && omitted(w))
        if (!eligible) return@mapIndexed i to Double.POSITIVE_INFINITY
        val c = cost(w, right)
        i to (if (c.isFinite() && c < 90) c + i * 1.5 - (if (missing && omitted(w)) 1.5 else 0.0) else Double.POSITIVE_INFINITY)
    }
    // 元の順位を原則維持し、明確に有利な場合にだけ1つ前へ移す。
    val best = fixed.minByOrNull { it.second } ?: return words
    if (best.first == 0 || !best.second.isFinite()) return words
    val previous = fixed[best.first - 1]
    if (previous.second.isFinite() && previous.second - best.second < 2.0) return words
    // 比較できなかった候補を飛ばさない。文字欠落は単語補完と同じ候補追加の扱い。
    if (!previous.second.isFinite() && !(missing && omitted(words[best.first]))) return words
    return words.toMutableList().apply { add(best.first - 1, removeAt(best.first)) }
}
