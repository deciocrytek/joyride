package inc.`fun`.joyride.skydive

import android.content.Context
import android.graphics.*
import android.view.Gravity
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import inc.`fun`.joyride.R
import kotlin.math.roundToInt

/** Non-interactive snapshot indicator with a fixed white and mint palette. */
internal class SharingBadge(context: Context) : View(context) {
    private val joy = context.getDrawable(R.drawable.notification_cursor)!!.apply {
        setBounds(6, 4, 20, 18)
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glass = LinearGradient(0f, 0f, 0f, 21f,
        intArrayOf(0x61ccefff, 0x333d6fb0, 0x801a355e.toInt()), floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP)

    init {
        // Keep the artwork out of automatic dark-mode recoloring as the overlay changes.
        isForceDarkAllowed = false
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        contentDescription = context.getString(R.string.sharing_badge)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestApplyInsets()
    }

    override fun onDraw(canvas: Canvas) {
        val save = canvas.save()
        canvas.scale(width / 38f, height / 21f)
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        paint.shader = glass
        canvas.drawRoundRect(1f, .8f, 37f, 20.2f, 9.7f, 9.7f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.3f
        paint.color = 0xfff3f8ff.toInt()
        canvas.drawRoundRect(1f, .8f, 37f, 20.2f, 9.7f, 9.7f, paint)
        joy.draw(canvas)
        paint.style = Paint.Style.FILL
        paint.color = 0xff52fcdb.toInt()
        canvas.drawCircle(27.8f, 10.5f, 4f, paint)
        paint.color = 0xffb5fded.toInt()
        canvas.drawCircle(27.8f, 10.5f, 2.4f, paint)
        canvas.restoreToCount(save)
    }

    // The overlay covers the whole display, including system bars. Refit it after rotation.
    fun placement(insets: WindowInsets, screenWidth: Int, occupiedStart: Int?): FrameLayout.LayoutParams {
        fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
        val safe = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val corner = if (rtl) RoundedCorner.POSITION_TOP_RIGHT else RoundedCorner.POSITION_TOP_LEFT
        val edge = if (rtl) safe.right else safe.left
        val radius = insets.getRoundedCorner(corner)?.radius ?: 0
        return FrameLayout.LayoutParams(dp(38), dp(21), Gravity.TOP or Gravity.START).apply {
            // Distances are measured from the start edge, including in RTL.
            val gap = dp(6)
            var first = maxOf(dp(72), edge + dp(60), radius + gap, (occupiedStart ?: 0) + gap)
            val limit = screenWidth / 2 - gap
            val notch = insets.displayCutout?.boundingRectTop
            if (notch != null && !notch.isEmpty) {
                val start = if (rtl) screenWidth - notch.right else notch.left
                val end = if (rtl) screenWidth - notch.left else notch.right
                if (first + width + gap > start && first < end + gap) first = end + gap
            }
            if (occupiedStart != null && limit - first >= width) {
                marginStart = first
                topMargin = maxOf(dp(2), (safe.top - height) / 2)
            } else {
                // Keep the indicator visible even if System UI hides its icon bounds.
                marginStart = maxOf(edge, radius) + gap
                topMargin = safe.top + gap
            }
        }
    }
}
