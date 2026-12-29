package app.mozckbd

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
    fun deleteAfter(expected: String): Boolean = false
    fun replaceBefore(expected: String, replacement: String): Boolean {
        if (before(expected.length) != expected) return false
        delete(expected.length); commit(replacement); return true
    }
    /** 打っている途中の前半だけを確定し、残りは打っている途中のまま、カーソルをその先頭に置く */
    fun commitPart(text: String, rest: String) { commit(text); compose(rest, null, 0) }
    fun previewCorrection(text: String) = compose(text, null)
}

/** 打っている途中の文字・変換中の状態・候補を管理する。変換と学習はすべて Mozc に任せる。 */
class Composer(private val ed: Editor, private val onChange: () -> Unit, private val onCommit: () -> Unit) {
    private var pre = ""    // カーソルより前の、打っている途中の文字
    private var post = ""   // カーソルより後ろ
    var comp: String
        get() = pre + post
        private set(v) { pre = v; post = "" }
    val caret get() = pre.length
    var converting = false; private set
    var cands: List<String> = emptyList(); private set
    var romaji = false
    /** 先読みの強さ。0 なし / 1 次の語だけ / 2 続きの言い回しも / 3 打っている途中や、書き始めでも */
    var ahead = InputLevels.DEFAULT_PREDICTION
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
    /** 文の書き出しに出す言葉 */
    var starters: () -> List<String> = { emptyList() }
    private var more: Map<String, String> = emptyMap()  // 打っている途中に出す「1番目の候補＋続き」と、その1番目の候補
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
        last = null
        if (active || ed.before(text.length) != text) { onChange(); return }
        Mozc.eval("undo")
        ed.delete(text.length); context = ed.before(60); comp = yomi; raw = ""
        refresh(); asIs = true
    }

    fun reset() {
        comp = ""; converting = false; cands = emptyList(); more = emptyMap(); parts = emptyList(); context = ""; last = null; asIs = false
        Mozc.eval("cancel"); Mozc.eval("new")
        onChange()
    }

    fun input(text: String) {
        val s = questionWidth(text)
        if (converting) submit()
        last = null; asIs = false
        if (!active) context = ed.before(60)
        raw = if (romaji && post.isEmpty() && (pre.isEmpty() || raw.isNotEmpty())) (if (pre.isEmpty()) s else raw + s) else ""
        pre = if (romaji) Romaji.convert(pre + s) else pre + s
        if (raw.isNotEmpty() && Romaji.convert(raw) != pre) raw = ""
        refresh()
    }

    private fun refresh() {
        converting = false; fixed = null; typed = null; parts = emptyList()
        val front = if (pre.isNotEmpty() && post.isNotEmpty()) { Mozc.eval("fix", "0"); Mozc.eval("context", context); Mozc.eval("type", Romaji.finish(pre))?.cands?.take(4) } else null
        val kana = pre.dropLast(Romaji.tail(pre)) + post
        if (kana.isEmpty()) { Mozc.eval("cancel"); cands = emptyList() }
        else { if (!romaji) Mozc.eval("fix", "1") else Romaji.fixes(raw).let { if (it.isEmpty()) Mozc.eval("fix", "0") else Mozc.eval("roman", *it.toTypedArray()) }; Mozc.eval("context", context); val o = Mozc.eval("type", kana); cands = o?.cands ?: emptyList(); fixed = o?.fixed }
        front?.filter { it != cands.firstOrNull() }?.take(3)?.let { p -> parts = p; cands = cands.take(1) + p + cands.drop(1).filter { it !in p } }
        more = emptyMap()
        if (post.isEmpty() && kana == pre) copied(kana).filter { it != cands.firstOrNull() }.let { c -> if (c.isNotEmpty()) cands = cands.take(1) + c + cands.drop(1).filter { it !in c } }
        if (ahead >= 5 && post.isEmpty() && kana.length > 1 && kana == pre) cands.firstOrNull()?.let { top ->
            val a = Mozc.ahead((context + top).takeLast(40), InputLevels.composingDepth(ahead))
            more = (a.first.filter { it.length > 1 }.take(InputLevels.composingShort(ahead)) + a.second.take(InputLevels.composingLong(ahead))).map { top + it }.filter { it !in cands }.associateWith { top }
            cands = cands.take(3) + more.keys + cands.drop(3)
        }
        if (post.isEmpty() && kana.length > 1) cands = mixed(cands, kana)
        ed.compose(comp, null, if (post.isEmpty()) -1 else caret)
        onChange()
    }

    /** 確定した後の候補に、続きの言い回しを混ぜる。上の3つ（大では2つ）は次の語のまま */
    private fun follow(words: List<String>): List<String> {
        if (ahead == 0) return emptyList()
        val result = (own(ed.before(60)) + general(words)).map(::questionWidth).distinct()
        return if (ahead == 1) result.take(3) else result
    }
    private fun general(words: List<String>): List<String> {
        if (ahead <= 2) return words
        val b = context.ifEmpty { ed.before(60) }
        val a = Mozc.ahead(b.takeLast(40), InputLevels.japaneseDepth(ahead))
        if (words.none { it !in MARKS } && a.first.isEmpty()) return (words + plain(b)).distinct()
        val w = ArrayDeque(words.ifEmpty { a.first }.let { x -> x.filter { it !in MARKS } + x.filter { it in MARKS } }); val l = ArrayDeque(a.second.filter { it !in w })
        val out = ArrayList<String>(); repeat(InputLevels.firstShort(ahead)) { w.removeFirstOrNull()?.let(out::add) }
        while (w.isNotEmpty() || l.isNotEmpty()) { l.removeFirstOrNull()?.let(out::add); repeat(InputLevels.shortStep(ahead)) { w.removeFirstOrNull()?.let(out::add) } }
        return out
    }

    /** 続きが見つからないときの、どこでも使える候補 */
    private fun plain(b: String): List<String> = when (b.lastOrNull() ?: '\n') {
        in "。！？!?\n" -> starters()
        in 'ぁ'..'ゖ' -> listOf("。", "！", "？", "、", "ね", "よ", "けど", "から")
        in '一'..'鿿', in 'ァ'..'ヺ', 'ー', '々' -> listOf("は", "が", "を", "の", "に", "です", "で", "も", "と", "。")
        else -> listOf("。", "、", "です", "は", "が", "の")
    }

    /** 何も打っていないときに、カーソルの前の文章から続きを出す */
    fun peek() {
        if (active || ahead < 3 || cands.isNotEmpty()) return
        val mine = own(ed.before(60)).map(::questionWidth)
        val b = ed.before(60)
        cands = if (b.isEmpty()) emptyList() else if (b.last() in "。！？!?\n") (mine + starters()).distinct() else { context = b; follow(emptyList()) }
        if (cands.isNotEmpty()) onChange()
    }

    /** Mozc の返事を画面に反映する */
    private fun take(o: Mozc.Out, tail: String = "") {
        val yomi = comp.removeSuffix(tail)
        o.result?.let(::questionWidth)?.let { last = if (o.preedit.isEmpty() && tail.isEmpty() && yomi.isNotEmpty()) (typed ?: yomi) to it else null; ed.commit(it); context = (context + it).takeLast(60); onCommit() }
        cands = o.cands; parts = emptyList()
        val rest = o.preedit
        if (rest.isEmpty()) {
            converting = false; comp = tail
            if (tail.isNotEmpty()) refresh()
        } else {
            comp = rest.joinToString("") { questionWidth(it.key) } + tail
            if (converting) show(rest) else ed.compose(comp, null)
        }
        if (!active && o.result != null) cands = follow(cands).let { f -> emoji?.invoke(typed ?: yomi)?.let { e -> val n = when (emojiLevel) { 1 -> 4; 2 -> 2; else -> 1 }; f.take(n) + (if (emojiLevel == 1) e.take(1) else e) + f.drop(n) } ?: f }.distinct()
        onChange()
    }

    private fun show(segs: List<Mozc.Seg>) {
        var p = 0; var focus: IntRange? = null
        for (s in segs) { if (s.focus) focus = p until p + s.value.length; p += s.value.length }
        ed.compose(segs.joinToString("") { questionWidth(it.value) }, focus)
    }

    fun pick(i: Int) {
        val c = cands.getOrNull(i) ?: return
        if (!active && cands === FACES) { ed.commit(c); reset(); return }
        if (c in parts) {
            val front = Romaji.finish(pre); Mozc.eval("fix", "0"); Mozc.eval("context", context); Mozc.eval("type", front)
            part(Mozc.eval("pick", c)?.result ?: c); return
        }
        more[c]?.let { top ->  // 1番目の候補を選んだことにして覚え、続きを足す
            Mozc.eval("pick", top); comp = ""; ed.commit(c); onCommit(); reset(); peek(); onChange(); return
        }
        val tail = if (converting || post.isNotEmpty()) "" else pre.takeLast(Romaji.tail(pre))
        if (!active) context = context.ifEmpty { ed.before(60) }
        val o = Mozc.eval("pick", c)
        if (o == null) { val t = c; comp = ""; ed.commit(t); reset(); context = ed.before(60); cands = follow(emptyList()); onChange() } else take(o, tail)
    }

    /** 変換キー。打っていなければ false */
    fun convert(): Boolean {
        if (!active) return false
        if (!converting) {
            comp = Romaji.finish(pre) + post
            typed = fixed?.let { comp }  // 消すキーで、打ったままの文字に戻れるようにする
            Mozc.eval("context", context); Mozc.eval("type", fixed ?: comp)
        }
        val o = Mozc.eval("space") ?: return true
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
        if (converting) { typed?.let { comp = it }; refresh(); return }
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
        if (o?.result == null) { comp = ""; converting = false; ed.commit(shown); onCommit(); reset(); last = shown to shown; onChange() } else take(o)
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
        if (!active) { if (cands.isNotEmpty() || last != null) reset(); return false }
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
        private val MARKS = setOf("、", "。", "！", "？")  // 専用のキーがあるので、言葉を先に出す
        private val ROWS = "あいうえおぁぃぅぇぉ かきくけこ がぎぐげご さしすせそ ざじずぜぞ たちつてとっ だぢづでど なにぬねの はひふへほ ばびぶべぼ ぱぴぷぺぽ まみむめも やゆよゃゅょ らりるれろ わをんー".split(' ')
        private val FACES = listOf("(^^)", "(^o^)", "(*^^*)", "^_^", "(>_<)", "(T_T)", "(;_;)", "(´・ω・｀)", "(｀・ω・´)", "(*´ω｀*)", "m(_ _)m", "＼(^o^)／", "( ・∇・)", "(・∀・)", "(￣▽￣)", "(-_-)", "(°_°)", "Σ(ﾟДﾟ)", "(^_^;)", "(´；ω；｀)", "(╹◡╹)", "( ˘ω˘ )", "٩( 'ω' )و", "¯\\_(ツ)_/¯", "┐(´д｀)┌", "(๑>◡<๑)", "orz", "(笑)", "(泣)")
        private val CYCLE = "かが きぎ くぐ けげ こご さざ しじ すず せぜ そぞ ただ ちぢ つっづ てで とど はばぱ ひびぴ ふぶぷ へべぺ ほぼぽ あぁ いぃ うぅゔ えぇ おぉ やゃ ゆゅ よょ わゎ".split(' ')
    }
}
