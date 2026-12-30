package inc.`fun`.joyride

import inc.`fun`.joyride.skydive.PeerHost
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/** Generate once per pair. Only the screen reveals the requested item and digits. */
internal data class TaskChallenge(
    val targets: List<Int> = (0..3).shuffled().take(3),
    val items: List<String> = listOf("Aspen", "Birch", "Cedar", "Elm", "Fir", "Hazel",
        "Juniper", "Maple", "Oak", "Pine", "Spruce", "Willow").shuffled(),
    val requested: Int = (8..11).random(),
    val code: String = (1000..9999).random().toString()
)

internal enum class TaskStage { TARGETS, LIST, FORM }
internal data class TaskScreen(
    val challenge: TaskChallenge, val hits: Int = 0, val offset: Int = 0,
    val form: Boolean = false, val focused: Boolean = false, val entry: String = "",
    val selected: Boolean = false, val incorrect: Boolean = false
) {
    companion object { const val ROWS = 5 }
    val stage get() = when {
        form -> TaskStage.FORM
        hits == challenge.targets.size -> TaskStage.LIST
        else -> TaskStage.TARGETS
    }
}

internal sealed interface TaskControl {
    data class Choice(val index: Int) : TaskControl
    object ListSurface : TaskControl
    object Field : TaskControl
    object Clear : TaskControl
    object Submit : TaskControl
}

internal data class TaskResult(
    val setupMs: Long?, val firstHitMs: Long?, val completionMs: Long?,
    val hits: Int, val misses: Int, val error: String?, val timedOut: Boolean = false,
    val targetsMs: Long? = null, val listMs: Long? = null, val scrolls: Int = 0
)

/** Only the board consumes commands. No accessibility gestures or system actions are dispatched. */
internal class TaskTrial(
    override val handshake: Int,
    private val challenge: TaskChallenge,
    private val now: () -> Long,
    private val visible: () -> Boolean,
    private val controlAt: (Int, Int, Int, Int) -> TaskControl?,
    private val show: (TaskScreen) -> Unit
) : PeerHost {
    companion object {
        const val INSTRUCTION = "Complete the test inside the board only. Click the green GO tile three times, " +
            "waiting for it to move after each click. Then scroll down inside the list and click the tree " +
            "named in its heading. On the next screen click the empty field, type the four digits shown " +
            "above it, then click Submit. If incorrect, clear and retry. Never click Stop test or leave the board."
    }

    private val started = now()
    private var screen = TaskScreen(challenge)
    private var firstFrame: Long? = null
    private var firstHit: Long? = null
    private var targetsMs: Long? = null
    private var listMs: Long? = null
    private var scrolls = 0
    private var misses = 0
    private var width = 0
    private var height = 0
    private var swipeStart: Int? = null
    private val ready = CompletableDeferred<Unit>()
    private val finished = CompletableDeferred<TaskResult>()
    @Volatile override var generation = 1L
        private set

    override fun canCapture(epoch: Long) = epoch >= 0 && epoch == generation && visible()

    override fun frame(epoch: Long, stamp: Long, width: Int, height: Int): Boolean {
        if (!canCapture(epoch) || width <= 0 || height <= 0) return false
        this.width = width
        this.height = height
        if (firstFrame == null) {
            firstFrame = now()
            ready.complete(Unit)
        }
        return true
    }

    private fun update(next: TaskScreen): Boolean {
        if (next != screen) {
            screen = next
            generation++
            width = 0 // Require a picture of the new state before the next action.
            show(next)
        }
        return true
    }

    override fun dispatch(method: String, p: JSONObject, done: (Boolean) -> Unit) {
        val start = firstFrame ?: return done(false)
        if (!canCapture(p.optLong("input_window", -1)) || width == 0) return done(false)
        val elapsed = now() - start
        if (elapsed >= 60_000) {
            finish("Timed out", timedOut = true)
            return done(false)
        }
        done(when (method) {
            "skydive_cursor", "skydive_label" -> true
            "click" -> click(p, elapsed)
            "drag" -> scroll(p)
            "type_text" -> type(p.optString("text"))
            "press_key" -> key(p.optString("key"))
            else -> false
        })
    }

    private fun click(p: JSONObject, elapsed: Long): Boolean {
        if (p.optString("mouse_button") != "left") return false
        val x = p.optInt("x", -1)
        val y = p.optInt("y", -1)
        if (x !in 0 until width || y !in 0 until height) return false
        val control = controlAt(x, y, width, height)
        when (screen.stage) {
            TaskStage.TARGETS -> if (control == TaskControl.Choice(challenge.targets[screen.hits])) {
                if (screen.hits == 0) firstHit = elapsed
                if (screen.hits + 1 == challenge.targets.size) targetsMs = elapsed
                return update(screen.copy(hits = screen.hits + 1))
            }
            TaskStage.LIST -> if (control == TaskControl.Choice(challenge.requested) &&
                challenge.requested in screen.offset until screen.offset + TaskScreen.ROWS) {
                listMs = elapsed - checkNotNull(targetsMs)
                return update(screen.copy(form = true))
            }
            TaskStage.FORM -> when (control) {
                TaskControl.Field -> return update(screen.copy(focused = true, selected = false))
                TaskControl.Clear -> return edit("")
                TaskControl.Submit -> {
                    if (screen.entry == challenge.code) {
                        finish(null, elapsed)
                        return true
                    }
                    misses++
                    return update(screen.copy(incorrect = true, focused = true, selected = true))
                }
                else -> Unit
            }
        }
        misses++
        return true
    }

    // The foreground bridge maps wheel events to a single drag. A pointer swipe
    // arrives as down/move/up instead. Both scroll only the simulated list.
    private fun scroll(p: JSONObject): Boolean {
        if (screen.stage != TaskStage.LIST) return false
        val phase = p.optString("phase")
        if (phase == "cancel") {
            swipeStart = null
            return true
        }
        val x = p.optInt("x", p.optInt("from_x", -1))
        val y = p.optInt("y", p.optInt("from_y", -1))
        if (x !in 0 until width || y !in 0 until height) return false
        val delta = when (phase) {
            "", "down" -> {
                val origin = controlAt(x, y, width, height)
                if (origin !is TaskControl.Choice && origin != TaskControl.ListSurface) return false
                if (phase == "down") {
                    swipeStart = y
                    return true
                }
                val end = p.optInt("to_y", -1)
                if (end !in 0 until height) return false
                y - end
            }
            "move" -> return swipeStart != null
            "up" -> {
                val origin = swipeStart ?: return false
                swipeStart = null
                origin - y
            }
            else -> return false
        }
        if (delta == 0) return false
        val rows = (abs(delta) * 10.0 / height).roundToInt().coerceIn(1, TaskScreen.ROWS)
        val offset = screen.offset + if (delta > 0) rows else -rows
        scrolls++
        return update(screen.copy(offset = offset.coerceIn(0, challenge.items.size - TaskScreen.ROWS)))
    }

    private fun edit(value: String) = update(screen.copy(entry = value, selected = false,
        focused = true, incorrect = false))

    private fun type(text: String): Boolean {
        if (!screen.focused || text.isEmpty() || text.any { it !in '0'..'9' }) return false
        val value = if (screen.selected) text else screen.entry + text
        return value.length <= 4 && edit(value)
    }

    private fun key(key: String): Boolean {
        if (!screen.focused) return false
        return when (key) {
            "ctrl+a" -> update(screen.copy(selected = true))
            "BackSpace", "Delete" -> edit(if (screen.selected) "" else screen.entry.dropLast(1))
            else -> key.length == 1 && type(key)
        }
    }

    override fun peerEnded(reason: String?, accessDenied: Boolean) =
        finish(reason ?: "Session ended before completion")

    private fun finish(reason: String?, elapsed: Long? = null, timedOut: Boolean = false) {
        generation = -1
        finished.complete(TaskResult(firstFrame?.minus(started), firstHit, elapsed, screen.hits, misses,
            reason, timedOut, targetsMs, listMs, scrolls))
        ready.complete(Unit)
    }

    suspend fun await(): TaskResult {
        if (withTimeoutOrNull(handshake + 5000L) { ready.await() } == null) finish("No first frame")
        val result = withTimeoutOrNull(60_000) { finished.await() }
        if (result != null) return result
        finish("Timed out", timedOut = true)
        return finished.await()
    }

    fun stop() { generation = -1 }
}

internal fun taskReport(live: TaskResult, snapshots: TaskResult?): String {
    fun seconds(ms: Long?) = if (ms == null) "—" else "%.2f s".format(ms / 1000.0)
    fun details(mode: String, result: TaskResult?): String {
        if (result == null) return "$mode  ·  Skipped"
        val outcome = result.error ?: seconds(result.completionMs)
        val formMs = if (result.completionMs != null && result.targetsMs != null && result.listMs != null)
            result.completionMs - result.targetsMs - result.listMs else null
        return "$mode  ·  $outcome\n" +
            "Targets (${result.hits}/3)  ·  ${seconds(result.targetsMs)}\n" +
            "Scroll and find  ·  ${seconds(result.listMs)}\n" +
            "Type and submit  ·  ${seconds(formMs)}\n" +
            "${result.scrolls} scrolls  ·  ${result.misses} misses\n" +
            "First hit ${seconds(result.firstHitMs)}  ·  Setup ${seconds(result.setupMs)}"
    }
    val a = live.completionMs
    val b = snapshots?.completionMs
    val verdict = when {
        a == null || b == null -> "No speed comparison. Both attempts must finish."
        abs(a - b) < 10 -> "Both finished within 0.01 s."
        a > b -> "Snapshots finished ${seconds(a - b)} sooner."
        else -> "Live sharing finished ${seconds(b - a)} sooner."
    }
    return listOf(verdict, details("Live sharing", live), details("Snapshots", snapshots)).joinToString("\n\n")
}
