package inc.`fun`.joyride

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/** Identical twelve-second loop in every phase, independent of refresh rate. */
internal class BenchmarkScene(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val colors = intArrayOf(0xff78dab7.toInt(), 0xff92baff.toInt(), 0xfff2af85.toInt(), 0xffc6a8fa.toInt())
    private val names = listOf("Lagoon", "Glacier", "Sunset", "Lavender")
    private var start = 0L

    fun restart() {
        start = SystemClock.elapsedRealtime()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (start == 0L) return
        val elapsed = (SystemClock.elapsedRealtime() - start) % 12000
        val scale = width / 360f
        canvas.scale(scale, scale)
        // Scroll four cards in six seconds, animate the charts for three more, then rest.
        val offset = minOf(elapsed, 6000) * 432f / 6000
        val phase = minOf(elapsed, 9000) * Math.PI / 1500
        canvas.translate(0f, -(offset % 108))
        for (row in 0..(height / scale / 108).toInt() + 1) {
            val i = (row + (offset / 108).toInt()) % names.size
            paint.color = 0xff19191c.toInt()
            canvas.drawRoundRect(0f, 14f, 360f, 110f, 18f, 18f, paint)
            paint.color = colors[i]
            canvas.drawCircle(24f, 42f, 6f, paint)
            paint.textSize = 16f
            paint.color = -1
            canvas.drawText(names[i], 40f, 48f, paint)
            paint.color = 0xff9696a1.toInt()
            paint.textSize = 13f
            canvas.drawText("Local sample", 18f, 84f, paint)
            paint.color = colors[i]
            for (j in 0..25) {
                val x = 139f + j * 8
                val y = (61 + 15 * cos(phase + j * .33 + i) + 11 * sin(j * .64 - phase)).toFloat()
                canvas.drawRoundRect(x, y, x + 5, 91f, 3f, 3f, paint)
            }
            canvas.translate(0f, 108f)
        }
        if (elapsed < 9000) postInvalidateOnAnimation() else postInvalidateDelayed(12000 - elapsed)
    }
}
