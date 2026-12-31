package app.grid.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import app.grid.map.MapPainter
import app.grid.map.MapStyle
import app.grid.map.Raster
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.*

class MapLine(val points: List<GeoPoint>, val color: Color, val width: Float, val glow: Boolean = false)
class MapDot(val at: GeoPoint, val color: Color, val label: String? = null)

private class Pose(var x: Double, var y: Double, var head: Double, var bearing: Double)

/** Linha geográfica convertida para os pixels da imagem do mapa. Montar isso a cada quadro travaria aparelhos fracos. */
private fun pathOn(r: Raster?, legs: List<List<GeoPoint>>): Path? {
    if (r == null || legs.none { it.size > 1 }) return null
    val p = Path(); val half = r.bitmap.width / 2.0
    for (pts in legs) if (pts.size > 1) pts.forEachIndexed { i, g ->
        val x = ((Geo.mercX(g.lon) - r.cx) * r.pxPerWorld + half).toFloat(); val y = ((Geo.mercY(g.lat) - r.cy) * r.pxPerWorld + half).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    return p
}

private fun DrawScope.line(p: Path?, color: Color, width: Float, glow: Boolean) {
    if (p == null) return
    if (glow) drawPath(p, color.copy(alpha = 0.28f), style = Stroke(width * 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(p, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** O carro: triângulo na cor do piloto. */
fun DrawScope.carMarker(o: Offset, heading: Float, color: Color, s: Float) = rotate(heading, o) {
    val p = Path().apply { moveTo(o.x, o.y - s); lineTo(o.x + s * 0.74f, o.y + s * 0.8f); lineTo(o.x, o.y + s * 0.42f); lineTo(o.x - s * 0.74f, o.y + s * 0.8f); close() }
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.4f), Color.Transparent), o, s * 2.1f), s * 2.1f, o)
    drawPath(p, Color.Black.copy(alpha = 0.7f), style = Stroke(s * 0.42f, join = StrokeJoin.Round))
    drawPath(p, color); drawPath(p, Color.White, style = Stroke(s * 0.13f, join = StrokeJoin.Round))
}

/** Minimapa que segue o carro. */
@Composable
fun MiniMap(zoom: Float, headingUp: Boolean, accent: Color, modifier: Modifier = Modifier, extra: List<MapLine> = emptyList(), ghost: GeoPoint? = null, labels: Boolean = true) {
    val g = LocalGraph.current; val c = LocalColors.current; val density = LocalDensity.current.density
    val fix by g.drive.fix.collectAsState(); val version by g.drive.trailVersion.collectAsState()
    val style = remember(c.dark) { MapStyle.of(c.dark) }
    val m = rememberTextMeasurer(64)
    var raster by remember { mutableStateOf<Raster?>(null) }
    var frame by remember { mutableLongStateOf(0L) }
    val pose = remember { Pose(Double.NaN, 0.0, 0.0, 0.0) }
    BoxWithConstraints(modifier.clipToBounds().background(Color(style.ground))) {
        val w = constraints.maxWidth; val h = constraints.maxHeight
        val f = fix
        if (f == null || w == 0 || h == 0) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Procurando GPS", color = c.dim, fontSize = 13.sp) }
            return@BoxWithConstraints
        }
        val view = remember(w, h) { hypot(w.toFloat(), h * 1.25f) }
        val size = (view * 1.35f).toInt().coerceAtMost(1900)
        LaunchedEffect(zoom, size, style) {
            // Repinta quando o carro se aproxima da borda da imagem, ou quando faltou algum tile.
            while (true) {
                val at = g.drive.fix.value?.point ?: f.point
                val r = raster
                val off = if (r == null) Double.MAX_VALUE else hypot((Geo.mercX(at.lon) - r.cx) * r.pxPerWorld, (Geo.mercY(at.lat) - r.cy) * r.pxPerWorld)
                val same = r != null && r.zoom == zoom.toDouble() && r.style == style && r.bitmap.width == size
                if (!same || off > (size - view) / 2 * 0.8 || !r!!.complete) try {
                    raster = withContext(Dispatchers.Default) { MapPainter.paint(g.tiles, at, zoom.toDouble(), density, size, style) }
                } catch (e: CancellationException) { throw e } catch (e: Throwable) { android.util.Log.w("PITDASH", "mapa", e) }
                delay(if (raster?.complete == true) 250 else 2500)
            }
        }
        LaunchedEffect(headingUp) {
            // O GPS chega 1 vez por segundo; entre um ponto e outro a posição é suavizada quadro a quadro.
            var last = 0L
            while (true) withFrameNanos { t ->
                val dt = if (last == 0L) 0.016 else ((t - last) / 1e9).coerceIn(0.0, 0.1); last = t
                val n = g.drive.fix.value ?: return@withFrameNanos
                val age = ((g.drive.now() - n.t) / 1000.0).coerceIn(0.0, 1.2); val run = n.speed / 3.6 * age; val a = Math.toRadians(n.heading)
                val u = Geo.metersPerWorldUnit(n.point.lat)
                val tx = Geo.mercX(n.point.lon) + sin(a) * run / u; val ty = Geo.mercY(n.point.lat) - cos(a) * run / u
                if (pose.x.isNaN() || hypot(tx - pose.x, ty - pose.y) * u > 300) { pose.x = tx; pose.y = ty; pose.head = n.heading; pose.bearing = if (headingUp) n.heading else 0.0 }
                val k = 1 - exp(-dt * 5); val dx = (tx - pose.x) * k; val dy = (ty - pose.y) * k
                val dh = Geo.angleDiff(pose.head, n.heading) * k; val db = Geo.angleDiff(pose.bearing, if (headingUp) n.heading else 0.0) * (1 - exp(-dt * 3))
                // Parado não redesenha: economiza GPU e bateria.
                if (hypot(dx, dy) * u > 0.01 || abs(dh) > 0.02 || abs(db) > 0.02) { pose.x += dx; pose.y += dy; pose.head += dh; pose.bearing += db; frame = t }
            }
        }
        val trail = remember(version) { g.drive.trail.legs().let { l -> if (l.sumOf { it.size } > 3000) l.map { Geo.simplify(it, 5.0) } else l } }
        val trailPath = remember(raster, trail) { pathOn(raster, trail) }
        val extraPaths = remember(raster, extra) { extra.map { it to pathOn(raster, listOf(it.points)) } }
        Canvas(Modifier.fillMaxSize()) {
            frame // observa o quadro
            val r = raster ?: return@Canvas
            if (pose.x.isNaN()) return@Canvas
            val o = Offset(this.size.width / 2, this.size.height * if (headingUp) 0.64f else 0.5f)
            val half = r.bitmap.width / 2f
            val px = ((pose.x - r.cx) * r.pxPerWorld).toFloat(); val py = ((pose.y - r.cy) * r.pxPerWorld).toFloat()
            withTransform({ rotate(-pose.bearing.toFloat(), o); translate(o.x - half - px, o.y - half - py) }) {
                drawImage(r.bitmap.asImageBitmap())
                extraPaths.forEach { (l, p) -> line(p, l.color, l.width, l.glow) }
                line(trailPath, accent, 4.dp.toPx(), glow = true)
                ghost?.let { q ->
                    val at = Offset(((Geo.mercX(q.lon) - r.cx) * r.pxPerWorld + half).toFloat(), ((Geo.mercY(q.lat) - r.cy) * r.pxPerWorld + half).toFloat())
                    drawCircle(Color.White, 8.dp.toPx(), at, style = Stroke(2.5.dp.toPx())); drawCircle(Color.White.copy(alpha = 0.5f), 4.dp.toPx(), at)
                }
            }
            if (labels && min(this.size.width, this.size.height) > 230.dp.toPx()) {
                val used = ArrayList<androidx.compose.ui.geometry.Rect>(); val names = HashSet<String>()
                val b = Math.toRadians(-pose.bearing)
                for (l in r.labels) {
                    if (used.size >= 9) break
                    if (l.text in names) continue
                    val dx = (l.wx - pose.x) * r.pxPerWorld; val dy = (l.wy - pose.y) * r.pxPerWorld
                    val x = (o.x + dx * cos(b) - dy * sin(b)).toFloat(); val y = (o.y + dx * sin(b) + dy * cos(b)).toFloat()
                    if (x !in 40f..this.size.width - 40f || y !in 30f..this.size.height - 24f) continue
                    val t = m.measure(l.text, TextStyle(fontFamily = Saira, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, color = Color(style.label)), maxLines = 1)
                    val box = androidx.compose.ui.geometry.Rect(Offset(x - t.size.width / 2f - 8, y - t.size.height / 2f - 4), Size(t.size.width + 16f, t.size.height + 8f))
                    if (box.left < 0 || box.right > this.size.width || used.any { it.overlaps(box) } || box.contains(o)) continue
                    used += box; names += l.text
                    drawRoundRect(Color(style.halo), box.topLeft, box.size, androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()))
                    drawText(t, topLeft = Offset(x - t.size.width / 2f, y - t.size.height / 2f))
                }
            }
            carMarker(o, (pose.head - pose.bearing).toFloat(), accent, 11.dp.toPx())
        }
        // Norte na borda, como nos radares dos jogos.
        Canvas(Modifier.fillMaxSize()) {
            frame
            val a = Math.toRadians(-pose.bearing - 90); val cx = this.size.width / 2; val cy = this.size.height / 2; val pad = 13.dp.toPx()
            val dx = cos(a).toFloat(); val dy = sin(a).toFloat()
            val k = min((cx - pad) / max(abs(dx), 1e-3f), (cy - pad) / max(abs(dy), 1e-3f))
            val p = Offset(cx + dx * k, cy + dy * k)
            drawCircle(c.card.copy(alpha = 0.92f), 9.dp.toPx(), p)
            val t = m.measure("N", TextStyle(fontFamily = Saira, fontWeight = FontWeight.Bold, fontSize = 10.sp, color = c.accentText)); drawText(t, topLeft = Offset(p.x - t.size.width / 2f, p.y - t.size.height / 2f))
        }
        Attribution(Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun Attribution(modifier: Modifier) = Text("© OpenStreetMap", modifier.background(LocalColors.current.card.copy(alpha = 0.6f)).padding(horizontal = 4.dp), fontSize = 8.sp, lineHeight = 11.sp, color = LocalColors.current.dim)

/** Mapa parado que enquadra um trajeto. colors pinta trechos (ex.: por velocidade). */
@Composable
fun FitMap(points: List<GeoPoint>, lines: List<MapLine>, dots: List<MapDot>, modifier: Modifier = Modifier) {
    val g = LocalGraph.current; val c = LocalColors.current; val density = LocalDensity.current.density
    val style = remember(c.dark) { MapStyle.of(c.dark) }
    var raster by remember { mutableStateOf<Raster?>(null) }
    BoxWithConstraints(modifier.clipToBounds().background(Color(style.ground))) {
        val w = constraints.maxWidth; val h = constraints.maxHeight
        LaunchedEffect(points, w, h, style) {
            if (points.isEmpty() || w == 0 || h == 0) return@LaunchedEffect
            val x0 = points.minOf { it.lon }; val x1 = points.maxOf { it.lon }; val y0 = points.minOf { it.lat }; val y1 = points.maxOf { it.lat }
            val dx = Geo.mercX(x1) - Geo.mercX(x0); val dy = Geo.mercY(y0) - Geo.mercY(y1)
            val ppw = min(w * 0.82 / max(dx, 1e-9), h * 0.82 / max(dy, 1e-9))
            val zoom = (ln(ppw / 256 / density) / ln(2.0)).coerceIn(3.0, 17.0)
            repeat(4) {
                try { raster = withContext(Dispatchers.Default) { MapPainter.paint(g.tiles, GeoPoint((y0 + y1) / 2, (x0 + x1) / 2), zoom, density, max(w, h).coerceAtMost(2000), style) } }
                catch (e: CancellationException) { throw e } catch (e: Throwable) { android.util.Log.w("PITDASH", "mapa", e) }
                if (raster?.complete == true) return@LaunchedEffect
                delay(8500)
            }
        }
        val paths = remember(raster, lines) { lines.map { it to pathOn(raster, listOf(it.points)) } }
        Canvas(Modifier.fillMaxSize()) {
            val r = raster ?: return@Canvas; val half = r.bitmap.width / 2f
            translate(size.width / 2 - half, size.height / 2 - half) {
                drawImage(r.bitmap.asImageBitmap()); paths.forEach { (l, p) -> line(p, l.color, l.width, l.glow) }
                dots.forEach { d ->
                    val at = Offset(((Geo.mercX(d.at.lon) - r.cx) * r.pxPerWorld + half).toFloat(), ((Geo.mercY(d.at.lat) - r.cy) * r.pxPerWorld + half).toFloat())
                    drawCircle(Color.Black.copy(alpha = 0.6f), 8.dp.toPx(), at); drawCircle(d.color, 6.dp.toPx(), at); drawCircle(Color.White, 6.dp.toPx(), at, style = Stroke(1.5.dp.toPx()))
                }
            }
        }
        Attribution(Modifier.align(Alignment.BottomEnd))
    }
}
