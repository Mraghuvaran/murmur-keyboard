package app.murmur.voice.overlay

import kotlin.math.abs
import kotlin.math.hypot

/** What a finger press on the floating bubble turned out to be. */
internal enum class BubbleAction { HOLD_TO_TALK, TAP_TO_TOGGLE, MOVE, NONE }

/**
 * Pure gesture recognizer for the floating Murmur bubble, kept free of Android types so it can be
 * unit tested. A still press starts recording immediately (hold to talk, like the keyboard's voice
 * panel); a quick release turns it into a tap that toggles hands-free recording; dragging moves the
 * bubble instead of recording.
 */
internal class BubbleGesture(
    private val holdMs: Long = HOLD_THRESHOLD_MS,
    private val slopPx: Float = SLOP_PX,
) {
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var moved = false
    private var holdingStarted = false

    val isMoved: Boolean get() = moved
    val hasStartedHolding: Boolean get() = holdingStarted

    /** Returns the action for a press that just ended. */
    fun onDown(x: Float, y: Float, time: Long) {
        downX = x
        downY = y
        downTime = time
        moved = false
        holdingStarted = false
    }

    /** True once the finger has left the bubble's slop circle; drag uses the delta from the down point. */
    fun onMove(x: Float, y: Float): Boolean {
        if (!moved && hypot(x - downX, y - downY) > slopPx) {
            moved = true
            holdingStarted = false
        }
        return moved
    }

    /**
     * Called when the finger has been stationary for the hold threshold. Returns true when this
     * should start a hold-to-talk recording (only if the gesture has not become a drag).
     */
    fun onHoldElapsed(): Boolean {
        if (moved || holdingStarted) return false
        holdingStarted = true
        return true
    }

    /**
     * Classifies a release. [elapsed] is total press time, [moved] should reflect the final position.
     * Returns [BubbleAction.NONE] when a hold already handled the press.
     */
    fun onUp(elapsed: Long, moved: Boolean): BubbleAction = when {
        moved || this.moved -> BubbleAction.MOVE
        holdingStarted -> BubbleAction.NONE
        elapsed >= holdMs -> BubbleAction.HOLD_TO_TALK
        else -> BubbleAction.TAP_TO_TOGGLE
    }

    /** A long drag is a move; tiny jitter inside the slop circle still counts as a press. */
    fun onUpAt(elapsed: Long, x: Float, y: Float): BubbleAction {
        val nowMoved = moved || hypot(x - downX, y - downY) > slopPx
        if (nowMoved) moved = true
        return onUp(elapsed, moved)
    }

    /** Horizontal/vertical distance from the press origin, for dragging the bubble. */
    fun delta(x: Float, y: Float): Pair<Float, Float> = Pair(x - downX, y - downY)

    /** Short-exponent distance helper used to detect a drag away from the press origin. */
    fun isOutsideSlop(x: Float, y: Float): Boolean = abs(x - downX) > slopPx || abs(y - downY) > slopPx

    companion object {
        const val HOLD_THRESHOLD_MS = 250L
        const val TAP_MAX_MS = 350L
        const val SLOP_PX = 20f
    }
}
