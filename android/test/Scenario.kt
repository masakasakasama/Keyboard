package app.mozckbd
// パソコン上で、本物の Mozc につないで操作を確かめる: Scenario <lib.so> <mozc.data> <assets>
import java.io.File
import java.util.Random

class FakeEditor : Editor {
    var sel = ""   // カーソルの後ろで選んでいる文字。次に書いたものと入れ替わる
    var selectionOffset = 0
    val text = StringBuilder(); var comp = ""; var focus: IntRange? = null
    override fun commit(text: String) { this.text.append(text); comp = ""; sel = "" }
    var after = ""
    override fun commitPair(text: String) { commit(text.take(text.length / 2)); after = text.drop(text.length / 2) + after }
    var caret = -1
    override fun compose(text: CharSequence, focus: IntRange?, caret: Int) { comp = text.toString(); if (comp.isNotEmpty()) sel = ""; this.focus = focus; this.caret = caret }
    override fun delete(n: Int) { text.setLength(text.length - n) }
    override fun before(n: Int) = text.takeLast(n).toString()
    override fun selectedRange() = sel.takeIf { it.isNotEmpty() }?.let {
        val start = text.length + selectionOffset
        SelectedRange(start, start + it.length, it, before(60), after.take(24))
    }
    override fun replaceSelected(snapshot: SelectedRange, replacement: String): Boolean {
        if (selectedRange() != snapshot) return false
        commit(replacement)
        return true
    }
}
var bad = 0
fun check(name: String, got: Any?, ok: Boolean) { println((if (ok) "OK  " else "NG  ") + name + " → " + got); if (!ok) bad++ }

fun main(a: Array<String>) {
    System.load(a[0]); val prof = File.createTempFile("mzc", "").apply { delete() }
    var t0 = System.nanoTime(); Mozc.init(File(a[1]), prof); println("起動 %.0f ms".format((System.nanoTime() - t0) / 1e6))
    val e = FakeEditor(); val c = Composer(e, {}, {}); c.reset()
    fun type(s: String) = s.forEach { c.input(it.toString()) }
    fun clear() { c.reset(); e.text.clear(); e.comp = "" }

    type("きょうはいいてんき"); check("予測が出る", c.cands.take(5), "今日はいい天気" in c.cands.take(5))
    c.convert(); check("変換", e.comp, e.comp == "今日はいい天気"); c.submit(); check("確定", e.text, e.text.toString() == "今日はいい天気" && !c.active)
    check("次の語", c.cands.take(5), c.cands.isNotEmpty()); val n = c.cands[0]; c.pick(0); check("次の語を選ぶ", e.text, e.text.toString() == "今日はいい天気$n")
    if (a.size > 4 && File(a[4]).exists()) {
        Mozc.eval("fixdata", a[4]); check("並べ替えの表", "", Mozc.eval("worddata", File(a[4]).parent + "/word.wlm").let { it != null && !it.toString().contains("error") })
        check("漢字どうしの相性の表", "", Mozc.eval("stemdata", File(a[4]).parent + "/stem.wlm").let { it != null && !it.toString().contains("error") })
        // 「て」「が」を飛ばした言葉どうしの相性で選ぶ
        for ((b, y, w) in listOf(Triple("", "あつくてのめない", "熱くて飲めない"), Triple("", "あつくてねむれない", "暑くて眠れない"), Triple("コーヒー買ったけど", "あつくてのめない", "熱くて飲めない"), Triple("", "おちゃがあついからさまして", "お茶が熱いから冷まして"), Triple("", "きょうはあついからみずをのもう", "今日は暑いから水を飲もう"), Triple("", "このほんはあつくてもちにくい", "この本は厚くて持ちにくい"), Triple("", "になっている", "になっている"), Triple("", "となっている", "となっている"))) { clear(); e.text.append(b); type(y); c.convert(); check("離れた言葉 $y", e.comp, e.comp == w); c.reset(); e.comp = "" }
        clear(); type("あつくてのめない"); check("別の漢字も候補に残る", c.cands.take(4), c.cands[0] == "熱くて飲めない" && "暑くて飲めない" in c.cands.take(4)); Mozc.eval("clear")
        // 前後の言葉で同音語を選ぶ
        for ((b, y, w) in listOf(Triple("これが要件に書かれてるドイツの", "おれにあうきゅうじんある", "俺に合う求人ある"), Triple("", "じぶんにあうきゅうじん", "自分に合う求人"), Triple("", "ともだちにあう", "友達に会う"), Triple("", "はしをわたる", "橋を渡る"), Triple("", "はしでたべる", "箸で食べる"))) { clear(); e.text.append(b); type(y); check("同音語 $y", c.cands.take(4), c.cands[0] == w) }
        clear(); type("どこであう？"); check("？を付けても別の漢字が出る", c.cands.take(4), c.cands[0] == "どこで会う？" && "どこで合う？" in c.cands.take(4)); c.pick(c.cands.indexOf("どこで合う？")); check("選ぶと全角のまま", e.text, e.text.toString() == "どこで合う？"); Mozc.eval("clear")
        clear(); type("よほくへんかん"); check("打ち間違いを直す", c.cands.take(3), "予測変換" in c.cands.take(3)); c.pick(c.cands.indexOf("予測変換")); check("直した言葉で確定", e.text, e.text.toString() == "予測変換" && !c.active)
        clear(); type("よほくへんかん"); check("1番目は打った分だけの変換、直しは2番目", c.cands.take(3), c.cands[0] != "予測変換" && c.cands[1] == "予測変換"); c.convert(); check("変換キーも打った分だけ", e.comp, e.comp != "予測変換"); c.backspace(); check("消すキーで打ったままに戻る", e.comp, e.comp == "よほくへんかん"); c.reset(); e.comp = ""
        // 1番目は、打った分だけの変換。続きの予測や直しは2番目から
        for ((b, y, w) in listOf(Triple("", "きょうは", "今日は"), Triple("", "わたしの", "私の"), Triple("", "あしたの", "明日の"), Triple("", "けんさ", "検査"), Triple("", "ありが", "ありがとう"), Triple("", "かくに", "確認"), Triple("", "なに", "何"), Triple("", "ほんと", "本当に"), Triple("", "らーめん", "ラーメン"), Triple("を", "かく", "書く"))) { clear(); e.text.append(b); type(y); check("1番目 $y", c.cands.take(3), c.cands[0] == w) }
        clear(); type("ありが"); check("打ったままのかなは前に出さない", c.cands.take(3), "ありが" !in c.cands.take(6)); c.submit(); check("かなは確定キーで", e.text, e.text.toString() == "ありが"); Mozc.eval("clear")
        c.usual = { listOf("検索する") }; clear(); type("けんさ"); check("本人の続きも2番目から", c.cands.take(3), c.cands[0] == "検査" && c.cands[1].startsWith("検索")); c.usual = { emptyList() }
        // 直し案を選ばずに確定した読みには、もう出さない。すぐ取り消した・消したときは覚えない
        run { var no = setOf<String>(); c.rejected = { it in no }; c.reject = { y, on -> no = if (on) no + y else no - y }
            clear(); type("よほくへんかん"); c.submit(); c.undo(); c.reset(); check("取り消したら覚えない", no, no.isEmpty())
            clear(); type("よほくへんかん"); c.submit(); c.backspace(); type("あ"); check("すぐ消したら覚えない", no, no.isEmpty())
            clear(); type("よほくへんかん"); c.pick(1); type("あ"); check("直し案を選んだら覚えない", no, no.isEmpty())
            clear(); type("よほくへんかん"); c.submit(); type("あ"); check("断った読みを覚える", no, no == setOf("よほくへんかん")); clear(); type("よほくへんかん"); check("もう直し案を出さない", c.cands.take(4), "予測変換" !in c.cands)
            c.submit(); c.undo(); c.reset(); clear(); type("よほくへんかん"); check("取り消すと、また出す", c.cands.take(3), "予測変換" in c.cands); c.rejected = { false }; c.reject = { _, _ -> }; clear(); Mozc.eval("clear") }
        clear(); type("よほくへんかん"); c.submit(); check("確定キーは打ったまま", e.text, e.text.toString() == "よほくへんかん"); Mozc.eval("clear")
        clear(); type("よそくへんかん"); check("正しければそのまま", c.cands.take(3), c.cands[0] == "予測変換")
        clear(); c.romaji = true; 
        for ((x, y) in listOf("yosokuhrnkann" to "予測変換", "otukaresamadesi" to "お疲れ様でし", "arigatougozaimsu" to "ありがとうございます", "ashitanotenkj" to "明日の天気", "ryoukaisjimasita" to "了解しました")) { clear(); type(x); check("ローマ字 $x", c.cands.take(3), c.cands.take(3).any { y in it }) }
        clear(); type("kyouhaiitennki"); check("ローマ字 正しい入力", c.cands.take(3), c.cands[0] == "今日はいい天気"); c.romaji = false
    }
    clear(); type("いたりありょこう"); val i = c.cands.indexOf("イタリア旅行"); check("候補", i, i >= 0); c.pick(i); check("候補で確定", e.text to c.cands.take(4), e.text.toString() == "イタリア旅行" && c.cands.isNotEmpty())
    clear(); type("か"); c.modify(); check("濁点", e.comp, e.comp == "が"); type("は"); c.modify(); c.modify(); check("半濁点", e.comp, e.comp == "がぱ")
    c.backspace(); c.backspace(); check("全部消す", e.comp, e.comp == "" && !c.active && c.cands.isEmpty())
    clear(); type("わたしのなまえはなかのです"); c.convert(); val f0 = e.focus; c.move("right"); check("文節の移動", "${e.comp} $f0→${e.focus}", f0 != e.focus); c.submit(); check("文節つき確定", e.text, e.comp == "" && e.text.length > 5)
    clear(); type("きょう"); c.convert(); c.backspace(); check("変換を取り消す", e.comp, e.comp == "きょう" && !c.converting)
    clear(); type("あした"); c.convert(); type("は"); check("変換中に続けて打つ", "${e.text}|${e.comp}", e.text.isNotEmpty() && e.comp == "は")
    clear(); type("あ"); c.submit(); check("かなのまま確定", e.text, e.text.toString() == "あ"); c.direct("、"); check("句読点", e.text, e.text.toString() == "あ、")
    clear(); c.romaji = true; type("kyouhaiitenki"); check("ローマ字", e.comp, e.comp == "きょうはいいてんき"); c.convert(); check("ローマ字変換", e.comp, e.comp == "今日はいい天気")
    clear(); type("hon"); c.submit(); check("最後のn", e.text, e.text.toString() == "ほん")
    clear(); type("kannji"); check("nn", e.comp, e.comp == "かんじ"); clear(); type("shuppatsusyasha"); check("拗音・促音", e.comp, e.comp == "しゅっぱつしゃしゃ")
    c.romaji = false
    clear(); type("きょうてんき"); repeat(3) { c.move("left") }; type("はいい"); check("途中に入れる", "${e.comp} 位置${e.caret}", e.comp == "きょうはいいてんき" && e.caret == 6)
    check("途中に入れた候補", c.cands.take(3), "今日はいい天気" in c.cands.take(5)); c.pick(c.cands.indexOf("今日はいい天気")); check("それを確定", e.text, e.text.toString() == "今日はいい天気" && !c.active)
    clear(); type("わたはし"); c.move("left"); c.backspace(); check("途中を消す", e.comp, e.comp == "わたし"); c.move("right"); c.convert(); check("続けて変換", e.comp, e.comp == "私"); c.moveCaret(0); check("変換中に戻る", e.comp, e.comp == "わたし" && !c.converting)
    clear(); type("かっこう"); repeat(3) { c.move("left") }; c.modify(); check("途中に濁点", e.comp, e.comp == "がっこう"); c.submit(); check("途中で確定", e.text, e.text.toString() == "がっこう" && !c.active)
    clear(); type("あ"); repeat(3) { c.move("left") }; c.backspace(); type("い"); check("先頭に入れる", e.comp, e.comp == "いあ")
    c.romaji = true; clear(); type("nihongo"); repeat(2) { c.move("left") }; type("no"); check("ローマ字で途中に", e.comp, e.comp == "にほのんご"); clear(); type("kau"); c.move("left"); type("k"); check("途中の英字", e.comp, e.comp == "かkう"); type("i"); check("途中の英字の続き", e.comp, e.comp == "かきう")
    clear(); type("ky"); check("途中の英字", e.comp, e.comp == "ky"); c.submit(); check("途中の英字を確定", e.text, e.text.toString() == "ky")
    c.romaji = false
    // 確定の取り消し（かなに戻り、学習も戻る）
    clear(); type("きょうは"); c.convert(); c.submit(); val u0 = e.text.toString(); c.undo(); check("確定の取り消し", "$u0→${e.text}|${e.comp}", u0 == "今日は" && e.text.isEmpty() && e.comp == "きょうは" && c.active && c.cands.isNotEmpty())
    c.convert(); c.submit(); check("取り消してからもう一度", e.text, e.text.toString() == "今日は"); c.backspace(); check("消した後は取り消せない", c.undoable, c.undoable == null)
    clear(); type("いたりありょこう"); c.pick(c.cands.indexOf("イタリア旅行")); c.undo(); check("候補の取り消し", e.comp, e.comp == "いたりありょこう" && e.text.isEmpty())
    clear(); type("あ"); c.submit(); c.undo(); check("かなの取り消し", e.comp, e.comp == "あ" && e.text.isEmpty()); clear()
    Mozc.eval("clear")
    for ((y, m) in listOf("わらい" to "😂", "ねこ" to "🐱", "びーる" to "🍺", "はーと" to "❤")) { clear(); type(y); check("絵文字 $y", c.cands.take(12), c.cands.any { m in it }) }
    // 学習と、学習しない欄
    c.romaji = false
    fun top(s: String): List<String> { clear(); type(s); return c.cands.take(3).also { clear() } }
    fun use(k: String, w: String) { clear(); type(k); c.convert(); var g = 0; while (e.comp != w && g++ < 40) c.convert(); check("$w を選ぶ", e.comp, e.comp == w); c.submit() }
    val b0 = top("こうしょう"); Mozc.eval("private", "1"); use("こうしょう", "鉱床"); Mozc.eval("private", "0"); check("学習しない欄", "$b0 → ${top("こうしょう")}", top("こうしょう") == b0)
    run { val t0 = top("こうしょう"); use("こうしょう", "鉱床"); c.undo(); clear(); check("取り消したら学習も戻る", top("こうしょう"), top("こうしょう") == t0) }
    use("こうしょう", "鉱床"); check("学習", top("こうしょう"), top("こうしょう")[0] == "鉱床"); Mozc.eval("sync")
    Mozc.eval("clear"); c.reset(); check("学習の消去", top("こうしょう"), top("こうしょう") == b0)
    // 速さ（パソコン上の値）
    val ts = ArrayList<Double>(); for (s in listOf("よろしくおねがいします", "ありがとうございます", "あしたのかいぎはなんじからですか")) { clear(); for (ch in s) { t0 = System.nanoTime(); c.input(ch.toString()); ts += (System.nanoTime() - t0) / 1e6 } }
    ts.sort(); println("1字ごとの時間 中央 %.1f ms / 95%% %.1f ms / 最大 %.1f ms".format(ts[ts.size / 2], ts[ts.size * 95 / 100], ts.last()))

    // 当たり判定：模擬の指（ばらつきとずれを加える）で、押し間違いの割合を比べる。実際の指の測定ではない
    val pr = KeyPrior(File(a[2], "kana.tsv").readLines().asSequence()); val ids = "あかさたなはまや らわ".filter { it != ' ' }.map { it.toString() } + "゛"
    val pos = mapOf("あ" to (1 to 0), "か" to (2 to 0), "さ" to (3 to 0), "た" to (1 to 1), "な" to (2 to 1), "は" to (3 to 1), "ま" to (1 to 2), "や" to (2 to 2), "ら" to (3 to 2), "わ" to (2 to 3), "゛" to (1 to 3))
    val keys = ids.map { TouchModel.Target(it, pos[it]!!.first * 72f + 36, pos[it]!!.second * 54f + 27, 72f, 54f, true) }
    val row = listOf("あいうえお", "かきくけこがぎぐげご", "さしすせそざじずぜぞ", "たちつてとだぢづでどっ", "なにぬねの", "はひふへほばびぶべぼぱぴぷぺぽ", "まみむめも", "やゆよゃゅょ", "らりるれろ", "わをんー")
    val text = File(a[3]).readLines().flatMap { l -> l.map { it.toString() }.filter { ch -> row.any { ch in it } } + "|" }
    for ((label, ox, oy) in listOf(Triple("ずれなし", 0f, 0f), Triple("右下にずれる指", .22f, .18f))) for ((mode, sm, pe) in listOf(Triple("補正なし", false, false), Triple("来やすさだけ", true, false), Triple("両方", true, true))) {
        val m = TouchModel(); val r = Random(7); var n = 0; var miss = 0; val prev = ArrayList<String>()
        for (ch in text) {
            if (ch == "|") { prev.clear(); m.confirmed(); continue }
            val want = keys.first { it.id == row.indexOfFirst { g -> ch in g }.let { i -> "あかさたなはまやらわ"[i].toString() } }
            val x = want.x + (ox + .24f * r.nextGaussian().toFloat()) * 72; val y = want.y + (oy + .24f * r.nextGaussian().toFloat()) * 54
            val hit = m.resolve(x, y, keys, if (sm) pr.after(prev) else null, pe); n++
            m.typed(hit, x, y); if (hit !== want) { miss++; m.deleted(); m.typed(want, x, y) }
            prev += ch
        }
        println("模擬の指・$label・$mode: 押し間違い %.1f%%（%d回）".format(100.0 * miss / n, n))
    }
    // 確定キーで、打った範囲だけを変換して確定する
    fun ok(k: String, want: String) { clear(); type(k); c.confirm(); check("確定 $k", e.text, e.text.toString() == want && !c.active) }
    ok("せっていこうもくくそわかりづらい。かてごりもみにくいし", "設定項目クソわかりづらい。カテゴリも見にくいし"); ok("おつかれさまです", "お疲れ様です"); ok("ありがとう", "ありがとう"); ok("きょうは", "今日は")
    for (w in listOf("した", "おけ", "どこ", "うける", "いや", "うん？")) ok(w, w)
    for (d in listOf(0, 5, 10)) { c.ahead = d; ok("あしたはえいがをみにいく", "明日は映画を見に行く") }; c.ahead = 10
    clear(); type("きょうは"); c.convert(); c.backspace(); c.confirm(); check("取り消した後は打ったまま", e.text, e.text.toString() == "きょうは")
    clear(); type("きょうは"); c.confirm(); c.undo(); check("確定を取り消す", e.comp, e.comp == "きょうは"); c.confirm(); check("取り消した後は打ったまま", e.text, e.text.toString() == "きょうは")
    c.smart = false; ok("おつかれさまです", "おつかれさまです"); c.smart = true
    // カーソルが途中：前だけを確定し、後ろは残す
    clear(); type("せっていこうもくかてごり"); c.moveCaret(8); println("途中の候補 " + c.labels.take(6)); c.confirm(); check("途中で確定", e.text.toString() + "|" + c.comp + "|" + c.caret, e.text.toString() == "設定項目" && c.comp == "かてごり" && c.caret == 0)
    c.confirm(); check("残りも確定", e.text, e.text.toString() == "設定項目カテゴリ")
    clear(); type("せっていこうもくかてごり"); c.moveCaret(8); val li = c.labels.indexOf("設定項目｜"); check("途中の候補", li, li > 0); c.pick(li); check("途中の候補を選ぶ", e.text.toString() + "|" + c.comp, e.text.toString() == "設定項目" && c.comp == "かてごり"); type("の"); check("続けて打つ", c.comp, c.comp == "のかてごり")
    clear(); type("せっていこうもくかてごり"); c.moveCaret(8); c.pick(0); check("全体の候補", e.text.toString() + "|" + c.comp, e.text.toString() == "設定項目カテゴリ" && !c.active)
    // 電卓
    fun calc(k: String) = k.split(' ').fold("") { x, y -> Calc.press(x, y) }
    for ((k, w) in listOf("1 2 0 0 × 3" to "3,600", "1 + 2 × 3" to "7", "1 0 0 0 + 1 0 %" to "1,100", "1 0 0 0 − 1 0 %" to "900", "2 0 0 × 1 5 %" to "30", "5 0 %" to "0.5", "0 . 1 + 0 . 2" to "0.3", "1 ÷ 3" to "0.333333333333", "1 2 ×" to "12", "8 × + 2" to "10", "− 5 + 2" to "-3", "1 . 5 . 2" to "1.52", "0 0 7" to "7", "1 00 00 × 1 00 00" to "100,000,000", "2 + 3 = × 4" to "20", "9 ⌫ 8" to "8", "5 C 6" to "6")) check("電卓 $k", Calc.eval(calc(k))?.let(Calc::format), Calc.eval(calc(k))?.let(Calc::format) == w)
    check("0で割る", Calc.eval(calc("5 ÷ 0")), Calc.eval(calc("5 ÷ 0")) == null); check("空", Calc.eval(""), Calc.eval("") == null)
    // 言葉に合う絵文字
    c.emoji = { EmojiWords.ja(it) }; c.ahead = 10
    for ((k, w) in listOf("ありがとう" to "🙏", "おつかれさまです" to "🍵", "おめでとう" to "🎉", "おやすみ" to "🌙", "すし" to "🍣", "いぬ" to "🐶")) { clear(); type(k); check("絵文字 $k", c.cands.take(6), c.cands.take(7).let { x -> w in x || k == "いぬ" && x.any(EmojiWords::isEmoji) } && !EmojiWords.isEmoji(c.cands[0])) }
    clear(); type("ありがとう"); c.confirm(); check("確定した後の絵文字", c.cands.take(6), "🙏" in c.cands.take(5)); c.pick(c.cands.indexOf("🙏")); check("続けて入る", e.text, e.text.toString() == "ありがとう🙏")
    clear(); type("すし"); c.pick(c.cands.indexOf("🍣")); check("言葉の代わりに入る", e.text, e.text.toString() == "🍣" && !c.active)
    for (k in listOf("かいぎは", "あいたい", "すきやきを", "おやすみのひ")) { clear(); type(k); check("関係ない言葉には出さない $k", c.cands.take(6), c.cands.take(3).none(EmojiWords::isEmoji)) }; clear(); type("きょうはありがとう"); check("文の終わり", c.cands.take(5), "🙏" in c.cands.take(5)); c.emoji = null
    // 単語の登録。文の中でも使える
    Mozc.eval("words", "めあど", "taro@example.com", "ぽちまる", "歩智丸"); clear(); type("めあど"); check("登録した単語", c.cands.take(3), "taro@example.com" in c.cands.take(3)); clear(); type("ぽちまるとさんぽにいく"); c.confirm(); check("文の中の登録した単語", e.text, "歩智丸" in e.text)
    Mozc.eval("words"); clear(); type("ぽちまる"); check("登録を消す", c.cands.take(3), "歩智丸" !in c.cands)
    // 意味を調べる
    if (a.size > 5) { val d = Dict(File(a[5]))
        for ((q, w) in listOf("meet" to "会う", "Going" to "行く", "studies" to "勉強", "食べる" to "eat", "たべる" to "eat", "食べました" to "eat", "行った" to "go", "きれい" to "pretty", "美しくない" to "beautiful", "ice cream" to "アイス")) { val r = d.look(q); check("辞書 $q", r.firstOrNull()?.let { it.put + ": " + it.text.take(40).replace("\n", " / ") }, r.take(4).any { w in it.text || w in it.put }) }
        check("無い言葉", d.look("ぬぬぬぬぬ").size, d.look("ぬぬぬぬぬ").isEmpty()); val t = System.nanoTime(); repeat(1000) { d.look(listOf("a", "zebra", "あ", "駅", "run")[it % 5]) }; println("辞書を引く時間 %.3f ミリ秒".format((System.nanoTime() - t) / 1e9)) }
    // 前の文章に合う順に並べる。本人が選んだもの・本人の続きは、それより先
    fun top(before: String, k: String, n: Int) = run { Mozc.eval("clear"); c.ahead = n; clear(); e.text.append(before); type(k); c.cands.take(4) }
    for ((b, k, w) in listOf(Triple("新聞の", "きじ", "記事"), Triple("雨が", "ふる", "降る"), Triple("風邪を", "ひく", "引く"), Triple("お金を", "かえす", "返す"), Triple("魚を", "つる", "釣る"))) { val x = top(b, k, 5); val y = top(b, k, 10); check("文に合う順 $b$k", "$x → $y", w in y.take(2)) }
    for (n in listOf(10, 5, 10)) { top("新聞の", "きじ", n); c.pick(c.cands.indexOf("生地")); clear(); e.text.append("新聞の"); type("きじ"); println("学習$n 1回 " + c.cands.take(4)); c.pick(c.cands.indexOf("生地")); clear(); e.text.append("新聞の"); type("きじ"); println("学習$n 2回 " + c.cands.take(4)); check("選んだものを優先$n", c.cands.take(3), c.cands[0] == "生地") }
    c.usual = { b -> if (b.endsWith("駅前の")) listOf("貝専門店") else emptyList() }; check("本人の続きを優先", top("駅前の", "かい", 10), top("駅前の", "かい", 10)[0] == "貝"); check("5では普通の順", top("駅前の", "かい", 5), top("駅前の", "かい", 5)[0] != "貝"); c.usual = { emptyList() }; c.ahead = 10; Mozc.eval("clear")
    run { clear(); e.text.append("今日は"); type("き"); println("途中 " + c.cands.take(10)); check("長い文を出さない", c.cands.take(12), c.cands.take(12).none { it.length > 10 }) }
    c.romaji = false; clear(); type("だい3かい"); check("上の段の数字（途中）", c.cands.take(5), c.cands.take(5).any { it == "第3回" || it == "第３回" })
    clear(); c.direct("10"); type("じ"); check("上の段の数字（先頭）", c.cands.take(5), "時" in c.cands.take(3)); c.romaji = true; clear(); type("dai3kai"); check("ローマ字と数字", c.comp to c.cands.take(3), c.comp == "だい3かい"); c.romaji = false; clear()
    // 本人の言い回し
    // 確定済みの文字を選び直して変換
    fun again(before: String, s: String): List<String> { Mozc.eval("clear"); clear(); e.text.append(before); e.sel = s; c.reselect(s); return c.cands }
    for ((s, w) in listOf("かってにおくんなよ" to "勝手に送んなよ", "きょうはあつい" to "今日は暑い", "期待" to "機体", "ギャラクシー" to "ぎゃらくしー", "変えるね" to "帰るね")) { val r = again("", s); check("選び直し $s", r.take(12), w in r && s !in r && e.sel == s && e.comp.isEmpty()) }
    again("明日は", "かえる").let { r -> c.pick(r.indexOf("帰る")); check("選び直して候補を押す", e.text.toString() + e.comp, e.text.toString() == "明日は帰る" && !c.active && e.sel.isEmpty()) }
    for (change in listOf({ e.sel = "かう" }, { e.selectionOffset = 3 }, { e.after = "を買う" })) {
        e.after = ""; e.selectionOffset = 0
        val r = again("明日は", "かえる"); change()
        c.pick(r.indexOf("帰る")); check("選択が変わったら候補で置き換えない", e.text, e.text.toString() == "明日は" && !c.active && c.cands.isEmpty())
    }
    e.after = ""; e.selectionOffset = 0
    again("明日は", "かえる"); check("選び直して変換キー", c.convert(), c.converting && e.comp.isNotEmpty() && e.sel.isEmpty()); c.submit(); check("選び直して確定", e.text, e.text.startsWith("明日は") && e.text.length > 3)
    again("明日は", "かえる"); c.input("あ"); check("選んだまま打つと、打った字だけ", e.comp, e.comp == "あ" && c.held == null)
    for (s in listOf("hello", "123", "。", "か\nき", "")) check("選び直しの対象外 $s", c.held, again("", s).isEmpty() && c.held == null)
    clear(); for (b in listOf("それだけじゃない。", "なんで？", "行こう！", "はい\n")) { e.text.setLength(0); e.text.append(b); c.reset(); c.peek(); check("文の後は何も並べない ${b.trim()}", c.cands, c.cands.isEmpty()) }
    val hf = File.createTempFile("habits", ".tsv"); hf.delete(); var h = Habits(hf)
    fun say(vararg u: String) { var b = ""; for (x in u) { h.add(x, b); b += x }; h.learn() }
    say("お世話に", "なっております", "。"); check("1回では出さない", h.next(""), h.next("").isEmpty()); say("お世話に", "なっております", "。")
    check("書き始めには出さない", h.next("") + h.next("了解です。"), h.next("").isEmpty() && h.next("了解です。").isEmpty()); check("続き", h.next("お世話に"), h.next("お世話に") == listOf("なっております。") || h.next("お世話に") == listOf("なっております"))
    repeat(2) { h.add("今から", ""); h.add("帰ろ", "今から"); h.cut(2); h.add("行くね", "今から"); h.learn() }; check("消した言葉は覚えない", h.next("今から"), h.next("今から") == listOf("行くね"))
    repeat(3) { say("番号は", "12345678") }; check("番号は覚えない", h.next("番号は"), h.next("番号は").isEmpty())
    repeat(2) { say("how ", "are ", "you ") }; check("英語", h.next("how "), h.next("how ") == listOf("are you"))
    h.save(); h = Habits(hf); check("保存と読み込み", h.next("今から"), h.next("今から") == listOf("行くね")); h.clear(); check("消去", h.next("今から"), h.next("今から").isEmpty() && !hf.exists())
    // コピーした文の言葉
    val cw = CopyWords(); cw.set("土曜18:30に八重洲口の叙々苑で、Zinnia と田中さんも来るって") { w -> Mozc.eval("cancel"); val o = Mozc.eval("reverse", w); Mozc.eval("cancel"); o!!.preedit.map { it.key to it.value } }
    println(cw.words.map { it.text + "/" + it.yomi }); check("コピー", cw.match("やえす"), cw.match("やえす") == listOf("八重洲口")); check("コピー", cw.match("じょじょ"), cw.match("じょじょ") == listOf("叙々苑")); check("コピー", cw.match("zin"), cw.match("zin") == listOf("Zinnia")); check("コピー", cw.match("どよう"), cw.match("どよう") == listOf("土曜"))
    clear(); c.copied = { cw.match(it) }; type("じょじょ"); check("候補に出る", c.cands.take(4), "叙々苑" in c.cands.take(3)); c.pick(c.cands.indexOf("叙々苑")); check("選ぶ", e.text, e.text.toString() == "叙々苑"); c.copied = { emptyList() }
    // 数字の後の数え方
    for ((n, y, w) in listOf(Triple("2", "かい", "回"), Triple("5", "か", "日"), Triple("20", "さい", "歳"), Triple("3", "つ", "つ"), Triple("2", "つめ", "つ目"), Triple("1", "ごう", "号"), Triple("8", "じょう", "畳"), Triple("2", "がっき", "学期"), Triple("10", "じすぎ", "時過ぎ"), Triple("10", "ぷん", "分"), Triple("3", "にんで", "人で")))
        { c.romaji = false; Mozc.eval("clear"); clear(); c.direct(n); type(y); check("数字の後 $n$y", c.cands.take(4), c.cands[0] == w); c.pick(0); check("選ぶ", e.text, e.text.toString() == n + w) }
    for ((b, w) in listOf("3" to "時", "午後3" to "時", "5月3" to "日", "2026" to "年", "10時30" to "分")) { clear(); e.text.append(b); c.peek(); check("数字の直後 $b", c.cands.take(6), c.cands[0] == w); c.pick(0); check("選ぶ", e.text, e.text.toString() == b + w) }
    clear(); e.text.append("09012345678"); c.peek(); check("番号の後は何も出さない", c.cands, c.cands.isEmpty()); clear(); type("か"); check("数字が無ければ変わらない", c.cands.take(3), c.cands[0] != "日")
    // かっこを確定したら、カーソルは間
    for ((y, w) in listOf("かっこ" to "（）", "かっこ" to "()", "かぎかっこ" to "「」", "すみつきかっこ" to "【】", "だいかっこ" to "［］", "ちゅうかっこ" to "｛｝", "にじゅうかぎかっこ" to "『』", "だぶるくおーと" to "“”")) {
        Mozc.eval("clear"); clear(); e.after = ""; e.text.append("これ"); type(y); check("$y の候補", c.cands.take(4), w in c.cands.take(4) && c.cands[0] != w); c.pick(c.cands.indexOf(w)); check("間にカーソル $w", e.text.toString() + "|" + e.after, e.text.toString() == "これ" + w[0] && e.after == w.drop(1) && !c.active && c.undoable == null)
        type("てすと"); c.submit(); check("続けて間に打てる", e.text, e.text.toString().startsWith("これ" + w[0]) && e.text.length > 3 && e.after == w.drop(1)) }
    clear(); e.after = ""; type("なみかっこ"); while (true) { c.convert(); if (e.comp == "｛｝" || e.comp.isEmpty()) break }; c.submit(); check("変換キーで選んでも間", e.text.toString() + "|" + e.after, e.text.toString() == "｛" && e.after == "｝"); e.after = ""
    // 候補の長押しで、その言葉の記憶を消す
    c.copied = { emptyList() }; c.romaji = false; Mozc.eval("clear")
    clear(); type("きかい"); val first = c.cands[0]; val other = c.cands.first { it != first && it in listOf("機会", "機械", "奇怪", "機会") }
    repeat(3) { clear(); type("きかい"); c.pick(c.cands.indexOf(other)) }
    clear(); type("きかい"); check("選んだ漢字を覚える", c.cands.take(3), c.cands[0] == other)
    check("長押しで消す", c.cands.take(3), c.forget(other) && c.comp == "きかい" && c.cands[0] == first && other in c.cands)
    clear(); type("きかい"); check("打ち直しても消えたまま", c.cands.take(3), c.cands[0] == first); c.pick(0); check("その後も選べる", e.text, e.text.toString() == first)
    Mozc.eval("clear"); clear(); type("きかい"); check("覚えていなければ false", "", !c.forget(other) && !c.forget(first) && c.comp == "きかい")
    Mozc.eval("clear"); repeat(2) { clear(); type("ぐるぐるめがね"); c.submit() }; clear(); type("ぐるぐるめ"); val g = c.cands.firstOrNull { it == "ぐるぐるめがね" }
    if (g != null) { check("途中から出る言葉も消す", c.cands.take(5), c.forget(g) && g !in c.cands) }
    Mozc.eval("clear"); clear(); e.text.append("今日は"); c.peek(); check("次の語の長押し", c.cands.take(3), c.cands.isNotEmpty() && c.cands[0].let { w -> c.forget(w); w !in c.cands && !c.active && e.text.toString() == "今日は" })
    // どの文脈で覚えたものも消す。消した後は、また覚える
    fun sen(before: String, yomi: String) { clear(); e.text.append(before); type(yomi) }
    val ctx = listOf("古い" to "きかい", "良い" to "きかいを", "" to "きかいがあれば", "次の" to "きかいに")
    fun tops() = ctx.map { (b, y) -> sen(b, y); c.cands.take(4) }
    Mozc.eval("clear"); val fresh = tops()
    repeat(2) { for ((b, y) in ctx) { sen(b, y); val i = c.cands.indexOfFirst { it.startsWith("奇怪") }; if (i >= 0) c.pick(i) else { while (!e.comp.startsWith("奇怪")) { if (!c.convert()) break; if (e.comp.startsWith("きかい")) break }; c.submit() } } }
    repeat(3) { clear(); type("きかいなじけん"); c.cands.indexOfFirst { it == "奇怪な事件" }.let { if (it >= 0) c.pick(it) else c.submit() } }
    val learned = tops(); check("文脈ごとに覚えた", learned.map { it[0] }, learned.count { it[0].startsWith("奇怪") } >= 2)
    clear(); type("きかい"); c.forget("奇怪"); val after = tops(); check("どの文脈でも消える", after.map { it[0] }, after.map { it[0] } == fresh.map { it[0] })
    check("もう消すものがない", "", !c.forget("奇怪"))
    val fg = prof.walkTopDown().first { it.name == "forgotten.txt" }.readText(); check("消した言葉そのものは残さない", fg.trim(), fg.isNotBlank() && "奇怪" !in fg)
    Mozc.eval("sync"); check("記憶のファイルにも残らない", "", prof.walkTopDown().filter { it.isFile }.none { "奇怪" in it.readText() })
    Thread.sleep(1100); repeat(3) { clear(); type("きかい"); c.pick(c.cands.indexOf("奇怪")) }; clear(); type("きかい"); check("消した後に、また覚える", c.cands.take(3), c.cands[0] == "奇怪")
    var gone = ""; c.forgetReading = { gone = it }; c.forget("奇怪"); check("直し案を断った記憶も消す", gone, gone == "きかい"); Mozc.eval("clear")
    h = Habits(hf); repeat(2) { say("I use ", "Notion ", "today", "."); say("the ", "notions ", "of ", "."); say("生", "ビール", "。"); say("先生", "に聞く", "。"); say("明日", "会議", "がある", "。"); say("次の", "会議室", "。") }
    h.remove("notion"); check("英単語は切れ目で、大文字小文字は同じ", h.next("I use ") + h.next("the "), h.next("I use ").isEmpty() && h.next("Notion ").isEmpty() && h.next("the ").isNotEmpty())
    h.remove("生"); check("1字の言葉", h.next("生") + h.next("先生"), h.next("生").isEmpty() && h.next("先生").isNotEmpty())
    h.remove("会議"); h.save(); check("前でも後でも消す", hf.readText().lines().filter { "会議" in it }, "会議" !in hf.readText() && h.next("明日会議").isEmpty()); h.clear()
    h = Habits(hf); repeat(2) { say("お世話に", "なっております", "。"); say("今から", "行くね", "。") }; check("言い回しも消す", h.next("今から"), h.remove("行くね") && h.next("今から").isEmpty() && h.next("お世話に").isNotEmpty() && !h.remove("行くね")); h.save(); check("保存しても消えたまま", "", Habits(hf).next("今から").isEmpty()); h.clear()
    check("コピーした言葉も消す", "", cw.remove("叙々苑") && cw.match("じょじょ").isEmpty())
    println(if (bad == 0) "全部OK" else "NG $bad 件"); prof.deleteRecursively(); System.exit(if (bad == 0) 0 else 1)
}
