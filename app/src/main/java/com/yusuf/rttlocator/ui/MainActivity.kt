package com.yusuf.rttlocator.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.yusuf.rttlocator.engine.Burst
import com.yusuf.rttlocator.engine.C_M_PER_NS
import com.yusuf.rttlocator.engine.PipelineConfig
import com.yusuf.rttlocator.engine.RttPipeline
import com.yusuf.rttlocator.engine.Sample
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

const val ROOM_W = 12.0
const val ROOM_H = 10.0
const val FLOOR_H = 3.0

data class Vec(val x: Double, val y: Double, val z: Double)
data class Pt(val label: String, val at: Vec, val floor: Int, val d: Double, val band: Double)

fun dist(a: Vec, b: Vec) = sqrt((a.x - b.x).pow(2) + (a.y - b.y).pow(2) + (a.z - b.z).pow(2))

fun gauss(r: Random) = sqrt(-2 * ln(r.nextDouble() + 1e-12)) * cos(2 * PI * r.nextDouble())

/** Simulated bursts for a known true distance. Real RTT needs an RTT-capable router. */
fun simulate(trueD: Double, bias: Double, r: Random): List<Burst> = (0 until 4).map { bi ->
    Burst(bi + 1, -55 - bi * 2, (0 until 4).map {
        val t1 = 0.0; val t2 = 49.2; val t3 = 99.2
        var rtt = 2 * (trueD + bias) / C_M_PER_NS + gauss(r) * 0.3
        if (r.nextDouble() < 0.1) rtt += 50 + r.nextDouble() * 100
        Sample(t1, t2, t3, t1 + rtt + (t3 - t2), ok = r.nextDouble() >= 0.05)
    })
}

/** Grid search for the point that best fits all measured distances. */
fun solve(pts: List<Pt>, is3d: Boolean): Vec? {
    if (pts.size < 3) return null
    val zs = if (is3d) (0..30).map { it * 0.3 } else listOf(0.0)
    var best = Double.MAX_VALUE
    var bp: Vec? = null
    for (xi in 0..120) for (yi in 0..100) for (z in zs) {
        val v = Vec(xi * 0.1, yi * 0.1, z)
        var cost = 0.0
        for (p in pts) {
            val e = dist(v, p.at) - p.d
            cost += e * e / (p.band * p.band + 0.01)
        }
        if (cost < best) { best = cost; bp = v }
    }
    return bp
}

@Composable
fun App() {
    val rnd = remember { Random(System.nanoTime()) }
    var is3d by remember { mutableStateOf(false) }
    var floor by remember { mutableStateOf(2f) }
    var x by remember { mutableStateOf(3f) }
    var y by remember { mutableStateOf(3f) }
    var bias by remember { mutableStateOf(1.4f) }
    var router by remember { mutableStateOf(newRouter(false, rnd)) }
    var showTruth by remember { mutableStateOf(false) }
    val points = remember { mutableStateListOf<Pt>() }
    val est = solve(points.toList(), is3d)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)
    ) {
        Text("Router finder", style = MaterialTheme.typography.titleLarge)
        Text("Simulated readings. Real phones need an RTT-capable router.", style = MaterialTheme.typography.bodySmall)

        Row {
            Button(onClick = { is3d = false; points.clear(); router = newRouter(false, rnd) }) { Text("2D plane") }
            Button(onClick = { is3d = true; points.clear(); router = newRouter(true, rnd) }) { Text("3D plane") }
        }

        Text("X: %.1f m".format(x))
        Slider(value = x, onValueChange = { x = it }, valueRange = 0f..ROOM_W.toFloat())
        Text("Y: %.1f m".format(y))
        Slider(value = y, onValueChange = { y = it }, valueRange = 0f..ROOM_H.toFloat())
        if (is3d) {
            Text("Floor: %d".format(floor.toInt()))
            Slider(value = floor, onValueChange = { floor = it }, valueRange = 1f..3f, steps = 1)
        }
        Text("Bias: %.1f m".format(bias))
        Slider(value = bias, onValueChange = { bias = it }, valueRange = 0f..5f)

        Row {
            Button(onClick = {
                val at = Vec(x.toDouble(), y.toDouble(), if (is3d) (floor.toInt() - 1) * FLOOR_H + 1.2 else 0.0)
                val trueD = dist(at, router.at)
                val res = RttPipeline.run(simulate(trueD, bias.toDouble(), rnd), PipelineConfig(biasOffsetM = bias.toDouble()))
                res.smoothedM?.let {
                    points.add(Pt(label(points.size), at, floor.toInt(), it, res.bandM))
                }
            }) { Text("Measure here") }
            OutlinedButton(onClick = { if (points.isNotEmpty()) points.removeAt(points.lastIndex) }) { Text("Undo") }
        }
        Row {
            OutlinedButton(onClick = { router = newRouter(is3d, rnd); points.clear() }) { Text("New router") }
            OutlinedButton(onClick = { showTruth = !showTruth }) { Text(if (showTruth) "Hide true spot" else "Show true spot") }
        }

        Canvas(Modifier.fillMaxWidth().height(300.dp)) {
            val s = min(size.width / ROOM_W.toFloat(), size.height / ROOM_H.toFloat()) * 0.9f
            if (!is3d) {
                fun px(v: Double) = Offset(v.toFloat() * s + 10f, size.height - v.toFloat() * s - 10f)
                drawRect(Color(0x33888888), topLeft = px(0.0).copy(y = px(ROOM_H).y), size = androidx.compose.ui.geometry.Size(ROOM_W.toFloat() * s, ROOM_H.toFloat() * s), style = Stroke(2f))
                for (p in points) drawCircle(Color(0x552A6DF4), radius = p.d.toFloat() * s, center = px(p.at.x).copy(y = size.height - p.at.y.toFloat() * s - 10f), style = Stroke(1.5f))
                for (p in points) drawCircle(Color(0xFF2A6DF4), radius = 5f, center = Offset(p.at.x.toFloat() * s + 10f, size.height - p.at.y.toFloat() * s - 10f))
                est?.let { drawCircle(Color.Red, radius = 7f, center = Offset(it.x.toFloat() * s + 10f, size.height - it.y.toFloat() * s - 10f)) }
                if (showTruth) drawCircle(Color.Green, radius = 7f, center = Offset(router.at.x.toFloat() * s + 10f, size.height - router.at.y.toFloat() * s - 10f))
            } else {
                val k = s * 0.9f
                fun iso(v: Vec) = Offset(size.width / 2 + ((v.x - v.y) * k * 0.866).toFloat(), size.height * 0.8f + ((v.x + v.y) * k * 0.5 - v.z * k * 0.9).toFloat())
                for (f in 0 until 3) {
                    val z = f * FLOOR_H
                    val corners = listOf(Vec(0.0, 0.0, z), Vec(ROOM_W, 0.0, z), Vec(ROOM_W, ROOM_H, z), Vec(0.0, ROOM_H, z)).map { iso(it) }
                    for (i in corners.indices) drawLine(Color(0x55888888), corners[i], corners[(i + 1) % 4], strokeWidth = 2f)
                }
                for (p in points) drawCircle(Color(0xFF2A6DF4), radius = 6f, center = iso(p.at))
                est?.let { drawCircle(Color.Red, radius = 7f, center = iso(it)) }
                if (showTruth) drawCircle(Color.Green, radius = 7f, center = iso(router.at))
            }
        }

        Text(
            if (est == null) "Need 3 points (have ${points.size})"
            else "Estimate: X %.1f, Y %.1f%s".format(est.x, est.y, if (is3d) ", floor ${(est.z / FLOOR_H).toInt() + 1}" else "") +
                if (showTruth) " · error %.2f m".format(dist(est, router.at)) else "",
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)
        )
        Text("Points: " + points.joinToString("  ") { "${it.label} ${"%.2f".format(it.d)} m" })
    }
}

fun label(i: Int) = ('A' + (i % 26)).toString() + (if (i >= 26) (i / 26).toString() else "")

fun newRouter(is3d: Boolean, r: Random): Router {
    val floor = 1 + r.nextInt(3)
    return Router(Vec(2 + r.nextDouble() * 8, 2 + r.nextDouble() * 6, if (is3d) (floor - 1) * FLOOR_H + 2 else 0.0))
}

data class Router(val at: Vec)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App() } }
    }
}
