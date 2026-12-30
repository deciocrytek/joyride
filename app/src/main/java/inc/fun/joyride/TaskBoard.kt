package inc.`fun`.joyride

import android.content.Context
import android.graphics.*
import android.view.View
import android.view.WindowManager
import inc.`fun`.joyride.art.dp

/** Render and hit-test the same local controls. No system keyboard or clipboard. */
internal class TaskBoard(context: Context) : View(context) {
    private val areas = mutableMapOf<TaskControl, RectF>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val mint = 0xff76e3be.toInt()
    private val panel = 0xff252526.toInt()
    private val muted = 0xffb5b5bd.toInt()
    private val pad = context.dp(5).toFloat()
    private var screen: TaskScreen? = null

    fun display(value: TaskScreen?) {
        screen = value
        areas.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val state = screen ?: return
        areas.clear()
        val w = width.toFloat()
        val h = height.toFloat()
        fun label(text: String, y: Float, size: Int, color: Int = Color.WHITE, x: Float = w / 2,
                  maxWidth: Float = w * .92f, bold: Boolean = true) {
            paint.color = color
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textSize = minOf(context.dp(size).toFloat(), h * size / 310f)
            val measured = paint.measureText(text)
            if (measured > maxWidth) paint.textSize *= maxWidth / measured
            canvas.drawText(text, x, y - (paint.ascent() + paint.descent()) / 2, paint)
        }
        fun box(control: TaskControl, left: Float, top: Float, right: Float, bottom: Float,
                fill: Int = panel): RectF {
            val rect = RectF(left + pad, top + pad, right - pad, bottom - pad)
            areas[control] = rect
            val radius = minOf(context.dp(18).toFloat(), rect.height() / 3)
            paint.color = fill
            canvas.drawRoundRect(rect, radius, radius, paint)
            return rect
        }
        when (state.stage) {
            TaskStage.TARGETS -> for (index in 0..3) {
                val x = index % 2 * w / 2
                val y = index / 2 * h / 2
                val active = index == state.challenge.targets[state.hits]
                val rect = box(TaskControl.Choice(index), x, y, x + w / 2, y + h / 2,
                    if (active) mint else panel)
                if (active) label("GO", rect.centerY(), 36, Color.BLACK, rect.centerX(), rect.width() * .8f)
            }
            TaskStage.LIST -> {
                val items = state.challenge.items
                label("Find ${items[state.challenge.requested]}", h * .08f, 26)
                label("Scroll to find the tree, then select it", h * .16f, 15, muted, bold = false)
                val top = h * .22f
                val rowHeight = (h - top) / TaskScreen.ROWS
                for (row in 0 until TaskScreen.ROWS) {
                    val index = row + state.offset
                    val y = top + row * rowHeight
                    val rect = box(TaskControl.Choice(index), 0f, y, w - pad * 2, y + rowHeight)
                    label(items[index], rect.centerY(), 20, x = rect.centerX())
                }
                val unit = (h - top) / items.size
                paint.color = mint
                canvas.drawRoundRect(w - pad, top + state.offset * unit, w,
                    top + (state.offset + TaskScreen.ROWS) * unit, pad, pad, paint)
            }
            TaskStage.FORM -> {
                label("Type these four digits", h * .10f, 21)
                label(state.challenge.code, h * .24f, 40, mint)
                val field = box(TaskControl.Field, 0f, h * .36f, w, h * .56f)
                if (state.focused) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = context.dp(2).toFloat()
                    paint.color = mint
                    val radius = minOf(context.dp(18).toFloat(), field.height() / 3)
                    canvas.drawRoundRect(field, radius, radius, paint)
                    paint.style = Paint.Style.FILL
                }
                label(state.entry.ifEmpty { if (state.focused) "│" else "Click to type" },
                    field.centerY(), if (state.entry.isEmpty()) 18 else 28,
                    if (state.selected) mint else if (state.focused) Color.WHITE else muted)
                if (state.incorrect) label("Incorrect. Type the digits again.", h * .62f, 16, 0xffffbb89.toInt())
                val submit = box(TaskControl.Submit, 0f, h * .68f, w, h * .84f, mint)
                label("Submit", submit.centerY(), 19, Color.BLACK)
                val clear = box(TaskControl.Clear, 0f, h * .84f, w, h)
                label("Clear", clear.centerY(), 18)
            }
        }
    }

    fun controlAt(x: Int, y: Int, frameWidth: Int, frameHeight: Int): TaskControl? {
        val bounds = context.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
        val position = IntArray(2)
        getLocationOnScreen(position)
        val localX = x.toFloat() * bounds.width() / frameWidth - position[0]
        val localY = y.toFloat() * bounds.height() / frameHeight - position[1]
        areas.entries.firstOrNull { it.value.contains(localX, localY) }?.let { return it.key }
        // A wheel event or swipe can start in the gap between cards.
        return if (screen?.stage == TaskStage.LIST && localX >= 0 && localX < width &&
            localY >= height * .22f && localY < height) TaskControl.ListSurface else null
    }
}
