package app.grid.core.race

import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot

@Serializable
data class Route(
    val id: String, val name: String, val author: String, val createdAt: Long,
    val points: List<GeoPoint>, val circuit: Boolean = false,
) { val lengthM: Double by lazy { Geo.cumulative(points).lastOrNull() ?: 0.0 } }

/** Uma passagem completa. dist/time/speed são paralelos e servem de fantasma para as próximas. */
@Serializable
data class Run(
    val id: String, val routeId: String, val driver: String, val car: String, val at: Long,
    val timeMs: Long, val dist: List<Float>, val time: List<Int>, val speed: List<Float>, val carId: String = "",
) {
    val maxSpeed get() = speed.maxOrNull() ?: 0f

    fun timeAt(d: Double): Double? {
        if (dist.size < 2 || d < 0) return null
        var i = dist.binarySearch(d.toFloat()).let { if (it < 0) -it - 2 else it }
        if (i < 0) i = 0
        if (i >= dist.size - 1) return timeMs.toDouble()
        val seg = dist[i + 1] - dist[i]
        return time[i] + (time[i + 1] - time[i]) * (if (seg <= 0) 0.0 else (d - dist[i]) / seg)
    }

    fun distAt(ms: Double): Double {
        if (dist.isEmpty()) return 0.0
        var i = time.binarySearch(ms.toInt()).let { if (it < 0) -it - 2 else it }
        if (i < 0) i = 0
        if (i >= time.size - 1) return dist.last().toDouble()
        val seg = time[i + 1] - time[i]
        return dist[i] + (dist[i + 1] - dist[i]) * (if (seg <= 0) 0.0 else (ms - time[i]) / seg)
    }
}

enum class RacePhase { APPROACH, RUNNING, FINISHED, LOST }

data class RaceStatus(
    val phase: RacePhase, val elapsedMs: Long = 0, val deltaMs: Long? = null,
    val progress: Float = 0f, val toStartM: Double = 0.0, val ghost: GeoPoint? = null, val last: Run? = null,
)

/** Cronometra um percurso: largada e chegada por cruzamento de linha e diferença ao vivo para o fantasma. */
class RouteRunner(
    val route: Route, private val ghost: Run?, private val driver: String, private val car: String,
    private val carId: String = "", private val newId: () -> String,
) {
    private val cum = Geo.cumulative(route.points)
    private val total = cum.last()
    private var prev: GeoPoint? = null; private var prevT = 0L
    private var startT = 0.0; private var prog = 0.0; private var offSince = 0L
    private var phase = RacePhase.APPROACH
    private val d = ArrayList<Float>(); private val tm = ArrayList<Int>(); private val sp = ArrayList<Float>()
    private var lastRun: Run? = null

    fun feed(t: Long, p: GeoPoint, speed: Double): RaceStatus {
        val a = prev; val ta = prevT
        prev = p; prevT = t
        if (a == null || t <= ta) return status(t, p)
        when (phase) {
            RacePhase.APPROACH, RacePhase.LOST, RacePhase.FINISHED -> gate(0.0, a, p)?.let { f -> begin(ta + (t - ta) * f, p) }
            RacePhase.RUNNING -> {
                val (pd, off) = project(p)
                if (off > 60) {
                    if (offSince == 0L) offSince = t
                    if (t - offSince > 10_000) { phase = RacePhase.LOST; return status(t, p) }
                } else { offSince = 0; if (pd > prog) prog = pd }
                record(t, speed)
                if (prog > total * 0.85) gate(if (route.circuit) 0.0 else total, a, p)?.let { f ->
                    val end = ta + (t - ta) * f
                    finish(end, t)
                    if (route.circuit) begin(end, p)
                }
            }
        }
        return status(t, p)
    }

    private fun begin(at: Double, p: GeoPoint) {
        phase = RacePhase.RUNNING; startT = at; prog = 0.0; offSince = 0; d.clear(); tm.clear(); sp.clear(); d += 0f; tm += 0; sp += 0f
        // Já anda o que passou da linha neste ciclo; senão a diferença nasce até 1 s errada.
        project(p).let { (x, off) -> if (off <= 60) prog = x }
    }

    private fun record(t: Long, speed: Double) {
        if (prog > d.last()) { d += prog.toFloat(); tm += (t - startT).toInt(); sp += speed.toFloat() }
    }

    private fun finish(end: Double, now: Long) {
        val ms = (end - startT).toLong()
        val n = tm.indexOfLast { it < ms } + 1
        lastRun = Run(newId(), route.id, driver, car, now, ms, d.take(n) + total.toFloat(), tm.take(n) + ms.toInt(), sp.take(n) + (sp.getOrNull(n - 1) ?: 0f), carId)
        phase = RacePhase.FINISHED
    }

    private fun status(t: Long, p: GeoPoint): RaceStatus = when (phase) {
        RacePhase.RUNNING -> {
            val el = (t - startT).toLong()
            RaceStatus(phase, el, ghost?.timeAt(prog)?.let { el - it.toLong() }, (prog / total).toFloat(),
                ghost = ghost?.let { Geo.along(route.points, cum, it.distAt(el.toDouble())).first }, last = lastRun)
        }
        RacePhase.FINISHED -> RaceStatus(phase, lastRun?.timeMs ?: 0, ghost?.let { (lastRun?.timeMs ?: 0) - it.timeMs }, 1f, last = lastRun)
        else -> RaceStatus(phase, toStartM = Geo.distance(p, route.points.first()), last = lastRun)
    }

    /** Fração do trecho a→b em que a linha (perpendicular ao percurso, 25 m para cada lado) foi cruzada no sentido certo. */
    private fun gate(at: Double, a: GeoPoint, b: GeoPoint): Double? {
        val (c, h) = Geo.along(route.points, cum, at)
        val r = Math.toRadians(h); val ux = kotlin.math.sin(r); val uy = kotlin.math.cos(r)
        val (ax, ay) = Geo.local(c, a); val (bx, by) = Geo.local(c, b)
        val sa = ax * ux + ay * uy; val sb = bx * ux + by * uy
        if (sa > 0 || sb <= 0) return null
        val f = -sa / (sb - sa)
        val x = ax + (bx - ax) * f; val y = ay + (by - ay) * f
        return if (abs(x * uy - y * ux) <= 25) f else null
    }

    /** Projeção no percurso perto do progresso atual, para não pular em trechos que se cruzam. */
    private fun project(p: GeoPoint): Pair<Double, Double> {
        var best = Double.MAX_VALUE; var at = prog
        for (i in 0 until route.points.size - 1) {
            if (cum[i + 1] < prog - 40 || cum[i] > prog + 400) continue
            val (bx, by) = Geo.local(route.points[i], route.points[i + 1]); val (x, y) = Geo.local(route.points[i], p)
            val len2 = bx * bx + by * by
            val u = if (len2 <= 0) 0.0 else ((x * bx + y * by) / len2).coerceIn(0.0, 1.0)
            val dd = hypot(x - u * bx, y - u * by)
            if (dd < best) { best = dd; at = cum[i] + (cum[i + 1] - cum[i]) * u }
        }
        return at to best
    }
}
