package app.mozckbd

import org.junit.Assert.*
import org.junit.Test

class InputLevelsTest {
    @Test fun oldLevelsKeepTheirCoefficients() {
        assertEquals(listOf(0,2,3,5), (0..3).map(InputLevels::legacy))
        assertEquals(.025f, TouchModel.GAIN[2], 0f)
        assertEquals(.05f, TouchModel.GAIN[3], 0f)
        assertEquals(.09f, TouchModel.GAIN[5], 0f)
        assertEquals(.27f, TouchModel.MAX_BIAS[5], 0f)
        assertTrue(TouchModel.GAIN.toList().zipWithNext().all { (a,b) -> a < b })
        assertTrue(TouchModel.MAX_BIAS.toList().zipWithNext().all { (a,b) -> a < b })
    }
    @Test fun strongerPredictionMovesOnlyTheAmbiguousBoundary() {
        val t = TouchModel(); val keys = listOf(
            TouchModel.Target("a",0f,0f,100f,100f,true),
            TouchModel.Target("b",100f,0f,100f,100f,true))
        val prior: (String) -> Float = { if (it == "a") -2f else 2f }
        assertEquals("a", t.resolve(30f,0f,keys,prior,false,5).id)
        assertEquals("b", t.resolve(30f,0f,keys,prior,false,10).id)
        assertEquals("a", t.resolve(0f,0f,keys,prior,false,10).id)
    }
    @Test fun flickThresholdMatchesPreviousAtFiveAndRespondsToLevel() {
        assertEquals(15, InputLevels.flickDp(5))
        assertTrue((1..10).map(InputLevels::flickDp).zipWithNext().all { (a,b) -> a > b })
        assertEquals(0,FlickProfile.baseline(10f,0f,InputLevels.flickDp(1).toFloat()))
        assertEquals(0,FlickProfile.baseline(10f,0f,InputLevels.flickDp(5).toFloat()))
        assertEquals(3,FlickProfile.baseline(10f,0f,InputLevels.flickDp(10).toFloat()))
    }
    @Test fun higherPredictionIncreasesBoundedDepthAndBranchCount() {
        assertEquals(2,InputLevels.japaneseDepth(3))
        assertEquals(3,InputLevels.japaneseDepth(5))
        assertEquals(3,InputLevels.englishDepth(5))
        assertTrue(InputLevels.japaneseDepth(10) > InputLevels.japaneseDepth(5))
        assertTrue(InputLevels.englishDepth(10) > InputLevels.englishDepth(5))
        assertTrue(InputLevels.englishBranches(10) > InputLevels.englishBranches(5))
        assertEquals(2,InputLevels.composingLong(5))
    }
}
