package inc.`fun`.joyride

import org.json.JSONArray
import org.json.JSONObject

internal enum class Phase(val label: String) {
    LIVE("Screen sharing"), BASELINE("No capture"), SNAPSHOTS("Snapshots")
}

internal data class Reading(
    val timeMs: Long, val cpuMs: Long, val chargeUah: Int?, val temperatureTenths: Int?,
    val captured: Long, val encoded: Long, val bytes: Long
)

internal data class Measurement(
    val cpu: Double, val peak: Double, val drain: Double?, val warming: Double?,
    val capturedFps: Double, val encodedFps: Double, val mbPerMinute: Double
) {
    fun json() = JSONObject().put("cpu", cpu).put("peak", peak).put("drain", drain)
        .put("warming", warming).put("captured", capturedFps).put("encoded", encodedFps)
        .put("mb", mbPerMinute)

    companion object {
        fun read(json: JSONObject) = Measurement(json.getDouble("cpu"), json.getDouble("peak"),
            json.optDouble("drain").takeIf { it.isFinite() }, json.optDouble("warming").takeIf { it.isFinite() },
            json.getDouble("captured"), json.getDouble("encoded"), json.getDouble("mb"))

        fun from(samples: List<Reading>): Measurement {
            val start = samples.first()
            val end = samples.last()
            val duration = (end.timeMs - start.timeMs).toDouble()
            fun cpu(a: Reading, b: Reading): Double {
                require(b.timeMs > a.timeMs)
                return (b.cpuMs - a.cpuMs) * 100.0 / (b.timeMs - a.timeMs)
            }
            // A stationary gauge on a short run is inconclusive, not zero consumption.
            val drain = if (samples.all { it.chargeUah != null }) {
                (start.chargeUah!! - end.chargeUah!!).takeIf { it > 0 }?.let { it * 3600.0 / duration }
            } else null
            val warming = if (start.temperatureTenths != null && end.temperatureTenths != null)
                (end.temperatureTenths - start.temperatureTenths) / 10.0 else null
            return Measurement(cpu(start, end), samples.zipWithNext(::cpu).max(), drain, warming,
                (end.captured - start.captured) * 1000 / duration,
                (end.encoded - start.encoded) * 1000 / duration,
                (end.bytes - start.bytes) * 0.06 / duration)
        }
    }
}

internal data class BenchmarkResult(
    val date: Long, val version: String, val seconds: Int, val phases: Map<Phase, Measurement>
) {
    // Compare the incremental cost above the identical animation without capture.
    fun savings(metric: (Measurement) -> Double?): Double? {
        val base = metric(phases.getValue(Phase.BASELINE)) ?: return null
        val live = (metric(phases.getValue(Phase.LIVE)) ?: return null) - base
        val snapshots = (metric(phases.getValue(Phase.SNAPSHOTS)) ?: return null) - base
        if (live <= 0 || snapshots < 0) return null
        return 100 * (live - snapshots) / live
    }

    private fun json() = JSONObject().put("date", date).put("version", version).put("seconds", seconds).also {
        for ((phase, data) in phases) it.put(phase.name, data.json())
    }

    companion object {
        fun history(value: String): List<BenchmarkResult> {
            val array = runCatching { JSONArray(value) }.getOrNull() ?: return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                runCatching {
                    val item = array.getJSONObject(i)
                    BenchmarkResult(item.getLong("date"), item.getString("version"), item.getInt("seconds"),
                        Phase.entries.associateWith { Measurement.read(item.getJSONObject(it.name)) })
                }.getOrNull()
            }
        }

        fun save(results: List<BenchmarkResult>) =
            JSONArray(results.take(10).map { it.json() }).toString()
    }
}
