package app.mozckbd

import org.junit.Assert.assertEquals
import org.junit.Test

class EmojiSearchTest {
    private val index = EmojiSearch.Index(sequenceOf(
        "❤️\t赤いハート|red heart|Herz",
        "💙\t青いハート|blue heart|blaues Herz",
        "🫀\t心臓|heart|Herzorgan",
        "🦁\tライオン|lion|Löwe",
        "🧍\t人|person|Fuß",
        "🐱\t猫|cat|Katze",
        "🐶\t犬|dog|Hund",
        "🐩\tプードル|poodle|Pudel",
        "1️⃣\tcatalog",
        "2️⃣\teducation"
    ))

    @Test fun queriesAcrossLanguagesAndWords() {
        assertEquals(listOf("❤️"), index.find("赤い herz") { true })
        assertEquals(listOf("💙"), index.find("BLUE Herz") { true })
        assertEquals(listOf("❤️"), index.find("red-heart") { true })
        assertEquals(listOf("🐱"), index.find("ネコ") { true })
        assertEquals(listOf("🦁"), index.find("ﾗｲｵﾝ") { true })
        assertEquals(listOf("🐩"), index.find("ぷーどる") { true })
        assertEquals(emptyList<String>(), index.find("ふーとる") { true })
    }

    @Test fun rankingAndNormalization() {
        assertEquals(listOf("🐱", "1️⃣", "2️⃣"), index.find(" ＣＡＴ　") { true })
        assertEquals(listOf("🦁"), index.find("LOWE") { true })
        assertEquals(listOf("🦁"), index.find("loewe") { true })
        assertEquals(listOf("🧍"), index.find("FUSS") { true })
        assertEquals(emptyList<String>(), index.find("　 ") { true })
    }

    @Test fun onlySupportedGlyphsCountTowardLimit() {
        val rows = (0..89).asSequence().map { "symbol$it\tcommon" }
        val symbols = EmojiSearch.Index(rows)
        val found = symbols.find("common") { it != "symbol0" }
        assertEquals((1..80).map { "symbol$it" }, found)
    }
}
