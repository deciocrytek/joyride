package inc.`fun`.joyride

import org.junit.Assert.*
import org.junit.Test

class BenchmarkResultsTest {
    private val start = Reading(500, 100, 1000000, 280, 20, 12, 500)
    private val middle = Reading(1500, 300, 999950, 281, 80, 42, 100500)
    private val end = Reading(2500, 1500, 999900, 283, 140, 72, 200500)
    private val live = Measurement.from(listOf(start, middle, end))
    private val baseline = Measurement(10.0, 15.0, 80.0, null, 0.0, 0.0, 0.0)
    private val snapshots = live.copy(cpu = 25.0, drain = 200.0)
    private fun result(off: Measurement = baseline) = BenchmarkResult(200, "0.1.40", 60,
        mapOf(Phase.LIVE to live, Phase.BASELINE to off, Phase.SNAPSHOTS to snapshots))

    @Test fun warmupCountersExcludedAndCpuCanExceedOneCore() {
        assertEquals(Measurement(70.0, 120.0, 180.0, 0.3, 60.0, 30.0, 6.0), live)
    }

    @Test fun unavailablePluggedStationaryAndIncreasingChargeAreInconclusive() {
        assertNull(Measurement.from(listOf(start, middle.copy(chargeUah = null), end)).drain)
        for (charge in listOf(null, 1000000, 1000001))
            assertNull(Measurement.from(listOf(start, end.copy(chargeUah = charge))).drain)
        assertNull(Measurement.from(listOf(start, end.copy(temperatureTenths = null))).warming)
    }

    @Test fun compareIncrementalCostsAndRejectUnmeasurableDeltas() {
        assertEquals(75.0, result().savings { it.cpu }!!, 0.001)
        assertEquals(-20.0, result().savings { it.drain }!!, 0.001)
        assertNull(result(baseline.copy(drain = null)).savings { it.drain })
        assertNull(result(baseline.copy(drain = live.drain)).savings { it.drain })
        assertNull(result(baseline.copy(cpu = 26.0)).savings { it.cpu })
    }

    @Test fun historyKeepsTenNewestAndHandlesMissingMetrics() {
        val history = (12L downTo 1L).map { result(baseline.copy(drain = null)).copy(date = it) }
        assertEquals(history.take(10), BenchmarkResult.history(BenchmarkResult.save(history)))
        assertTrue(BenchmarkResult.history("bad json").isEmpty())
    }
}
