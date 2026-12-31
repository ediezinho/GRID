package app.grid.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.grid.core.model.CardSpec
import app.grid.core.model.car
import app.grid.core.obd.SensorDef
import app.grid.core.obd.S
import app.grid.core.obd.Source
import app.grid.core.telemetry.Reading
import kotlinx.coroutines.delay
import kotlin.math.*

/** Valor pronto para desenhar: número atual, escala e se ainda é confiável. */
@Stable
class Live(val def: SensorDef, val min: Double, val max: Double, val warn: Double?, private val state: State<Reading?>, private val stale: State<Boolean>) {
    val value: Double? get() = if (stale.value) null else state.value?.value
    val alert: Boolean get() = value?.let { v -> (warn != null && v >= warn) || (def.warnBelow != null && v < def.warnBelow!!) } ?: false
    fun frac(v: Double) = ((v - min) / (max - min)).coerceIn(0.0, 1.0).toFloat()
    val text: String get() = value?.let { num(it, def.decimals) } ?: "--"
}

@Composable
fun rememberLive(def: SensorDef, card: CardSpec): Live {
    val g = LocalGraph.current
    DisposableEffect(def.id) { g.drive.show(def.id); onDispose { g.drive.hide(def.id) } }
    val st = remember(def.id) { g.drive.telemetry.flow(def.id) }.collectAsState()
    val stale = remember(def.id) { mutableStateOf(false) }
    LaunchedEffect(def.id) {
        val limit = max(3500L, def.intervalMs * 4)
        while (true) { stale.value = st.value?.let { g.drive.now() - it.t > limit } ?: true; delay(500) }
    }
    val st0 = g.store.state.collectAsState().value.car.info.redline
    return remember(def, card.min, card.max, card.warn, st0) {
        val min = card.min ?: def.min
        val max = (card.max ?: if (def.id == S.RPM) ceil((st0 + 700) / 1000.0) * 1000 else def.max).coerceAtLeast(min + 0.001)
        Live(def, min, max, card.warn ?: if (def.id == S.RPM) st0.toDouble() else def.warnFrom, st, stale)
    }
}

/** Ponteiro suave: a ECU manda poucas amostras por segundo, a mola preenche os quadros entre elas. */
@Composable
fun Live.sweep(): State<Float> = animateFloatAsState(value?.let(::frac) ?: 0f, spring(dampingRatio = 1f, stiffness = 160f), label = def.id)

internal fun Density.styleFor(px: Float, color: Color, w: FontWeight = FontWeight.SemiBold, family: androidx.compose.ui.text.font.FontFamily = Saira) =
    TextStyle(fontFamily = family, fontWeight = w, color = color, fontSize = px.toSp(), fontFeatureSettings = "tnum")
internal typealias Density = androidx.compose.ui.unit.Density

internal fun DrawScope.centered(m: TextMeasurer, s: String, st: TextStyle, c: Offset) {
    val r = m.measure(s, st, maxLines = 1); drawText(r, topLeft = Offset(c.x - r.size.width / 2f, c.y - r.size.height / 2f))
}

/** Tamanho de letra em que o texto cabe na largura. */
internal fun Density.fit(m: TextMeasurer, s: String, px: Float, maxW: Float, st: (Float) -> TextStyle): TextStyle {
    val w = m.measure(s, st(px), maxLines = 1).size.width
    return if (w <= maxW) st(px) else st(px * maxW / w)
}

@Composable
fun Gauge(live: Live, accent: Color, modifier: Modifier = Modifier, shiftDown: Boolean = true) {
    val c = LocalColors.current; val m = rememberTextMeasurer(64); val f by live.sweep()
    val on = if (accent.luminance() > 0.35f) Color(0xFF07090A) else Color.White
    val text = live.text; val alert = live.alert
    Canvas(modifier.fillMaxSize().drawWithCache {
        val r = min(size.width, size.height) / 2 * if (shiftDown) 0.93f else 0.98f
        val o = Offset(size.width / 2, if (shiftDown && size.height < size.width * 1.12f) size.height - r - size.height * 0.02f else size.height / 2)
        val th = r * 0.13f
        val div = if (live.max >= 2000) 1000.0 else 1.0
        val step = niceStep(live.max - live.min, 11)
        val majors = generateSequence(ceil(live.min / step - 1e-6) * step) { it + step }.takeWhile { it <= live.max + step * 1e-6 }.toList()
        val dec = if (step / div >= 1) 0 else if (step / div >= 0.1) 1 else 2
        val labels = majors.map { v ->
            val red = live.warn != null && v >= live.warn - 1e-9
            Triple(v, red, m.measure(num(v / div, dec), styleFor(r * 0.115f, if (red) c.warn else if (c.dark) Color(0xFFC9CED2) else c.text, FontWeight.Normal)))
        }
        fun at(fr: Float, rad: Float): Offset { val a = Math.toRadians(135.0 + 270.0 * fr); return Offset(o.x + rad * cos(a).toFloat(), o.y + rad * sin(a).toFloat()) }
        onDrawBehind {
            drawCircle(c.ring, r - th / 2, o, style = Stroke(th))
            live.warn?.takeIf { it < live.max }?.let { w ->
                val a = live.frac(w)
                drawArc(c.warn.copy(alpha = if (c.dark) 0.45f else 0.5f), 135f + 270f * a, 270f * (1 - a), false, Offset(o.x - r + th / 2, o.y - r + th / 2), Size(2 * r - th, 2 * r - th), style = Stroke(th))
            }
            val minor = step / 5
            var v = ceil(live.min / minor - 1e-6) * minor
            while (v <= live.max + 1e-9) {
                val big = abs(v / step - round(v / step)) < 1e-6
                val red = live.warn != null && v >= live.warn - 1e-9
                val fr = live.frac(v)
                drawLine(if (red) c.warn else if (big) (if (c.dark) accent else c.text) else c.tick, at(fr, r - th * if (big) 0.02f else 0.22f), at(fr, r - th * if (big) 0.98f else 0.78f), if (big) r * 0.022f else r * 0.009f)
                v += minor
            }
            for ((vv, _, l) in labels) { val p = at(live.frac(vv), r - th - r * 0.125f); drawText(l, topLeft = Offset(p.x - l.size.width / 2f, p.y - l.size.height / 2f)) }
        }
    }) {
        val r = min(size.width, size.height) / 2 * if (shiftDown) 0.93f else 0.98f
        val o = Offset(size.width / 2, if (shiftDown && size.height < size.width * 1.12f) size.height - r - size.height * 0.02f else size.height / 2)
        val hub = r * 0.4f
        val col = if (alert) c.warn else accent
        rotate(-135f + 270f * f, o) {
            drawPath(Path().apply { moveTo(o.x - r * 0.055f, o.y - hub * 0.9f); lineTo(o.x, o.y - r * 0.8f); lineTo(o.x + r * 0.055f, o.y - hub * 0.9f); close() }, col)
        }
        drawCircle(col, hub, o)
        val ink = if (alert) Color.White else on
        centered(m, text, fit(m, text, r * 0.235f, hub * 1.72f) { styleFor(it, ink, FontWeight.Bold) }, Offset(o.x, o.y - r * 0.03f))
        centered(m, live.def.unit, styleFor(r * 0.085f, ink.copy(alpha = 0.7f), FontWeight.Normal), Offset(o.x, o.y + r * 0.17f))
    }
}

@Composable
fun ArcGauge(live: Live, accent: Color, modifier: Modifier = Modifier) {
    val c = LocalColors.current; val m = rememberTextMeasurer(16); val f by live.sweep(); val text = live.text; val alert = live.alert; val has = live.value != null
    Canvas(modifier.fillMaxSize()) {
        val r = min(size.width / 2, size.height / 1.72f) * 0.94f
        val o = Offset(size.width / 2, r + (size.height - r * 1.72f) / 2)
        val th = r * 0.17f
        val tl = Offset(o.x - r + th / 2, o.y - r + th / 2); val sz = Size(2 * r - th, 2 * r - th)
        val col = if (alert) c.warn else accent
        drawArc(c.ring, 150f, 240f, false, tl, sz, style = Stroke(th))
        val zero = if (live.max > 0 && live.min < -0.4 * live.max) live.frac(0.0) else 0f
        if (has) drawArc(col, 150f + 240f * min(zero, f), 240f * abs(f - zero), false, tl, sz, style = Stroke(th))
        live.warn?.takeIf { it < live.max }?.let { w ->
            val a = live.frac(w); drawArc(c.warn, 150f + 240f * a, 240f * (1 - a), false, Offset(o.x - r - th * 0.32f, o.y - r - th * 0.32f), Size(2 * r + th * 0.64f, 2 * r + th * 0.64f), style = Stroke(th * 0.16f))
        }
        centered(m, text, fit(m, text, r * 0.52f, r * 1.4f) { styleFor(it, if (alert) c.warn else c.text, FontWeight.Bold) }, Offset(o.x, o.y - r * 0.02f))
        centered(m, live.def.unit, styleFor(r * 0.16f, c.dim, FontWeight.Normal), Offset(o.x, o.y + r * 0.34f))
    }
}

@Composable
fun BarMeter(live: Live, accent: Color, modifier: Modifier = Modifier) {
    val c = LocalColors.current; val f by live.sweep(); val alert = live.alert; val has = live.value != null
    Canvas(modifier) {
        val rad = CornerRadius(size.height * 0.24f)
        val clip = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), rad)) }
        drawRoundRect(c.ring, cornerRadius = rad)
        clipPath(clip) {
            // Só parte do zero quando o negativo tem sentido próprio (vácuo, ajuste de mistura), não em temperatura.
            val zero = if (live.max > 0 && live.min < -0.4 * live.max) live.frac(0.0) else 0f
            if (has) drawRect(if (alert) c.warn else accent, Offset(size.width * min(zero, f), 0f), Size(size.width * abs(f - zero), size.height))
            for (i in 1..3) drawLine(if (c.dark) Color(0xFF6B7277) else c.text.copy(alpha = 0.65f), Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height), 1.2.dp.toPx())
            if (zero > 0f) drawLine(c.text, Offset(size.width * zero, 0f), Offset(size.width * zero, size.height), 2.dp.toPx())
        }
    }
}

/** Luzes de troca de marcha como no volante de um carro de corrida. */
@Composable
fun ShiftLights(live: Live, accent: Color, modifier: Modifier = Modifier) {
    val c = LocalColors.current; val f by live.sweep(); val alert = live.alert
    val blink = if (alert) rememberInfiniteTransition(label = "led").animateFloat(1f, 0.15f, infiniteRepeatable(tween(90), RepeatMode.Reverse), label = "led").value else 1f
    Canvas(modifier) {
        val n = max(8, min(16, (size.width / (size.height * 0.95f)).toInt()))
        val d = min(size.width / (n * 1.22f), size.height); val gap = (size.width - d * n) / (n - 1)
        val warnAt = live.warn?.let { live.frac(it) } ?: 1f
        for (i in 0 until n) {
            val pos = (i + 0.5f) / n; val on = f >= pos * warnAt
            val col = when { pos > 0.8f -> c.warn; pos > 0.55f -> mix(accent, Color.White, if (c.dark) 0.45f else 0.2f); else -> accent }
            val o = Offset(d / 2 + i * (d + gap), size.height / 2)
            if (on && c.dark) drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.45f * blink), Color.Transparent), o, d * 0.8f), d * 0.8f, o)
            drawCircle(if (on) (if (alert) c.warn else col).copy(alpha = blink) else c.ring, d * 0.43f, o)
        }
    }
}

@Composable
fun Sparkline(live: Live, accent: Color, modifier: Modifier = Modifier, seconds: Int = 60) {
    val g = LocalGraph.current; val c = LocalColors.current; val m = rememberTextMeasurer(8)
    var pts by remember(live.def.id) { mutableStateOf<List<Reading>>(emptyList()) }
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(live.def.id) { while (true) { now = g.drive.now(); pts = g.drive.telemetry.history(live.def.id, now - seconds * 1000L); delay(120) } }
    Canvas(modifier.fillMaxSize()) {
        val pad = 26.dp.toPx()
        val lo = live.min; val hi = max(live.max, 0.001 + lo)
        for (i in 0..2) {
            val y = size.height * (0.06f + 0.88f * i / 2)
            drawLine(c.line, Offset(pad, y), Offset(size.width, y), 1.dp.toPx())
            val v = hi - (hi - lo) * i / 2
            drawText(m.measure(num(v, if (hi - lo < 5) 1 else 0), styleFor(10.dp.toPx(), c.dim, FontWeight.Normal)), topLeft = Offset(0f, y - 7.dp.toPx()))
        }
        if (pts.size < 2) return@Canvas
        val path = Path(); var last = 0L; var x0 = 0f
        fun x(t: Long) = pad + (size.width - pad) * (1 - (now - t).toFloat() / (seconds * 1000))
        fun y(v: Double) = size.height * (0.94f - 0.88f * live.frac(v))
        for (p in pts) { val px = x(p.t); val py = y(p.value); if (last == 0L || p.t - last > 4000) { path.moveTo(px, py); if (last == 0L) x0 = px } else path.lineTo(px, py); last = p.t }
        val fill = Path().apply { addPath(path); lineTo(x(last), size.height * 0.94f); lineTo(x0, size.height * 0.94f); close() }
        drawPath(fill, Brush.verticalGradient(listOf(accent.copy(alpha = 0.32f), Color.Transparent)))
        drawPath(path, accent, style = Stroke(2.2.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawCircle(accent, 4.dp.toPx(), Offset(x(last), y(pts.last().value)))
    }
}

/** A bolinha vai para onde o corpo é jogado: freando sobe, acelerando desce. */
@Composable
fun GBall(accent: Color, modifier: Modifier = Modifier) {
    val g = LocalGraph.current; val c = LocalColors.current; val m = rememberTextMeasurer(8)
    val lat by remember { g.drive.telemetry.flow(S.G_LAT) }.collectAsState(); val lon by remember { g.drive.telemetry.flow(S.G_LON) }.collectAsState()
    val x by animateFloatAsState((-(lat?.value ?: 0.0)).toFloat(), spring(1f, 220f), label = "gx"); val y by animateFloatAsState((lon?.value ?: 0.0).toFloat(), spring(1f, 220f), label = "gy")
    val tail = remember { ArrayDeque<Offset>() }
    val total = hypot(lat?.value ?: 0.0, lon?.value ?: 0.0)
    Canvas(modifier.fillMaxSize()) {
        val r = min(size.width, size.height) / 2 * 0.95f; val o = center; val full = 1f
        for (i in 1..3) drawCircle(if (c.dark) Color(0xFF7D858B).copy(alpha = if (i == 3) 0.9f else 0.35f) else accent.copy(alpha = if (i == 3) 0.75f else 0.35f), r * i / 3, o, style = Stroke(if (i == 3) 1.6.dp.toPx() else 1.dp.toPx()))
        val ln = if (c.dark) Color(0xFF7D858B).copy(alpha = 0.45f) else accent.copy(alpha = 0.45f)
        drawLine(ln, Offset(o.x - r, o.y), Offset(o.x + r, o.y), 1.dp.toPx()); drawLine(ln, Offset(o.x, o.y - r), Offset(o.x, o.y + r), 1.dp.toPx())
        val k = (hypot(x, y) / full).coerceAtLeast(1f)
        val p = Offset(o.x + x / full / k * r, o.y + y / full / k * r)
        tail.addLast(p); while (tail.size > 14) tail.removeFirst()
        tail.forEachIndexed { i, q -> drawCircle(accent.copy(alpha = 0.02f * i), r * 0.10f, q) }
        drawCircle(accent, r * 0.125f, p)
        val t = m.measure(num(total, 2), styleFor(r * 0.2f, c.text, FontWeight.Bold)); val u = m.measure("G", styleFor(r * 0.11f, c.dim, FontWeight.Normal))
        val tx = o.x + r * 0.98f - t.size.width - u.size.width - 3.dp.toPx(); val ty = o.y + r - t.size.height * 0.92f
        drawRect(c.card, Offset(tx - 4.dp.toPx(), ty + t.size.height * 0.15f), Size(t.size.width + u.size.width + 9.dp.toPx(), t.size.height * 0.75f))
        drawText(t, topLeft = Offset(tx, ty)); drawText(u, topLeft = Offset(tx + t.size.width + 3.dp.toPx(), ty + t.lastBaseline - u.lastBaseline))
    }
}
