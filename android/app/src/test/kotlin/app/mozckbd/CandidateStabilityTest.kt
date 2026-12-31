package app.mozckbd

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CandidateStabilityTest {
    private val width = 300
    private val candidates = (1..30).map { "candidate-" + it.toString().padStart(2, '0') }
    private val pick = mutableListOf<Int>()
    private val bar = CandidateBar(Robolectric.buildActivity(Activity::class.java).setup().get(),
        { pick.add(it) }, {}, {}, {}, {}, {}, {}, {})
    private val root = FrameLayout(bar.context).apply {
        (bar.context as Activity).setContentView(this)
        addView(bar, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(bar.grid, FrameLayout.LayoutParams(width, 120).apply { topMargin = 100 })
    }

    private fun layout() {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, width, 300)
    }

    private val scroll get() = (bar.getChildAt(1) as ViewGroup).getChildAt(0) as HorizontalScrollView

    @Test fun changingCandidatesKeepsVisibleAnchorForSameInput() {
        for (lines in 1..2) {
            bar.lines = lines
            bar.show(candidates, "-", false, candidateContext = lines)
            layout()
            val row = scroll.getChildAt(0) as ViewGroup
            val visibleCandidate = row.getChildAt(10)
            scroll.scrollTo(visibleCandidate.left + 5, 0)
            val index = (0 until row.childCount).filter { row.getChildAt(it).right > scroll.scrollX }
                .minByOrNull { row.getChildAt(it).left }!!
            val offset = scroll.scrollX - row.getChildAt(index).left
            assertTrue(scroll.scrollX > 0)

            bar.show(listOf(candidates.last()) + candidates.dropLast(1), "-", false, candidateContext = lines)
            layout()
            assertEquals(row.getChildAt(index + 1).left + offset, scroll.scrollX)

            bar.show(candidates, "-", false, candidateContext = -lines)
            layout()
            assertEquals(0, scroll.scrollX)
        }
    }

    @Test fun expandedListKeepsVisibleAnchorForSameInput() {
        bar.show(candidates, "-", false, candidateContext = 1)
        bar.open = true
        bar.grid.visibility = View.VISIBLE
        layout()
        val flow = bar.grid.getChildAt(0) as ViewGroup
        bar.grid.scrollTo(0, flow.getChildAt(10).top + 5)
        val index = (0 until flow.childCount).first { flow.getChildAt(it).bottom > bar.grid.scrollY }
        val offset = bar.grid.scrollY - flow.getChildAt(index).top
        assertTrue(bar.grid.scrollY > 0)

        bar.show(listOf(candidates.last()) + candidates.dropLast(1), "-", false, candidateContext = 1)
        layout()
        assertEquals(flow.getChildAt(index + 1).top + offset, bar.grid.scrollY)

        bar.show(candidates, "-", false, candidateContext = 2)
        layout()
        assertEquals(0, bar.grid.scrollY)
    }

    @Test fun countsVisibleCandidateUpdatesAndValidSelections() {
        val presented = mutableListOf<Int>()
        val picked = mutableListOf<Int>()
        bar.onPresented = { n, _ -> presented.add(n) }
        bar.onPicked = { n, _ -> picked.add(n) }
        bar.folded = true
        bar.show(candidates, "-", false, candidateContext = 1)
        layout()
        bar.draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(width, 300, android.graphics.Bitmap.Config.ARGB_8888)))
        assertTrue(presented.isEmpty())
        bar.folded = false
        layout()
        bar.draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(width, 300, android.graphics.Bitmap.Config.ARGB_8888)))
        bar.show(candidates, "-", false, strong = 1, candidateContext = 1)
        layout()
        bar.draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(width, 300, android.graphics.Bitmap.Config.ARGB_8888)))
        assertEquals(listOf(candidates.size), presented)

        val cell = (scroll.getChildAt(0) as ViewGroup).getChildAt(0)
        bar.waiting = true
        cell.performClick()
        bar.waiting = false
        cell.performClick()
        assertEquals(listOf(0), picked)
        assertEquals(picked, pick)
    }

    @Test fun shortAlternativesStayWhole() {
        assertEquals("abcdZ", CandidateBar.differing("abcdX", "abcdZ"))
        assertEquals("予約の受付をお願いします", CandidateBar.differing("予約の受付をお願いします", "予約の受付をお願いします"))
    }
}
