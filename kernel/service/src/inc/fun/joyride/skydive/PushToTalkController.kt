package inc.`fun`.joyride.skydive

import kotlin.math.roundToInt

/**
 * Pure gesture and state machine for the floating push-to-talk orb.
 *
 * - Starts unmuted by default (mic open).
 * - Quick tap toggles between muted and unmuted.
 * - Press & hold temporarily flips the mic:
 *   - While muted -> Push-to-Talk (unmuted until release).
 *   - While unmuted -> Push-to-Mute (muted until release).
 * - Dragging cancels any pending or active hold and restores the base mute state.
 */
internal class PushToTalkController(
    private val onModeChanged: (Mode) -> Unit,
    private val onMuteChanged: (Boolean) -> Unit
) {
    enum class Mode {
        UNMUTED,
        MUTED,
        HOLD_TALK,
        HOLD_MUTE;

        val isMuted: Boolean get() = this == MUTED || this == HOLD_MUTE
        val isHold: Boolean get() = this == HOLD_TALK || this == HOLD_MUTE
    }

    var baseMuted: Boolean = false
        private set
    var mode: Mode = Mode.UNMUTED
        private set
    var pressed: Boolean = false
        private set
    var dragging: Boolean = false
        private set

    fun onDown() {
        pressed = true
        dragging = false
    }

    fun onHoldElapsed(): Boolean {
        if (!pressed || dragging || mode.isHold) return false
        setMode(if (baseMuted) Mode.HOLD_TALK else Mode.HOLD_MUTE)
        return true
    }

    fun onDragStart(): Boolean {
        // Once Push-to-Talk or Push-to-Mute has engaged, never let thumb drift turn it into a drag.
        if (!pressed || dragging || mode.isHold) return false
        dragging = true
        return true
    }

    fun onUp() {
        if (!pressed) return
        val wasDragging = dragging
        val wasHold = mode.isHold
        pressed = false
        dragging = false
        if (wasDragging) return
        if (wasHold) {
            setMode(baseMode())
        } else {
            baseMuted = !baseMuted
            setMode(baseMode())
        }
    }

    fun onCancel() {
        if (!pressed) return
        val wasHold = mode.isHold
        pressed = false
        dragging = false
        if (wasHold) setMode(baseMode())
    }

    /** Syncs external mute toggles (e.g. from MainActivity's menu). */
    fun setExternalMute(muted: Boolean) {
        if (baseMuted == muted && !mode.isHold) return
        baseMuted = muted
        if (!mode.isHold) setMode(baseMode())
    }

    private fun baseMode() = if (baseMuted) Mode.MUTED else Mode.UNMUTED

    private fun setMode(next: Mode) {
        if (mode == next) return
        val prevMuted = mode.isMuted
        mode = next
        onModeChanged(next)
        if (next.isMuted != prevMuted) onMuteChanged(next.isMuted)
    }

    companion object {
        const val HOLD_THRESHOLD_MS = 180L
    }
}

/** Pure screen-edge clamping and snapping geometry for the floating orb. */
internal object OrbPlacement {
    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int)
    data class Point(val x: Int, val y: Int, val onRightEdge: Boolean, val yFraction: Float)

    fun clamp(x: Int, y: Int, size: Int, bounds: Bounds): Pair<Int, Int> {
        val maxX = maxOf(bounds.left, bounds.right - size)
        val maxY = maxOf(bounds.top, bounds.bottom - size)
        return x.coerceIn(bounds.left, maxX) to y.coerceIn(bounds.top, maxY)
    }

    fun snapToEdge(x: Int, y: Int, size: Int, bounds: Bounds): Point {
        val (cx, cy) = clamp(x, y, size, bounds)
        val midScreen = (bounds.left + bounds.right) / 2f
        val orbCenter = cx + size / 2f
        val onRight = orbCenter >= midScreen
        val maxX = maxOf(bounds.left, bounds.right - size)
        val snappedX = if (onRight) maxX else bounds.left
        val spanY = maxOf(1, (bounds.bottom - size) - bounds.top)
        val fraction = ((cy - bounds.top).toFloat() / spanY).coerceIn(0f, 1f)
        return Point(snappedX, cy, onRight, fraction)
    }

    fun restore(onRightEdge: Boolean, yFraction: Float, size: Int, bounds: Bounds): Pair<Int, Int> {
        val maxX = maxOf(bounds.left, bounds.right - size)
        val x = if (onRightEdge) maxX else bounds.left
        val spanY = maxOf(0, (bounds.bottom - size) - bounds.top)
        val y = bounds.top + (spanY * yFraction.coerceIn(0f, 1f)).roundToInt()
        return clamp(x, y, size, bounds)
    }
}
