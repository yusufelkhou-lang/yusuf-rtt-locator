package com.yusuf.rttlocator

import com.yusuf.rttlocator.engine.Burst
import com.yusuf.rttlocator.engine.PipelineConfig
import com.yusuf.rttlocator.engine.Sample
import com.yusuf.rttlocator.engine.RttPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixture from the brief: true distance 6.0 m, bias 1.4 m, spikes in bursts 2 and 4, one failed packet. */
class RttPipelineTest {

    private fun ok(t1: Double, t2: Double, t3: Double, t4: Double) = Sample(t1, t2, t3, t4, ok = true)

    private val fixture = listOf(
        Burst(1, -54, listOf(
            ok(1000.0, 1049.2, 1099.2, 1099.4), ok(2000.0, 2049.2, 2099.2, 2099.4),
            ok(3000.0, 3049.2, 3099.2, 3099.4), ok(4000.0, 4049.2, 4099.2, 4099.4))),
        Burst(2, -58, listOf(
            ok(5000.0, 5049.2, 5099.2, 5099.4), ok(6000.0, 6049.2, 6099.2, 6219.4),
            ok(7000.0, 7049.2, 7099.2, 7099.4), ok(8000.0, 8049.2, 8099.2, 8099.4))),
        Burst(3, -61, listOf(
            ok(9000.0, 9049.2, 9099.2, 9099.4), ok(10000.0, 10049.2, 10099.2, 10099.4),
            ok(11000.0, 11049.2, 11099.2, 11099.4),
            Sample(12000.0, 12049.2, 12099.2, 12099.4, ok = false))),
        Burst(4, -57, listOf(
            ok(13000.0, 13049.2, 13099.2, 13099.4), ok(14000.0, 14049.2, 14099.2, 14264.4),
            ok(15000.0, 15049.2, 15099.2, 15099.4), ok(16000.0, 16049.2, 16099.2, 16099.4)))
    )

    @Test
    fun fixtureGivesSixMetres() {
        val r = RttPipeline.run(fixture, PipelineConfig(biasOffsetM = 1.4))
        assertEquals(6.0, r.smoothedM!!, 0.05)
    }

    @Test
    fun spikesAndFailedPacketAreRejected() {
        val r = RttPipeline.run(fixture, PipelineConfig(biasOffsetM = 1.4))
        assertTrue(r.rejected >= 3)
        assertEquals(15, r.succeeded)
    }
}
