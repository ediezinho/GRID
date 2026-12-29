package app.grid.map

import android.graphics.*
import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import app.grid.core.geo.MapFeature
import app.grid.core.geo.MapKind
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.floor
import kotlin.math.pow

/** Cores do mapa. A versão escura lembra os minimapas de corrida: chão quase preto e ruas claras. */
data class MapStyle(
    val ground: Int, val water: Int, val green: Int, val building: Int, val casing: Int,
    val minor: Int, val mid: Int, val major: Int, val rail: Int, val label: Int, val halo: Int,
) {
    companion object {
        fun of(dark: Boolean) = if (dark) MapStyle(0xFF0D0F11.toInt(), 0xFF12222D.toInt(), 0xFF111A14.toInt(), 0xFF181B1E.toInt(), 0xFF050607.toInt(),
            0xFF3A4147.toInt(), 0xFF69737B.toInt(), 0xFFA9B3BA.toInt(), 0xFF24282C.toInt(), 0xFFDCE2E6.toInt(), 0xE60D0F11.toInt())
        else MapStyle(0xFFE6E8EA.toInt(), 0xFFB9D3E3.toInt(), 0xFFD3E1D2.toInt(), 0xFFD9DCDF.toInt(), 0xFFB4BABF.toInt(),
            0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFC4C9CD.toInt(), 0xFF2B3034.toInt(), 0xE6F4F5F7.toInt())
    }
}

class RoadLabel(val text: String, val wx: Double, val wy: Double, val rank: Int)

/** Pedaço de mapa já pintado, com o norte para cima. A tela só gira e desliza esta imagem, o que é barato em qualquer GPU. */
class Raster(val bitmap: Bitmap, val cx: Double, val cy: Double, val pxPerWorld: Double, val zoom: Double, val style: MapStyle, val labels: List<RoadLabel>, val complete: Boolean)

object MapPainter {
    fun worldPx(zoom: Double, density: Float) = 256.0 * 2.0.pow(zoom) * density

    suspend fun paint(tiles: TileStore, center: GeoPoint, zoom: Double, density: Float, size: Int, style: MapStyle): Raster = coroutineScope {
        val ppw = worldPx(zoom, density)
        val cx = Geo.mercX(center.lon); val cy = Geo.mercY(center.lat)
        val z = floor(zoom).toInt().coerceIn(3, 14); val n = 1 shl z
        val half = size / 2.0 / ppw
        val xs = floor((cx - half) * n).toInt()..floor((cx + half) * n).toInt()
        val ys = floor((cy - half) * n).toInt()..floor((cy + half) * n).toInt()
        val got = xs.flatMap { x -> ys.map { y -> Triple(x, y, async { tiles.tile(z, x, y) }) } }.map { (x, y, d) -> Triple(x, y, d.await()) }

        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(style.ground)
        val scale = (ppw / n).toFloat()
        val labels = LinkedHashMap<String, RoadLabel>()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Cada passada cobre todos os tiles antes da próxima: assim as ruas se emendam nas bordas.
        val paths = HashMap<MapKind, Path>()
        for ((tx, ty, feats) in got) {
            if (feats == null) continue
            val ox = ((tx.toDouble() / n - cx) * ppw + size / 2.0).toFloat(); val oy = ((ty.toDouble() / n - cy) * ppw + size / 2.0).toFloat()
            c.save(); c.clipRect(ox - 0.5f, oy - 0.5f, ox + scale + 0.5f, oy + scale + 0.5f)
            for (kind in listOf(MapKind.GREEN, MapKind.WATER, MapKind.BUILDING)) {
                if (kind == MapKind.BUILDING && zoom < 15) continue
                p.color = when (kind) { MapKind.WATER -> style.water; MapKind.GREEN -> style.green; else -> style.building }
                val fill = Path().apply { fillType = Path.FillType.EVEN_ODD }
                for (f in feats) if (f.kind == kind && f.polygon) add(fill, f, ox, oy, scale)
                p.style = Paint.Style.FILL; c.drawPath(fill, p)
                if (kind == MapKind.WATER) {
                    val l = Path(); for (f in feats) if (f.kind == kind && !f.polygon) add(l, f, ox, oy, scale)
                    p.style = Paint.Style.STROKE; p.strokeWidth = 2 * density; c.drawPath(l, p)
                }
            }
            c.restore()
            for (f in feats) {
                if (f.kind < MapKind.PATH) continue
                val nm = f.name
                if (nm != null) label(f, nm, tx, ty, n, labels) else add(paths.getOrPut(f.kind) { Path() }, f, ox, oy, scale)
            }
        }
        p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND
        val grow = 2.0.pow((zoom - 16) * 0.75).toFloat().coerceIn(0.25f, 2.2f) * density
        paths[MapKind.RAIL]?.let { p.color = style.rail; p.strokeWidth = 2.5f * grow; c.drawPath(it, p) }
        val order = MapKind.entries.filter { it in MapKind.PATH..MapKind.RACEWAY && width(it) * 2.0.pow(zoom - 16) > 0.35 }
        for (k in order) if (k >= MapKind.MINOR) paths[k]?.let { p.color = style.casing; p.strokeWidth = (width(k) + 2.4f) * grow; c.drawPath(it, p) }
        for (k in order) paths[k]?.let {
            p.color = when { k >= MapKind.PRIMARY -> style.major; k >= MapKind.TERTIARY -> style.mid; else -> style.minor }
            if (k == MapKind.PATH) p.alpha = 90
            p.strokeWidth = width(k) * grow; c.drawPath(it, p)
        }
        Raster(bmp, cx, cy, ppw, zoom, style, labels.values.sortedByDescending { it.rank }, got.all { it.third != null })
    }

    private fun width(k: MapKind) = when (k) {
        MapKind.MOTORWAY, MapKind.TRUNK -> 9f; MapKind.RACEWAY -> 10f; MapKind.PRIMARY -> 8f; MapKind.SECONDARY -> 7f
        MapKind.TERTIARY -> 6f; MapKind.MINOR -> 4.5f; MapKind.SERVICE -> 2.5f; else -> 1.4f
    }

    private fun add(path: Path, f: MapFeature, ox: Float, oy: Float, s: Float) {
        for (a in f.parts) {
            path.moveTo(ox + a[0] * s, oy + a[1] * s)
            var i = 2
            while (i < a.size - 1) { path.lineTo(ox + a[i] * s, oy + a[i + 1] * s); i += 2 }
            if (f.polygon) path.close()
        }
    }

    private fun label(f: MapFeature, name: String, tx: Int, ty: Int, n: Int, out: MutableMap<String, RoadLabel>) {
        val a = f.parts.maxByOrNull { it.size } ?: return
        val m = a.size / 4 * 2
        val x = a[m]; val y = a[m + 1]
        if (x !in 0f..1f || y !in 0f..1f) return
        val key = "$name/$tx/$ty"
        if ((out[key]?.rank ?: -1) < f.kind.ordinal) out[key] = RoadLabel(name, (tx + x.toDouble()) / n, (ty + y.toDouble()) / n, f.kind.ordinal)
    }
}
