package app.grid.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.grid.core.model.CardSpec
import app.grid.core.model.ChartKind
import app.grid.core.obd.S
import app.grid.core.obd.Sensors
import kotlinx.coroutines.delay
import kotlin.math.*

internal const val CHART_MAX = 8
/** O que já vem marcado ao criar o card. */
internal val ChartStart = listOf(S.RPM, S.V, S.THROTTLE, S.LOAD, S.COOLANT)

/** Uma cor por sensor nas linhas, sempre na mesma ordem. Conferidas sobre o card claro e o escuro, também para daltonismo. */
private val SeriesDark = listOf(0xFF338CED, 0xFFE76624, 0xFF00A888, 0xFFD28E05, 0xFFE24D8B, 0xFF0AAC23, 0xFF9887EF, 0xFFEB6263).map { Color(it) }
private val SeriesLight = listOf(0xFF257DE0, 0xFFF47230, 0xFF00B894, 0xFFF2A600, 0xFFEE7FAC, 0xFF008A17, 0xFF6A4CE2, 0xFFEC4647).map { Color(it) }

@Composable private fun sp(d: Dp): TextUnit = with(LocalDensity.current) { d.toSp() }

/** Pico e média do período, já na escala de cada sensor. NaN quando não há leitura. */
private class Marks(val peak: List<Float>, val mean: List<Float>)

/** Vários sensores num gráfico só. Cada um vai do mínimo ao máximo da própria escala; o número escrito é sempre o valor de verdade. */
@Composable
internal fun ChartCard(card: CardSpec, accent: Color, w: Dp, h: Dp) {
    val c = LocalColors.current; val g = LocalGraph.current; val defs = card.sensors.distinct().mapNotNull { Sensors[it] }.take(CHART_MAX)
    @Composable fun Say(t: String) = Box(Modifier.fillMaxSize().padding(top = 26.dp, start = 16.dp, end = 16.dp), Alignment.Center) { Text(t, color = c.dim, fontSize = sp(14.dp), lineHeight = sp(19.dp), textAlign = TextAlign.Center) }
    if (defs.isEmpty()) return Say("Escolha os sensores nas configurações deste card")
    if (card.chart == ChartKind.RADAR && defs.size < 3) return Say("O radar precisa de pelo menos 3 sensores")
    val plain = remember { CardSpec("") }; val lives = defs.map { d -> key(d.id) { rememberLive(d, plain) } }; val ids = defs.map { it.id }
    val marked = card.chart != ChartKind.LINE && (card.peak || card.mean)
    val marks by produceState(Marks(emptyList(), emptyList()), ids, lives, card.seconds, marked) {
        while (marked) { val r = lives.map { l -> g.drive.telemetry.summary(l.def.id, g.drive.now() - card.seconds * 1000L)?.let { (a, b) -> l.frac(a.toDouble()) to l.frac(b.toDouble()) } ?: (Float.NaN to Float.NaN) }; value = Marks(r.map { it.first }, r.map { it.second }); delay(250) }
    }
    // Azul escuro e afins somem no preto: aí vale a versão clara da mesma cor.
    val ink = if (c.dark && accent.luminance() < 0.12f) mix(accent, Color.White, 0.4f) else accent
    val peak = if (card.peak) marks.peak else emptyList(); val mean = if (card.mean) marks.mean else emptyList()
    Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 32.dp, bottom = 10.dp).semantics { contentDescription = "Gráfico em ${card.chart.label.lowercase()}: ${defs.joinToString { it.name }}" }) {
        val room = w - 24.dp; val tall = h - 42.dp - if (marked) 22.dp else 0.dp
        when (card.chart) {
            ChartKind.RADAR -> Radar(lives, ink, peak, mean, Modifier.weight(1f))
            ChartKind.LINE -> Lines(lives, card.seconds, room, tall, Modifier.weight(1f))
            ChartKind.COLUMN -> Columns(lives, ink, peak, mean, room / defs.size, tall, Modifier.weight(1f))
            ChartKind.BAR -> Bars(lives, ink, peak, mean, room, tall / defs.size, Modifier.weight(1f))
        }
        if (marked) Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(16.dp), Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Key("Agora") { drawRoundRect(ink, Offset(0f, size.height * 0.2f), Size(size.width, size.height * 0.6f), CornerRadius(2.dp.toPx())) }
            val poly = card.chart == ChartKind.RADAR
            if (card.peak) Key(if (room < 230.dp) "Pico" else "Pico em ${span(card.seconds)}") { drawLine(c.text, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), pathEffect = if (poly) dash() else null) }
            if (card.mean) Key("Média") { if (poly) drawLine(c.dim, Offset(0f, center.y), Offset(size.width, center.y), 1.6.dp.toPx()) else dot(c.text, c.card, center) }
        }
    }
}

internal fun span(s: Int) = if (s < 60) "$s s" else if (s % 60 == 0) "${s / 60} min" else "$s s"
private fun DrawScope.dash() = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
private fun DrawScope.dot(col: Color, around: Color, o: Offset, r: Dp = 3.5.dp) { drawCircle(around, r.toPx() + 1.6.dp.toPx(), o); drawCircle(col, r.toPx(), o) }

@Composable
private fun Key(t: String, mark: DrawScope.() -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) { Canvas(Modifier.size(13.dp, 10.dp), mark); Text(t, Modifier.padding(start = 5.dp), color = LocalColors.current.dim, fontSize = sp(11.dp), lineHeight = sp(13.dp), maxLines = 1) }

private fun Live.label(unit: SpanStyle): AnnotatedString = buildAnnotatedString { append(text); if (def.unit.isNotEmpty()) withStyle(unit) { append(" ${def.unit}") } }

// ---------------------------------------------------------------- Radar

/** Centro, raio e a caixa do texto de cada ponta. */
internal class RadarPlan(val o: Offset, val r: Float, val boxes: List<Rect>)

/** O maior radar que cabe com todos os nomes: cada um fica ao lado da sua ponta e, sem espaço, sobe ou desce encostado na borda. */
internal fun planRadar(size: Size, asked: List<Size>, gap: Float): RadarPlan? {
    // Os dois lados do mesmo tamanho, para o desenho ficar simétrico.
    val boxes = List(asked.size) { val q = asked[(asked.size - it) % asked.size]; Size(max(asked[it].width, q.width), max(asked[it].height, q.height)) }
    val n = boxes.size; val a = List(n) { 2 * PI * it / n - PI / 2 }; val inner = cos(PI / n).toFloat(); val low = a.maxOf { sin(it) }.toFloat()
    fun place(r: Float): RadarPlan? {
        val out = ArrayList<Rect>(n); val cx = size.width / 2
        for (i in 0 until n) {
            val c = cos(a[i]).toFloat(); val s = sin(a[i]).toFloat(); val b = boxes[i]
            val x = (cx + c * (r + gap + b.width / 2) - b.width / 2).coerceIn(0f, max(0f, size.width - b.width)); var y = s * (r + gap + b.height / 2) - b.height / 2
            // Fora do polígono quando algum lado dele separa os dois.
            fun free() = y + b.height <= -r - gap * 0.6f || y >= r * low + gap * 0.6f || (0 until n).any { k -> val m = 2 * PI * (k + 0.5) / n - PI / 2; val nx = cos(m).toFloat(); val ny = sin(m).toFloat(); minOf(x - cx, x + b.width - cx).let { l -> (if (nx > 0) l else l + b.width) * nx } + (if (ny > 0) y else y + b.height) * ny >= r * inner + gap * 0.6f }
            val dy = if (s > 0.01f) gap / 2 else -gap / 2; var tries = 400
            while (!free()) { y += dy; if (--tries == 0) return null }
            out += Rect(x, y, x + b.width, y + b.height)
        }
        // As pontas de cima e de baixo têm para onde fugir: abrem espaço para os vizinhos que subiram ou desceram.
        for (i in 0 until n) if (abs(cos(a[i])) < 0.01) { val dy = if (sin(a[i]) > 0) gap / 4 else -gap / 4; var left = 60; while (left-- > 0 && (0 until n).any { it != i && out[i].overlaps(out[it].inflate(gap * 0.4f)) }) out[i] = out[i].translate(0f, dy) }
        for (i in 0 until n) for (k in 0 until i) if (out[i].overlaps(out[k].inflate(gap * 0.4f))) return null
        val top = min(-r, out.minOf { it.top }); val bottom = max(r * low, out.maxOf { it.bottom })
        if (bottom - top > size.height) return null
        val oy = (size.height - bottom - top) / 2
        return RadarPlan(Offset(cx, oy), r, out.map { it.translate(0f, oy) })
    }
    var r = min(size.width, size.height) / 2
    while (r > gap) { place(r)?.let { return it }; r *= 0.97f }
    return null
}

/** O texto mais largo que o sensor costuma mostrar: o desenho não muda de tamanho quando o número muda. */
private val Live.widest get() = listOf(num(min, def.decimals), num(max, def.decimals)).maxBy { it.length }

@Composable
private fun Radar(lives: List<Live>, ink: Color, peak: List<Float>, mean: List<Float>, modifier: Modifier) {
    val c = LocalColors.current; val m = rememberTextMeasurer(64); val now = lives.map { key(it.def.id) { it.sweep() } }; val n = lives.size; val marks = rememberUpdatedState(peak to mean)
    Box(modifier.fillMaxSize().drawWithCache {
        val s = min(size.width, size.height); val ns = (s * 0.05f).coerceIn(9.5.dp.toPx(), 15.dp.toPx()); val vs = (s * 0.066f).coerceIn(12.dp.toPx(), 22.dp.toPx()); val cap = Constraints(maxWidth = (size.width * 0.36f).toInt().coerceAtLeast(1))
        val unit = SpanStyle(c.dim, (vs * 0.68f).toSp(), FontWeight.Normal); val loud = styleFor(vs, c.text, FontWeight.Bold)
        fun full(l: Live, t: String) = buildAnnotatedString { append(t); if (l.def.unit.isNotEmpty()) withStyle(unit) { append(" ${l.def.unit}") } }
        val names = lives.map { m.measure(it.def.name, styleFor(ns, c.dim, FontWeight.Normal), TextOverflow.Ellipsis, maxLines = 1, constraints = cap) }
        val room = lives.map { m.measure(full(it, it.widest), loud, maxLines = 1).size }
        val long = planRadar(size, List(n) { Size(max(names[it].size.width, room[it].width).toFloat(), names[it].size.height + room[it].height * 0.92f) }, 7.dp.toPx())
        // Muitos sensores em pouco espaço: o ícone no lugar do nome. Se nem assim couber, só o desenho.
        val tiny = loud.copy(fontSize = 11.5.dp.toSp()); val pic = 13.dp.toPx()
        val short = if (long == null) planRadar(size, lives.map { l -> m.measure(l.widest, tiny, maxLines = 1).size.let { Size(max(pic, it.width.toFloat()), pic + it.height) } }, 5.dp.toPx()) else null
        val p = long ?: short ?: RadarPlan(size.center, s / 2 * 0.94f, emptyList()); val o = p.o; val r = p.r
        val cosA = FloatArray(n) { cos(2 * PI * it / n - PI / 2).toFloat() }; val sinA = FloatArray(n) { sin(2 * PI * it / n - PI / 2).toFloat() }
        fun at(i: Int, f: Float) = Offset(o.x + cosA[i] * r * f, o.y + sinA[i] * r * f)
        fun shape(f: (Int) -> Float) = Path().apply { var first = true; for (i in 0 until n) { val v = f(i); if (v.isNaN()) continue; val q = at(i, v); if (first) moveTo(q.x, q.y) else lineTo(q.x, q.y); first = false }; if (!first) close() }
        val grid = mix(c.line, c.dim, 0.28f); val rings = List(4) { k -> shape { (k + 1) / 4f } }
        onDrawBehind {
            rings.forEachIndexed { k, q -> drawPath(q, if (k == 3) mix(c.line, c.dim, 0.6f) else grid, style = Stroke(if (k == 3) 1.4.dp.toPx() else 1.dp.toPx())) }
            for (i in 0 until n) drawLine(grid, o, at(i, 1f), 1.dp.toPx())
            val has = BooleanArray(n) { lives[it].value != null }; val (top, avg) = marks.value
            if (has.any { it }) { val q = shape { if (has[it]) now[it].value else Float.NaN }; drawPath(q, ink.copy(alpha = if (c.dark) 0.34f else 0.24f)); drawPath(q, ink, style = Stroke(2.4.dp.toPx(), join = StrokeJoin.Round)) }
            if (avg.size == n) drawPath(shape { avg[it] }, c.dim, style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round))
            if (top.size == n) drawPath(shape { top[it] }, c.text.copy(alpha = 0.85f), style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round, pathEffect = dash()))
            for (i in 0 until n) {
                val l = lives[i]; if (has[i]) dot(if (l.alert) c.warn else ink, c.card, at(i, now[i].value), if (r < 60.dp.toPx()) 2.5.dp else 3.5.dp)
                val b = p.boxes.getOrNull(i) ?: continue; val st = if (long != null) loud else tiny
                val v = m.measure(if (long != null) full(l, l.text) else AnnotatedString(l.text), if (l.alert) st.copy(color = c.warn) else st, maxLines = 1); val x = b.center.x - v.size.width / 2f
                if (long != null) { drawText(names[i], topLeft = Offset(b.center.x - names[i].size.width / 2f, b.top)); drawText(v, topLeft = Offset(x, b.top + names[i].size.height * 0.92f)) }
                else { icon(l.def.ico(), Offset(b.center.x - pic / 2, b.top), pic, c.dim); drawText(v, topLeft = Offset(x, b.top + pic)) }
            }
        }
    })
}

// ---------------------------------------------------------------- Colunas e barras

/** Trilho com o valor de agora, o pico em traço e a média em ponto. */
@Composable
private fun Meter(live: Live, ink: Color, peak: Float?, mean: Float?, up: Boolean, modifier: Modifier) {
    val c = LocalColors.current; val f by live.sweep(); val has = live.value != null; val alert = live.alert
    Canvas(modifier) {
        val len = if (up) size.height else size.width; val rad = CornerRadius(4.dp.toPx()); val zero = if (live.max > 0 && live.min < -0.4 * live.max) live.frac(0.0) else 0f
        fun box(a: Float, b: Float) = if (up) Rect(0f, len * (1 - b), size.width, len * (1 - a)) else Rect(len * a, 0f, len * b, size.height)
        fun cross(p: Float, col: Color, w: Float) { val x = (len * p).coerceIn(w / 2, len - w / 2); if (up) drawLine(col, Offset(0f, len - x), Offset(size.width, len - x), w) else drawLine(col, Offset(x, 0f), Offset(x, size.height), w) }
        drawRoundRect(c.ring, cornerRadius = rad)
        clipPath(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), rad)) }) {
            if (has) { val q = box(kotlin.math.min(zero, f), max(zero, f)); drawPath(Path().apply { addRoundRect(RoundRect(q, if (up) rad else CornerRadius.Zero, rad, if (up) CornerRadius.Zero else rad, CornerRadius.Zero)) }, if (alert) c.warn else ink) }
            if (zero > 0f) cross(zero, c.dim, 1.4.dp.toPx())
            // A borda da cor do card separa o traço da barra, mesmo com os dois claros.
            if (peak != null && !peak.isNaN()) { cross(peak, c.card, 6.dp.toPx()); cross(peak, c.text, 2.6.dp.toPx()) }
        }
        if (mean != null && !mean.isNaN()) { val k = 5.dp.toPx(); val x = (len * mean).coerceIn(k, len - k); dot(c.text, c.card, if (up) Offset(size.width / 2, len - x) else Offset(x, size.height / 2), 3.dp) }
    }
}

@Composable
private fun Columns(lives: List<Live>, ink: Color, peak: List<Float>, mean: List<Float>, slot: Dp, h: Dp, modifier: Modifier) = Row(modifier.fillMaxWidth()) {
    val c = LocalColors.current; val named = slot >= 52.dp
    val vs = min((slot - 4.dp) / (0.6f * max(4, lives.maxOf { it.widest.length })), h * 0.11f).coerceIn(9.dp, 24.dp)
    lives.forEachIndexed { i, l -> key(l.def.id) { Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(l.text, fontSize = sp(vs), lineHeight = sp(vs * 1.15f), fontWeight = FontWeight.Bold, color = if (l.alert) c.warn else c.text, maxLines = 1, softWrap = false)
        Text(l.def.unit, fontSize = sp(10.dp), lineHeight = sp(12.dp), color = c.dim, maxLines = 1, softWrap = false)
        Meter(l, ink, peak.getOrNull(i), mean.getOrNull(i), true, Modifier.padding(vertical = 5.dp).weight(1f).width(min(slot * 0.56f, 40.dp)))
        if (named) Text(l.def.name, Modifier.fillMaxWidth().height(28.dp), fontSize = sp(11.dp), lineHeight = sp(13.dp), color = c.dim, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        else Icon(l.def.ico(), min(18.dp, slot * 0.6f), c.dim, l.def.name)
    } } }
}

@Composable
private fun Bars(lives: List<Live>, ink: Color, peak: List<Float>, mean: List<Float>, w: Dp, slot: Dp, modifier: Modifier) = Column(modifier.fillMaxWidth()) {
    val c = LocalColors.current; val ns = (slot * 0.3f).coerceIn(10.dp, 15.dp); val vs = (slot * 0.38f).coerceIn(11.dp, 22.dp)
    @Composable fun Name(l: Live, m: Modifier) = Text(l.def.name, m, fontSize = sp(ns), lineHeight = sp(ns * 1.15f), color = c.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    @Composable fun Number(l: Live, m: Modifier) = Text(l.label(SpanStyle(c.dim, sp(vs * 0.68f), FontWeight.Normal)), m, fontSize = sp(vs), lineHeight = sp(vs * 1.1f), fontWeight = FontWeight.Bold, color = if (l.alert) c.warn else c.text, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
    lives.forEachIndexed { i, l -> key(l.def.id) {
        if (slot >= 34.dp) Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center) {
            Row { Name(l, Modifier.weight(1f).alignByBaseline()); Number(l, Modifier.padding(start = 6.dp).alignByBaseline()) }
            Meter(l, ink, peak.getOrNull(i), mean.getOrNull(i), false, Modifier.padding(top = 3.dp).fillMaxWidth().height((slot * 0.3f).coerceIn(9.dp, 22.dp)))
        } else Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (w >= 230.dp) Name(l, Modifier.width(w * 0.3f)) else Icon(l.def.ico(), 15.dp, c.dim, l.def.name)
            Meter(l, ink, peak.getOrNull(i), mean.getOrNull(i), false, Modifier.padding(horizontal = 8.dp).weight(1f).height((slot * 0.5f).coerceIn(6.dp, 14.dp)))
            Number(l, Modifier.width(min(w * 0.3f, 84.dp)))
        }
    } }
}

// ---------------------------------------------------------------- Linhas

private const val STEPS = 160

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Lines(lives: List<Live>, seconds: Int, w: Dp, h: Dp, modifier: Modifier) = Column(modifier.fillMaxWidth()) {
    val g = LocalGraph.current; val c = LocalColors.current; val m = rememberTextMeasurer(8); val hues = if (c.dark) SeriesDark else SeriesLight; val step = seconds * 1000L / STEPS
    val data = remember(lives.size) { Array(lives.size) { FloatArray(STEPS + 2) { Float.NaN } } }; var from by remember { mutableLongStateOf(0L) }; var now by remember { mutableLongStateOf(0L) }
    // Os pedaços de tempo têm começo fixo: a linha anda para a esquerda sem tremer.
    LaunchedEffect(lives, seconds) { while (true) { val t = g.drive.now(); val f = (t - seconds * 1000L) / step * step; lives.forEachIndexed { i, l -> g.drive.telemetry.buckets(l.def.id, f, step, data[i]) }; from = f; now = t; delay(120) } }
    Canvas(Modifier.weight(1f).fillMaxWidth()) {
        val st = styleFor(10.dp.toPx(), c.dim, FontWeight.Normal); val left = 32.dp.toPx(); val bottom = size.height - 16.dp.toPx(); val top = 12.dp.toPx(); val right = size.width - 5.dp.toPx()
        for (k in 0..4) { val y = bottom + (top - bottom) * k / 4; drawLine(c.line, Offset(left, y), Offset(right, y), 1.dp.toPx()); if (k % 2 == 0) { val l = m.measure("${k * 25}%", st); drawText(l, topLeft = Offset(left - 6.dp.toPx() - l.size.width, y - l.size.height / 2f)) } }
        val a = m.measure("há ${span(seconds)}", st); val b = m.measure("agora", st); drawText(a, topLeft = Offset(left, size.height - a.size.height)); drawText(b, topLeft = Offset(right - b.size.width, size.height - b.size.height))
        val t1 = now; val t0 = from; if (t1 == 0L) return@Canvas
        fun x(t: Long) = (right - (right - left) * (t1 - t) / (seconds * 1000f)).coerceIn(left, right)
        lives.forEachIndexed { i, l ->
            val path = Path(); var last = 0L; var end = Offset.Zero; val hole = max(4000L, l.def.intervalMs * 3)
            data[i].forEachIndexed { k, v -> if (!v.isNaN()) { val t = t0 + k * step + step / 2; val p = Offset(x(t), bottom + (top - bottom) * l.frac(v.toDouble())); if (last == 0L || t - last > hole) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y); last = t; end = p } }
            if (last == 0L) return@forEachIndexed
            drawPath(path, hues[i], style = Stroke(2.2.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)); if (l.value != null) dot(hues[i], c.card, end)
        }
    }
    val fs = if (h < 170.dp) 11.dp else if (w > 330.dp) 14.dp else 12.dp
    FlowRow(Modifier.fillMaxWidth().padding(top = 7.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(3.dp)) { lives.forEachIndexed { i, l -> Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(12.dp, 8.dp)) { drawLine(hues[i], Offset(0f, center.y), Offset(size.width, center.y), 3.dp.toPx(), StrokeCap.Round) }
        Text(l.def.name, Modifier.padding(start = 5.dp, end = 5.dp).weight(1f, fill = false), fontSize = sp(fs), lineHeight = sp(fs * 1.25f), color = c.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(l.label(SpanStyle(c.dim, sp(fs * 0.85f), FontWeight.Normal)), fontSize = sp(fs), lineHeight = sp(fs * 1.25f), fontWeight = FontWeight.Bold, color = if (l.alert) c.warn else c.text, maxLines = 1, softWrap = false)
    } } }
}

// ---------------------------------------------------------------- Configurações

/** Miniatura de cada gráfico, para escolher pelo desenho. */
@Composable
private fun ChartMark(k: ChartKind, tint: Color) = Canvas(Modifier.size(26.dp)) {
    val u = size.width / 24f; val soft = tint.copy(alpha = 0.4f); fun line(w: Float) = Stroke(w * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (k) {
        ChartKind.RADAR -> { fun poly(r: (Int) -> Float) = Path().apply { for (i in 0..4) { val a = 2 * PI * i / 5 - PI / 2; val x = (12 + r(i) * cos(a)).toFloat() * u; val y = (12.8 + r(i) * sin(a)).toFloat() * u; if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() }
            drawPath(poly { 10.5f }, soft, style = line(1.5f)); val p = poly { listOf(8.5f, 5f, 8f, 5.5f, 9f)[it] }; drawPath(p, tint.copy(alpha = 0.3f)); drawPath(p, tint, style = line(2f)) }
        ChartKind.LINE -> { drawPath(Path().apply { moveTo(3 * u, 18 * u); lineTo(9 * u, 13 * u); lineTo(14 * u, 16 * u); lineTo(21 * u, 9 * u) }, soft, style = line(2.2f)); drawPath(Path().apply { moveTo(3 * u, 11 * u); lineTo(8 * u, 5 * u); lineTo(14 * u, 9 * u); lineTo(21 * u, 3.5f * u) }, tint, style = line(2.2f)) }
        ChartKind.COLUMN -> listOf(9f, 16f, 6f, 12f).forEachIndexed { i, h -> drawRoundRect(if (i % 2 == 1) tint else soft, Offset((2.5f + i * 5) * u, (20.5f - h) * u), Size(3.6f * u, h * u), CornerRadius(1.2f * u)) }
        ChartKind.BAR -> listOf(9f, 17f, 6f, 12f).forEachIndexed { i, h -> drawRoundRect(if (i % 2 == 1) tint else soft, Offset(3.5f * u, (2.5f + i * 5) * u), Size(h * u, 3.6f * u), CornerRadius(1.2f * u)) }
    }
}

@Composable
internal fun ColumnScope.ChartOptions(card: CardSpec, set: ((CardSpec) -> CardSpec) -> Unit, onSensors: () -> Unit) {
    val c = LocalColors.current; val defs = card.sensors.mapNotNull { Sensors[it] }
    Heading("Tipo de gráfico")
    Tiles(ChartKind.entries, { it == card.chart }, { it.label }, { k -> set { it.copy(chart = k) } }, min = 68.dp) { k, t -> ChartMark(k, t) }
    Heading("Sensores")
    Panel(pad = 0.dp) { Item(Ico.LIST, if (defs.size == 1) "1 sensor" else "${defs.size} sensores", defs.joinToString { it.name }.ifEmpty { "Nenhum escolhido" }, onClick = onSensors) }
    if (card.chart == ChartKind.RADAR && defs.size < 3) Text("O radar precisa de pelo menos 3 sensores.", color = c.warn, fontSize = sp(14.dp))
    Dim(if (card.chart == ChartKind.LINE) "Cada linha vai de 0 a 100% da escala do sensor. O valor real fica na legenda." else "Cada sensor vai do mínimo ao máximo da própria escala. O número mostra o valor real.")
    if (card.chart != ChartKind.LINE) {
        Toggle("Marcar o pico", "O maior valor dentro do período", card.peak) { v -> set { it.copy(peak = v) } }
        Toggle("Marcar a média", "A média dentro do período", card.mean) { v -> set { it.copy(mean = v) } }
    }
    if (card.chart == ChartKind.LINE || card.peak || card.mean) { Heading("Período"); Choice(listOf(15, 30, 60, 120), card.seconds, ::span, { v -> set { it.copy(seconds = v) } }) }
}

/** Marcar os sensores do gráfico. A ordem em que são tocados é a ordem no desenho. */
@Composable
internal fun ChartSensors(start: List<String>, onClose: () -> Unit, onDone: (List<String>) -> Unit) {
    val c = LocalColors.current; var on by remember { mutableStateOf(start.filter { Sensors[it] != null }) }; val full = on.size >= CHART_MAX
    SensorList("Sensores do gráfico", onClose, on.toSet(), {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (full) Dim("Limite de $CHART_MAX sensores. Desmarque um para trocar.")
            Action(if (on.isEmpty()) "Escolha os sensores" else if (on.size == 1) "Usar 1 sensor" else "Usar ${on.size} sensores", { onDone(on) }, Modifier.fillMaxWidth(), enabled = on.isNotEmpty())
        }
    }) { d ->
        val x = d.id in on
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).toggleable(x, enabled = x || !full, role = Role.Checkbox) { on = if (x) on - d.id else on + d.id }.heightIn(min = 48.dp).alpha(if (x || !full) 1f else 0.45f).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(if (x) c.accent else Color.Transparent).border(1.5.dp, if (x) c.accent else c.dim, RoundedCornerShape(7.dp)), Alignment.Center) { if (x) Icon(Ico.CHECK, 15.dp, c.onAccent) }
            Icon(d.ico(), 20.dp, if (x) c.accentText else c.dim, modifier = Modifier.padding(start = 14.dp)); Text(d.name, Modifier.weight(1f).padding(horizontal = 12.dp), fontWeight = if (x) FontWeight.SemiBold else FontWeight.Normal); Dim(d.unit)
        }
    }
}
