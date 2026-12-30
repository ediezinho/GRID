package app.grid.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.grid.core.model.Notch
import app.grid.core.obd.S
import kotlin.math.*

/** Contorno do card em L. Com o canto livre vazio, o card volta a ser um retângulo e mostra o número ali. */
class EllShape(private val notch: Notch, private val arm: Dp, private val round: Dp = 14.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val a = with(density) { arm.toPx() }; val r = with(density) { round.toPx() }
        val vx = if (notch.left) size.width - a else 0f; val hy = if (notch.top) size.height - a else 0f
        val v = Path().apply { addRoundRect(RoundRect(Rect(vx, 0f, vx + a, size.height), CornerRadius(r))) }
        val h = Path().apply { addRoundRect(RoundRect(Rect(0f, hy, size.width, hy + a), CornerRadius(r))) }
        return Outline.Generic(Path.combine(PathOperation.Union, v, h))
    }
}

/** Caminho do L visto como o do canto livre embaixo à direita; os outros são espelhos dele. t vai de 0 (menor valor) a 1. */
private class EllPath(val w: Float, val h: Float, arm: Float, val notch: Notch, val pad: Float, edge: Float) {
    val band = (arm - edge - pad).coerceAtLeast(4f)
    private val r = min(pad * 1.6f, band * 0.5f); private val big = r + band
    private val c = Offset(edge + big, edge + big)
    private val sv = (h - pad - c.y).coerceAtLeast(1f); private val sh = (w - pad - c.x).coerceAtLeast(1f)
    // O arco conta pela borda de fora, senão os traços da curva ficam ralos.
    private val sa = (PI / 2 * (big * 0.8f)).toFloat()
    val length = sv + sa + sh
    private fun flip(p: Offset) = Offset(if (notch.left) w - p.x else p.x, if (notch.top) h - p.y else p.y)
    private fun s(t: Float) = (if (notch.left) 1 - t else t) * length
    /** Ponto a d da borda de fora da faixa: 0 é fora, band é dentro, negativo passa da faixa. */
    fun at(t: Float, d: Float): Offset {
        val s = s(t)
        return flip(when {
            s <= sv -> Offset(c.x - big + d, h - pad - s)
            s >= sv + sa -> Offset(c.x + (s - sv - sa), c.y - big + d)
            else -> { val a = (s - sv) / sa * PI / 2; Offset(c.x - ((big - d) * cos(a)).toFloat(), c.y - ((big - d) * sin(a)).toFloat()) }
        })
    }
    /** Lado da faixa em que o ponto está: 0 braço em pé, 1 curva, 2 braço deitado. */
    fun side(t: Float) = s(t).let { if (it <= sv) 0 else if (it >= sv + sa) 2 else 1 }
}

/** Instrumento em L no estilo dos painéis de moto: a faixa sobe por um braço, faz a curva e segue pelo outro. */
@Composable
fun EllGauge(live: Live, accent: Color, notch: Notch, arm: Dp, full: Boolean, modifier: Modifier = Modifier) {
    val c = LocalColors.current; val m = rememberTextMeasurer(64); val f by live.sweep(); val text = live.text; val alert = live.alert
    Canvas(modifier.fillMaxSize().drawWithCache {
        val a = arm.toPx(); val pad = 7.dp.toPx()
        val fs = (a * 0.155f).coerceIn(10.dp.toPx(), 21.dp.toPx())
        val div = if (live.max >= 2000) 1000.0 else 1.0
        val measure = { v: Double, red: Boolean, dec: Int -> m.measure(num(v / div, dec), styleFor(fs, if (red) c.warn else if (c.dark) Color(0xFFC9CED2) else c.text, FontWeight.SemiBold)) }
        val edge = pad + max(m.measure(num(live.max / div, 0), styleFor(fs, c.text)).size.width.toFloat(), fs) + 4.dp.toPx()
        val p = EllPath(size.width, size.height, a, notch, pad, edge)
        val step = niceStep(live.max - live.min, (p.length / (fs * 3.4f)).toInt().coerceIn(3, 14))
        val dec = if (step / div >= 1) 0 else if (step / div >= 0.1) 1 else 2
        val warnAt = live.warn?.takeIf { it < live.max }?.let { live.frac(it) } ?: 2f

        // Traços finos com o vão entre eles; na curva abrem em leque.
        val n = (p.length / 7.dp.toPx()).toInt().coerceIn(24, 90)
        val segs = List(n) { i ->
            val t0 = (i + 0.13f) / n; val t1 = (i + 0.87f) / n
            Path().apply { p.at(t0, 0f).let { moveTo(it.x, it.y) }; p.at(t1, 0f).let { lineTo(it.x, it.y) }; p.at(t1, p.band).let { lineTo(it.x, it.y) }; p.at(t0, p.band).let { lineTo(it.x, it.y) }; close() }
        }
        val off = Path(); val offRed = Path(); segs.forEachIndexed { i, s -> (if ((i + 0.5f) / n >= warnAt) offRed else off).addPath(s) }
        val rim = Path(); val rimRed = Path()
        val k = 80
        for (i in 0..k) { val t = i / k.toFloat(); val o = p.at(t, -2.5.dp.toPx()); val q = if (t >= warnAt) rimRed else rim; if (q.isEmpty) q.moveTo(o.x, o.y) else q.lineTo(o.x, o.y) }

        // Na ponta do braço deitado vai a unidade, no lugar do número que encostaria nela.
        val unit = m.measure(if (div > 1) "x1000 ${live.def.unit}" else live.def.unit, styleFor(fs * 0.82f, c.dim, FontWeight.Normal))
        val end = p.at(if (notch.left) 0f else 1f, -2.5.dp.toPx() - fs * 0.72f)
        val unitBox = Rect(Offset(if (notch.left) end.x else end.x - unit.size.width, end.y - unit.size.height / 2f), Size(unit.size.width.toFloat(), unit.size.height.toFloat()))
        val labels = generateSequence(ceil(live.min / step - 1e-6) * step) { it + step }.takeWhile { it <= live.max + step * 1e-6 }.mapNotNull { v ->
            val t = live.frac(v); val l = measure(v, live.warn != null && v >= live.warn - 1e-9, dec)
            val o = when (p.side(t)) { 0 -> p.at(t, -4.dp.toPx() - l.size.width / 2f); 2 -> p.at(t, -2.5.dp.toPx() - fs * 0.72f); else -> p.at(t, -4.dp.toPx() - fs * 0.62f) }
            val half = l.size.height / 2f
            val box = Offset(o.x - l.size.width / 2f, (o.y - half).coerceIn(-half * 0.2f, size.height - 2 * half + half * 0.2f))
            if (Rect(box, Size(l.size.width.toFloat(), l.size.height.toFloat())).inflate(3.dp.toPx()).overlaps(unitBox)) null else l to box
        }.toList()
        onDrawBehind {
            drawPath(off, c.ring); drawPath(offRed, c.warn.copy(alpha = if (c.dark) 0.28f else 0.25f))
            val col = if (alert && live.def.id != S.RPM) c.warn else accent
            val lit = f * n
            for (i in 0 until min(n, ceil(lit).toInt())) drawPath(segs[i], if ((i + 0.5f) / n >= warnAt) c.warn else col, alpha = (lit - i).coerceIn(0f, 1f))
            drawPath(rim, c.tick, style = androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx())); drawPath(rimRed, c.warn, style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
            labels.forEach { (l, o) -> drawText(l, topLeft = o) }
            drawText(unit, topLeft = unitBox.topLeft)
        }
    }) {
        if (full) return@Canvas
        // Canto livre sem cards: o próprio valor, grande, como no painel de uma moto.
        val a = arm.toPx(); val w = size.width - a; val h = size.height - a
        val o = Offset((if (notch.left) 0f else a) + w / 2, (if (notch.top) 0f else a) + h / 2)
        val st = fit(m, text, min(h * 0.62f, w * 0.5f), w * 0.82f) { styleFor(it, if (alert) c.warn else c.text, FontWeight.Bold) }
        centered(m, text, st, Offset(o.x, o.y - h * 0.05f))
        val us = (st.fontSize.toPx() * 0.2f).coerceIn(12.dp.toPx(), 30.dp.toPx())
        centered(m, "${live.def.name} · ${live.def.unit}", fit(m, "${live.def.name} · ${live.def.unit}", us, w * 0.86f) { styleFor(it, c.dim, FontWeight.Normal) }, Offset(o.x, o.y + st.fontSize.toPx() * 0.52f + us * 0.4f))
    }
}
