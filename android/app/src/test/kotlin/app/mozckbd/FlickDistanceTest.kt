package app.mozckbd

import org.junit.Assert.assertEquals
import org.junit.Test

class FlickDistanceTest {
    private val baseline = 15f
    private val level = 5

    private fun FlickProfile.tap(distance: Float, peak: Float = distance) {
        typed(distance, 0f, baseline, 0, true, level, peak)
    }

    private fun FlickProfile.flick(distance: Float) {
        typed(distance, 0f, baseline, 3, true, level, distance)
    }

    private fun FlickProfile.train(tapDistance: Float, flickDistance: Float) {
        repeat(24) {
            tap(tapDistance)
            flick(flickDistance)
        }
        confirmed()
    }

    private fun FlickProfile.right(distance: Float, tune: Boolean = true, sensitivity: Int = level) =
        direction(distance, 0f, baseline, true, tune, sensitivity)

    @Test fun shorterFlicksLowerOnlyTheirOwnThresholdWithinTheBand() {
        val profile = FlickProfile()
        profile.train(tapDistance = 3f, flickDistance = 19f)
        assertEquals(3, profile.right(14f))
        assertEquals(0, profile.right(13f))
        assertEquals(0, profile.direction(-14f, 0f, baseline, true, true, level))
        assertEquals(0, profile.direction(14f, 0f, baseline, false, true, level))
        assertEquals(0, profile.right(14f, tune = false))
        assertEquals(0, profile.right(14f, sensitivity = 6))
    }

    @Test fun longerTapDriftRaisesTheThresholdAndSurvivesReload() {
        val profile = FlickProfile()
        profile.train(tapDistance = 9f, flickDistance = 28f)
        val restored = FlickProfile(profile.save())
        assertEquals(0, restored.right(15.5f))
        assertEquals(3, restored.right(17f))
    }

    @Test fun requiresCleanConfirmedEvidenceFromBothClasses() {
        val profile = FlickProfile()
        repeat(24) {
            profile.tap(3f)
            profile.deleted()
            profile.flick(19f)
        }
        profile.confirmed()
        repeat(24) { profile.tap(3f, peak = 20f) }
        profile.confirmed()
        assertEquals(0, profile.right(14f))

        repeat(24) { profile.tap(3f) }
        assertEquals(0, profile.right(14f))
        profile.discard()
        profile.confirmed()
        assertEquals(0, profile.right(14f))

        repeat(24) { profile.tap(3f) }
        profile.confirmed(tune = false)
        assertEquals(0, profile.right(14f))
    }

    @Test fun repeatedRejectionReducesTheDistanceAdjustment() {
        val profile = FlickProfile()
        profile.train(tapDistance = 3f, flickDistance = 19f)
        assertEquals(3, profile.right(13.7f))
        repeat(DecisionTuner.WINDOW) {
            profile.typed(13.7f, 0f, baseline, 3, true, level, 13.7f)
            profile.deleted()
        }
        assertEquals(0, profile.right(13.7f))
        assertEquals(3, profile.right(14f))
    }

    @Test fun legacyAndInvalidDistanceDataKeepTheBaseline() {
        val legacy = "0,0;0,0;0,0;0,0|1,4,0,2"
        assertEquals(1, FlickProfile(legacy).tuner.level)
        assertEquals(0, FlickProfile(legacy).right(14f))
        assertEquals(0, FlickProfile("$legacy|5,3,200,-10,200,260").right(14f))
    }
}
