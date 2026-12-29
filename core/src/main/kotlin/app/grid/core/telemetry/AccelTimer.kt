package app.grid.core.telemetry

import kotlinx.serialization.Serializable

@Serializable
data class AccelResult(val key: String, val seconds: Double, val at: Long, val exitSpeed: Double = 0.0)

/**
 * Cronometra arrancadas e retomadas sozinho, com interpolação entre amostras: a ECU manda velocidade
 * inteira e poucas vezes por segundo, então medir pela amostra crua erraria décimos.
 */
class AccelTimer(private val onResult: (AccelResult) -> Unit) {
    companion object {
        val standing = listOf(40, 60, 80, 100, 120)
        val rolling = listOf(40 to 80, 60 to 100, 80 to 120)
        val distances = listOf(201.168 to "201m", 402.336 to "402m")
        val keys = standing.map { "0-$it" } + rolling.map { "${it.first}-${it.second}" } + distances.map { it.second }
        fun label(key: String) = when (key) { "201m" -> "201 m"; "402m" -> "402 m"; else -> "$key km/h" }
    }

    private var pt = 0L; private var pv = -1.0
    private var launch: Double? = null
    private var peak = 0.0; private var dist = 0.0
    private val done = HashSet<String>()
    private val rollStart = HashMap<Int, Double>()
    val running get() = launch != null
    fun elapsed(now: Long): Double? = launch?.let { (now - it) / 1000 }

    @Synchronized
    fun feed(t: Long, v: Double) {
        if (t <= pt && pv >= 0) return
        // Buraco nas leituras (Bluetooth caiu): a medida em curso não é confiável.
        if (pv < 0 || t - pt > 1500) { pt = t; pv = v; launch = null; rollStart.clear(); return }
        if (v < 1) { launch = null; rollStart.clear() }
        else if (pv < 1) {
            // Parado -> andando: a largada real está entre as duas amostras.
            launch = t - (t - pt) * minOf(1.0, v / 6.0)
            done.clear(); peak = v; dist = 0.0
        }
        if (v < peak - 6) launch = null
        peak = maxOf(peak, v)
        val l = launch
        if (l != null) {
            val step = (pv + v) / 2 / 3.6 * (t - pt) / 1000.0
            for (s in standing) cross(s.toDouble(), v, t)?.let { emit("0-$s", (it - l) / 1000, t, s.toDouble()) }
            for ((d, k) in distances) if (dist < d && dist + step >= d) {
                val x = pt + (t - pt) * (d - dist) / step
                emit(k, (x - l) / 1000, t, v)
            }
            dist += step
        }
        for ((a, b) in rolling) {
            cross(a.toDouble(), v, t)?.let { rollStart[a] = it }
            if (v < a - 2) rollStart.remove(a)
            cross(b.toDouble(), v, t)?.let { end -> rollStart.remove(a)?.let { s ->
                val sec = (end - s) / 1000
                if (sec in 0.5..40.0) onResult(AccelResult("$a-$b", sec, t, b.toDouble()))
            } }
        }
        pt = t; pv = v
    }

    private fun cross(target: Double, v: Double, t: Long): Double? =
        if (pv < target && v >= target) pt + (t - pt) * (target - pv) / (v - pv) else null

    private fun emit(key: String, sec: Double, t: Long, exit: Double) { if (sec > 0.5 && done.add(key)) onResult(AccelResult(key, sec, t, exit)) }
}
