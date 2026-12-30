package inc.`fun`.joyride

import inc.`fun`.joyride.skydive.SnapshotCadence
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TaskTrialTest {
    @Test fun snapshotPacingAccountsForWorkAndRecoversAfterThrottling() {
        val cadence = SnapshotCadence()
        cadence.started = 1000L
        assertEquals(305L, cadence.waitMs(1040))
        assertEquals(50L, cadence.waitMs(1500))
        cadence.throttled()
        assertEquals(545L, cadence.waitMs(1000))
        repeat(20) { cadence.throttled() }
        assertEquals(1200L, cadence.waitMs(1000))
        repeat(60) { cadence.success() }
        assertEquals(345L, cadence.waitMs(1000))
    }

    private var time = 100L
    private var visible = true
    private val challenge = TaskChallenge(listOf(1, 3, 2), requested = 9, code = "4627")
    private var screen = TaskScreen(challenge)
    private val trial = TaskTrial(15000, challenge, { time }, { visible },
        { x, _, _, _ -> when (x) {
            99 -> TaskControl.ListSurface
            100 -> TaskControl.Field
            101 -> TaskControl.Submit
            102 -> TaskControl.Clear
            else -> TaskControl.Choice(x)
        } }, { screen = it })
    private fun frame() = trial.frame(trial.generation, time, 540, 1200)
    private fun action(x: Int, epoch: Long = trial.generation, method: String = "click",
                       value: String = "", end: Int = -1, phase: String = ""): Boolean {
        var accepted: Boolean? = null
        trial.dispatch(method, JSONObject().put("input_window", epoch).put("x", x).put("y", 650)
            .put("text", value).put("key", value).put("mouse_button", "left")
            .put("to_y", end).put("phase", phase)) { accepted = it }
        return checkNotNull(accepted)
    }

    private fun select(x: Int) {
        assertTrue(frame())
        assertTrue(action(x))
    }

    private fun openForm() {
        challenge.targets.forEach(::select)
        assertTrue(frame())
        assertTrue(action(1, method = "drag", end = 50))
        select(9)
        assertEquals(TaskStage.FORM, screen.stage)
    }

    @Test fun requiresAllThreeStagesAndMeasuresThemSeparately() = runBlocking {
        assertFalse(action(1))
        time = 1600
        assertTrue(frame())
        assertFalse(action(1, method = "press_key", value = "1"))
        assertFalse(action(1, method = "type_text", value = "4627"))
        assertFalse(action(1, method = "drag", end = 50))
        assertFalse(action(-1))
        assertTrue(action(0))
        time = 2000
        assertTrue(action(1))
        assertFalse(action(3))
        assertFalse(trial.frame(1, 2010, 540, 1200))
        assertTrue(frame())
        assertFalse(action(3, epoch = 1))
        time = 2400
        assertTrue(action(3))
        time = 3000
        select(2)
        assertEquals(TaskStage.LIST, screen.stage)
        select(9) // Hidden row cannot be chosen.
        assertEquals(TaskStage.LIST, screen.stage)
        assertTrue(action(1, method = "drag", end = 50))
        assertEquals(5, screen.offset)
        assertFalse(action(9))
        time = 4000
        select(9)
        assertEquals(TaskStage.FORM, screen.stage)
        assertTrue(frame())
        assertFalse(action(1, method = "type_text", value = "4627"))
        select(100)
        assertTrue(frame())
        assertFalse(action(1, method = "type_text", value = "12345"))
        assertFalse(action(1, method = "type_text", value = "abcd"))
        assertTrue(action(1, method = "type_text", value = "0000"))
        select(101)
        assertTrue(screen.incorrect)
        assertTrue(frame())
        assertTrue(action(1, method = "type_text", value = "4627"))
        assertFalse(action(101))
        time = 5500
        select(101)
        assertFalse(frame())
        assertFalse(action(101))
        val result = trial.await()
        assertEquals(TaskResult(1500, 400, 3900, 3, 3, null, false, 1400, 1000, 1), result)
        assertTrue(taskReport(result, result).contains("Type and submit  ·  " + "%.2f s".format(1.5)))
    }

    @Test fun editsOnlyTheFocusedTestField() = runBlocking {
        openForm()
        select(100)
        fun key(value: String) {
            assertTrue(frame())
            assertTrue(action(0, method = "press_key", value = value))
        }
        key("7")
        key("BackSpace")
        assertEquals("", screen.entry)
        key("2")
        key("ctrl+a")
        key("5")
        assertEquals("5", screen.entry)
        assertTrue(frame())
        assertFalse(action(0, method = "press_key", value = "ctrl+v"))
        select(102)
        assertEquals("", screen.entry)
        "4627".forEach { key(it.toString()) }
        assertEquals("4627", screen.entry)
        select(101)
        assertNotNull(trial.await().completionMs)
    }

    @Test fun canScrollBackUpAndCancelASwipe() {
        challenge.targets.forEach(::select)
        assertTrue(frame())
        assertTrue(action(1, method = "drag", phase = "down"))
        assertTrue(action(1, method = "drag", phase = "cancel"))
        assertFalse(action(1, method = "drag", phase = "up"))
        assertTrue(action(1, method = "drag", end = 50))
        assertTrue(frame())
        assertTrue(action(99, method = "drag", end = 1130))
        assertEquals(1, screen.offset)
    }

    @Test fun interruptedTaskNeverWinsComparison() = runBlocking {
        assertTrue(frame())
        assertTrue(action(1))
        visible = false
        assertFalse(frame())
        assertFalse(action(3))
        trial.peerEnded(null, false)
        val result = trial.await()
        assertEquals(1, result.hits)
        assertNull(result.completionMs)
        assertTrue(taskReport(result, null).contains("No speed comparison"))
    }

    @Test fun timeoutRejectsLateClick() = runBlocking {
        assertTrue(frame())
        time += 60000
        assertFalse(action(1))
        assertEquals("Timed out", trial.await().error)
    }

    @Test fun comparesCompletedTimesOnly() {
        val a = TaskResult(100L, 500L, 2000L, 3, 0, null)
        val b = a.copy(setupMs = 9000L, completionMs = 1000L)
        assertTrue(taskReport(a, b).startsWith("Snapshots finished"))
        assertTrue(taskReport(b, a).startsWith("Live sharing finished"))
    }
}
