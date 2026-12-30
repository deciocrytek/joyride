package inc.`fun`.joyride

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import inc.`fun`.joyride.skydive.SkydiveForeground
import org.junit.Assert.*
import org.junit.Test

class BenchmarkActivityTest {
    private fun View.labels(): List<TextView> = when (this) {
        is TextView -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).labels() }
        else -> emptyList()
    }

    @Test fun completedRunReopensWithoutCaptureOrChangingSharingMode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("benchmarks", Context.MODE_PRIVATE)
        val setup = context.getSharedPreferences("setup", Context.MODE_PRIVATE)
        val original = prefs.getString("history", null)
        val mode = setup.getBoolean(SkydiveForeground.SNAPSHOTS, false)
        val live = Measurement(30.0, 62.0, null, 0.2, 56.0, 29.0, 5.0)
        val result = BenchmarkResult(1000, "test", 60, mapOf(
            Phase.LIVE to live, Phase.BASELINE to live.copy(cpu = 10.0),
            Phase.SNAPSHOTS to live.copy(cpu = 15.0)))
        try {
            prefs.edit().putString("history", BenchmarkResult.save(listOf(result))).commit()
            ActivityScenario.launch(BenchmarkActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    fun labels() = activity.window.decorView.labels()
                    assertTrue(labels().any { it.text.startsWith("Quick test") })
                    assertTrue(labels().any { it.text.startsWith("Full test") })
                    labels().single { it.text.endsWith("vtest") }.performClick()
                    assertTrue(labels().any { it.text.contains("75% less") })
                    assertTrue(labels().any { it.text.contains("Inconclusive") })
                    labels().single { it.text == "Back to benchmark" }.performClick()
                    assertTrue(labels().any { it.text == "Recent results" })
                    assertNull(SkydiveForeground.active)
                    assertEquals(mode, setup.getBoolean(SkydiveForeground.SNAPSHOTS, false))
                }
            }
        } finally {
            prefs.edit().putString("history", original).commit()
        }
    }
}
