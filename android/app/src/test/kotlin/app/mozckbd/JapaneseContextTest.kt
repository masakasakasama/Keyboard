package app.mozckbd

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseContextTest {
    private val words = listOf("箸", "箸を使う", "端", "橋")
    private val exact = listOf("箸", "端", "橋")

    @Test fun rightContextPromotesAnExactReadingInItsOwnSlot() {
        val result = rankJapaneseContext(words, exact, "古い", "を渡る。") {
            when (it) {
                "古い橋", "古い箸を使う" -> listOf("を渡る")
                else -> emptyList()
            }
        }
        assertEquals(listOf("橋", "箸を使う", "箸", "端"), result)
    }

    @Test fun tieOrShortMatchLeavesOrderAlone() {
        assertEquals(words, rankJapaneseContext(words, exact, "", "を渡る") { listOf("を渡る") })
        assertEquals(words, rankJapaneseContext(words, exact, "", "を渡る") { listOf("を") })
    }

    @Test fun neverMatchesAcrossTheEndOfASentence() {
        assertEquals(words, rankJapaneseContext(words, exact, "", "。を渡る") { error("No search needed") })
        assertEquals(words, rankJapaneseContext(words, exact, "", "を。渡る") { error("No search needed") })
    }

    @Test fun ignoresAnOlderFieldEvenWhenItsTextMatches() {
        val editor = object : Editor {
            override fun before(n: Int) = "青空".takeLast(n)
            override fun compose(text: CharSequence, focus: IntRange?, caret: Int) = error("Unexpected edit")
            override fun commit(text: String) = error("Unexpected edit")
        }
        val replies = LinkedBlockingQueue<() -> Unit>()
        var field = 1L
        val composer = Composer(editor, {}, {}).apply {
            postNext = { replies.add(it) }
            suggestionScope = { field }
        }
        composer.peek()
        field++
        composer.peek()
        checkNotNull(replies.poll(5, TimeUnit.SECONDS)).invoke()
        assertTrue(composer.cands.isEmpty())
        checkNotNull(replies.poll(5, TimeUnit.SECONDS)).invoke()
        assertTrue(composer.cands.isNotEmpty())
    }
}
