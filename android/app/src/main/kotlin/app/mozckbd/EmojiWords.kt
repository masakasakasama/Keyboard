package app.mozckbd

import android.content.Context

/** 言葉に合う絵文字 */
object EmojiWords {
    private const val JA = "ありがと 🙏 🥹 💐|かんしゃ 🙏 💐|おつかれ 🍵 🙇 ✨|おめでと 🎉 🥳 🎊|おやすみ 🌙 😴 💤|おはよ ☀️ 🌅 👋|こんにちは 👋 😊|こんばんは 🌙 👋|ごめん 🙏 🙇 😢|すみません 🙇 🙏|すいません 🙇 🙏|もうしわけ 🙇 🙏|よろしく 🙇 🙏 ✨|おねがい 🙏 🙇|りょうかい 👌 🫡 👍|わかった 👌 👍|わかりました 👌 🙇|おっけ 👌 👍|おけ 👌|がんば 💪 🔥 ✊|すごい 👏 ✨ 😳|さすが 👏 ✨|やばい 😱 😂 🔥|たのしみ 🥰 ✨ 🎶|たのしい 😆 🎶|たのしかった 😆 ✨|うれしい 😊 🥰 😆|かなしい 😢 😭|さみしい 🥺 😢|さびしい 🥺 😢|だいすき ❤️ 😍 🥰|すき ❤️ 😍|あいしてる ❤️ 💋|かわいい 🥰 😍 💕|かっこいい 😎 ✨|おいし 😋 🤤|うまい 😋 👍|おなかすいた 🤤 🍽️|ねむい 🥱 😴|つかれた 😩 😮‍💨|だるい 😩 🫠|しんどい 😩 🤒|いたい 🤕 😣|あつい 🥵 ☀️|さむい 🥶 ❄️|こわい 😱 😨|むかつく 😡 💢|おこ 😡 💢|わらった 😂 🤣|うける 😂 🤣|まじ 😳 😱|びっくり 😳 😲|かんぱい 🍻 🥂|たんじょうび 🎂 🎉 🎁|いってきます 👋 🏃|いってらっしゃい 👋 😊|おかえり 🏠 😊|ただいま 🏠 👋|ばいばい 👋|またね 👋 😊|きをつけて 🚶 👋|おだいじに 🤒 💊 🙏|いいね 👍 ✨|いいよ 👌 👍|だいじょうぶ 👌 😊|だめ 🙅 ❌|むり 🙅 😇|ちょっとまって ✋ 🙏|いまから 🏃 💨|いそいで 🏃 💨|ちこく 🏃 💦 🙇|のみ 🍻 🍺|しごと 💼 💻|かいぎ 💻 📝|でんわ 📞 📱|りょこう ✈️ 🧳|えいが 🎬 🍿|かいもの 🛍️|さんぽ 🚶 🐕|めりーくりすます 🎄 🎅|あけまして 🎍 🌅|ほわいと 🤍"
    private val ja by lazy { JA.split('|').map { l -> val p = l.split(' '); p[0] to p.drop(1) }.sortedByDescending { it.first.length } }
    private var en: Map<String, List<String>> = emptyMap()
    /** 端末に字がない絵文字（古い端末の 🫡 など）は出さない */
    private val has = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    var glyph: (String) -> Boolean = { true }
    fun shown(l: List<String>) = l.filter { has.getOrPut(it) { glyph(it) } }
    fun init(c: Context) { val p = android.graphics.Paint(); glyph = { synchronized(p) { p.hasGlyph(it) } }; en = c.assets.open("emoji_en.tsv").bufferedReader().readLines().mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1].split(' ') } }.toMap() }
    fun ja(yomi: String): List<String> = ja.firstOrNull { (k, _) ->
        val rest = yomi.removePrefix(k)
        if (yomi.startsWith(k)) rest.isEmpty() || (if (k.length < 3) rest in TAILS else rest.length < 8 && rest[0] !in "はがをにのもへで")  // 会議は・おやすみの日 などには出さない
        else k.length > 3 && yomi.lastIndexOf(k).let { it > 0 && yomi.length - it - k.length < 2 }                                     // きょうはありがとう
    }?.second ?: emptyList()
    private val TAILS = setOf("だ", "だよ", "です", "だった", "すぎ", "ね", "よ")
    fun en(word: String) = en[word.lowercase()] ?: emptyList()
    fun isEmoji(s: String) = s.length < 16 && s.none { it.isLetterOrDigit() } && s.codePoints().anyMatch { it >= 0x1F000 || it == 0xFE0F || it == 0x2764 }
}
