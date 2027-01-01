package app.grid.ui

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.grid.R
import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import app.grid.core.obd.S
import app.grid.core.obd.Sensors
import app.grid.core.obd.SimCar
import app.grid.core.telemetry.Reading
import app.grid.drive.DemoTrack
import app.grid.map.MapPainter
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.sin

/** O que o celular da apresentação mostra. */
enum class Scene { PANEL, FAULTS, TRIP, RACE, CARD }

/** Mapa de Interlagos usado na apresentação: res/drawable-nodpi/intro_mapa.webp, feito pelo teste introMapa. */
internal object StageMap {
    const val SIZE = 1200; const val ZOOM = 17.0
    val center: GeoPoint by lazy { DemoTrack.path.let { p -> GeoPoint((p.minOf { it.lat } + p.maxOf { it.lat }) / 2, (p.minOf { it.lon } + p.maxOf { it.lon }) / 2) } }
    private val ppw = MapPainter.worldPx(ZOOM, 1f)
    fun at(p: GeoPoint) = Offset(((Geo.mercX(p.lon) - Geo.mercX(center.lon)) * ppw + SIZE / 2).toFloat(), ((Geo.mercY(p.lat) - Geo.mercY(center.lat)) * ppw + SIZE / 2).toFloat())
    val track: Path by lazy { Path().apply { DemoTrack.path.map(::at).forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } } }
}

/** De 0 a 1 entre dois instantes, chegando devagar. */
private fun ramp(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f).let { 1 - (1 - it) * (1 - it) * (1 - it) }

/** Relógio de uma cena, em segundos. Só anda com a cena na frente e recomeça quando ela sai de vista. */
@Composable
private fun rememberReel(on: Boolean, reset: () -> Unit = {}, step: (Float) -> Unit = {}): State<Float> {
    val t = remember { mutableFloatStateOf(0f) }; val ctx = LocalContext.current
    LaunchedEffect(on) {
        if (!on) { delay(800); reset(); t.floatValue = 0f; return@LaunchedEffect }
        // Quem desligou as animações do aparelho vê a cena pronta e parada.
        if (Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) { repeat(120) { step(0.05f) }; t.floatValue = 6f; return@LaunchedEffect }
        var last = withFrameNanos { it }
        while (true) { val n = withFrameNanos { it }; var dt = ((n - last) / 1e9f).coerceAtMost(0.25f); last = n; val end = t.floatValue + dt; while (dt > 0f) { val d = min(dt, 0.05f); step(d); dt -= d }; t.floatValue = end }
    }
    return t
}

/** Sensor de mentira para alimentar os mesmos mostradores do painel. */
private class Feed(id: String, max: Double? = null, warn: Double? = null) {
    private val s = mutableStateOf<Reading?>(null); private val def = Sensors[id]!!
    val live = Live(def, def.min, max ?: def.max, warn ?: def.warnFrom, s, mutableStateOf(false))
    fun set(v: Double) { s.value = Reading(v, 0) }
}

/** O número do mostrador troca poucas vezes por segundo, para dar tempo de ler. */
private class Tick { var clock = 0f; private var wait = 0f; fun every(s: Float, dt: Float): Boolean { clock += dt; wait += dt; return (wait > s).also { if (it) wait = 0f } } }

/** O carro da demonstração já andando, com o caminho que ele fez para trás. */
private class Runner {
    private class Spot(val t: Double, val o: Offset, val heading: Float)
    var car = SimCar(DemoTrack.path); private set
    private val past = ArrayDeque<Spot>(); private var clock = 0.0; private var last = Offset.Zero; var trail = Path(); private set
    init { reset() }
    fun reset() { car = SimCar(DemoTrack.path); past.clear(); clock = 0.0; trail = Path(); last = StageMap.at(car.position).also { trail.moveTo(it.x, it.y) }; repeat(170) { step(0.05f) } }
    fun step(dt: Float) {
        car.step(dt.toDouble()); clock += dt; val o = StageMap.at(car.position); past.addLast(Spot(clock, o, car.heading.toFloat())); while (past.size > 400) past.removeFirst()
        if ((o - last).getDistance() > 2f) { trail.lineTo(o.x, o.y); last = o }
    }
    /** Onde estava há [ago] segundos. */
    fun at(ago: Double): Pair<Offset, Float> {
        val want = clock - ago; val i = past.indexOfLast { it.t <= want }; if (i < 0) return past.first().let { it.o to it.heading }
        val a = past[i]; val b = past.getOrNull(i + 1) ?: return a.o to a.heading; val f = ((want - a.t) / (b.t - a.t)).toFloat()
        return a.o + (b.o - a.o) * f to a.heading + Geo.angleDiff(a.heading.toDouble(), b.heading.toDouble()).toFloat() * f
    }
}

/** O celular desenhado. Por dentro tem sempre 300 de largura: muda de tamanho com a tela sem nada sair do lugar. */
@Composable
internal fun Stage(scene: Scene, on: Boolean, width: Dp, modifier: Modifier = Modifier) {
    val d = LocalDensity.current; val map = ImageBitmap.imageResource(R.drawable.intro_mapa)
    CompositionLocalProvider(LocalDensity provides Density(d.density * (width / 300.dp), 1f)) {
        Box(modifier.width(300.dp).clearAndSetSemantics {}.clip(RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp)).background(Color(0xFF2B3035)).padding(start = 7.dp, end = 7.dp, top = 7.dp).clip(RoundedCornerShape(topStart = 29.dp, topEnd = 29.dp)).background(Color.Black)) {
            // Mais alto que a tela de propósito: o aparelho continua para baixo.
            Column(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp)) {
                when (scene) { Scene.PANEL -> PanelScene(on, map); Scene.FAULTS -> FaultScene(on); Scene.TRIP -> TripScene(on, map); Scene.RACE -> RaceScene(on, map); Scene.CARD -> CardScene(on) }
            }
        }
    }
}

@Composable
private fun Bar(title: String, back: Boolean = true, vararg icons: Ico) = Row(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Icon(if (back) Ico.BACK else Ico.MENU, 17.dp); Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1); icons.forEach { Icon(it, 16.dp) }
}
@Composable
private fun Tile(modifier: Modifier = Modifier, pad: Dp = 0.dp, content: @Composable BoxScope.() -> Unit) = Box(modifier.clip(RoundedCornerShape(13.dp)).background(LocalColors.current.card).padding(pad), content = content)
@Composable
private fun Small(t: String, modifier: Modifier = Modifier, color: Color = LocalColors.current.dim) = Text(t, modifier, color = color, fontSize = 11.5.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

private fun DrawScope.route(p: Path, color: Color, w: Float) {
    drawPath(p, color.copy(alpha = 0.28f), style = Stroke(w * 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)); drawPath(p, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Mapa que gira com o carro. other é onde está o outro, há tantos segundos do carro. */
@Composable
private fun Chase(t: State<Float>, r: Runner, map: ImageBitmap, modifier: Modifier, ago: Double = 0.0, other: (() -> Double)? = null) {
    val c = LocalColors.current
    Canvas(modifier.clipToBounds().background(Color(0xFF0D0F11))) {
        t.value; val (p, h) = r.at(ago); val k = size.width / 230f; val at = Offset(size.width / 2, size.height * 0.64f)
        fun world(f: DrawScope.() -> Unit) = withTransform({ translate(at.x - p.x, at.y - p.y); rotate(-h, p); scale(k, k, p) }, f)
        world { drawImage(map, filterQuality = FilterQuality.Medium); if (other == null) route(r.trail, c.accent, 5f) }
        other?.let { o -> val (q, g) = r.at(ago + o()); world { carMarker(q, g, Color(0xFFB9C1C7), 11.dp.toPx() / k) } }
        carMarker(at, 0f, c.accent, 12.dp.toPx())
    }
}

// ---------------------------------------------------------------- Cenas

@Composable
private fun PanelScene(on: Boolean, map: ImageBitmap) {
    val c = LocalColors.current; val r = remember { Runner() }
    val rpm = remember { Feed(S.RPM, 8000.0, 6500.0) }; val v = remember { Feed(S.SPEED) }; val hot = remember { Feed(S.COOLANT) }; val thr = remember { Feed(S.THROTTLE) }; val load = remember { Feed(S.MAP) }; val volt = remember { Feed(S.VOLT) }
    fun feed() { rpm.set(r.car.rpm); v.set(r.car.speed); thr.set(r.car.throttle); hot.set(91.0); load.set(r.car.map); volt.set(14.1) }
    val k = remember { feed(); Tick() }
    val t = rememberReel(on, { r.reset(); feed() }) { r.step(it); if (k.every(0.07f, it)) feed() }
    Bar("Rua", false, Ico.BLUETOOTH, Ico.BELL)
    Tile(Modifier.fillMaxWidth().height(232.dp), 6.dp) { Gauge(rpm.live, c.accent) }
    Row(Modifier.height(134.dp), Arrangement.spacedBy(8.dp)) { Tile(Modifier.weight(1f).fillMaxHeight(), 4.dp) { Gauge(v.live, c.accent) }; Tile(Modifier.weight(1f).fillMaxHeight()) { Chase(t, r, map, Modifier.fillMaxSize()) } }
    Row(Modifier.height(128.dp), Arrangement.spacedBy(8.dp)) { listOf(hot, thr).forEach { f -> Tile(Modifier.weight(1f).fillMaxHeight(), 8.dp) { Column { Small(f.live.def.name); ArcGauge(f.live, c.accent, Modifier.weight(1f)) } } } }
    Row(Modifier.height(76.dp), Arrangement.spacedBy(8.dp)) { listOf(load, volt).forEach { Meter(it, Modifier.weight(1f).fillMaxHeight()) } }
}

@Composable
private fun Meter(f: Feed, modifier: Modifier) = Tile(modifier, 10.dp) { Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
    Small(f.live.def.name); Row { Text(f.live.text, Modifier.alignByBaseline(), fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 20.sp); Small(" " + f.live.def.unit, Modifier.alignByBaseline()) }
    BarMeter(f.live, LocalColors.current.accent, Modifier.fillMaxWidth().height(9.dp))
} }

@Composable
private fun FaultScene(on: Boolean) {
    val c = LocalColors.current; val bars = remember { listOf(Feed(S.COOLANT), Feed(S.MAP), Feed(S.STFT1), Feed(S.THROTTLE), Feed(S.TIMING), Feed(S.IAT)) }
    fun feed(t: Float) = listOf(92 + sin(t * 0.7f), 58 + 26 * sin(t * 1.7f), 9 + 5 * sin(t * 2.3f), 38 + 24 * sin(t * 1.7f), 22 + 10 * sin(t * 1.3f), 36 + sin(t)).forEachIndexed { i, x -> bars[i].set(x.toDouble()) }
    val k = remember { feed(0f); Tick() }
    val t = rememberReel(on, { k.clock = 0f; feed(0f) }) { if (k.every(0.12f, it)) feed(k.clock) }
    val done by remember { derivedStateOf { t.value > 1.5f } }
    Bar("Diagnóstico", true, Ico.REFRESH)
    Tile(Modifier.fillMaxWidth().height(64.dp), 11.dp) {
        if (done) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) { Icon(Ico.WARN, 26.dp, c.warn); Column(Modifier.padding(start = 12.dp)) { Text("2 códigos", fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 19.sp); Small("Luz da injeção acesa") } }
        else Column(Modifier.fillMaxSize(), Arrangement.SpaceEvenly) { Text("Lendo a central do carro", fontWeight = FontWeight.SemiBold, fontSize = 13.sp); Canvas(Modifier.fillMaxWidth().height(5.dp)) { val h = size.height; drawLine(c.ring, Offset(h / 2, h / 2), Offset(size.width - h / 2, h / 2), h, StrokeCap.Round); drawLine(c.accent, Offset(h / 2, h / 2), Offset(h / 2 + (size.width - h) * ramp(t.value, 0f, 1.5f), h / 2), h, StrokeCap.Round) } }
    }
    listOf(Triple("P0301", "Confirmado", "Falha de ignição no cilindro 1"), Triple("P0171", "Pendente", "Mistura pobre (B1)")).forEachIndexed { i, (code, kind, text) ->
        Tile(Modifier.fillMaxWidth().height(70.dp), 11.dp) { Column(Modifier.fillMaxSize().graphicsLayer { val k = ramp(t.value, 1.6f + i * 0.4f, 2.2f + i * 0.4f); alpha = k; translationX = (1 - k) * 40.dp.toPx() }, Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(code, color = c.warn, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 20.sp); Spacer(Modifier.width(9.dp)); Small(kind, Modifier.clip(RoundedCornerShape(6.dp)).background(c.raised).padding(horizontal = 7.dp, vertical = 1.dp)) }
            Text(text, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1)
        } }
    }
    Text("Sensores ao vivo", Modifier.padding(start = 4.dp, top = 2.dp), fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
    bars.chunked(2).forEach { two -> Row(Modifier.height(76.dp), Arrangement.spacedBy(8.dp)) { two.forEach { Meter(it, Modifier.weight(1f).fillMaxHeight()) } } }
}

@Composable
private fun Num(label: String, unit: String, modifier: Modifier = Modifier, value: () -> String) = Column(modifier) {
    val s by remember { derivedStateOf(value) }; Small(label); Row { Text(s, Modifier.alignByBaseline(), fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 22.sp, maxLines = 1); Small(" $unit", Modifier.alignByBaseline()) }
}

@Composable
private fun TripScene(on: Boolean, map: ImageBitmap) {
    val c = LocalColors.current; val t = rememberReel(on); val pm = remember { PathMeasure().apply { setPath(StageMap.track, false) } }; val box = remember { StageMap.track.getBounds() }; val done = remember { Path() }
    fun part() = ((t.value - 0.3f) / 4.2f).coerceIn(0.02f, 1f).let { it * it * (3 - 2 * it) }
    Bar("Volta em Interlagos", true, Ico.STAR, Ico.SHARE)
    Tile(Modifier.fillMaxWidth().height(312.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val k = min(size.width / (box.width + 90f), size.height / (box.height + 90f)); val o = box.center
            withTransform({ translate(size.width / 2 - o.x, size.height / 2 - o.y); scale(k, k, o) }) {
                drawImage(map, filterQuality = FilterQuality.Medium); val end = pm.length * part(); done.reset(); pm.getSegment(0f, end, done, true); route(done, c.accent, 4.dp.toPx() / k)
                fun dot(p: Offset, col: Color) { drawCircle(Color.White, 6.dp.toPx() / k, p); drawCircle(col, 4.4.dp.toPx() / k, p) }
                dot(pm.getPosition(0f), Color(0xFF17B45B)); dot(pm.getPosition(end), c.accent)
            }
        }
    }
    Tile(Modifier.fillMaxWidth(), 14.dp) { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row { Num("Distância", "km", Modifier.weight(1f)) { num(4.3 * part(), 1) }; Num("Duração", "min", Modifier.weight(1f)) { (161 * part()).toInt().let { "%d:%02d".format(it / 60, it % 60) } }; Num("Máxima", "km/h", Modifier.weight(1f)) { num(165.0 * ramp(t.value, 0.3f, 3f), 0) } }
        Row { Num("Consumo", "km/L", Modifier.weight(1f)) { num(6.0 + 3.4 * part(), 1) }; Num("Gasto", "", Modifier.weight(1f)) { "R$ " + num(2.84 * part(), 2) }; Num("Média", "km/h", Modifier.weight(1f)) { num(96.0 * ramp(t.value, 0.3f, 4f), 0) } }
    } }
}

@Composable
private fun RaceScene(on: Boolean, map: ImageBitmap) {
    val c = LocalColors.current; val r = remember { Runner() }; val t = rememberReel(on, r::reset, r::step); val green = Color(0xFF17B45B)
    // Começa atrás do amigo e passa na frente.
    fun lead() = -0.55f + 1.45f * ramp(t.value, 1.2f, 4.2f)
    val ahead by remember { derivedStateOf { lead() > 0 } }
    Bar("Corrida", true, Ico.FLAG)
    Tile(Modifier.fillMaxWidth().height(112.dp), 13.dp) { Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
        val lap by remember { derivedStateOf { lapTime(62_300L + (t.value * 1000).toLong()) } }; val gap by remember { derivedStateOf { delta((-lead() * 1000).toLong()) } }
        Small("Volta em Interlagos, contra Rafa"); Row(Modifier.fillMaxWidth()) { Text(lap, Modifier.weight(1f).alignByBaseline(), fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 38.sp, maxLines = 1); Text(gap, Modifier.alignByBaseline(), color = if (ahead) green else c.warn, fontWeight = FontWeight.Bold, fontSize = 20.sp) }
        Canvas(Modifier.fillMaxWidth().height(5.dp)) { val h = size.height; drawLine(c.ring, Offset(h / 2, h / 2), Offset(size.width - h / 2, h / 2), h, StrokeCap.Round); drawLine(c.accent, Offset(h / 2, h / 2), Offset(h / 2 + (size.width - h) * (0.44f + t.value * 0.007f).coerceAtMost(1f), h / 2), h, StrokeCap.Round) }
    } }
    Tile(Modifier.fillMaxWidth().height(214.dp)) { Chase(t, r, map, Modifier.fillMaxSize(), 1.0) { lead().toDouble() } }
    Box(Modifier.fillMaxWidth().height(162.dp)) {
        // As duas primeiras linhas trocam de lugar na ultrapassagem.
        fun swap() = ramp(t.value, 2.1f, 2.8f)
        @Composable fun line(name: String, time: String, me: Boolean, slot: () -> Float) = Row(Modifier.fillMaxWidth().height(50.dp).graphicsLayer { translationY = slot() * 56.dp.toPx() }.clip(RoundedCornerShape(13.dp)).background(if (me) mix(c.card, c.accent, 0.3f) else c.card).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val place by remember { derivedStateOf { "${(slot() + 0.5f).toInt() + 1}" } }; Text(place, Modifier.width(24.dp), fontWeight = FontWeight.Bold, fontSize = 17.sp); Text(name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp); Text(time, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        line("Bia", "2:29.40", false) { 2f }; line("Rafa", "2:23.90", false) { swap() }; line("Você", "2:23.00", true) { 1 - swap() }
    }
}

@Composable
private fun CardScene(on: Boolean) {
    val c = LocalColors.current; val t = rememberReel(on); val night = Color(0xFF0B0E10); val soft = Color(0xFFC3CAD0); val hi = mix(c.accent, Color.White, 0.3f)
    Bar("Piloto e amigos", true, Ico.SHARE)
    Column(Modifier.fillMaxWidth().graphicsLayer { rotationY = 9f * sin(t.value * 1.1f) * (1 - ramp(t.value, 3.5f, 6f) * 0.5f); cameraDistance = 14f }.clip(RoundedCornerShape(17.dp)).background(Brush.linearGradient(listOf(mix(night, c.accent, 0.5f), mix(night, c.accent, 0.14f), night)))
        .drawWithContent {
            fun slant(x: Float, w: Float) = Path().apply { val k = size.height * 0.21f; moveTo(x + k, 0f); lineTo(x + k + w, 0f); lineTo(x + w - k, size.height); lineTo(x - k, size.height); close() }
            for (i in 0..2) drawPath(slant(size.width * (0.7f + i * 0.13f), size.width * 0.055f), c.accent.copy(alpha = 0.18f - i * 0.05f)); drawContent()
            // Um brilho atravessa o card de tempos em tempos.
            val k = (t.value % 3.2f) / 1.1f; if (k < 1f) drawPath(slant(size.width * (-0.35f + 1.6f * k), size.width * 0.16f), Color.White.copy(alpha = 0.12f))
        }.border(1.5.dp, Brush.linearGradient(listOf(c.accent, c.accent.copy(alpha = 0.15f))), RoundedCornerShape(17.dp)).padding(15.dp), Arrangement.spacedBy(13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp, 58.dp).clip(Slant).background(c.accent), Alignment.Center) { Text("BR", color = c.onAccent, fontFamily = Display, fontWeight = FontWeight.Black, fontSize = 23.sp) }
            Column(Modifier.weight(1f).padding(horizontal = 11.dp)) { Text("Bia Reis", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 23.sp); Small("@bia.reis", color = hi); Small("P1 · Honda Civic 2001", color = soft) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) { val n by remember { derivedStateOf { 1 + (3.01f * ramp(t.value, 0.4f, 2.6f)).toInt() } }; Text("NÍVEL", color = soft, fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold); Text("$n", color = hi, fontFamily = Display, fontWeight = FontWeight.Black, fontSize = 29.sp, lineHeight = 32.sp) }
        }
        Canvas(Modifier.fillMaxWidth().height(8.dp).clip(Slant)) { drawRect(Color.White.copy(alpha = 0.14f)); drawRect(hi, size = size.copy(width = size.width * (0.08f + 0.64f * ramp(t.value, 0.4f, 2.6f)))) }
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) { Row { Num("0 a 100", "s", Modifier.weight(1f)) { num(16.0 - 4.8 * ramp(t.value, 0.4f, 2.4f), 1) }; Num("Máxima", "km/h", Modifier.weight(1f)) { num(172.0 * ramp(t.value, 0.4f, 2.4f), 0) }; Num("Rodados", "km", Modifier.weight(1f)) { num(1240.0 * ramp(t.value, 0.4f, 2.4f), 0) } } }
    }
    Text("Garagem", Modifier.padding(start = 4.dp, top = 4.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp)
    listOf(Triple("P1", "Honda Civic 2001", "115 cv · 1240 km"), Triple("P2", "VW Gol GTI 1994", "141 cv · 320 km"), Triple("P3", "Fiat Uno 1990", "60 cv · 85 km"), Triple("", "Fiat Mobi 2024", "Alugado · 74 cv")).forEachIndexed { i, (tag, name, sub) ->
        Tile(Modifier.fillMaxWidth().height(62.dp).graphicsLayer { val k = ramp(t.value, 0.9f + i * 0.35f, 1.6f + i * 0.35f); alpha = k; translationX = (1 - k) * 60.dp.toPx() }, 10.dp) { Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp, 37.dp).clip(Slant).background(if (tag.isEmpty()) c.raised else c.accent), Alignment.Center) { if (tag.isEmpty()) Icon(Ico.CAR, 19.dp, c.dim) else Text(tag, color = c.onAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(name, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1); Small(sub) }; if (i == 0) Small("Em uso", color = hi)
        } }
    }
}
