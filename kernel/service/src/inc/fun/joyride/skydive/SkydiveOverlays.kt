package inc.`fun`.joyride.skydive

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.WindowManager.LayoutParams.*
import android.view.animation.DecelerateInterpolator
import android.widget.*
import inc.`fun`.joyride.R
import kotlinx.coroutines.*
import org.json.JSONObject
import kotlin.math.roundToInt

/** The cursor, ink and messages never intercept user touches. */
internal class SkydiveOverlays(private val ax: SkydiveWindows, announcementMs: Long) : AutoCloseable {
    private val wm = ax.getSystemService(WindowManager::class.java)!!
    private fun dp(v: Int) = (v * ax.resources.displayMetrics.density).roundToInt()
    private fun layout(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(w, h, TYPE_ACCESSIBILITY_OVERLAY,
        FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN or flags, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START
        setFitInsetsTypes(0)
        layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }
    private val topInset = wm.maximumWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
        WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
    private val banner = SkydiveAnnouncement(ax, announcementMs)
    private val ink = SkydiveInk(ax)
    private val pointer = SkydivePointer(ax)
    private val layer = FrameLayout(ax).apply {
        clipChildren = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(ink, MATCH_PARENT, MATCH_PARENT)
        addView(pointer, MATCH_PARENT, MATCH_PARENT)
        addView(banner, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { setMargins(dp(16), topInset + dp(8), dp(16), dp(48)) })
    }
    init {
        pointer.connecting()
        wm.addView(layer, layout(MATCH_PARENT, MATCH_PARENT, FLAG_NOT_TOUCHABLE or FLAG_KEEP_SCREEN_ON))
    }

    private var badgeTracking: Job? = null
    private var micOrb: FloatingMicOrb? = null
    private var micOrbParams: WindowManager.LayoutParams? = null
    private var micTag: FloatingMicTag? = null
    private var orbSnapAnimator: ValueAnimator? = null
    private var orbPassThrough = false
    private var orbOnRight = true
    private var orbYFraction = 0.62f
    private var dragOriginX = 0
    private var dragOriginY = 0
    private val orbSize = dp(FloatingMicOrb.WINDOW_SIZE_DP)

    val isMicOrbTouched: Boolean get() = micOrb?.isTouched == true

    fun showMicOrb(initialMuted: Boolean = false, onMuteChanged: (Boolean) -> Unit) {
        if (micOrb != null) return
        val prefs = ax.getSharedPreferences("setup", Context.MODE_PRIVATE)
        orbOnRight = prefs.getBoolean("ptt_orb_right", true)
        orbYFraction = prefs.getFloat("ptt_orb_y", 0.62f)

        val tag = FloatingMicTag(ax).also { micTag = it }
        layer.addView(tag, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))

        val bounds = orbBounds()
        val (startX, startY) = OrbPlacement.restore(orbOnRight, orbYFraction, orbSize, bounds)
        val params = layout(orbSize, orbSize, if (orbPassThrough) FLAG_NOT_TOUCHABLE else 0).apply {
            x = startX
            y = startY
            title = "Joyride microphone"
        }
        val orb = FloatingMicOrb(
            context = ax,
            onMuteChanged = onMuteChanged,
            onStateVisual = { mode -> updateMicTag(mode) },
            onDragStart = {
                orbSnapAnimator?.cancel()
                dragOriginX = params.x
                dragOriginY = params.y
            },
            onDragMove = { dx, dy ->
                val (nx, ny) = OrbPlacement.clamp(
                    dragOriginX + dx.roundToInt(),
                    dragOriginY + dy.roundToInt(),
                    orbSize,
                    orbBounds()
                )
                params.x = nx
                params.y = ny
                updateOrbWindow()
            },
            onDragEnd = { snapOrbToEdge() }
        )
        if (initialMuted) orb.setExternalMute(true)
        micOrb = orb
        micOrbParams = params
        wm.addView(orb, params)
    }

    fun hideMicOrb() {
        orbSnapAnimator?.cancel()
        orbSnapAnimator = null
        micOrb?.let { if (it.parent != null) wm.removeViewImmediate(it) }
        micTag?.let { layer.removeView(it) }
        micOrb = null
        micOrbParams = null
        micTag = null
    }

    fun setMicOrbBaseMuted(muted: Boolean) {
        micOrb?.setExternalMute(muted)
    }

    fun setMicOrbPassThrough(enabled: Boolean) {
        if (orbPassThrough == enabled) return
        orbPassThrough = enabled
        val params = micOrbParams ?: return
        params.flags = if (enabled) params.flags or FLAG_NOT_TOUCHABLE else params.flags and FLAG_NOT_TOUCHABLE.inv()
        updateOrbWindow()
    }

    fun screenResized() {
        val params = micOrbParams ?: return
        orbSnapAnimator?.cancel()
        val (nx, ny) = OrbPlacement.restore(orbOnRight, orbYFraction, orbSize, orbBounds())
        params.x = nx
        params.y = ny
        updateOrbWindow()
        micOrb?.controller?.mode?.let { updateMicTag(it) }
    }

    private fun orbBounds(): OrbPlacement.Bounds {
        val metrics = wm.maximumWindowMetrics
        val safe = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout()
        )
        // The 72dp window leaves 11dp around the 50dp orb for glow headroom and edge margin.
        return OrbPlacement.Bounds(
            left = safe.left,
            top = safe.top,
            right = metrics.bounds.width() - safe.right,
            bottom = metrics.bounds.height() - safe.bottom
        )
    }

    private fun snapOrbToEdge() {
        val params = micOrbParams ?: return
        val snapped = OrbPlacement.snapToEdge(params.x, params.y, orbSize, orbBounds())
        orbOnRight = snapped.onRightEdge
        orbYFraction = snapped.yFraction
        ax.getSharedPreferences("setup", Context.MODE_PRIVATE).edit()
            .putBoolean("ptt_orb_right", orbOnRight)
            .putFloat("ptt_orb_y", orbYFraction)
            .apply()
        val fromX = params.x
        params.y = snapped.y
        if (fromX == snapped.x || !ValueAnimator.areAnimatorsEnabled()) {
            params.x = snapped.x
            updateOrbWindow()
            return
        }
        orbSnapAnimator?.cancel()
        orbSnapAnimator = ValueAnimator.ofInt(fromX, snapped.x).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                params.x = it.animatedValue as Int
                updateOrbWindow()
            }
            start()
        }
    }

    private fun updateOrbWindow() {
        val orb = micOrb ?: return
        val params = micOrbParams ?: return
        if (orb.parent != null) runCatching { wm.updateViewLayout(orb, params) }
    }

    private fun updateMicTag(mode: PushToTalkController.Mode) {
        val tag = micTag ?: return
        val params = micOrbParams ?: return
        tag.show(mode)
        if (tag.visibility != View.VISIBLE) return
        tag.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val tagW = tag.measuredWidth
        val tagH = tag.measuredHeight
        val bounds = orbBounds()
        val minLeft = bounds.left + dp(6)
        val maxLeft = maxOf(minLeft, bounds.right - dp(6) - tagW)
        val left = (params.x + (orbSize - tagW) / 2).coerceIn(minLeft, maxLeft)
        val above = params.y - tagH - dp(2)
        val top = if (above >= bounds.top) above else params.y + orbSize + dp(2)
        val lp = tag.layoutParams as FrameLayout.LayoutParams
        if (lp.leftMargin != left || lp.topMargin != top) {
            lp.leftMargin = left
            lp.topMargin = top
            tag.layoutParams = lp
        }
    }

    // Remain visible even when the microphone is muted or the pointer fades.
    fun showSharingBadge() {
        val badge = SharingBadge(ax)
        var metrics = wm.maximumWindowMetrics
        badge.setOnApplyWindowInsetsListener { _, insets ->
            metrics = wm.maximumWindowMetrics
            insets
        }
        layer.addView(badge, badge.placement(metrics.windowInsets, metrics.bounds.width(), null))
        // Icon changes don't necessarily change insets or the focused window.
        badgeTracking = CoroutineScope(Dispatchers.Main.immediate).launch {
            while (isActive) {
                val display = metrics
                val width = display.bounds.width()
                val insets = display.windowInsets
                val bar = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
                val rtl = badge.layoutDirection == View.LAYOUT_DIRECTION_RTL
                val occupied = withContext(Dispatchers.IO) {
                    ax.statusBarOccupiedStart(width, bar, rtl)
                }
                if (display.bounds != metrics.bounds) continue
                val next = badge.placement(insets, width, occupied)
                val current = badge.layoutParams as FrameLayout.LayoutParams
                if (next.marginStart != current.marginStart || next.topMargin != current.topMargin ||
                    next.width != current.width || next.height != current.height) badge.layoutParams = next
                delay(400)
            }
        }
    }

    fun connected(voice: Boolean) {
        if (voice) pointer.greet() else pointer.finishConnecting()
    }

    fun dismissGreeting() = pointer.dismissGreeting()

    fun announce(value: String) = banner.show(value).also { if (it) pointer.dismissGreeting() }

    fun draw(params: JSONObject, width: Int, height: Int): Boolean {
        if (!layer.isAttachedToWindow) return false
        if (params.optBoolean("clear")) {
            ink.clear()
            banner.dismiss()
            return true
        }
        return ink.add(params, width, height).also { if (it) pointer.dismissGreeting() }
    }

    fun point(x: Float, y: Float, press: Boolean, travelMs: Long = 100) {
        pointer.point(x, y, press, travelMs)
    }

    fun targetChanged(available: Boolean) {
        ink.clear()
        pointer.targetChanged(available)
        banner.dismiss()
    }

    fun showEndPill(message: String): Boolean {
        if (SkydiveWindows.instance !== ax || layer.parent == null ||
            ax.getSystemService(android.app.KeyguardManager::class.java)!!.isKeyguardLocked ||
            !ax.getSystemService(android.os.PowerManager::class.java)!!.isInteractive) return false
        close()
        val icon = ax.getDrawable(R.drawable.cursor)!!.apply { setBounds(0, 0, dp(18), dp(18)) }
        val notice = TextView(ax).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            background = GradientDrawable().apply {
                setColor(0xff101014.toInt())
                cornerRadius = dp(32).toFloat()
                setStroke(maxOf(1, dp(1) - 1), 0x55ffffff)
            }
            text = message
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            includeFontPadding = false
            gravity = Gravity.CENTER
            setCompoundDrawables(icon, null, null, null)
            compoundDrawablePadding = dp(7)
            setPadding(dp(17), dp(8), dp(17), dp(8))
            minimumHeight = dp(36)
        }
        wm.addView(notice, layout(WRAP_CONTENT, WRAP_CONTENT, FLAG_NOT_TOUCHABLE).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = topInset + dp(6)
            title = "Joyride session end"
        })
        ax.keepEndPill(notice, 5_000L)
        return true
    }

    override fun close() {
        badgeTracking?.cancel()
        hideMicOrb()
        targetChanged(false)
        if (layer.parent != null) wm.removeViewImmediate(layer)
    }
}
