package inc.`fun`.joyride

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import inc.`fun`.joyride.skydive.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.webrtc.CapturerObserver
import org.webrtc.VideoFrame

class TaskBenchmarkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun launch() = ActivityScenario.launch<BenchmarkActivity>(
        Intent(context, BenchmarkActivity::class.java).setAction(BenchmarkActivity.TASK_SPEED))

    // Use the embedded command protocol with synthetic replies. Never connect to an account.
    @Test fun taskClicksThroughLocalBridge() = runBlocking {
        launch().use { scenario ->
            val challenge = TaskChallenge(listOf(1, 2, 0), requested = 9, code = "4627")
            lateinit var board: TaskBoard
            scenario.onActivity { activity ->
                val page = activity.findViewById<ViewGroup>(android.R.id.content)
                val labels = arrayListOf<android.view.View>()
                page.findViewsWithText(labels, "Share screen and run both", android.view.View.FIND_VIEWS_WITH_TEXT)
                assertEquals(1, labels.size)
                assertTrue(labels.first() is TextView)
                board = TaskBoard(activity)
                activity.setContentView(board)
                board.display(TaskScreen(challenge))
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            withTimeout(10000) {
                val ready = CompletableDeferred<Unit>()
                val messages = Channel<String>(8)
                val trial = TaskTrial(15000, challenge, SystemClock::elapsedRealtime,
                    { true }, board::controlAt, board::display)
                val calls = SkydiveCalls(context, { messages.trySend(it) }, { ready.complete(Unit) },
                    { messages.close(AssertionError("Protocol stopped")) }, trial::dispatch)
                try {
                    calls.post("start", JSONObject().put("id","demo").put("task", TaskTrial.INSTRUCTION))
                    calls.post("event", """{"type":"session.created","session":{"id":"demo"}}""")
                    val request = JSONObject(messages.receive())
                    assertEquals(TaskTrial.INSTRUCTION, request.getString("text"))
                    calls.post("event", JSONObject().put("type", "input.accepted").put("delivery","inference_transport")
                        .put("client_event_id",request.getString("event_id")).toString())
                    ready.await()
                    var batch = 0
                    suspend fun send(vararg commands: String) {
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                        val stamp = 4000000000000L + batch
                        val epoch = trial.generation
                        scenario.onActivity { assertTrue(trial.frame(epoch, stamp, 540, 1200)) }
                        calls.post("frame", JSONObject().put("frame_id", stamp).put("input_video_capture_ntp_ms", stamp)
                            .put("width",540).put("height",1200).put("input_window",epoch))
                        val updates = commands.mapIndexed { i, command ->
                            """{"op":"ready","command_id":"b$batch-$i","input_video_capture_ntp_ms":$stamp,"command":$command}"""
                        }.joinToString(",")
                        calls.post("event", """{"type":"computer.commands","batch_seq":$batch,"updates":[$updates]}""")
                        for (i in commands.indices) {
                            val reply = JSONObject(messages.receive()).getJSONArray("results").getJSONObject(0)
                            assertEquals("b$batch-$i", reply.getString("command_id"))
                            assertEquals("succeeded", reply.getString("status"))
                        }
                        batch++
                    }
                    fun move(x: Int, y: Int) = """{"type":"computer.move","x":{"absolute":$x},"y":{"absolute":$y}}"""
                    val click = """{"type":"computer.click","button":"left"}"""
                    for (tile in challenge.targets) send(move(135 + tile % 2 * 270, 300 + tile / 2 * 600), click)
                    send(move(270, 900), """{"type":"computer.scroll","dx":0,"dy":-600}""")
                    send(move(270, 1100), click)
                    send(move(270, 550), click)
                    send("""{"type":"computer.text","text":"4627"}""")
                    send(move(270, 915), click)
                    val result = trial.await()
                    assertEquals(3, result.hits)
                    assertEquals(1, result.scrolls)
                    assertEquals(0, result.misses)
                    assertNotNull(result.completionMs)
                } finally { calls.close() }
            }
        }
    }

    // Explicitly opt in only on a dedicated test device with the debug service enabled.
    @Test fun measureSnapshotCadence() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("measureSnapshots") == "true")
        launch().use { scenario ->
            val access = withTimeout(10000) {
                withContext(Dispatchers.Main) {
                    while (SkydiveWindows.instance == null) delay(100)
                    checkNotNull(SkydiveWindows.instance)
                }
            }
            lateinit var size: Pair<Int,Int>
            scenario.onActivity {
                val bounds = it.windowManager.maximumWindowMetrics.bounds
                size = SkydiveVideo.captureSize(bounds.width(), bounds.height())
            }
            SkydivePeer.initialize(context)
            val times = mutableListOf<Long>()
            val done = CompletableDeferred<Unit>()
            val sink = object : CapturerObserver {
                override fun onCapturerStarted(success: Boolean) {}
                override fun onCapturerStopped() {}
                override fun onFrameCaptured(frame: VideoFrame) {
                    times.add(SystemClock.elapsedRealtime())
                    if (times.size == 18) done.complete(Unit)
                }
            }
            val stream = launch(Dispatchers.Default) {
                ScreenSnapshots(access, { 1L }) { access.rootInActiveWindow?.packageName == context.packageName }.stream(sink) { size }
            }
            try { withTimeout(20000) { done.await() } } finally { stream.cancelAndJoin() }
            val fps = (times.size - 2) * 1000.0 / (times.last() - times[1])
            Log.i("JoyrideTest", "Snapshot FPS $fps")
            assertTrue(fps > 0)
        }
    }
}
