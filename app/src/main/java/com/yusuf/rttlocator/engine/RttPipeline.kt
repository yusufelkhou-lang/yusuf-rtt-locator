package com.yusuf.rttlocator.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Speed of light in metres per nanosecond. */
const val C_M_PER_NS = 0.299792458

data class Sample(
    val t1Ns: Double, val t2Ns: Double, val t3Ns: Double, val t4Ns: Double,
    val ok: Boolean
)

data class Burst(val id: Int, val rssiDbm: Int, val samples: List<Sample>)

data class PipelineConfig(
    val biasOffsetM: Double = 1.4,
    val madK: Double = 2.5,
    val minRssiDbm: Int = -85,
    val minSuccessRatio: Double = 0.5,
    val processNoiseQ: Double = 0.05
)

data class BurstLog(
    val id: Int, val rssiDbm: Int, val kept: Int, val outliers: Int,
    val meanM: Double?, val dropped: Boolean
)

data class PipelineResult(
    val smoothedM: Double?,
    val bandM: Double,
    val rawM: Double?,
    val attempted: Int,
    val succeeded: Int,
    val rejected: Int,
    val logs: List<BurstLog>
) {
    val successRate: Double get() = if (attempted == 0) 0.0 else succeeded.toDouble() / attempted
}

/** Pure Kotlin, no Android types. Stages 2-5 of the brief. */
object RttPipeline {

    fun run(bursts: List<Burst>, cfg: PipelineConfig = PipelineConfig()): PipelineResult {
        var attempted = 0
        var succeeded = 0
        var rejected = 0
        val kept = ArrayList<Pair<Double, Double>>() // mean, measurement variance R
        val logs = ArrayList<BurstLog>()

        for (b in bursts) {
            attempted += b.samples.size
            val good = ArrayList<Double>()
            for (s in b.samples) {
                // Stage 2: RTT = (t4 - t1) - (t3 - t2); d = c * RTT / 2 - bias
                val rtt = (s.t4Ns - s.t1Ns) - (s.t3Ns - s.t2Ns)
                val d = C_M_PER_NS * rtt / 2.0 - cfg.biasOffsetM
                // Stage 3: packet-level filter
                val valid = s.ok && rtt > 0 && d > 0 && d < 150 && b.rssiDbm >= cfg.minRssiDbm
                if (valid) good.add(d) else rejected++
            }
            succeeded += good.size
            val ratio = good.size.toDouble() / b.samples.size
            if (good.isEmpty() || ratio < cfg.minSuccessRatio) {
                logs.add(BurstLog(b.id, b.rssiDbm, good.size, 0, null, dropped = true))
                continue
            }
            // Stage 4: median / MAD outlier rejection
            val med = median(good)
            val mad = max(1.4826 * median(good.map { abs(it - med) }), 1e-6)
            val inliers = good.filter { abs(it - med) <= cfg.madK * mad }
            rejected += good.size - inliers.size
            val m = inliers.average()
            val sd = if (inliers.size > 1) stdev(inliers) else 0.5
            kept.add(m to max(sd * sd, 0.01))
            logs.add(BurstLog(b.id, b.rssiDbm, inliers.size, good.size - inliers.size, m, dropped = false))
        }

        // Stage 5: 1D Kalman across bursts
        var smoothed: Double? = null
        var p = 1.0
        if (kept.isNotEmpty()) {
            var x = kept[0].first
            p = kept[0].second
            for (i in 1 until kept.size) {
                p += cfg.processNoiseQ
                val k = p / (p + kept[i].second)
                x += k * (kept[i].first - x)
                p *= (1 - k)
            }
            smoothed = x
        }
        return PipelineResult(
            smoothedM = smoothed,
            bandM = sqrt(p),
            rawM = if (kept.isEmpty()) null else kept.map { it.first }.average(),
            attempted = attempted,
            succeeded = succeeded,
            rejected = rejected,
            logs = logs
        )
    }

    private fun median(a: List<Double>): Double {
        val s = a.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
    }

    private fun stdev(a: List<Double>): Double {
        val m = a.average()
        return sqrt(a.sumOf { (it - m) * (it - m) } / (a.size - 1))
    }
}
