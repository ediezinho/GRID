package app.grid.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.grid.core.model.CardSpec
import app.grid.core.model.car
import app.grid.core.obd.S
import app.grid.core.obd.Sensors
import app.grid.core.telemetry.ShiftAdvice
import app.grid.core.telemetry.ShiftAdvisor
import app.grid.core.telemetry.ShiftState
import kotlinx.coroutines.delay

private val Green = Color(0xFF19D65A); private val Yellow = Color(0xFFFFD500); private val Red = Color(0xFFFF2020)
fun shiftColor(p: Float): Color = if (p < 0.45f) mix(Green, Yellow, (p / 0.45f).coerceIn(0f, 1f).let { it * it }) else mix(Yellow, Red, ((p - 0.45f) / 0.4f).coerceIn(0f, 1f))

/** Luzes de troca: acendem da esquerda para a direita, do verde ao vermelho, e piscam na hora de avançar. */
@Composable
fun ShiftBar(level: Float, flash: Boolean, modifier: Modifier = Modifier) {
    val c = LocalColors.current
    val blink = if (flash) rememberInfiniteTransition(label = "shift").animateFloat(1f, 0.12f, infiniteRepeatable(tween(85), RepeatMode.Reverse), label = "shift").value else 1f
    Canvas(modifier) {
        val n = (size.width / (size.height * 0.62f)).toInt().coerceIn(10, 18); val k = size.height * 0.21f
        val step = (size.width - k) / n; val w = step * 0.78f
        for (i in 0 until n) {
            val pos = i / (n - 1f); val on = flash || level > 0f && level >= pos * 0.98f
            val x = i * step
            val p = Path().apply { moveTo(x + k, 0f); lineTo(x + k + w, 0f); lineTo(x + w, size.height); lineTo(x, size.height); close() }
            drawPath(p, if (!on) (if (c.dark) c.ring else c.line) else if (flash) Red.copy(alpha = blink) else shiftColor(pos))
        }
    }
}

@Composable
internal fun ShiftCard(card: CardSpec, w: Dp, h: Dp) {
    val g = LocalGraph.current; val c = LocalColors.current
    val rpm = rememberLive(Sensors[S.RPM]!!, CardSpec("s", sensor = S.RPM))
    for (id in listOf(S.SPEED, S.THROTTLE)) DisposableEffect(id) { g.drive.show(id); onDispose { g.drive.hide(id) } }
    val redline = g.store.state.collectAsState().value.car.info.redline
    val st by produceState(ShiftState(), card.shift, card.warn, redline) {
        val adv = ShiftAdvisor(); val t = g.drive.telemetry
        while (true) { val now = g.drive.now(); value = adv.update(now, t.fresh(S.RPM, now), t.fresh(S.V, now), t.fresh(S.THROTTLE, now, 6000), redline, card.shift, card.warn); delay(60) }
    }
    ShiftView(st, rpm.value, w, h)
}

@Composable
fun ShiftView(st: ShiftState, rpm: Double?, w: Dp, h: Dp) {
    val c = LocalColors.current
    val level by animateFloatAsState(st.level, spring(dampingRatio = 1f, stiffness = 220f), label = "nível")
    val low = h < 130.dp
    val up = st.advice == ShiftAdvice.UP
    @Composable fun message(size: Dp) = Row(verticalAlignment = Alignment.CenterVertically) {
        val fs = with(LocalDensity.current) { size.toSp() }
        when (st.advice) {
            ShiftAdvice.NONE -> { Text(rpm?.let { num(it, 0) } ?: "--", Modifier.alignByBaseline(), fontSize = fs, lineHeight = fs, fontWeight = FontWeight.Bold, maxLines = 1); Text(" rpm", Modifier.alignByBaseline(), fontSize = fs * 0.55f, color = c.dim, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            else -> {
                val col = if (up) (if (c.dark) Red else c.warn) else Color(0xFF2E9BFF)
                Canvas(Modifier.padding(end = size * 0.3f, top = size * 0.1f).size(size * 0.72f)) {
                    val s = this.size; val p = Path().apply { if (up) { moveTo(s.width / 2, 0f); lineTo(s.width, s.height * 0.86f); lineTo(0f, s.height * 0.86f) } else { moveTo(0f, s.height * 0.14f); lineTo(s.width, s.height * 0.14f); lineTo(s.width / 2, s.height) }; close() }
                    drawPath(p, col)
                }
                Text(if (up) "Avance a marcha" else "Reduza a marcha", fontSize = fs, lineHeight = fs, fontWeight = FontWeight.Bold, color = col, maxLines = 1, softWrap = false)
            }
        }
    }
    if (low) Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 7.dp, bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().height(28.dp).padding(start = 30.dp, end = 34.dp), Arrangement.Center, Alignment.CenterVertically) { message(min(22.dp, w * 0.075f)) }
        Spacer(Modifier.height(5.dp)); ShiftBar(level, up, Modifier.fillMaxWidth().weight(1f))
    } else Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 36.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        ShiftBar(level, up, Modifier.fillMaxWidth().weight(1f).heightIn(max = 90.dp))
        val m = min(min(h * 0.24f, w * 0.085f), 58.dp)
        Box(Modifier.height(m * 1.3f), Alignment.Center) { message(m) }
    }
}
