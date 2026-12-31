package app.mozckbd
// 英語の操作を、本物のエンジンにつないで確かめる: English <lib.so> <en.lm>
import java.io.File
object GermanTest { fun run(st: Mem, check: (String, Any?, Boolean) -> Unit) {
    English.german = true; st.enWords = ""
    val e = EnEditor(); val c = EnglishComposer(e, st, {}, {})
    fun type(s: String) = s.forEach { ch -> if (ch == ' ') c.space() else if (ch == '<') { if (!c.backspace()) { e.delete(1); c.afterDeletion() } } else English.centers(ch.toString())[0].let { c.input(ch.toString(), it.first, it.second) } }
    fun t(name: String, keys: String, want: String) { e.text.clear(); c.reset(); type(keys); val got = e.text.toString() + e.comp; check("独 $name [$keys]", got, got == want) }
    t("名詞は大文字", "Ich gehe nach hause ", "Ich gehe nach Hause "); t("動詞は小文字", "Wir gehen heute schwimmen ", "Wir gehen heute schwimmen ")
    t("uber は über", "Das Bild ist uber dem Tisch ", "Das Bild ist über dem Tisch "); t("サービス名", "Ich habe whatsapp ", "Ich habe WhatsApp "); t("点の省略", "Das ist fur dich ", "Das ist für dich "); t("ae oe ue", "Ich moechte das fuer dich ", "Ich möchte das für dich "); t("ß", "Er heisst Peter und ich weiss es ", "Er heißt Peter und ich weiß es ")
    t("打ち間違い", "Das ist nciht gut ", "Das ist nicht gut "); t("正しい文は触らない", "Können wir morgen über die neue Straße sprechen? Schöne Grüße ", "Können wir morgen über die neue Straße sprechen? Schöne Grüße ")
    t("複合語は残す", "Der Haustürschlüssel ", "Der Haustürschlüssel "); t("複合語も大文字", "Der haustürschlüssel ", "Der Haustürschlüssel "); t("英語の直しをしない", "Im Haus hell und kalt ", "Im Haus hell und kalt ")
    t("前の語で大文字", "Vielen dank ", "Vielen Dank "); t("後ろが動詞", "Ich will essen ", "Ich will essen "); t("名前は残す", "Ich bin Kawamura ", "Ich bin Kawamura ")
    e.text.clear(); c.reset(); type("Ich gehe nach hause "); c.undo(); check("独 ↩", e.text, e.text.toString() == "Ich gehe nach hause "); t("断った直しは繰り返さない", "Ich gehe nach hause ", "Ich gehe nach hause "); st.enWords = ""
    e.text.clear(); c.reset(); type("Vielen "); check("独 次の語", c.labels, c.labels[0] == "Dank"); type("Ich mö"); check("独 途中", c.labels, c.labels.take(4).any { it == "möchte" })
    e.text.clear(); c.reset(); type("Schöne Grü<"); check("独 ⌫", c.labels, e.comp == "Gr"); e.text.clear(); c.reset(); e.text.append("schön"); type("<"); check("独 確定した語に戻る", e.comp, e.comp == "schö" || e.comp == "schön" || e.text.toString() + e.comp == "schö")
    English.german = false; e.text.clear(); c.reset(); st.enWords = ""
} }
class EnEditor : Editor {
    val text = StringBuilder(); var comp = ""; var post = ""   // post: カーソルより後ろ
    override fun after(n: Int) = post.take(n)
    override fun deleteAfter(expected: String): Boolean { if (!post.startsWith(expected)) return false; post = post.drop(expected.length); return true }
    override fun commit(text: String) { this.text.append(text); comp = "" }
    override fun compose(text: CharSequence, focus: IntRange?, caret: Int) { comp = text.toString() }
    override fun before(n: Int) = text.takeLast(n).toString()
    override fun delete(n: Int) { text.setLength(text.length - n) }
    override fun reopenBefore(text: String): Boolean {
        if (!this.text.endsWith(text)) return false
        delete(text.length); comp = text; return true
    }
}
class Mem : EnglishComposer.Store { override var enWords = ""; override var enFix = true; override var contextFix = true; override var contextMargin = 0.0 }
object EnglishTest { @JvmStatic fun main(a: Array<String>) {
    var bad = 0; fun check(n: String, got: Any?, ok: Boolean) { println((if (ok) "OK  " else "NG  ") + n + " → " + got); if (!ok) bad++ }
    System.load(a[0]); val t0 = System.nanoTime(); English.load(File(a[1])); println("読み込み ${(System.nanoTime() - t0) / 1000000} ms")
    val e = EnEditor(); val st = Mem(); val c = EnglishComposer(e, st, {}, {})
    val rows = listOf("qwertyuiop" to 0f, "asdfghjkl" to .5f, "zxcvbnm" to 1.5f)
    fun key(ch: Char) { val l = ch.lowercaseChar(); val r = rows.indexOfFirst { l in it.first }; if (r < 0) c.input(ch.toString(), -1f, -1f) else c.input(ch.toString(), rows[r].second + rows[r].first.indexOf(l) + .5f, (r + .5f) * 1.4f) }
    fun type(s: String) = s.forEach { if (it == ' ') c.space() else if (it == '<') { if (!c.backspace()) { e.delete(1); c.afterDeletion() } } else key(it) }
    fun t(name: String, keys: String, want: String) { e.text.clear(); c.reset(); type(keys); val got = e.text.toString() + e.comp; check("$name [$keys]", got, got == want) }
    t("打ち間違い", "teh ", "the "); t("綴り間違い", "I will recieve it ", "I will receive it ")
    t("' を補う", "I dont know ", "I don't know "); t("I", "i think im late ", "I think I'm late ")
    t("よく使う語は触らない", "well the team lost its games i want ", "well the team lost its games I want ")
    t("名前は残す", "I met Kawamura ", "I met Kawamura "); t("全部大文字", "the NTSB ", "the NTSB ")
    t("句読点", "hello, teh.", "hello, the."); t("空白2回", "hello  ", "hello. "); t("⌫は1字消すだけ", "teh <", "the"); t("⌫の後も直る", "dont <", "don't"); t("⌫の後も直る", "dont ", "don't ")
    fun undo(k: String, w: String) { e.text.clear(); c.reset(); type(k); c.undo(); check("↩で戻す [$k]", e.text, e.text.toString() == w) }
    fun fin(k: String, w: String) { e.text.clear(); c.reset(); type(k); c.finish(); check("改行・123 の前 [$k]", e.text, e.text.toString() == w) }
    for ((k, w) in listOf("dont" to "don't", "im" to "I'm", "i cant" to "I can't", "i dont know what youre" to "I don't know what you're", "recieve" to "receive", "hello" to "hello")) fin(k, w)
    e.text.clear(); c.reset(); type("i dont"); c.settle(); check("手が止まったら", e.comp, e.comp == "don't"); type("e"); check("続きを打てば戻る", e.comp, e.comp == "donte")
    e.text.clear(); c.reset(); type("dont"); c.finish(); c.symbol("?"); check("記号", e.text, e.text.toString() == "don't?")
    undo("teh ", "teh ")
    check("戻した語を覚える", st.enWords.trim(), "teh" in st.enWords); t("1回戻した語は直さない", "teh ", "teh "); st.enWords = ""
    t("消して打ち直したら、そのまま", "teh <<<<teh ", "teh "); t("次からも直さない", "teh ", "teh "); st.enWords = ""
    t("途中まで消して打ち直しても", "I saw teh <<<eh ", "I saw teh "); t("次からも直さない", "teh ", "teh "); st.enWords = ""
    t("別の語に打ち直す", "teh <<<<then ", "then "); t("別の所の同じ間違いは直す", "teh teh ", "the the "); check("断っていない語は覚えない", st.enWords, "teh" !in st.enWords)
    e.text.clear(); c.reset(); type("teh "); c.reset(); e.text.clear(); type("teh "); check("送った後の同じ間違いは直す", e.text, e.text.toString() == "the "); st.enWords = ""
    e.text.clear(); c.reset(); type("tom"); c.pick(c.labels.indexOf("tomorrow")); check("選んだ候補も戻せる", c.undoable, c.undoable == "tom"); c.undo(); check("戻した後", e.text, e.text.toString() == "tom "); check("補完を戻しても覚えない", st.enWords, "tom" !in st.enWords); st.enWords = ""
    t("途中で消す", "helo<<llo ", "hello "); t("全部消す", "ab<<", "")
    e.text.clear(); c.reset(); type("tom"); check("補完", c.labels, c.labels[0] == "“tom”" && c.labels.any { it.startsWith("tomorrow", true) })
    c.pick(c.labels.indexOfFirst { it.startsWith("tomorrow", true) }); check("補完を選ぶ", e.text, e.text.toString().equals("tomorrow ", true)); type("."); check("空白を詰める", e.text, e.text.endsWith("w."))
    e.text.clear(); c.reset(); type("thank "); check("次の語", c.labels, "you" in c.labels); c.pick(c.labels.indexOf("you")); check("次の語を選ぶ", e.text, e.text.toString() == "thank you ")
    e.text.clear(); c.reset(); type("Zinnabar"); c.pick(0); type("zinn"); check("覚えた語の補完", c.labels, c.labels.any { it.equals("Zinnabar", true) })
    e.text.clear(); c.reset(); c.learn = false; val w0 = st.enWords; type("Qwzzk"); c.pick(0); check("学習しない欄", st.enWords == w0, st.enWords == w0); c.learn = true
    c.noFix = true; t("直さない欄", "teh ", "teh "); t("直さない欄の途中", "tomor", "tomor"); check("直さない欄でも候補は出る", c.labels, "tomorrow" in c.labels); c.noFix = false
    c.plain = true; t("候補なしの欄", "teh dont", "teh dont"); check("候補なし", c.labels, c.labels.isEmpty()); c.plain = false
    st.enFix = false; t("自動修正オフ", "teh ", "teh "); st.enFix = true
    t("語の途中に足す", "hello <s ", "hellos ")
    e.text.clear(); c.reset(); st.enWords = "Zinnabar\t5\nhello\t2"; type("zinn"); check("消す前", c.cands, "Zinnabar" in c.cands.map { it.replaceFirstChar(Char::uppercase) }); check("覚えた語を消す", c.forget("zinnabar"), "Zinnabar" !in st.enWords && "hello" in st.enWords && c.active && c.cands.none { it.equals("Zinnabar", true) }); check("無ければ false", "", !c.forget("zinnabar")); st.enWords = ""
    // 数字に続くもの
    st.enWords = ""; for ((k, w) in listOf("the 2md " to "the 2nd ", "the 2nd " to "the 2nd ", "1dt " to "1st ", "3ed " to "3rd ", "21th " to "21st ", "11tg " to "11th ", "12nd " to "12th ", "4rh " to "4th ", "2dn " to "2nd ", "at 7pn " to "at 7pm ", "the 2md, " to "the 2nd, ",
        "10km " to "10km ", "5kg " to "5kg ", "16gb " to "16gb ", "4k " to "4k ", "1at " to "1at ", "7an " to "7an ", "7am " to "7am ", "mp3s " to "mp3s ", "3blue1brown " to "3blue1brown ", "2FA " to "2FA ", "10m " to "10m ", "3d " to "3d ", "2x " to "2x ", "1.5st " to "1.5st ", "v2md " to "v2md ", "20mn " to "20mn ", "90s " to "90s ", "12345 " to "12345 "))
        t("数字 $k", k, w)
    fun n(k: String, vararg w: String) { e.text.clear(); c.reset(); type(k); check("数字の候補 $k", c.labels, w.all { it in c.cands.take(6) }); }
    n("2", "2nd", "2pm", "2 minutes"); n("2n", "2nd", "2 nights"); n("2md", "2nd"); n("2m", "2 minutes", "2nd", "2min"); n("3 days in 20", "20th"); n("2wee", "2 weeks"); n("1wee", "1 week"); n("10:30", "10:30am"); n("5g", "5G"); n("16gb", "16GB"); n("2bedr", "2 bedroom"); n("2026"); check("年や番号には出さない", c.cands, c.cands.isEmpty()); n("in 10 ", "minutes"); n("for 2 ", "weeks"); n("in 2 da", "days"); t("数字の後の語も直す", "in 2 dsys ", "in 2 days ")
    n("the 2md"); c.pick(c.cands.indexOf("2nd")); check("数字の候補を選ぶ", e.text, e.text.toString() == "the 2nd "); type("day "); check("続きも打てる", e.text, e.text.toString() == "the 2nd day ")
    n("the 2"); c.pick(c.cands.indexOf("2nd")); check("数字の直後に選ぶ", e.text, e.text.toString() == "the 2nd "); n("for 3"); c.pick(c.cands.indexOf("3 days").let { if (it < 0) c.cands.indexOf("3 minutes") else it }); check("空白も入る", e.text, e.text.toString().startsWith("for 3 ") && e.text.endsWith("s "))
    n("2md"); type(" "); check("↩ が出る", c.undoable, c.undoable == "2md"); c.undo(); check("戻す", e.text, e.text.toString() == "2md "); t("戻したら次から直さない", "2md ", "2md "); st.enWords = ""; t("消して打ち直したら直さない", "2md <<<md ", "2md "); st.enWords = ""
    t("数字の後で消す", "2nd<<<3rd ", "3rd "); t("確定した後に消す", "2nd <<d ", "2nd "); n("2md"); c.pick(0); check("打ったままを選ぶ", e.text, e.text.toString() == "2md "); st.enWords = ""; c.noFix = true; t("直さない欄", "2md ", "2md "); c.noFix = false
    English.german = true; t("独 数字", "2md ", "2md "); n("10u", "10 Uhr"); n("3 Tage und 2wo", "2 Wochen"); English.german = false; e.text.clear(); c.reset(); st.enWords = ""
    // 大文字の候補と、サービス名
    st.enWords = ""
    fun cs(k: String): List<String> { e.text.clear(); c.reset(); type(k); return c.labels }
    for (k in listOf("Psm", "psm", "pmp", "sql", "pdf", "qwx")) cs(k).let { check("大文字の候補 $k", it, it[1] == k.uppercase()) }
    cs("important").let { check("普通の語は最後", it, it.last() == "IMPORTANT") }; cs("tomor").let { check("途中の語も最後", it, "TOMOR" !in it.take(4)) }; cs("teh").let { check("直しの方が先", it, it[1] == "the") }
    e.text.clear(); c.reset(); type("sla"); c.pick(c.labels.indexOf("SLA")); check("大文字を選ぶ", e.text, e.text.toString() == "SLA ")
    t("知らない略語は勝手に変えない", "Qwx ", "Qwx "); t("略語", "the pdf url and vpn for my pmp ", "the PDF URL and VPN for my PMP "); st.enWords = ""
    t("サービス名", "whatsapp ", "WhatsApp "); t("サービス名", "Whatsapp and youtube on my iphone, linkedin.", "WhatsApp and YouTube on my iPhone, LinkedIn."); t("文の始め", "Iphone ", "iPhone "); t("複数", "two iphones ", "two iPhones "); t("全部大文字はそのまま", "WHATSAPP ", "WHATSAPP ")
    t("普通の語は触らない", "the line is on the apple in my windows ", "the line is on the apple in my windows "); cs("line").let { check("普通の語でもある名前は候補", it, "LINE" in it.take(3)) }
    cs("whats").let { check("途中から名前", it, "WhatsApp" in it.take(4)) }; cs("Ipho").let { check("途中から名前", it, "iPhone" in it.take(3)) }
    st.enWords = "Whatsapp\t5"; t("前に覚えた綴りより名前", "Whatsapp ", "WhatsApp "); st.enWords = ""
    undo("whatsapp ", "whatsapp "); t("戻した名前は直さない", "whatsapp ", "whatsapp "); st.enWords = ""
    // ' の付く形
    for ((k, w) in listOf("i" to "I'm", "im" to "I'm", "you" to "you're", "do" to "don't", "we" to "we're", "tha" to "that's", "ca" to "can't", "they" to "they're", "she" to "she's")) { e.text.clear(); c.reset(); type(k); check("' の付く形を早めに出す $k", c.labels, w in c.labels.take(6)) }
    t("i'm", "i'm late ", "I'm late "); t("続けて打つ", "implanning ", "I'm planning "); t("続けて打つ", "yesterday idont ", "yesterday I don't "); t("続けて打つ", "dontworry ", "don't worry ")
    e.text.clear(); c.reset(); type("implann"); check("続けて打つ途中", c.labels, c.labels.any { it.startsWith("I'm plan") }); t("続けていない語", "illness impossible important identity shelter ", "illness impossible important identity shelter ")
    // 空白と、すぐ上の C V B N M の押し間違い
    st.enWords = ""
    for ((k, w) in listOf("howbare you " to "how are you ", "see younlater " to "see you later ", "what is goi g on " to "what is going on ", "he told us a out his life " to "he told us about his life ", "you did 't tell me " to "you didn't tell me ", "th e end " to "the end ", "it was i  the oven " to "it was in the oven ", "thankyou so much " to "thank you so much ", "i want a car " to "I want a car ", "come on in " to "come on in ", "cabin notebook combat rainbow " to "cabin notebook combat rainbow ")) t("空白の押し間違い", k, w)
    undo("howbare ", "howbare "); st.enWords = ""
    for (k in listOf("tomor", "yester", "someth", "togeth", "becau")) { e.text.clear(); c.reset(); type(k); check("途中の語は分けない $k", c.labels.take(3), c.labels.none { ' ' in it && it.startsWith(k.take(2)) && !it.startsWith(k) }) }
    // 空白を入れずに続けて打つ。何語でも分ける。名前・ローマ字・のばした語は分けない
    for ((k, w) in listOf("howareyou " to "how are you ", "whatareyoudoing " to "what are you doing ", "iwanttogohome " to "I want to go home ", "idontknow " to "I don't know ", "imonmyway " to "I'm on my way ", "wheredoyouwanttoeat " to "where do you want to eat ", "ihavetogotoworktomorrowmorning " to "I have to go to work tomorrow morning ", "seeyoutomorow " to "see you tomorrow ", "howareyou?" to "how are you?", "how'are you " to "how are you ", "see'you later " to "see you later ")) t("続けて打つ", k, w)
    undo("howareyou ", "howareyou "); st.enWords = ""
    for (k in listOf("arigatou", "sumimasen", "otsukaresama", "masakasakasama", "shibuyaeki", "hahahaha", "sooooo", "entschuldigung", "krankenhaus", "hometown", "somewhere", "notebook")) t("分けない", "$k ", "$k "); t("分けない", "supabase ", "Supabase ")
    // 文の途中に戻って打つ。後ろに元からある空白と二重にしない
    fun mid(n: String, b: String, a: String, want: String, f: () -> Unit) { e.text.clear(); c.reset(); e.text.append(b); e.post = a; f(); val got = e.text.toString() + e.comp + "|" + e.post; check("途中 $n", got, got == want); e.post = ""; c.reset() }
    mid("空白", "I like ", " today", "I like it |today") { type("it ") }
    mid("自動で直す", "I like ", " today", "I like the |today") { type("teh ") }
    mid("候補", "I like ", " today", "I like it |today") { type("it"); c.pick(0) }
    mid("続きの候補", "thank", " today", "thank you |today") { c.space(); c.pick(c.labels.indexOf("you")) }
    mid("打ち直し", "I lik", " today", "I like |today") { type("e"); c.pick(c.labels.indexOf("“like”")) }
    mid("続けて2語", "I ", " today", "I like it |today") { type("like it ") }
    mid("後ろが字", "I ", "today", "I like |today") { type("like ") }
    mid("後ろが句読点", "I ", ".", "I like|.") { type("like"); c.pick(0) }
    // 次の語は後から考える。その前に続きを打ったら、古い答えは捨てる
    run { val q = ArrayList<() -> Unit>(); c.defer = { q += it }; e.text.clear(); c.reset(); type("thank "); check("空白が先に出る", e.text, e.text.toString() == "thank " && c.waiting && c.labels.isEmpty()); q.removeAt(0)(); check("後から候補", c.labels, "you" in c.labels && !c.waiting)
        c.reset(); e.text.clear(); q.clear(); type("thank "); type("y"); val l = c.labels; q.forEach { it() }; check("古い答えは捨てる", c.labels, c.labels == l && !c.waiting); q.clear(); type("ou "); c.moved(); q.forEach { it() }; check("動かしたら捨てる", c.labels, c.labels.isEmpty()); c.defer = { it() } }
    // , ? ! の後に字を打ったら、空白を入れる
    for ((k, w) in listOf("hello,how " to "hello, how ", "hello, how " to "hello, how ", "ok?sure " to "OK? sure ", "wow!!nice " to "wow!! nice ", "dont,im " to "don't, I'm ", "hello," to "hello,", "1,000" to "1,000", "hello,<,how " to "hello, how ", "hello,h<<h" to "hello,h", "example.com/a?b" to "example.com/a?b", "hello.how " to "hello.how ")) t("記号の後の空白", k, w)
    c.noFix = true; t("URLでは入れない", "hello,how", "hello,how"); c.noFix = false
    e.text.clear(); c.reset(); type("ok"); c.finish(); c.symbol("?"); check("? の後は文の始め", c.gapCap, c.gapCap); type("a"); check("記号の画面の ? の後", e.text, e.text.toString() == "OK? "); c.moved()
    e.text.clear(); c.reset(); type("ok,"); c.moved(); type("a"); check("カーソルを動かした後は入れない", e.text, e.text.toString() == "OK,")
    // , や ? の前に空白を残さない
    t("句読点の前", "hello ,", "hello,"); t("句読点の前", "are you ok ?", "are you OK?"); t("顔文字は詰めない", "thanks :)", "thanks :)")
    e.text.clear(); c.reset(); type("how are yo"); c.pick(c.labels.indexOf("you")); c.finish(keep = true); c.symbol("?"); check("候補の後に123から?", e.text, e.text.toString() == "how are you?")
    // 前の語が無いときに空白を続けても落ちない
    for (p in listOf(false, true)) { e.text.clear(); c.reset(); c.plain = p; repeat(3) { c.space() }; type("ab"); repeat(3) { c.space() }; c.backspace(); c.space(); c.space(); check("空白を続ける $p", e.text, e.text.isNotEmpty()) }; c.plain = false; e.text.clear(); c.reset()
    // 略語や普段の言葉は直さない
    t("略語", "omg nvm brb idk lol wifi please resend ", "omg nvm brb idk lol wifi please resend ")
    for ((k, w) in listOf("wo" to "wo", "din" to "din", "to" to "to")) { e.text.clear(); c.reset(); type(k); check("打った字で始まる語が先 $k", c.labels.take(5), c.labels.drop(if (c.strong > 0) 2 else 1).take(2).all { it.lowercase().startsWith(w) }) }
    st.enWords = ""
    c.light = true; t("補助を断る欄でも ' は補う", "im planning teh dont ", "I'm planning teh don't "); c.light = false
    st.enWords = "im\t5"; t("前に覚えてしまった im も直す", "im here ", "I'm here "); st.enWords = ""
    undo("im ", "im "); t("1回戻した im は残す", "im ", "im "); st.enWords = ""
    // よくあるつづり間違いと、最後の1字の抜け。直しを切っている間に打った間違いを、覚えた語にしない
    t("つづり", "exemples recieve definately seperate becuase wierd equivalen ", "examples receive definitely separate because weird equivalent ")
    st.enFix = false; repeat(3) { t("直さないで打つ", "becuase ", "becuase ") }; st.enFix = true; t("間違いは覚えない", "becuase ", "because "); st.enWords = ""
    // ' の抜け。どんなつなぎでも直す
    for ((k, w) in listOf("cant" to "can't", "wont" to "won't", "wasnt" to "wasn't", "lets" to "let's", "hes" to "he's", "whats" to "what's", "didnt" to "didn't", "youre" to "you're", "ive" to "I've")) { t("' の抜け", "$k ", "$w "); t("' の抜け", "i think $k ", "I think $w ") }
    t("uou", "uou ", "you "); t("uou", "how are uou ", "how are you "); t("次の語で決まる", "i think its going well ", "I think it's going well "); t("次の語で決まる", "the dog and its owner ", "the dog and its owner ")
    t("次の語で決まる", "your welcome ", "you're welcome "); t("次の語で決まる", "were going home ", "we're going home "); t("そのまま", "they were happy with your work ", "they were happy with your work ")
    undo("your welcome ", "your welcome "); undo("your welcome ", "your welcome "); t("2回戻した後は直さない", "your welcome ", "your welcome "); st.enWords = "uou\t7\nKawamura\t3\nim\t100"; c.purge(); check("覚え間違いの掃除", st.enWords.replace('\n', ' '), "uou" !in st.enWords && "Kawamura" in st.enWords && "im" !in st.enWords); st.enWords = ""
    // 先読み
    for (p in listOf(0, 1, 5, 10)) { c.ahead = p; e.text.clear(); c.reset(); type("thank "); println("強さ$p " + c.labels); check("強さ$p", c.labels.size, when (p) { 0 -> c.labels.isEmpty(); 1 -> c.labels.size == 3; else -> "you" in c.labels.take(2) } && c.labels.none { ' ' in it }) }
    e.text.clear(); c.reset(); c.peek(); check("何も書いていない欄では出さない", c.labels, c.labels.isEmpty()); c.ahead = 10
    e.text.clear(); c.reset(); c.ahead = 10; type("thank"); check("途中でも文は作らない", c.labels, c.labels.first() == "“thank”" && c.labels.none { ' ' in it })
    c.usual = { b -> if (b.endsWith("see you ")) listOf("tomorrowland at 7") else emptyList() }; e.text.clear(); c.reset(); type("see you to"); check("本人の続きを先に", c.labels, c.labels[1] == "tomorrowland"); c.ahead = 5; e.text.clear(); c.reset(); type("see you to"); check("5では普通の順", c.labels, "tomorrowland" !in c.labels.take(3)); c.usual = { emptyList() }
    c.ahead = 10; c.reset()
    // 日常チャットの口語は勝手に別の語にしない。
    t("口語 cuz", "Yes cuz I'd like to ", "Yes cuz I'd like to ")
    t("口語 tho", "I like it tho ", "I like it tho ")
    e.text.clear(); c.reset(); c.symbol("'"); type("dont"); c.finish()
    check("単独の引用符の後でも自動修正", e.text, e.text.toString() == "'don't")
    e.text.clear(); c.reset(); type("hello <")
    check("確定済みの語を削除した後も候補がある", c.labels, c.labels.any { it.contains("hello", true) })
    type("s "); check("再編集した語の確定", e.text, e.text.toString() == "hellos ")
    e.text.clear(); c.reset(); type("teh"); c.settle(); check("タイポも送信前にプレビュー", e.comp, e.comp == "the")
    c.finish(); check("プレビュー確定", e.text, e.text.toString() == "the")
    e.text.clear(); c.reset(); type("I will meat you "); println("右文脈の再評価: " + e.text + " / " + c.correctionNotice)
    check("右文脈で real-word typo を再評価", e.text, e.text.toString() == "I will meet you ")
    check("再変換された語を表示", c.correctionNotice, c.correctionNotice == "meat → meet")
    c.undo(); check("文脈で直した語も戻せる", e.text, e.text.toString() == "I will meat you ")
    st.enWords = ""
    t("正しい meat は残す", "I like meat and potatoes ", "I like meat and potatoes ")
    t("正しい meet は残す", "I will meet you ", "I will meet you ")
    val observed = ArrayList<EnglishInputEvent>(); c.onAccuracy = { observed += it }
    t("文脈補正の計測", "I will meat you ", "I will meet you ")
    check("自動再変換を記録", observed, observed.count { it == EnglishInputEvent.CONTEXT_FIX } == 1)
    c.undo(); check("取消の計測", observed, observed.count { it == EnglishInputEvent.CONTEXT_UNDO } == 1)
    st.enWords = ""; observed.clear()
    st.contextFix = false
    t("文脈補正だけ無効", "I will meat you ", "I will meat you ")
    t("通常補正は有効", "teh ", "the "); st.contextFix = true; observed.clear()
    st.contextMargin = 100.0
    t("自動調整で条件を厳しくする", "I will meat you ", "I will meat you ")
    st.contextMargin = 0.0; observed.clear()
    t("再修正後に続けて入力", "I will meat you tomorrow ", "I will meet you tomorrow ")
    check("継続の計測", observed, observed.count { it == EnglishInputEvent.CONTEXT_ACCEPTED } == 1)
    observed.clear()
    c.learn = false
    t("学習禁止で記録されない", "teh ", "the ")
    check("禁止欄の計測", observed, observed.isEmpty()); c.learn = true
    if (a.size > 2) { English.load(File(a[2])); GermanTest.run(st, ::check); t("英語に戻っても同じ", "teh i dont ", "the I don't ") }
    println(if (bad == 0) "全部OK" else "NG $bad 件"); System.exit(bad)
} }
