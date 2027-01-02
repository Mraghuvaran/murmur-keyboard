package app.murmur.voice.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleGestureTest {
    @Test
    fun quickReleaseIsATapThatToggles() {
        val g = BubbleGesture()
        g.onDown(100f, 100f, 0L)
        assertEquals(BubbleAction.TAP_TO_TOGGLE, g.onUpAt(80L, 102f, 101f))
    }

    @Test
    fun stillPressStartsHoldToTalk() {
        val g = BubbleGesture()
        g.onDown(100f, 100f, 0L)
        assertTrue(g.onHoldElapsed())
        assertEquals(BubbleAction.NONE, g.onUpAt(600L, 100f, 100f))
    }

    @Test
    fun secondHoldCallbackIsIgnored() {
        val g = BubbleGesture()
        g.onDown(100f, 100f, 0L)
        assertTrue(g.onHoldElapsed())
        assertFalse(g.onHoldElapsed())
    }

    @Test
    fun dragMovesTheBubbleInsteadOfRecording() {
        val g = BubbleGesture()
        g.onDown(100f, 100f, 0L)
        assertTrue(g.onMove(140f, 100f))
        assertFalse(g.onHoldElapsed())
        assertEquals(BubbleAction.MOVE, g.onUpAt(500L, 140f, 100f))
        assertEquals(40f to 0f, g.delta(140f, 100f))
    }

    @Test
    fun smallJitterInsideSlopStillHolds() {
        val g = BubbleGesture()
        g.onDown(100f, 100f, 0L)
        assertFalse(g.onMove(105f, 103f))
        assertTrue(g.onHoldElapsed())
        assertEquals(BubbleAction.NONE, g.onUpAt(300L, 105f, 103f))
    }

    @Test
    fun releasePastHoldWithoutCallbackStillCountsAsHold() {
        val g = BubbleGesture()
        g.onDown(100f, 100f, 0L)
        assertEquals(BubbleAction.HOLD_TO_TALK, g.onUpAt(400L, 100f, 100f))
    }

    @Test
    fun slowReleaseAfterDraggingOutIsAMoveEvenIfEndIsNearOrigin() {
        val g = BubbleGesture()
        g.onDown(100f, 100f, 0L)
        g.onMove(200f, 100f)
        assertEquals(BubbleAction.MOVE, g.onUpAt(500L, 100f, 100f))
    }
}
