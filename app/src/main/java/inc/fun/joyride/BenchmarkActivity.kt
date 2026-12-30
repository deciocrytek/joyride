package inc.`fun`.joyride

import android.content.*
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.*
import android.os.Process
import android.provider.Settings
import android.view.*
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import inc.`fun`.joyride.art.dp
import inc.`fun`.joyride.art.pill
import inc.`fun`.joyride.skydive.*
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date
import org.json.JSONObject
import kotlin.math.abs

class BenchmarkActivity : ComponentActivity() {
    companion object { internal const val TASK_SPEED = "inc.fun.joyride.TASK_SPEED" }
    private val taskMode get() = intent.action == TASK_SPEED
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { getSharedPreferences("benchmarks", MODE_PRIVATE) }
    private val page by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
    private val scroll by lazy { ScrollView(this) }
    private val battery by lazy { getSystemService(BatteryManager::class.java)!! }
    private var runJob: Job? = null
    private var seconds = 0
    private var grant: Intent? = null
    private val backToHistory = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = home()
    }
    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK && it.data != null && (seconds > 0 || taskMode)) {
            grant = it.data
            startWhenReady()
        } else home("Sharing canceled. No results saved.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val inset = maxOf(dp(20), (windowManager.currentWindowMetrics.bounds.width() -
                safe.left - safe.right - dp(500)) / 2)
            view.setPadding(safe.left + inset, safe.top + dp(12), safe.right + inset, safe.bottom + dp(16))
            insets
        }
        scroll.addView(page, MATCH_PARENT, WRAP_CONTENT)
        setContentView(scroll)
        onBackPressedDispatcher.addCallback(this, backToHistory)
        home()
    }

    private fun clear() {
        backToHistory.isEnabled = false
        page.removeAllViews()
        scroll.scrollTo(0, 0)
    }

    private fun add(view: View, margin: Int = 12) {
        page.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(margin) })
    }

    private fun label(words: String, size: Int = 15, color: Int = 0xffb5b5bd.toInt()) =
        TextView(this).apply {
            text = words
            textSize = size.toFloat()
            setTextColor(color)
            setLineSpacing(dp(2).toFloat(), 1f)
            if (size >= 20) {
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                isAccessibilityHeading = true
            }
        }

    private val mint = 0xff76e3be.toInt()
    private fun home(message: String? = null, offerAccess: Boolean = false) {
        clear()
        if (taskMode) return taskHome(message, offerAccess)
        add(label("Benchmark", 28, -1))
        add(label("Compare live sharing, no capture and snapshots on the same scrolling screen. Each stage includes a brief warmup."))
        add(label("Joyride captures the entire screen, including notifications. Frames stay on this phone and are discarded after encoding. No microphone or ChatGPT session."))
        add(label("Unplug for battery readings. Brightness is held at 50% during the test. Stay here until it finishes.", 15, mint))
        if (message != null) add(label(message, 16, 0xffffbb89.toInt()))
        if (offerAccess) add(pill("Open Accessibility") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        add(pill("Quick test  ·  3 min") { request(60) }, 22)
        add(pill("Full test  ·  15 min", false) { request(300) })
        val history = BenchmarkResult.history(prefs.getString("history", "[]")!!)
        if (history.isNotEmpty()) {
            add(label("Recent results", 20, -1), 26)
            for (result in history) add(pill(description(result), false) { results(result) })
        }
        add(pill("Done", false) { finish() }, 22)
    }

    private fun description(result: BenchmarkResult) =
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(result.date)) +
            "  ·  ${result.seconds / 20} min  ·  v${result.version}"

    private fun request(duration: Int) {
        if (SkydiveForeground.active != null) return home("End your Joyride session first.")
        if (isInMultiWindowMode) return home("Open Joyride in full screen first.")
        if (SkydiveWindows.instance?.canTakeSnapshots != true) {
            val name = getString(R.string.controls_name)
            return home("Enable $name in Accessibility for the snapshot stage, then return here.", offerAccess = true)
        }
        if (taskMode && !ChatLogin(applicationContext).signedIn) return home("Sign in to ChatGPT first.")
        seconds = duration
        val manager = getSystemService(MediaProjectionManager::class.java)!!
        permission.launch(if (Build.VERSION.SDK_INT >= 34)
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        else manager.createScreenCaptureIntent())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) startWhenReady() else runJob?.cancel()
    }

    override fun onPause() {
        grant = null
        runJob?.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startWhenReady() {
        val token = grant ?: return
        if (!hasWindowFocus() || runJob != null) return
        grant = null
        val access = SkydiveWindows.instance ?: return home("Joyride Controls disconnected.")
        val bounds = windowManager.maximumWindowMetrics.bounds
        val size = SkydiveVideo.captureSize(bounds.width(), bounds.height())
        clear()
        val heading = label("Starting…", 22, -1)
        val status = label("Preparing screen capture", 16, mint)
        add(heading)
        add(status)
        add(pill("Stop test", false) { runJob?.cancel() })
        val scene = if (taskMode) TaskBoard(this) else BenchmarkScene(this)
        if (taskMode) {
            // Keep the entire target grid on screen, including on short displays.
            scroll.isFillViewport = true
            page.addView(scene, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        } else {
            page.addView(scene, MATCH_PARENT, maxOf(dp(220), windowManager.currentWindowMetrics.bounds.height() - dp(280)))
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = 0.5f }
        runJob = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (scene is TaskBoard) {
                    runTasks(scene, heading, status, token, size, access)
                    return@launch
                }
                check(scene is BenchmarkScene)
                val readings = mutableMapOf<Phase, Measurement>()
                for (phase in Phase.entries) {
                    check(SkydiveForeground.active == null && !isInMultiWindowMode) { "Keep Joyride open in full screen." }
                    heading.text = "${phase.ordinal + 1} / 3   ${phase.label}"
                    status.text = "Warming up…"
                    val capture = if (phase == Phase.BASELINE) null else BenchmarkCapture(applicationContext, size)
                    val measure: suspend () -> Unit = {
                        withContext(Dispatchers.Main.immediate) {
                            readings[phase] = sample(scene, status, capture)
                        }
                    }
                    when (phase) {
                        Phase.LIVE -> withProjection { capture!!.run(token, access, measure) }
                        Phase.BASELINE -> measure()
                        Phase.SNAPSHOTS -> capture!!.run(null, access, measure)
                    }
                }
                ensureActive()
                val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                val result = BenchmarkResult(System.currentTimeMillis(), version, seconds, readings)
                val previous = BenchmarkResult.history(prefs.getString("history", "[]")!!)
                prefs.edit().putString("history", BenchmarkResult.save(listOf(result) + previous)).apply()
                results(result)
            } catch (_: CancellationException) {
                if (!isDestroyed) home("Test stopped. No results saved.")
            } catch (e: Exception) {
                android.util.Log.w("Joyride", "Benchmark failed", e)
                home((e as? IllegalStateException)?.message ?: "Capture failed. Check app access and try again.")
            } finally {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
                runJob = null
            }
        }
        runJob?.start()
    }

    private fun taskHome(message: String?, offerAccess: Boolean) {
        add(label("Task benchmark", 28, -1))
        add(label("ChatGPT clicks three moving targets, scrolls to find a tree, then types and submits four digits. Live sharing goes first. Snapshots repeat the same task. Each attempt has 60 seconds after setup."))
        add(label("This starts two real ChatGPT sessions and uses your account limits. Both send your entire screen, including notifications, to OpenAI. No microphone. Clicks, scrolling and typing stay inside the test board.", 15, mint))
        add(label("Stay on this screen. Switching away stops the test. Your usual sharing preference stays the same."))
        if (message != null) add(label(message, 16, 0xffffbb89.toInt()))
        if (offerAccess) add(pill("Open Accessibility") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        add(pill("Share screen and run both") { request(0) }, 22)
        prefs.getString("lastTask", null)?.let { report ->
            add(label("Latest result", 20, -1), 24)
            add(label(report, 16))
        }
        add(pill("Done", false) { finish() })
    }

    private suspend fun runTasks(board: TaskBoard, heading: TextView, status: TextView,
                                 token: Intent, size: Pair<Int, Int>, access: SkydiveWindows) {
        val challenge = TaskChallenge()
        val handshake = assets.open("skydive/timing.json").bufferedReader().use {
            JSONObject(it.readText()).getJSONObject("transport").getInt("skydiveHandshakeMs")
        }
        fun visible() = hasWindowFocus() && !isFinishing && !isInMultiWindowMode &&
            SkydiveWindows.instance === access && SkydiveForeground.active == null &&
            !getSystemService(android.app.KeyguardManager::class.java)!!.isKeyguardLocked

        suspend fun attempt(mode: Phase, permission: Intent?): TaskResult = coroutineScope {
            check(visible()) { "Keep Joyride open with app access enabled." }
            heading.text = mode.label
            fun show(screen: TaskScreen) {
                val stage = when (screen.stage) {
                    TaskStage.TARGETS -> "Target ${screen.hits + 1} of 3"
                    TaskStage.LIST -> "Scroll and find"
                    TaskStage.FORM -> "Type and submit"
                }
                status.text = "Sharing with ChatGPT  ·  $stage"
                board.display(screen)
            }
            show(TaskScreen(challenge))
            // Wait for the layout and screen coordinates to settle before sharing.
            withTimeoutOrNull(2000) {
                while (board.isLayoutRequested || board.width == 0) delay(16)
            }
            check(visible() && board.isShown && board.width > 0 && board.height >= dp(240)) {
                "The test needs more space. Try full screen in portrait."
            }
            val trial = TaskTrial(handshake, challenge, SystemClock::elapsedRealtime, ::visible, board::controlAt, ::show)
            val peer = SkydivePeer(applicationContext, trial, TaskTrial.INSTRUCTION, permission, size)
            val guard = launch {
                while (isActive) {
                    delay(250)
                    check(visible()) { "Task screen or app access lost." }
                }
            }
            try {
                peer.start()
                trial.await()
            } finally {
                guard.cancel()
                trial.stop()
                val closing = peer.shutdown()
                withContext(NonCancellable) { closing.join() }
            }
        }

        val first = withProjection { attempt(Phase.LIVE, token) }
        // A revoked projection, account error or interrupted session must not start fresh sharing.
        val snapshots = if (first.completionMs != null || first.timedOut) {
            status.text = "Switching to snapshots…"
            board.display(null)
            delay(1000)
            attempt(Phase.SNAPSHOTS, null)
        } else null
        currentCoroutineContext().ensureActive()
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date())
        val report = "$date  ·  v$version\n\n" + taskReport(first, snapshots)
        prefs.edit().putString("lastTask", report).apply()
        clear()
        backToHistory.isEnabled = true
        add(label("Task results", 28, -1))
        add(label(report, 17, -1))
        add(label("Task time runs from the first encoded frame to a correct submission. Setup is separate. Misses count wrong clicks and incorrect submissions. Network and model response times vary, so repeat to check consistency."))
        add(pill("Back to task benchmark") { home() }, 22)
    }

    private fun reading(capture: BenchmarkCapture?): Reading {
        val state = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val unplugged = state?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) == 0
        val charge = if (unplugged) battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            .takeIf { it > 0 } else null
        return Reading(SystemClock.elapsedRealtime(), Process.getElapsedCpuTime(), charge,
            state?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeUnless { it == Int.MIN_VALUE },
            capture?.captured?.get() ?: 0, capture?.encoded?.get() ?: 0, capture?.bytes?.get() ?: 0)
    }

    private suspend fun sample(scene: BenchmarkScene, status: TextView, capture: BenchmarkCapture?): Measurement {
        scene.restart()
        delay(4000)
        val samples = mutableListOf(reading(capture))
        val start = samples.first().timeMs
        scene.restart()
        var lastFrame = start
        for (second in 1..seconds) {
            check(SkydiveForeground.active == null && !isInMultiWindowMode) { "Keep Joyride open in full screen." }
            val remaining = seconds - second + 1
            status.text = "%d:%02d remaining in stage".format(remaining / 60, remaining % 60)
            delay(start + second * 1000L - SystemClock.elapsedRealtime())
            val next = reading(capture)
            check(next.timeMs - samples.last().timeMs in 500..1500) { "Timing interrupted. Please retry." }
            if (next.encoded > samples.last().encoded) lastFrame = next.timeMs
            check(capture == null || next.timeMs - lastFrame < 10_000) { "No encoded frames. Check app access and try again." }
            samples.add(next)
        }
        return Measurement.from(samples)
    }

    private fun results(result: BenchmarkResult) {
        clear()
        backToHistory.isEnabled = true
        add(label("Results", 28, -1))
        add(label(description(result)))
        fun comparison(name: String, metric: (Measurement) -> Double?) {
            val value = result.savings(metric)
            val words = when {
                value == null -> "Inconclusive"
                abs(value) < 0.5 -> "Less than 1% difference"
                else -> "%.0f%% %s with snapshots".format(abs(value), if (value > 0) "less" else "more")
            }
            add(label("$name  ·  $words", 17, mint))
        }
        comparison("CPU") { it.cpu }
        comparison("Battery") { it.drain }
        add(label("Compared with live sharing after subtracting the no-capture baseline. Small differences can be noise, especially in quick tests."))
        fun row(name: String, values: List<String>, header: Boolean = false) {
            val line = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            for ((i, text) in (listOf(name) + values).withIndex()) {
                val cell = label(text, 14, if (header) mint else -1)
                if (i > 0) cell.gravity = Gravity.END
                line.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, if (i == 0) 1.6f else 1f))
            }
            add(line, if (header) 28 else 14)
        }
        row("Measured", listOf("Live", "Snaps", "Off"), true)
        fun metric(name: String, get: (Measurement) -> Double?) {
            row(name, listOf(Phase.LIVE, Phase.SNAPSHOTS, Phase.BASELINE).map {
                get(result.phases.getValue(it))?.let { value -> "%.1f".format(value) } ?: "—"
            })
        }
        metric("Avg CPU %") { it.cpu }
        metric("Peak CPU %") { it.peak }
        metric("Drain mAh/h") { it.drain }
        metric("Change °C") { it.warming }
        metric("Capture FPS") { it.capturedFps }
        metric("Encoded FPS") { it.encodedFps }
        metric("Video MB/min") { it.mbPerMinute }
        add(label("CPU measures Joyride only. 100% is one core. Peak is the highest one-second average. Battery drain and temperature cover the whole phone. Video excludes network traffic.", 14), 24)
        if (result.phases.values.any { it.drain == null })
            add(label("Missing drain readings mean the phone was plugged in or its battery gauge was unavailable or unchanged. Try a full test unplugged.", 14))
        add(pill("Back to benchmark") { home() }, 22)
    }
}
