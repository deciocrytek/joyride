package inc.`fun`.joyride.skydive

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import inc.`fun`.joyride.R
import kotlin.math.*

/**
 * Option 1: Frosted Floating Orb for instant mute toggle, Push-to-Talk, and Push-to-Mute.
 * Drawn with pure vector Canvas geometry so it matches Joyride's frosted glass aesthetic.
 */
internal class FloatingMicOrb(
    context: Context,
    private val onMuteChanged: (Boolean) -> Unit,
    private val onStateVisual: (PushToTalkController.Mode) -> Unit,
    private val onDragStart: () -> Unit,
    private val onDragMove: (dx: Float, dy: Float) -> Unit,
    private val onDragEnd: () -> Unit
) : View(context) {
    private val d = resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    // Generous drag slop prevents natural thumb-pad roll from hijacking Push-to-Talk.
    private val dragSlop = maxOf((20 * d).roundToInt(), ViewConfiguration.get(context).scaledTouchSlop * 2)

    internal val controller = PushToTalkController(
        onModeChanged = { next ->
            updateVisuals(next)
            onStateVisual(next)
        },
        onMuteChanged = onMuteChanged
    )

    @Volatile var isTouched = false
        private set

    private var downRawX = 0f
    private var downRawY = 0f
    private var dragAnchorX = 0f
    private var dragAnchorY = 0f
    private var eqPhase = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val holdRunnable = Runnable {
        if (controller.onHoldElapsed()) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private val eqAnimator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
        duration = 900L
        repeatCount = ValueAnimator.INFINITE
        interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener {
            eqPhase = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        isForceDarkAllowed = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        contentDescription = context.getString(R.string.ptt_orb_unmuted)
    }

    fun setExternalMute(muted: Boolean) {
        controller.setExternalMute(muted)
    }

    private fun updateVisuals(mode: PushToTalkController.Mode) {
        contentDescription = context.getString(
            when (mode) {
                PushToTalkController.Mode.UNMUTED -> R.string.ptt_orb_unmuted
                PushToTalkController.Mode.MUTED -> R.string.ptt_orb_muted
                PushToTalkController.Mode.HOLD_TALK -> R.string.ptt_tag_talk
                PushToTalkController.Mode.HOLD_MUTE -> R.string.ptt_tag_mute
            }
        )
        val targetScale = when (mode) {
            PushToTalkController.Mode.HOLD_TALK -> 1.09f
            PushToTalkController.Mode.HOLD_MUTE -> 0.94f
            else -> 1f
        }
        val targetAlpha = if (mode == PushToTalkController.Mode.MUTED) 0.78f else 1f
        animate().cancel()
        if (ValueAnimator.areAnimatorsEnabled()) {
            animate().scaleX(targetScale).scaleY(targetScale).alpha(targetAlpha)
                .setDuration(140L).setInterpolator(DecelerateInterpolator()).start()
        } else {
            scaleX = targetScale
            scaleY = targetScale
            alpha = targetAlpha
        }
        if (mode == PushToTalkController.Mode.HOLD_TALK && ValueAnimator.areAnimatorsEnabled()) {
            if (!eqAnimator.isStarted) eqAnimator.start()
        } else {
            eqAnimator.cancel()
        }
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isTouched = true
                downRawX = event.rawX
                downRawY = event.rawY
                controller.onDown()
                main.removeCallbacks(holdRunnable)
                main.postDelayed(holdRunnable, PushToTalkController.HOLD_THRESHOLD_MS)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!controller.dragging && !controller.mode.isHold && hypot(dx.toDouble(), dy.toDouble()) > dragSlop) {
                    main.removeCallbacks(holdRunnable)
                    if (controller.onDragStart()) {
                        dragAnchorX = event.rawX
                        dragAnchorY = event.rawY
                        onDragStart()
                    }
                }
                if (controller.dragging) {
                    onDragMove(event.rawX - dragAnchorX, event.rawY - dragAnchorY)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                isTouched = false
                main.removeCallbacks(holdRunnable)
                val wasDragging = controller.dragging
                controller.onUp()
                if (wasDragging) onDragEnd()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isTouched = false
                main.removeCallbacks(holdRunnable)
                val wasDragging = controller.dragging
                controller.onCancel()
                if (wasDragging) onDragEnd()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        isTouched = false
        main.removeCallbacks(holdRunnable)
        eqAnimator.cancel()
        animate().cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = 25f * d
        val mode = controller.mode

        // 1. Soft outer halo / glow
        paint.shader = null
        paint.style = Paint.Style.FILL
        when (mode) {
            PushToTalkController.Mode.UNMUTED -> {
                paint.color = 0x2952fcdb
                canvas.drawCircle(cx, cy, r + 4f * d, paint)
            }
            PushToTalkController.Mode.HOLD_TALK -> {
                paint.color = 0x3d52fcdb
                canvas.drawCircle(cx, cy, r + 6.5f * d, paint)
            }
            PushToTalkController.Mode.HOLD_MUTE -> {
                paint.color = 0x33fb923c
                canvas.drawCircle(cx, cy, r + 5.5f * d, paint)
            }
            PushToTalkController.Mode.MUTED -> {
                paint.color = 0x33000000
                canvas.drawCircle(cx, cy + 1.5f * d, r + 1.5f * d, paint)
            }
        }

        // 2. Drop shadow underneath the orb
        paint.color = 0x55000000
        canvas.drawCircle(cx, cy + 2f * d, r, paint)

        // 3. Frosted glass radial fill
        val (innerColor, outerColor) = when (mode) {
            PushToTalkController.Mode.UNMUTED -> 0x9978d2ff.toInt() to 0xe0143460.toInt()
            PushToTalkController.Mode.MUTED -> 0xc4202634.toInt() to 0xd6141822.toInt()
            PushToTalkController.Mode.HOLD_TALK -> 0xb352fcdb.toInt() to 0xf00e4a52.toInt()
            PushToTalkController.Mode.HOLD_MUTE -> 0x8cfb923c.toInt() to 0xf03e1c10.toInt()
        }
        paint.shader = RadialGradient(
            cx - r * 0.35f, cy - r * 0.4f, r * 1.6f,
            innerColor, outerColor, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null

        // 4. Crisp outer rim stroke
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = when (mode) {
            PushToTalkController.Mode.HOLD_TALK, PushToTalkController.Mode.HOLD_MUTE -> 2f * d
            PushToTalkController.Mode.UNMUTED -> 1.6f * d
            PushToTalkController.Mode.MUTED -> 1.4f * d
        }
        paint.color = when (mode) {
            PushToTalkController.Mode.UNMUTED -> 0xd952fcdb.toInt()
            PushToTalkController.Mode.MUTED -> 0x47ffffff
            PushToTalkController.Mode.HOLD_TALK -> 0xff52fcdb.toInt()
            PushToTalkController.Mode.HOLD_MUTE -> 0xfffb923c.toInt()
        }
        canvas.drawCircle(cx, cy, r, paint)

        // 5. Center artwork: animated equalizer bars for Push-to-Talk, mic vector otherwise
        if (mode == PushToTalkController.Mode.HOLD_TALK) {
            drawEqualizer(canvas, cx, cy)
        } else {
            val iconColor = when (mode) {
                PushToTalkController.Mode.UNMUTED -> Color.WHITE
                PushToTalkController.Mode.MUTED -> 0xa6ffffff.toInt()
                PushToTalkController.Mode.HOLD_MUTE -> 0xfffdba74.toInt()
                PushToTalkController.Mode.HOLD_TALK -> Color.WHITE
            }
            drawMicIcon(canvas, cx, cy, iconColor, muted = mode.isMuted)
        }
    }

    private fun drawEqualizer(canvas: Canvas, cx: Float, cy: Float) {
        fillPaint.color = 0xff52fcdb.toInt()
        val barW = 2.6f * d
        val gap = 3.2f * d
        val totalW = barW * 4 + gap * 3
        val startX = cx - totalW / 2f
        val bases = floatArrayOf(0.48f, 0.92f, 0.68f, 0.85f)
        val offsets = floatArrayOf(0f, 1.1f, 2.2f, 3.3f)
        val maxH = 16f * d
        for (i in 0..3) {
            val wave = 0.55f + 0.45f * sin(eqPhase + offsets[i])
            val h = maxOf(4f * d, maxH * bases[i] * wave)
            val left = startX + i * (barW + gap)
            canvas.drawRoundRect(left, cy - h / 2f, left + barW, cy + h / 2f, barW / 2f, barW / 2f, fillPaint)
        }
    }

    private fun drawMicIcon(canvas: Canvas, cx: Float, cy: Float, color: Int, muted: Boolean) {
        iconPaint.color = color
        iconPaint.strokeWidth = 1.9f * d
        val u = 1.0f * d

        // Capsule body
        val capW = 6.2f * u
        val capTop = cy - 9.2f * u
        val capBottom = cy + 0.8f * u
        canvas.drawRoundRect(cx - capW / 2f, capTop, cx + capW / 2f, capBottom, capW / 2f, capW / 2f, iconPaint)

        // U-shaped cradle
        val arcR = 6.4f * u
        val arcTop = cy - 5.2f * u
        canvas.drawArc(cx - arcR, arcTop, cx + arcR, arcTop + arcR * 2f, 0f, 180f, false, iconPaint)

        // Stem & base
        val stemTop = arcTop + arcR * 2f
        val stemBottom = stemTop + 3.6f * u
        canvas.drawLine(cx, stemTop, cx, stemBottom, iconPaint)
        canvas.drawLine(cx - 3.6f * u, stemBottom, cx + 3.6f * u, stemBottom, iconPaint)

        if (muted) {
            iconPaint.strokeWidth = 2.1f * d
            canvas.drawLine(cx - 8.2f * u, cy - 8.2f * u, cx + 8.2f * u, cy + 8.2f * u, iconPaint)
        }
    }

    companion object {
        const val WINDOW_SIZE_DP = 72
        const val EDGE_MARGIN_DP = 10
    }
}

/** Non-touchable floating pill tag rendered on SkydiveOverlays' layer when holding the orb. */
internal class FloatingMicTag(context: Context) : TextView(context) {
    private val d = resources.displayMetrics.density
    private val pill = GradientDrawable()

    init {
        isForceDarkAllowed = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        textSize = 11.5f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
        gravity = Gravity.CENTER
        setPadding((10 * d).roundToInt(), (4 * d).roundToInt(), (10 * d).roundToInt(), (4 * d).roundToInt())
        pill.cornerRadius = 999f
        background = pill
        visibility = GONE
    }

    fun show(mode: PushToTalkController.Mode) {
        when (mode) {
            PushToTalkController.Mode.HOLD_TALK -> {
                text = context.getString(R.string.ptt_tag_talk)
                setTextColor(0xff52fcdb.toInt())
                pill.setColor(0xeb10302a.toInt())
                pill.setStroke(maxOf(1, (1 * d).roundToInt()), 0x8c52fcdb.toInt())
                visibility = VISIBLE
            }
            PushToTalkController.Mode.HOLD_MUTE -> {
                text = context.getString(R.string.ptt_tag_mute)
                setTextColor(0xfffdba74.toInt())
                pill.setColor(0xeb3a1c0c.toInt())
                pill.setStroke(maxOf(1, (1 * d).roundToInt()), 0x8cfb923c.toInt())
                visibility = VISIBLE
            }
            else -> visibility = GONE
        }
    }
}
