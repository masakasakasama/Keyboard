package app.mozckbd

data class SelectedRange(val start: Int, val end: Int, val text: String, val before: String, val after: String)

/** 入力欄への操作。画面部品に依存させず、パソコン上でも試せるようにする。 */
interface Editor {
    fun commit(text: String)
    /** caret は、打っている途中の文字の中でのカーソルの位置。-1 なら末尾 */
    fun compose(text: CharSequence, focus: IntRange?, caret: Int = -1)
    fun before(n: Int): String
    fun delete(n: Int) {}
    /** 英語の打ち直し専用。カーソルより前の既存の語を選んで編集する。 */
    fun reopenBefore(text: String): Boolean = false
    fun after(n: Int): String = ""
    fun afterPreedit(n: Int): String = after(n)
    fun selectedRange(): SelectedRange? = null
    fun replaceSelected(snapshot: SelectedRange, replacement: String): Boolean = false
    fun deleteAfter(expected: String): Boolean = false
    fun replaceBefore(expected: String, replacement: String): Boolean {
        if (before(expected.length) != expected) return false
        delete(expected.length); commit(replacement); return true
    }
    /** 打っている途中の前半だけを確定し、残りは打っている途中のまま、カーソルをその先頭に置く */
    fun commitPart(text: String, rest: String) { commit(text); compose(rest, null, 0) }
    /** （）や「」を入れて、カーソルを間に置く */
    fun commitPair(text: String) = commit(text)
    fun previewCorrection(text: String) = compose(text, null)
}

/** 打っている途中の文字・変換中の状態・候補を管理する。変換と学習はすべて Mozc に任せる。 */
class Composer(private val ed: Editor, private val onChange: () -> Unit, private val onCommit: () -> Unit) {
    /** 裏で辞書を引いた結果を、画面のスレッドに戻す。未設定なら同期で実行する。 */
    var postNext: ((() -> Unit) -> Unit)? = null
    var suggestionScope: () -> Long? = { 0L }
    private var suggestionGeneration = 0L
    private var pendingSuggestion: (() -> Unit)? = null
    private var readingSuggestions = false
    private var following: Pair<Long, String>? = null

    private fun cancelSuggestions() {
        suggestionGeneration++
        pendingSuggestion = null
        following = null
    }

    private fun startSuggestion() {
        if (readingSuggestions) return
        val request = pendingSuggestion ?: return
        pendingSuggestion = null
        readingSuggestions = true
        request()
    }

    private fun suggest(find: () -> List<String>, apply: (List<String>) -> Unit) {
        val scope = suggestionScope() ?: return
        val generation = suggestionGeneration
        val post = postNext
        if (post == null) { apply(find()); return }
        pendingSuggestion = {
            Mozc.readAhead {
                val result = runCatching(find).getOrDefault(emptyList())
                post {
                    readingSuggestions = false
                    if (generation == suggestionGeneration && scope == suggestionScope()) apply(result)
                    startSuggestion()
                }
            }
        }
        startSuggestion()
    }

    private var pre = ""    // カーソルより前の、打っている途中の文字
    private var post = ""   // カーソルより後ろ
    var comp: String
        get() = pre + post
        private set(v) { pre = v; post = "" }
    val caret get() = pre.length
    var converting = false; private set
    var cands: List<String> = emptyList(); private set
    var romaji = false
    /** 予測変換の強さ（InputLevels） */
    var ahead = InputLevels.DEFAULT_POWER
    private var told = -1
    /** 変換エンジンに強さを伝える */
    private fun tell() { if (told != ahead && Mozc.ready) { Mozc.eval("level", "$ahead"); told = ahead } }
    /** 前の文章の後に、本人が書いたことのある続き。打っている途中の並びに使う */
    var usual: (String) -> List<String> = { emptyList() }
    /** 本人がよく書く続き・コピーした文にあった言葉 */
    var own: (String) -> List<String> = { emptyList() }
    var copied: (String) -> List<String> = { emptyList() }
    /** 読みに合う絵文字。null なら、絵文字を前に出さない */
    var emoji: ((String) -> List<String>)? = null
    var emojiLevel = 2
    private fun mixed(list: List<String>, yomi: String): List<String> {
        if (emojiLevel == 0) return list.filterNot(EmojiWords::isEmoji)   // Mozc が自分で出す絵文字も出さない
        val f = emoji ?: return list; val hand = f(yomi); val e = EmojiWords.shown((hand + list.filter(EmojiWords::isEmoji)).distinct()).let { if (emojiLevel == 1) hand.filter(it::contains).take(1) else it.take(if (emojiLevel > 2) 6 else 3) }
        if (emojiLevel == 1) { val w = list.filterNot(EmojiWords::isEmoji); return w.take(4) + e + w.drop(4) }
        if (e.isEmpty()) return list
        val w = list.filter { it !in e }; val n = if (emojiLevel > 2) 1 else if (hand.isEmpty()) 3 else 2
        return w.take(n) + e + w.drop(n)
    }
    /** 打ち間違いの直しを断った読み。同じ読みには、もう直し案を出さない */
    var rejected: (String) -> Boolean = { false }
    /** この読みで、打ち間違いの直し案を断った記憶を、文脈ごとの分も全部消す */
    var forgetReading: (String) -> Unit = {}
    var reject: (String, Boolean) -> Unit = { _, _ -> }
    private var plain: List<String> = emptyList()        // 打った分だけを変換した候補
    private var fixes: Pair<String, List<String>>? = null  // 出した直し案と、そのときの読み
    private var refused: String? = null                  // 直し案を選ばずに確定した読み。すぐ消したり取り消したりしなければ覚える
    private fun refusalKey(yomi: String): String {
        val left = context.takeLast(24).trim()
        if (left.isEmpty()) return yomi
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(left.toByteArray(Charsets.UTF_8))
        return yomi + "\t" + digest.take(12).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }
    private var lastRefusalKey: String? = null
    private var hiddenFix: Pair<String,String>? = null
    private fun settle() { refused?.let { reject(it, true) }; refused = null }
    private fun chosen(yomi: String, text: String) {
        refused = fixes?.takeIf { it.first == yomi && yomi.length > 1 && it.second.isNotEmpty() && text !in it.second }?.let { refusalKey(yomi) }
        lastRefusalKey = refused ?: hiddenFix?.takeIf { it.first == yomi }?.second
        fixes = null; hiddenFix = null
    }
    private var context = ""
    private var raw = ""  // ローマ字入力で実際に打った英字。わからなくなったら空
    private var fixed: String? = null  // 1番目の候補が打ち間違いの直し案なら、その読み
    /** 確定キーで、自然な変換にしてから確定する（短い言葉は打ったまま） */
    var smart = true
    private var asIs = false                             // 変換を取り消した直後は、打ったまま確定する
    private var parts: List<String> = emptyList()        // カーソルより前だけを変換した候補
    /** 画面に出す候補。｜ は、カーソルの前だけを確定するもの */
    val labels get() = if (parts.isEmpty()) cands else cands.map { if (it in parts) "$it｜" else it }
    private var typed: String? = null  // 直した読みで変換している間、打ったままの文字を取っておく
    val active get() = comp.isNotEmpty()
    private var last: Pair<String, String>? = null  // 直前に確定した 読み と 文字
    /** 直前の確定を取り消せるなら、その読み */
    val undoable get() = last?.first

    /** 直前の確定を取り消して、かなに戻す。学習も取り消す */
    fun undo() {
        val (yomi, text) = last ?: return
        last = null; refused = null
        if (active || ed.before(text.length) != text) { onChange(); return }
        lastRefusalKey?.let { reject(it, false) }; lastRefusalKey = null
        Mozc.eval("undo")
        ed.delete(text.length); context = ed.before(60); comp = yomi; raw = ""
        refresh(); asIs = true
    }

    /** 選んだ、確定済みの文字の読み。候補を選ぶか変換キーを押すまでは、入力欄には何も書かない */
    var held: String? = null; private set
    private var heldRange: SelectedRange? = null
    /** 確定済みの文字を選んだとき、その変換候補を出す */
    fun reselect(text: String) {
        cancelSuggestions()
        if (active || !Mozc.ready || text.length !in 1..40 || text.none { it in 'ぁ'..'ヺ' || it in '一'..'鿿' || it == '々' } || text.any { it == '\n' || it == '\t' }) return
        val range = ed.selectedRange()?.takeIf { it.text == text && it.end.toLong() - it.start == text.length.toLong() } ?: return
        val hira = { s: String -> s.map { if (it in 'ァ'..'ヶ') it - 0x60 else it }.joinToString("") }
        Mozc.eval("cancel")
        val yomi = if (text.all { it in 'ぁ'..'ゖ' || it in 'ァ'..'ヶ' || it == 'ー' }) hira(text) else hira(Mozc.eval("reverse", text)?.preedit?.joinToString("") { it.key } ?: "").also { Mozc.eval("cancel") }
        if (yomi.isEmpty() || yomi.any { it in '一'..'鿿' }) return   // 読めなかった
        tell(); context = range.before.substringAfterLast('\n'); Mozc.eval("fix", "0"); Mozc.eval("context", context)
        val o = Mozc.eval("type", yomi) ?: return
        // 選んだ分だけを変換したもの。続きを足したものや、前半だけのものは出さない
        val list = (o.plain.map(::questionWidth) + yomi + yomi.map { if (it in 'ぁ'..'ゖ') it + 0x60 else it }.joinToString("")).distinct().filter { it != text }
        held = yomi; heldRange = range; cands = list; parts = emptyList(); onChange()
        improve(o.plain.map(::questionWidth), range.after) { ed.selectedRange() == range }
    }
    /** 選んだ文字を、打っている途中の読みとして引き取る。次に入力欄へ書いたものが、選んだ範囲と置き換わる */
    private fun takeHeld(): Boolean {
        val y = held ?: return true
        if (heldRange == null || ed.selectedRange() != heldRange) { reset(); return false }
        held = null; heldRange = null; last = null; raw = ""; typed = null; fixed = null; comp = y
        Mozc.eval("fix", "0"); Mozc.eval("context", context); Mozc.eval("type", y)
        return true
    }

    fun reset() {
        cancelSuggestions()
        held = null; heldRange = null; settle(); fixes = null; plain = emptyList(); lastRefusalKey = null; hiddenFix = null; displayedSegments = emptyList()
        comp = ""; converting = false; cands = emptyList(); parts = emptyList(); context = ""; last = null; asIs = false
        Mozc.eval("cancel"); Mozc.eval("new")
        onChange()
    }

    fun input(text: String) {
        val s = questionWidth(text)
        if (converting) submit()
        held = null; heldRange = null; settle(); last = null; asIs = false
        if (!active) context = ed.before(60)
        raw = if (romaji && post.isEmpty() && (pre.isEmpty() || raw.isNotEmpty())) (if (pre.isEmpty()) s else raw + s) else ""
        pre = if (romaji) Romaji.convert(pre + s) else pre + s
        if (raw.isNotEmpty() && Romaji.convert(raw) != pre) raw = ""
        refresh()
    }

    private fun refresh() {
        cancelSuggestions()
        tell(); converting = false; fixed = null; typed = null; parts = emptyList(); hiddenFix = null
        ed.compose(comp, null, if (post.isEmpty()) -1 else caret)   // 打った文字は、候補の計算を待たずに先に出す
        val front = if (pre.isNotEmpty() && post.isNotEmpty()) { Mozc.eval("fix", "0"); Mozc.eval("context", context); Mozc.eval("type", Romaji.finish(pre))?.cands?.take(4) } else null
        val kana = pre.dropLast(Romaji.tail(pre)) + post
        if (kana.isEmpty()) { Mozc.eval("cancel"); cands = emptyList(); plain = emptyList() }
        else { if (!romaji) Mozc.eval("fix", "1") else Romaji.fixes(raw).let { if (it.isEmpty()) Mozc.eval("fix", "0") else Mozc.eval("roman", *it.toTypedArray()) }; Mozc.eval("context", context); val o = Mozc.eval("type", kana); cands = o?.cands ?: emptyList(); fixed = o?.fixed; plain = o?.plain ?: emptyList()
            val wrong = o?.fixes.orEmpty(); fixes = kana to wrong
            if (wrong.isNotEmpty()) {
                val key = refusalKey(kana)
                val suppressed = if (rejected(key)) key else if (rejected(kana)) kana else null
                if (suppressed != null) { hiddenFix = kana to suppressed; cands = cands.filter { it !in wrong }; fixes = null; fixed = null }
            } }
        front?.filter { it != cands.firstOrNull() }?.take(3)?.let { p -> parts = p; cands = cands.take(1) + p + cands.drop(1).filter { it !in p } }
        // 本人が前にも続けて書いた言葉を先頭へ。打ち間違いの直し案が1番目のときは、その次
        var usualFirst: String? = null
        if (InputLevels.ownFirst(ahead) && post.isEmpty() && kana == pre && cands.size > 1) usual(context).let { u ->
            val i = cands.indexOfFirst { c -> u.any { it.startsWith(c) || c.startsWith(it) } }; val to = if (fixed == null && cands.getOrNull(i) in plain) 0 else 1   // 1番目は、打った分だけの変換のまま
            if (i >= 0 && to == 0) usualFirst = cands[i]
            if (i > to) cands = cands.toMutableList().apply { add(to, removeAt(i)) }
        }
        if (post.isEmpty() && kana == pre) copied(kana).filter { it != cands.firstOrNull() }.let { c -> if (c.isNotEmpty()) cands = cands.take(1) + c + cands.drop(1).filter { it !in c } }
        if (post.isEmpty() && kana == pre) PAIR_NAMES[kana]?.split(' ')?.let { p -> cands = cands.take(1) + p + cands.drop(1).filter { it !in p } }   // 1番目は、いつもの変換のまま
        val counter = if (post.isEmpty() && kana == pre) Numbers.counter(context, kana) else null
        if (counter != null) cands = listOf(counter) + cands.filter { it != counter }
        if (post.isEmpty() && kana.length > 1) cands = mixed(cands, kana)
        onChange()
        if (ahead >= 9 && plain.size >= 2 && kana == comp && counter == null) {
            val right = ed.afterPreedit(24)
            improve(plain.filterNot { it in parts || it == usualFirst }, right) { ed.afterPreedit(24) == right }
        }
    }

    private fun improve(exact: List<String>, right: String, stillHere: () -> Boolean) {
        if (ahead < 9 || exact.size < 2 || right.isEmpty() || suggestionScope() == null) return
        val list = cands
        val left = context
        suggest({ rankJapaneseContext(list, exact, left, right, Mozc::next) }) { ranked ->
            if (ranked.isNotEmpty() && ranked != list && cands == list && stillHere()) { cands = ranked; onChange() }
        }
    }

    /** 確定した後の候補。本人がよく書く続きと、次の語。文は作らない */
    private fun follow(words: List<String>, decorate: (List<String>) -> List<String> = { it }): List<String> {
        val scope = suggestionScope() ?: return emptyList()
        if (ahead == 0 || ed.after(1).isNotEmpty()) return emptyList()
        val b = context.ifEmpty { ed.before(60) }
        // 文の終わりや空欄では、関係のない言葉を並べない。
        if (b.isEmpty() || b.last() in ENDS) return decorate(emptyList())
        val level = ahead
        val personal = if (InputLevels.own(level)) own(ed.before(60)) else emptyList()
        fun merge(next: List<String>): List<String> {
            val general = if (next.none { it !in MARKS }) next + plain(b) else next.filter { it !in MARKS } + next.filter { it in MARKS }
            val result = (personal + general).map(::questionWidth).distinct()
            return decorate(if (level == 1) result.take(3) else result)
        }
        if (words.isNotEmpty()) return merge(words)
        if (postNext == null) return merge(Mozc.next(b.takeLast(40)))
        val request = scope to b
        if (following != request) {
            following = request
            suggest({ Mozc.next(b.takeLast(40)) }) { next ->
                following = null
                if (!active && held == null && ahead == level && ed.before(60) == b && ed.after(1).isEmpty()) {
                    val result = merge(next)
                    if (cands != result) { cands = result; onChange() }
                }
            }
        }
        return decorate(personal)
    }

    /** 続きが見つからないときの、どこでも使える候補 */
    private fun plain(b: String): List<String> = when (b.last()) {
        in '0'..'9', in '０'..'９' -> Numbers.japanese(b)
        in 'ぁ'..'ゖ' -> listOf("。", "！", "？", "、", "ね", "よ", "けど", "から")
        in '一'..'鿿', in 'ァ'..'ヺ', 'ー', '々' -> listOf("は", "が", "を", "の", "に", "です", "で", "も", "と", "。")
        else -> listOf("。", "、", "です", "は", "が", "の")
    }

    /** 何も打っていないときに、カーソルの前の文章から続きを出す */
    fun peek() {
        if (active || held != null || ahead < 2 || cands.isNotEmpty()) return
        val b = ed.before(60)
        cands = if (b.isEmpty() || b.last() in ENDS) emptyList() else { context = b; follow(emptyList()) }
        if (cands.isNotEmpty()) onChange()
    }

    /** Mozc の返事を画面に反映する */
    private fun take(o: Mozc.Out, tail: String = "") {
        cancelSuggestions()
        val yomi = comp.removeSuffix(tail)
        o.result?.let(::questionWidth)?.takeIf { it in PAIRS && o.preedit.isEmpty() && tail.isEmpty() }?.let { pair(it); return }
        o.result?.let(::questionWidth)?.let { last = if (o.preedit.isEmpty() && tail.isEmpty() && yomi.isNotEmpty()) (typed ?: yomi) to it else null; last?.let { l -> chosen(l.first, l.second) }; ed.commit(it); context = (context + it).takeLast(60); onCommit() }
        cands = o.cands; parts = emptyList()
        val rest = o.preedit
        if (rest.isEmpty()) {
            converting = false; comp = tail
            if (tail.isNotEmpty()) refresh()
        } else {
            comp = rest.joinToString("") { questionWidth(it.key) } + tail
            if (converting) show(rest) else ed.compose(comp, null)
        }
        if (!active && o.result != null) {
            val e = emoji?.invoke(typed ?: yomi).orEmpty()
            val level = emojiLevel
            val n = when (level) { 1 -> 4; 2 -> 2; else -> 1 }
            cands = follow(cands) { f -> (f.take(n) + (if (level == 1) e.take(1) else e) + f.drop(n)).distinct() }
        }
        onChange()
    }

    /** かっこを入れて、間から打ち始められるようにする */
    private fun pair(t: String) {
        comp = ""; converting = false; fixes = null; ed.commitPair(t); onCommit(); reset()
    }

    private var displayedSegments: List<Mozc.Seg> = emptyList()
    private fun show(segs: List<Mozc.Seg>) {
        displayedSegments = segs
        var p = 0; var focus: IntRange? = null
        for (s in segs) { if (s.focus) focus = p until p + s.value.length; p += s.value.length }
        ed.compose(segs.joinToString("") { questionWidth(it.value) }, focus)
    }

    /** 候補の言葉について覚えたことを消し、候補を出し直す。消すものがあれば true。then は、出し直す前にすること */
    fun forget(w: String, then: () -> Unit = {}): Boolean {
        cancelSuggestions()
        val typing = active; val list = cands
        var hit = Mozc.eval("forget", w) != null
        refused = null; lastRefusalKey = null; hiddenFix = null
        run {   // 次の語の候補など、読みを打っていないもの
            Mozc.eval("cancel"); val y = Mozc.eval("reverse", w)?.preedit?.joinToString("") { it.key }; Mozc.eval("cancel")
            if (!y.isNullOrEmpty()) { Mozc.eval("fix", "0"); Mozc.eval("context", if (typing) context else ""); if (Mozc.eval("type", y) != null) hit = Mozc.eval("forget", w) != null || hit; forgetReading(y) }
        }
        Mozc.eval("cancel"); then()
        if (typing) { typed?.let { comp = it }; refresh() }
        else if (held == null) { last = null; cands = if (list.isEmpty()) list else follow(emptyList()) { it.filter { it != w } }; onChange() }
        return hit
    }

    fun pick(i: Int) {
        val c = cands.getOrNull(i) ?: return
        cancelSuggestions()
        val range = heldRange
        if (range != null) {
            val yomi = held ?: return
            val replacement = questionWidth(c)
            if (ed.replaceSelected(range, replacement)) {
                Mozc.eval("fix", "0"); Mozc.eval("context", context); Mozc.eval("type", yomi); Mozc.eval("pick", c)
                onCommit()
            }
            reset()
            return
        }
        if (!active && cands === FACES) { ed.commit(c); reset(); return }
        if (c in parts) {
            val front = Romaji.finish(pre); Mozc.eval("fix", "0"); Mozc.eval("context", context); Mozc.eval("type", front)
            part(Mozc.eval("pick", c)?.result ?: c); return
        }
        val tail = if (converting || post.isNotEmpty()) "" else pre.takeLast(Romaji.tail(pre))
        if (!active) context = context.ifEmpty { ed.before(60) }
        val o = Mozc.eval("pick", c)
        if (o == null && c in PAIRS && tail.isEmpty()) pair(c)
        else if (o == null) { val t = c; comp = ""; ed.commit(t); reset(); context = ed.before(60); cands = follow(emptyList()); onChange() } else take(o, tail)
    }

    /** 変換キー。打っていなければ false */
    fun convert(): Boolean {
        cancelSuggestions()
        val selected = heldRange
        if (!takeHeld()) return true
        if (!active) return false
        if (!converting) {
            comp = Romaji.finish(pre) + post
            typed = fixed?.let { comp }  // 消すキーで、打ったままの文字に戻れるようにする
            Mozc.eval("context", context); Mozc.eval("type", fixed ?: comp)
        }
        val o = Mozc.eval("space")
        if (selected != null && (o == null || ed.selectedRange() != selected)) { reset(); return true }
        if (o == null) return true
        converting = true
        take(o)
        return true
    }

    fun move(cmd: String): Boolean {
        if (!converting) {
            if (active) moveCaret(caret + if (cmd == "left") -1 else 1)
            return active
        }
        Mozc.eval("key", cmd)?.let { take(it) }
        return true
    }

    /** 打っている途中の文字の中でカーソルを動かす。変換中なら、かなに戻す */
    fun moveCaret(to: Int) {
        if (!active) return
        if (converting) {
            // 表示中の漢字の長さと、元の読みの長さは違う。文節の境界は正確に、
            // 文節の内側はその読みの中の最寄りの位置に戻す。
            val reading = typed ?: comp
            val mapped = readingCaret(displayedSegments.map { it.value.length to it.key.length }, to, reading.length)
            pre = reading.take(mapped); post = reading.drop(mapped); raw = ""; refresh(); return
        }
        val all = Romaji.finish(pre) + post; val p = to.coerceIn(0, all.length)
        if (p == pre.length && all == comp) return
        pre = all.take(p); post = all.drop(p); refresh()
    }

    /** 今の表示のまま確定する。打っていなければ false */
    fun submit(): Boolean {
        if (!active) return false
        if (!converting) {
            val f = Romaji.finish(pre) + post
            if (f != comp || post.isNotEmpty() || Romaji.tail(comp) > 0) { comp = f; Mozc.eval("context", context); Mozc.eval("type", comp) }
        }
        val shown = comp
        val o = Mozc.eval("submit")
        if (o?.result == null) { comp = ""; converting = false; ed.commit(shown); onCommit(); chosen(shown, shown); val r = refused; val k = lastRefusalKey; refused = null; reset(); refused = r; lastRefusalKey = k; last = shown to shown; onChange() } else take(o)
        return true
    }

    /**
     * 確定キー。打った範囲だけを自然に変換して確定する（先読みの続きは足さない）。
     * カーソルが途中にあれば、その前だけを確定し、後ろは残す。打っていなければ false
     */
    fun confirm(): Boolean {
        if (!active) return false
        if (converting) return submit()
        val split = pre.isNotEmpty() && post.isNotEmpty()
        val yomi = Romaji.finish(pre) + if (split) "" else post
        val convert = smart && !asIs && yomi.count { it.isLetter() } >= SHORTEST
        if (!split && !convert) return submit()
        val hint = fixed.takeIf { !split }
        if (split) Mozc.eval("fix", "0")
        Mozc.eval("context", context); Mozc.eval("type", hint ?: yomi)
        if (convert) Mozc.eval("space")
        val o = Mozc.eval("submit")
        if (split) { part(o?.result ?: yomi); return true }
        if (o?.result == null) return submit()
        comp = yomi; typed = hint?.let { yomi }
        take(o); return true
    }
    private fun part(text: String) {
        val t = questionWidth(text); val rest = post
        last = null; pre = ""; raw = ""; context = (context + t).takeLast(60)
        ed.commitPart(t, rest); onCommit(); refresh()
    }

    fun backspace(): Boolean {
        cancelSuggestions()
        if (!active) { refused = null; if (cands.isNotEmpty() || last != null) reset(); return false }
        if (!converting) { if (pre.isEmpty()) return true; pre = pre.dropLast(1); while (raw.isNotEmpty() && Romaji.convert(raw) != pre) raw = raw.dropLast(1) } else { typed?.let { comp = it }; refresh(); asIs = true; return true }
        refresh()
        if (!active) onChange()
        return true
    }

    /** ゛゜小：最後の1字を 濁点→半濁点→小さい字 の順に切り替える */
    fun modify() {
        if (!active || converting) return
        val c = pre.lastOrNull() ?: return; val g = CYCLE.firstOrNull { c in it } ?: return
        pre = pre.dropLast(1) + g[(g.indexOf(c) + 1) % g.length]
        refresh()
    }

    /** 打っていないときの ^_^ キー：顔文字を候補に出す */
    fun faces() { reset(); cands = FACES; onChange() }

    /** ↺：最後の1字を逆順に戻す（う→い→あ）。変換中なら、かなに戻す。打っていなければ false */
    fun reverse(): Boolean {
        if (!active) return false
        if (converting) { typed?.let { comp = it }; refresh(); asIs = true; return true }
        val c = pre.lastOrNull() ?: return true; val g = ROWS.firstOrNull { c in it } ?: return true
        pre = pre.dropLast(1) + g[(g.indexOf(c) + g.length - 1) % g.length]; raw = ""
        refresh(); return true
    }

    /** 記号や数字をそのまま入れる。打っている途中なら先に確定する */
    fun direct(s: String) { submit(); ed.commit(s); reset() }

    companion object {
        /** これより短い言葉は、確定キーで漢字にしない（した→下、おけ→桶 のようになるため） */
        private const val SHORTEST = 4
        // Mozc の変換中の読みは半角の ? になる。かなに戻る時も表示・確定は全角を守る。
        // 日本語の Composer のみで使い、英語・数字欄・貼り付けには適用しない。
        private fun questionWidth(s: String) = s.replace('?', '？')
        /** 開きと閉じだけの組。確定したら、カーソルを間に置く */
        private val PAIRS = "（） () 「」 『』 【】 ［］ [] ｛｝ {} 〈〉 《》 〔〕 〚〛 〘〙 “” ‘’ 〝〟 «» ‹› <> ＜＞ \"\" '' ＂＂".split(' ').toSet()
        /** かっこの呼び名。辞書に無いか、候補の後ろのほうに出るもの */
        private val PAIR_NAMES = mapOf("かっこ" to "（） () 「」", "まるかっこ" to "（） ()", "かぎかっこ" to "「」 『』", "にじゅうかぎかっこ" to "『』", "すみつきかっこ" to "【】", "すみかっこ" to "【】", "なみかっこ" to "｛｝ {}", "ちゅうかっこ" to "｛｝ {}",
            "だいかっこ" to "［］ []", "かくかっこ" to "［］ []", "やまかっこ" to "〈〉 《》", "にじゅうやまかっこ" to "《》", "きっこうかっこ" to "〔〕", "いんようふ" to "“” 「」", "だぶるくおーと" to "“” \"\"", "だぶるくぉーと" to "“” \"\"", "しんぐるくおーと" to "‘’ ''")
        private val MARKS = setOf("、", "。", "！", "？")  // 専用のキーがあるので、言葉を先に出す
        private val ROWS = "あいうえおぁぃぅぇぉ かきくけこ がぎぐげご さしすせそ ざじずぜぞ たちつてとっ だぢづでど なにぬねの はひふへほ ばびぶべぼ ぱぴぷぺぽ まみむめも やゆよゃゅょ らりるれろ わをんー".split(' ')
        private val FACES = listOf("(^^)", "(^o^)", "(*^^*)", "^_^", "(>_<)", "(T_T)", "(;_;)", "(´・ω・｀)", "(｀・ω・´)", "(*´ω｀*)", "m(_ _)m", "＼(^o^)／", "( ・∇・)", "(・∀・)", "(￣▽￣)", "(-_-)", "(°_°)", "Σ(ﾟДﾟ)", "(^_^;)", "(´；ω；｀)", "(╹◡╹)", "( ˘ω˘ )", "٩( 'ω' )و", "¯\\_(ツ)_/¯", "┐(´д｀)┌", "(๑>◡<๑)", "orz", "(笑)", "(泣)")
        private val CYCLE = "かが きぎ くぐ けげ こご さざ しじ すず せぜ そぞ ただ ちぢ つっづ てで とど はばぱ ひびぴ ふぶぷ へべぺ ほぼぽ あぁ いぃ うぅゔ えぇ おぉ やゃ ゆゅ よょ わゎ".split(' ')
    }
}

private const val ENDS = "。！？!?\n"

/** 表示上のカーソルを読みの位置に写す。文節の境界は丸めず維持する。 */
internal fun readingCaret(segments: List<Pair<Int, Int>>, offset: Int, readingLength: Int): Int {
    val displayLength = segments.sumOf { it.first }
    val nativeLength = segments.sumOf { it.second }
    if (displayLength <= 0 || nativeLength <= 0) return offset.coerceIn(0, readingLength)
    val at = offset.coerceIn(0, displayLength)
    var d = 0; var r = 0
    for ((display, reading) in segments) {
        if (display > 0 && at <= d + display) {
            val pos = r + ((at - d) * reading + display / 2) / display
            return ((pos.toLong() * readingLength + nativeLength / 2) / nativeLength).toInt().coerceIn(0, readingLength)
        }
        d += display; r += reading
    }
    return readingLength
}

/** 入力した読みを全て使う候補だけを、すでにある右側の文字と辞書で照合する。 */
internal fun rankJapaneseContext(
    candidates: List<String>, exact: List<String>, left: String, right: String,
    next: (String) -> List<String>,
): List<String> {
    val suffix = right.takeWhile { it !in ENDS }
    if (suffix.length < 2) return candidates
    val slots = candidates.indices.filter { candidates[it] in exact }.take(6)
    if (slots.size < 2) return candidates
    val scores = slots.map { i ->
        next((left + candidates[i]).takeLast(40)).filter { it.length >= 2 && suffix.startsWith(it) }.maxOfOrNull { it.length } ?: 0
    }
    val best = scores.max()
    val winner = scores.indexOf(best)
    if (best == 0 || winner == 0 || scores.count { it == best } != 1) return candidates
    return candidates.toMutableList().apply {
        for (i in winner downTo 1) this[slots[i]] = candidates[slots[i - 1]]
        this[slots.first()] = candidates[slots[winner]]
    }
}
