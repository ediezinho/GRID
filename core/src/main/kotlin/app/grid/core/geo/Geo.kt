package app.grid.core.geo

import kotlinx.serialization.Serializable
import kotlin.math.*

@Serializable
data class GeoPoint(val lat: Double, val lon: Double)

object Geo {
    const val R = 6371000.0

    fun distance(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.lat - a.lat); val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * R * asin(min(1.0, sqrt(h)))
    }

    fun bearing(a: GeoPoint, b: GeoPoint): Double {
        val p1 = Math.toRadians(a.lat); val p2 = Math.toRadians(b.lat); val dl = Math.toRadians(b.lon - a.lon)
        return (Math.toDegrees(atan2(sin(dl) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl))) + 360) % 360
    }

    /** Diferença assinada de a até b, em -180..180. */
    fun angleDiff(a: Double, b: Double): Double = ((b - a + 540) % 360 + 360) % 360 - 180

    /** Metros leste/norte em relação a uma origem. Exato o bastante para poucos quilômetros. */
    fun local(o: GeoPoint, p: GeoPoint): Pair<Double, Double> =
        Math.toRadians(p.lon - o.lon) * R * cos(Math.toRadians(o.lat)) to Math.toRadians(p.lat - o.lat) * R

    fun cumulative(path: List<GeoPoint>): DoubleArray {
        val c = DoubleArray(path.size)
        for (i in 1 until path.size) c[i] = c[i - 1] + distance(path[i - 1], path[i])
        return c
    }

    fun along(path: List<GeoPoint>, cum: DoubleArray, d: Double): Pair<GeoPoint, Double> {
        var i = cum.binarySearch(d).let { if (it < 0) -it - 2 else it }.coerceIn(0, path.size - 2)
        while (i < path.size - 2 && cum[i + 1] == cum[i]) i++
        val seg = cum[i + 1] - cum[i]
        val f = if (seg <= 0) 0.0 else ((d - cum[i]) / seg).coerceIn(0.0, 1.0)
        val a = path[i]; val b = path[i + 1]
        return GeoPoint(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f) to bearing(a, b)
    }

    // Web Mercator, coordenadas 0..1
    fun mercX(lon: Double) = (lon + 180) / 360
    fun mercY(lat: Double): Double {
        val s = sin(Math.toRadians(lat.coerceIn(-85.05, 85.05)))
        return 0.5 - ln((1 + s) / (1 - s)) / (4 * PI)
    }
    fun metersPerWorldUnit(lat: Double) = 40075016.686 * cos(Math.toRadians(lat))

    /** Ângulo do sol acima do horizonte, em graus. Serve para trocar o tema ao anoitecer. */
    fun sunElevation(p: GeoPoint, epochMs: Long): Double {
        val n = epochMs / 86400000.0 + 2440587.5 - 2451545.0
        val l = (280.460 + 0.9856474 * n) % 360
        val g = Math.toRadians((357.528 + 0.9856003 * n) % 360)
        val lam = Math.toRadians(l + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val eps = Math.toRadians(23.439 - 0.0000004 * n)
        val ra = atan2(cos(eps) * sin(lam), cos(lam)); val dec = asin(sin(eps) * sin(lam))
        val gmst = (280.46061837 + 360.98564736629 * n) % 360
        val ha = Math.toRadians(gmst + p.lon) - ra
        val la = Math.toRadians(p.lat)
        return Math.toDegrees(asin(sin(la) * sin(dec) + cos(la) * cos(dec) * cos(ha)))
    }

    /**
     * O GPS não andou de a até b: pulou. Acontece com a última posição guardada pelo aparelho, em túnel, garagem ou com o app parado.
     * Ligar os dois pontos riscaria uma reta que ninguém dirigiu.
     */
    fun jump(a: GeoPoint, b: GeoPoint, dtMs: Long): Boolean { val d = distance(a, b); return d > 60 && d / (dtMs.coerceAtLeast(200) / 1000.0) > 90 || d > 150 && dtMs > 15_000 }

    /** Remove pontos redundantes (Douglas-Peucker iterativo). */
    fun simplify(path: List<GeoPoint>, tolM: Double): List<GeoPoint> {
        if (path.size < 3) return path
        val keep = BooleanArray(path.size); keep[0] = true; keep[path.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>(); stack += 0 to path.size - 1
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            val (bx, by) = local(path[a], path[b]); val len = hypot(bx, by)
            var best = 0.0; var bi = -1
            for (i in a + 1 until b) {
                val (x, y) = local(path[a], path[i])
                val d = if (len < 0.01) hypot(x, y) else {
                    val u = ((x * bx + y * by) / (len * len)).coerceIn(0.0, 1.0)
                    hypot(x - u * bx, y - u * by)
                }
                if (d > best) { best = d; bi = i }
            }
            if (best > tolM && bi > 0) { keep[bi] = true; stack += a to bi; stack += bi to b }
        }
        return path.filterIndexed { i, _ -> keep[i] }
    }
}
