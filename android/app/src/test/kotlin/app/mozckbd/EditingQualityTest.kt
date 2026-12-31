package app.mozckbd

import org.junit.Assert.*
import org.junit.Test

class EditingQualityTest {
    @Test fun mapsConvertedCaretToReadingBoundaries() {
        val segs = listOf(2 to 3, 1 to 1, 2 to 4)
        assertEquals(0, readingCaret(segs, 0, 8))
        assertEquals(3, readingCaret(segs, 2, 8))
        assertEquals(4, readingCaret(segs, 3, 8))
        assertEquals(8, readingCaret(segs, 5, 8))
        assertEquals(8, readingCaret(segs, 99, 8))
        assertEquals(3, readingCaret(emptyList(), 3, 8))
    }
    @Test fun rightContextPromotesOnlyCertainNearbyCandidate() {
        val words = listOf("weather", "whether", "whatever")
        val ranked = rankEnglishSuggestions(words, "whe", false, listOf("it","works")) { w, _ ->
            when (w) { "whether" -> 1.0; "weather" -> 10.0; else -> 20.0 }
        }
        assertEquals(listOf("whether","weather","whatever"), ranked)
        assertEquals(words, rankEnglishSuggestions(words, "whe", false, emptyList()) { _,_ -> 0.0 })
    }
    @Test fun omissionSuggestionMayMoveOnePositionButDoesNotRewrite() {
        val words = listOf("plausible", "planning", "planet")
        val ranked = rankEnglishSuggestions(words, "planing", true, emptyList()) { _,_ -> 2.0 }
        assertEquals(listOf("planning","plausible","planet"), ranked)
        assertEquals(words, rankEnglishSuggestions(words, "planing", false, emptyList()) { _,_ -> 2.0 })
    }
}
