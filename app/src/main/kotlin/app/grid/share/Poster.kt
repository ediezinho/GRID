package app.grid.share

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.PathParser
import app.grid.R
import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import app.grid.core.model.*
import app.grid.core.telemetry.AccelTimer
import app.grid.core.trip.TripLog
import app.grid.core.trip.TripSum
import app.grid.map.MapPainter
import app.grid.map.MapStyle
import app.grid.map.Raster
import app.grid.map.TileStore
import app.grid.ui.LogoPath
import app.grid.ui.duration
import app.grid.ui.money
import app.grid.ui.niceStep
import app.grid.ui.num
import kotlin.math.*

enum class Piece(val label: String) { LOGO("Logo"), TITLE("Título"), STATS("Números"), MAP("Mapa"), ROUTE("Só o traçado"), CHART("Gráfico"), ACCEL("Arrancada") }
enum class Backdrop(val label: String) { DARK("Escuro"), LIGHT("Claro"), COLOR("Cor"), MAP("Mapa"), PHOTO("Foto"), VIDEO("Vídeo"), CLEAR("Transparente") }
enum class ChartOf(val label: String, val unit: String, val get: (TripPoint) -> Float?) { SPEED("Velocidade", "km/h", { it.speed }), RPM("Rotação", "rpm", { it.rpm }), POWER("Potência", "cv", { it.power }), KML("Consumo", "km/L", { it.kml }) }

/** Ajuste feito com os dedos: deslocamento em pixels da imagem final e escala. */
data class Move(val dx: Float = 0f, val dy: Float = 0f, val scale: Float = 1f)

data class PosterSpec(
    val format: ShareFormat = ShareFormat.STORY, val backdrop: Backdrop = Backdrop.DARK, val pieces: Set<Piece> = setOf(Piece.LOGO, Piece.TITLE, Piece.STATS, Piece.MAP),
    val infos: List<ShareInfo> = listOf(ShareInfo.KM, ShareInfo.TIME, ShareInfo.AVG), val title: String = "", val subtitle: String = "",
    val accent: Int = Color.CYAN, val chart: ChartOf = ChartOf.SPEED, val hideEnds: Boolean = true,
) {
    /** Texto claro sobre fundo escuro, e o contrário. Na cor de destaque depende de quão clara ela é. */
    val light get() = when (backdrop) { Backdrop.LIGHT -> false; Backdrop.COLOR -> Color.luminance(accent) < 0.35f; else -> true }
    /** Com o mapa de fundo o caminho já está nele. */
    val shown get() = if (backdrop == Backdrop.MAP) pieces - Piece.MAP - Piece.ROUTE else pieces
}

/** Dados de um ou vários trajetos, já sem os pontos perto de casa quando pedido. */
class PosterData(trips: List<TripMeta>, val legs: List<List<TripPoint>>) {
    val sum = TripSum(trips)
    private val whole = legs.map { l -> l.filter { it.lat != null && it.lon != null } }.filter { it.size > 1 }
    private val safe by lazy { TripLog.hideEnds(whole, HIDE_M).flatMap(TripLog::legs) }
    private val shown by lazy { whole.flatMap(TripLog::legs) }
    fun path(hide: Boolean) = if (hide) safe else shown
    fun has(p: Piece, hide: Boolean) = when (p) { Piece.MAP, Piece.ROUTE -> path(hide).isNotEmpty(); Piece.CHART -> legs.any { it.size > 1 }; Piece.ACCEL -> sum.accel.isNotEmpty(); else -> true }
    fun has(c: ChartOf) = legs.any { l -> l.count { c.get(it) != null } > 1 }
    fun value(i: ShareInfo): Pair<String, String>? = when (i) {
        ShareInfo.KM -> num(sum.km, 1) to "km"; ShareInfo.TIME -> duration(sum.ms) to ""; ShareInfo.AVG -> num(sum.avg, 0) to "km/h"; ShareInfo.TOP -> num(sum.top, 0) to "km/h"
        ShareInfo.KML -> sum.kml?.let { num(it, 1) to "km/L" }; ShareInfo.LITERS -> sum.liters.takeIf { it > 0.01 }?.let { num(it, 1) to "L" }; ShareInfo.COST -> sum.cost.takeIf { it > 0.01 }?.let { money(it) to "" }
        ShareInfo.COUNT -> "${sum.counted.size}" to ""
    }
    companion object { const val HIDE_M = 300.0 }
}

class PosterType(ctx: Context) {
    val regular: Typeface = ResourcesCompat.getFont(ctx, R.font.saira_regular) ?: Typeface.DEFAULT
    val semi: Typeface = ResourcesCompat.getFont(ctx, R.font.saira_semibold) ?: Typeface.DEFAULT_BOLD
    val bold: Typeface = ResourcesCompat.getFont(ctx, R.font.saira_bold) ?: Typeface.DEFAULT_BOLD
}

/** Enquadra o caminho num retângulo da imagem. */
class MapView(points: List<List<TripPoint>>, val rect: RectF, inset: Float, val density: Float = 2.4f) {
    private val x0 = points.minOf { l -> l.minOf { Geo.mercX(it.lon!!) } }; private val x1 = points.maxOf { l -> l.maxOf { Geo.mercX(it.lon!!) } }
    private val y0 = points.minOf { l -> l.minOf { Geo.mercY(it.lat!!) } }; private val y1 = points.maxOf { l -> l.maxOf { Geo.mercY(it.lat!!) } }
    val zoom = (ln(min((rect.width() - 2 * inset) / max(x1 - x0, 1e-9), (rect.height() - 2 * inset) / max(y1 - y0, 1e-9)) / 256 / density) / ln(2.0)).coerceIn(3.0, 17.0)
    val ppw = MapPainter.worldPx(zoom, density)
    private val cx = (x0 + x1) / 2; private val cy = (y0 + y1) / 2
    fun x(lon: Double) = (rect.centerX() + (Geo.mercX(lon) - cx) * ppw).toFloat()
    fun y(lat: Double) = (rect.centerY() + (Geo.mercY(lat) - cy) * ppw).toFloat()
    /** Coordenada do ponto (px, py) da imagem. */
    fun geo(px: Float, py: Float): GeoPoint {
        val mx = cx + (px - rect.centerX()) / ppw; val my = cy + (py - rect.centerY()) / ppw
        return GeoPoint(Math.toDegrees(atan(sinh(PI * (1 - 2 * my)))), mx * 360 - 180)
    }
}

/**
 * A imagem do trajeto. Tudo é medido em pixels da imagem final (1080 de largura), e a prévia só desenha o mesmo em
 * escala menor: o que se vê é o que sai.
 */
class Poster(val spec: PosterSpec, val data: PosterData, private val type: PosterType) {
    val w = spec.format.w.toFloat(); val h = spec.format.h.toFloat()
    private val m = 72f
    // Nos stories o Instagram cobre o topo e o rodapé com os próprios botões.
    private val top = if (spec.format == ShareFormat.STORY) 215f else 66f; private val bottom = h - if (spec.format == ShareFormat.STORY) 270f else 66f
    private val ink = if (spec.light) Color.WHITE else 0xFF14171A.toInt()
    private val soft = if (spec.light) 0xC8FFFFFF.toInt() else 0xB014171A.toInt()
    private val hue = when { spec.backdrop == Backdrop.COLOR -> ink; !spec.light && Color.luminance(spec.accent) > 0.3f -> blend(spec.accent, Color.BLACK, 0.45f); spec.light && Color.luminance(spec.accent) < 0.12f -> blend(spec.accent, Color.WHITE, 0.4f); else -> spec.accent }
    private val panel = when { spec.backdrop == Backdrop.DARK -> 0xFF15181B.toInt(); spec.backdrop == Backdrop.LIGHT -> Color.WHITE; spec.light -> 0x9A0A0C0E.toInt(); else -> 0x38FFFFFF }
    private val media = spec.backdrop == Backdrop.PHOTO || spec.backdrop == Backdrop.VIDEO || spec.backdrop == Backdrop.CLEAR
    val style = MapStyle.of(spec.light)

    private fun text(size: Float, face: Typeface = type.regular, color: Int = ink) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = face; this.color = color; fontFeatureSettings = "tnum"; if (media) setShadowLayer(9f, 0f, 2f, 0x90000000.toInt()) }
    private fun fill(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }
    private fun stroke(c: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c; style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    private val low = spec.format != ShareFormat.STORY
    private val on = spec.shown.filter { data.has(it, spec.hideEnds) && !(it == Piece.ROUTE && Piece.MAP in spec.shown) }
    private val drawn = on.filter { it in listOf(Piece.MAP, Piece.ROUTE, Piece.CHART, Piece.ACCEL) }.sortedBy { it.ordinal }
    private val titles: List<String> = wrap(spec.title.trim(), text(66f, type.bold), w - 2 * m, if (spec.format == ShareFormat.SQUARE && drawn.size > 1) 1 else 2)
    private val stats = spec.infos.mapNotNull { i -> data.value(i)?.let { i to it } }
    private val statCols = when { stats.size == 1 -> 1; stats.size == 2 || stats.size == 4 && !low -> 2; low && (stats.size == 4 || stats.size > 6) -> 4; else -> 3 }
    private val statRow = if (spec.format == ShareFormat.SQUARE && stats.size > 4) 112f else 138f
    private val accel = data.sum.accel.sortedBy { AccelTimer.keys.indexOf(it.key) }.take(if (spec.format == ShareFormat.STORY) 5 else 3)

    private val clear = RectF()
    /** Onde cada peça fica por padrão: logo em cima, texto embaixo e o desenho no espaço que sobra. */
    val places: Map<Piece, RectF> = buildMap {
        var y0 = top; var y1 = bottom
        if (Piece.LOGO in on) { put(Piece.LOGO, RectF(m, y0, m + 56f * LogoPath.WIDTH / 100f, y0 + 56f)); y0 += 56f + 40f }
        if (Piece.STATS in on && stats.isNotEmpty()) { val hh = ceil(stats.size / statCols.toFloat()) * statRow - 14f; put(Piece.STATS, RectF(m, y1 - hh, w - m, y1)); y1 -= hh + 34f }
        if (Piece.TITLE in on && (titles.isNotEmpty() || spec.subtitle.isNotBlank())) { val hh = titles.size * 74f + if (spec.subtitle.isNotBlank()) 48f else 0f; put(Piece.TITLE, RectF(m, y1 - hh, w - m, y1)); y1 -= hh + 40f }
        // Em formatos baixos o gráfico e as arrancadas dividem a mesma linha.
        val rows = if (low && Piece.CHART in drawn && Piece.ACCEL in drawn) (drawn - Piece.CHART - Piece.ACCEL).map { listOf(it) } + listOf(listOf(Piece.CHART, Piece.ACCEL)) else drawn.map { listOf(it) }
        if (rows.isNotEmpty()) {
            val gap = 30f; val room = y1 - y0 - gap * (rows.size - 1); val draw = rows.count { it[0] == Piece.MAP || it[0] == Piece.ROUTE }
            val want = rows.map { l -> l.maxOf { when (it) { Piece.CHART -> if (draw > 0) 330f else 470f; Piece.ACCEL -> 44f + accel.size * 82f; else -> 0f } } }
            // Peças demais para o formato: todas encolhem na mesma medida em vez de se sobrepor.
            val fixed = want.sum(); val free = if (draw == 0 && spec.backdrop == Backdrop.MAP && data.has(Piece.MAP, spec.hideEnds)) min(320f, room * 0.4f) else min(draw * 260f, room * 0.5f)
            val k = if (fixed > 0) ((room - free) / fixed).coerceAtMost(1f) else 1f
            val each = if (draw > 0) (room - fixed * k) / draw else 0f
            var y = if (draw > 0) y0 else y1 - fixed * k - gap * (rows.size - 1)
            rows.forEachIndexed { i, l ->
                val hh = if (want[i] == 0f) each else want[i] * k
                if (l.size == 1) put(l[0], RectF(m, y, w - m, y + hh)) else { val cut = m + (w - 2 * m) * 0.56f; put(l[0], RectF(m, y, cut - 12f, y + hh)); put(l[1], RectF(cut + 12f, y, w - m, y + hh)) }
                y += hh + gap
            }
        }
        clear.set(m, y0, w - m, y1)
    }

    private val geo = data.path(spec.hideEnds)
    val mapView: MapView? = when { geo.isEmpty() -> null; spec.backdrop == Backdrop.MAP -> MapView(geo, if (places.keys.any { it == Piece.CHART || it == Piece.ACCEL }) RectF(clear.left, clear.top, clear.right, (min(places[Piece.CHART]?.top ?: h, places[Piece.ACCEL]?.top ?: h) - 30f).coerceAtLeast(clear.top + 120f)) else clear, 40f)
        else -> places[Piece.MAP]?.let { MapView(geo, it, 70f) } }
    private val routeView = places[Piece.ROUTE]?.let { if (geo.isEmpty()) null else MapView(geo, it, 24f) }
    private val mapLines = mapView?.let { colored(it, if (spec.light) 0xFF56616A.toInt() else 0xFF8B949B.toInt()) }
    private val routeLines = routeView?.let { colored(it, if (spec.light) 0xFFFFFFFF.toInt() else 0xFF8B949B.toInt()) }

    /** Mapa pintado para esta imagem. null quando nada nela mostra o mapa. */
    suspend fun paintMap(tiles: TileStore): Raster? {
        val v = mapView ?: return null
        val area = if (spec.backdrop == Backdrop.MAP) RectF(0f, 0f, w, h) else v.rect
        return MapPainter.paint(tiles, v.geo(area.centerX(), area.centerY()), v.zoom, v.density, ceil(max(area.width(), area.height())).toInt() + 2, style)
    }

    private fun colored(v: MapView, slow: Int): List<Pair<Path, Int>> {
        val paths = List(6) { Path() }; val topV = max(20f, geo.maxOf { l -> l.maxOf { it.speed ?: 0f } })
        for (leg in geo) for (i in 1 until leg.size) {
            val a = leg[i - 1]; val b = leg[i]; val p = paths[((b.speed ?: 0f) / topV * 5.99f).toInt().coerceIn(0, 5)]
            p.moveTo(v.x(a.lon!!), v.y(a.lat!!)); p.lineTo(v.x(b.lon!!), v.y(b.lat!!))
        }
        return paths.mapIndexed { i, p -> p to blend(slow, hue, 0.3f + 0.7f * i / 5f) }
    }

    private val logo by lazy { LogoPath.letters.map { PathParser.createPathFromPathData(it) } }

    // ---- desenho ----

    /** Fundo sem a foto ou o vídeo, que entram por baixo. */
    fun backdrop(c: Canvas, map: Raster?) {
        when (spec.backdrop) {
            Backdrop.DARK -> c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, 0xFF1A1E22.toInt(), 0xFF07090A.toInt(), Shader.TileMode.CLAMP) })
            Backdrop.LIGHT -> c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, 0xFFF7F8F9.toInt(), 0xFFDDE0E3.toInt(), Shader.TileMode.CLAMP) })
            Backdrop.COLOR -> c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, w * 0.4f, h, spec.accent, blend(spec.accent, Color.BLACK, 0.28f), Shader.TileMode.CLAMP) })
            Backdrop.MAP -> { c.drawColor(style.ground); map?.let { c.drawBitmap(it.bitmap, w / 2 - it.bitmap.width / 2f, h / 2 - it.bitmap.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG)) }; shade(c, style.ground, 0.9f); route(c, mapView, mapLines, true); if (map != null) credit(c, w - 18f, h - 16f) }
            Backdrop.PHOTO, Backdrop.VIDEO -> shade(c, Color.BLACK, 0.62f)
            Backdrop.CLEAR -> Unit
        }
    }

    /** Escurece topo e rodapé, onde ficam os textos, e deixa o meio da foto limpo. */
    private fun shade(c: Canvas, color: Int, k: Float) {
        val full = Color.argb((255 * k).toInt(), Color.red(color), Color.green(color), Color.blue(color)); val none = Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))
        c.drawRect(0f, 0f, w, h * 0.3f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h * 0.3f, blend(none, full, 0.85f), none, Shader.TileMode.CLAMP) })
        val from = min(h * 0.55f, (places[Piece.TITLE] ?: places[Piece.STATS])?.top?.minus(220f) ?: h * 0.7f)
        c.drawRect(0f, from, w, h, Paint().apply { shader = LinearGradient(0f, from, 0f, h, intArrayOf(none, blend(none, full, 0.8f), full), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP) })
    }

    fun pieces(c: Canvas, map: Raster?, moves: Map<Piece, Move>) { for ((p, r) in places) { c.save(); moves[p]?.let { m -> c.translate(m.dx, m.dy); c.scale(m.scale, m.scale, r.centerX(), r.centerY()) }; draw(c, p, r, map); c.restore() } }

    fun boxOf(p: Piece, mv: Move?): RectF? = places[p]?.let { r -> val k = mv?.scale ?: 1f; RectF(r.centerX() - r.width() / 2 * k, r.centerY() - r.height() / 2 * k, r.centerX() + r.width() / 2 * k, r.centerY() + r.height() / 2 * k).apply { offset(mv?.dx ?: 0f, mv?.dy ?: 0f) } }

    private fun draw(c: Canvas, p: Piece, r: RectF, map: Raster?) = when (p) {
        Piece.LOGO -> { c.save(); c.translate(r.left, r.top); c.scale(0.56f, 0.56f); logo.forEach { l -> c.drawPath(l, fill(ink)) }; c.restore() }
        Piece.TITLE -> {
            var y = r.top
            for (l in titles) { c.drawText(l, r.left, y + 60f, text(66f, type.bold)); y += 74f }
            if (spec.subtitle.isNotBlank()) { val t = text(33f, type.regular, soft); c.drawText(TextUtils.ellipsize(spec.subtitle, t, r.width(), TextUtils.TruncateAt.END).toString(), r.left, y + 36f, t) }
            Unit
        }
        Piece.STATS -> stats.forEachIndexed { i, (info, v) ->
            val cw = r.width() / statCols; val x = r.left + i % statCols * cw; val y = r.top + i / statCols * statRow; val room = cw - 22f; val q = statRow / 138f
            c.drawText(info.label, x, y + 30f * q, text(30f * q, type.regular, soft))
            val big = text(76f * q, type.bold); val small = text(34f * q, type.semi, soft); val uw = if (v.second.isEmpty()) 0f else small.measureText(" " + v.second)
            val bw = big.measureText(v.first); if (bw + uw > room) { val k = room / (bw + uw); big.textSize *= k; small.textSize *= k }
            c.drawText(v.first, x, y + 106f * q, big); if (uw > 0) c.drawText(" " + v.second, x + big.measureText(v.first), y + 106f * q, small)
        }
        Piece.MAP -> {
            c.save(); c.clipPath(Path().apply { addRoundRect(r, 34f, 34f, Path.Direction.CW) }); c.drawColor(style.ground)
            map?.let { c.drawBitmap(it.bitmap, r.centerX() - it.bitmap.width / 2f, r.centerY() - it.bitmap.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG)) }
            route(c, mapView, mapLines, true); if (map != null) credit(c, r.right - 16f, r.bottom - 14f); c.restore()
        }
        Piece.ROUTE -> route(c, routeView, routeLines, false)
        Piece.CHART -> chart(c, r)
        Piece.ACCEL -> {
            c.drawRoundRect(r, 34f, 34f, fill(panel)); val row = (r.height() - 44f) / accel.size
            accel.forEachIndexed { i, a ->
                val y = r.top + 22f + row * i; val k = min(row / 82f, r.width() / 620f).coerceIn(0.45f, 1f); val base = y + row / 2 + 17f * k
                if (i > 0) c.drawLine(r.left + 36f, y, r.right - 36f, y, stroke(soft and 0x00FFFFFF or 0x30000000, 2f))
                c.drawText(AccelTimer.label(a.key).replace("-", " a "), r.left + 36f, base, text(38f * k, type.semi, soft))
                c.drawText("${num(a.seconds, 2)} s", r.right - 36f, base + 4f * k, text(54f * k, type.bold).apply { textAlign = Paint.Align.RIGHT })
            }
        }
    }

    private fun route(c: Canvas, v: MapView?, lines: List<Pair<Path, Int>>?, onMap: Boolean) {
        if (v == null || lines == null) return
        val width = if (onMap) 12f else 15f
        if (onMap || media) { val k = stroke(if (onMap && !spec.light) 0xD0FFFFFF.toInt() else 0x80000000.toInt(), width + 8f); lines.forEach { c.drawPath(it.first, k) } }
        lines.forEach { (p, col) -> c.drawPath(p, stroke(col, width)) }
        // Sem as pontas de verdade não há largada nem chegada para marcar.
        if (!spec.hideEnds) for ((q, col) in listOf(geo.first().first() to 0xFF17B45B.toInt(), geo.last().last() to 0xFFF2141E.toInt())) { val x = v.x(q.lon!!); val y = v.y(q.lat!!); c.drawCircle(x, y, 17f, fill(Color.WHITE)); c.drawCircle(x, y, 12f, fill(col)) }
    }

    private fun credit(c: Canvas, right: Float, bottom: Float) = c.drawText("© OpenStreetMap", right, bottom, TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f; typeface = type.regular; color = soft; textAlign = Paint.Align.RIGHT; setShadowLayer(6f, 0f, 0f, this@Poster.style.ground) })

    /** Uma série por imagem: área com linha de 4 px, três linhas de referência e só o pico com número. */
    private fun chart(c: Canvas, r: RectF) {
        c.drawRoundRect(r, 34f, 34f, fill(panel))
        val k = (r.height() / 330f).coerceIn(0.6f, 1.15f); val flat = text(25f * k, type.regular, soft).apply { clearShadowLayer() }
        c.drawText("${spec.chart.label} (${spec.chart.unit})", r.left + 36f, r.top + 50f * k, text(30f * k, type.semi, ink).apply { clearShadowLayer() })
        val legs = data.legs.filter { it.size > 1 }; val total = legs.sumOf { (it.last().t - it.first().t).toDouble() }.coerceAtLeast(1.0)
        val peak = legs.maxOfOrNull { l -> l.maxOf { spec.chart.get(it) ?: 0f } } ?: 0f
        val step = niceStep(peak.toDouble().coerceAtLeast(1.0), 3); val hi = (ceil(peak / step) * step).coerceAtLeast(step).toFloat()
        val marks = generateSequence(0.0) { it + step }.takeWhile { it <= hi + 1e-6 }.toList()
        val lw = marks.maxOf { flat.measureText(num(it, 0)) }
        val box = RectF(r.left + 36f + lw + 16f, r.top + 86f * k, r.right - 36f, r.bottom - 58f * k)
        for (v in marks) { val y = box.bottom - box.height() * (v / hi).toFloat(); c.drawLine(box.left, y, box.right, y, stroke(soft and 0x00FFFFFF or 0x2C000000, 2f)); c.drawText(num(v, 0), box.left - 14f, y + 9f * k, Paint(flat).apply { textAlign = Paint.Align.RIGHT }) }
        var t0 = 0.0; val line = Path(); val area = Path(); var px = 0f; var py = Float.MAX_VALUE
        for (l in legs) {
            // Um pico por coluna de 3 px: trajetos de horas continuam leves e sem perder a máxima.
            val cols = TreeMapF(); for (p in l) { val v = spec.chart.get(p) ?: continue; cols.add(((t0 + p.t - l.first().t) / total * box.width() / 3).toInt(), v) }
            var first = Float.NaN; var x = 0f
            cols.each { q, v -> x = box.left + q * 3f; val y = box.bottom - box.height() * (v / hi).coerceIn(0f, 1f); if (first.isNaN()) { first = x; line.moveTo(x, y); area.moveTo(x, box.bottom); area.lineTo(x, y) } else { line.lineTo(x, y); area.lineTo(x, y) }; if (y < py) { py = y; px = x } }
            if (!first.isNaN()) { area.lineTo(x, box.bottom); area.close() }
            t0 += l.last().t - l.first().t
        }
        c.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, box.top, 0f, box.bottom, hue and 0x00FFFFFF or 0x66000000, hue and 0x00FFFFFF or 0x08000000, Shader.TileMode.CLAMP) })
        c.drawPath(line, stroke(hue, 4f))
        if (py < Float.MAX_VALUE) {
            c.drawCircle(px, py, 10f, fill(if (Color.alpha(panel) == 255) panel else Color.BLACK)); c.drawCircle(px, py, 7f, fill(hue))
            val s = num(peak.toDouble(), 0); val t = text(30f * k, type.bold).apply { clearShadowLayer() }; val tw = t.measureText(s)
            c.drawText(s, if (px + 16f + tw > box.right) px - 16f - tw else px + 16f, max(py + 4f, box.top + 6f), t)
        }
        c.drawText("0 min", box.left, r.bottom - 22f * k, flat); c.drawText(duration(total.toLong()), box.right, r.bottom - 22f * k, Paint(flat).apply { textAlign = Paint.Align.RIGHT })
    }

    private class TreeMapF { private val m = java.util.TreeMap<Int, Float>(); fun add(k: Int, v: Float) { m[k] = max(v, m[k] ?: 0f) }; fun each(f: (Int, Float) -> Unit) = m.forEach { (k, v) -> f(k, v) } }

    /** Imagem final. Sem mídia, serve de camada para pôr sobre o vídeo. */
    fun render(map: Raster?, moves: Map<Piece, Move>, photo: Bitmap?, bg: Move): Bitmap {
        val b = Bitmap.createBitmap(spec.format.w, spec.format.h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        if (photo != null) media(c, photo, bg) else if (spec.backdrop == Backdrop.PHOTO) c.drawColor(0xFF14171A.toInt())
        backdrop(c, map); pieces(c, map, moves); return b
    }
    fun media(c: Canvas, photo: Bitmap, bg: Move) {
        val k = cover(photo.width.toFloat(), photo.height.toFloat()) * bg.scale; val pw = photo.width * k; val ph = photo.height * k
        c.drawBitmap(photo, null, RectF(w / 2 - pw / 2 + bg.dx, h / 2 - ph / 2 + bg.dy, w / 2 + pw / 2 + bg.dx, h / 2 + ph / 2 + bg.dy), Paint(Paint.FILTER_BITMAP_FLAG))
    }
    private fun cover(iw: Float, ih: Float) = max(w / iw, h / ih)
    /** A foto pode ser ampliada e arrastada, mas nunca deixa borda vazia. */
    fun keep(bg: Move, iw: Int, ih: Int): Move {
        val s = bg.scale.coerceIn(1f, 5f); val k = cover(iw.toFloat(), ih.toFloat()) * s; val mx = (iw * k - w).coerceAtLeast(0f) / 2; val my = (ih * k - h).coerceAtLeast(0f) / 2
        return Move(bg.dx.coerceIn(-mx, mx), bg.dy.coerceIn(-my, my), s)
    }

    companion object {
        fun blend(a: Int, b: Int, t: Float): Int {
            fun m(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
            return Color.argb(m(Color.alpha(a), Color.alpha(b)), m(Color.red(a), Color.red(b)), m(Color.green(a), Color.green(b)), m(Color.blue(a), Color.blue(b)))
        }
        private fun wrap(s: String, p: TextPaint, width: Float, lines: Int): List<String> {
            if (s.isEmpty()) return emptyList()
            val out = ArrayList<String>(); var rest = s
            while (rest.isNotEmpty() && out.size < lines) {
                if (out.size == lines - 1) { out += TextUtils.ellipsize(rest, p, width, TextUtils.TruncateAt.END).toString(); break }
                val n = p.breakText(rest, true, width, null)
                if (n >= rest.length) { out += rest; break }
                val cut = rest.lastIndexOf(' ', n).takeIf { it > 0 } ?: n.coerceAtLeast(1)
                out += rest.substring(0, cut).trim(); rest = rest.substring(cut).trim()
            }
            return out
        }
    }
}
