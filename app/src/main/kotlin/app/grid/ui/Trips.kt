package app.grid.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.grid.core.geo.GeoPoint
import app.grid.core.model.*
import app.grid.core.telemetry.AccelTimer
import app.grid.core.trip.*
import app.grid.share.Piece
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun hour(ms: Long) = java.text.SimpleDateFormat("HH:mm", Br).format(java.util.Date(ms))
/** Nome dado pela pessoa ou, sem ele, a hora em que o trajeto começou. */
fun TripMeta.title() = name.ifBlank { "Trajeto das ${hour(startedAt)}" }

/** Um cartão por dia com a soma, que se abre nos trajetos daquele dia. */
@Composable
fun TripsScreen(onBack: () -> Unit, onShare: (List<TripMeta>) -> Unit = {}, open: (TripMeta) -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current
    val trips by g.store.trips.collectAsState(); val live by g.drive.tripFlow.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }; var fav by rememberSaveable { mutableStateOf(false) }; var period by rememberSaveable { mutableStateOf(TripPeriod.ALL) }
    var minKm by rememberSaveable { mutableIntStateOf(0) }; var accel by rememberSaveable { mutableStateOf(false) }; var panel by remember { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf(listOf<String>()) }; var closed by rememberSaveable { mutableStateOf(listOf<String>()) }
    val f = TripFilter(query, fav, period, minKm, accel); val now = System.currentTimeMillis()
    val found = remember(trips, f, now / 60_000) { TripLog.filter(trips, f, now) }
    val days = remember(found) { TripLog.days(found) }
    if (panel) Sheet("Filtrar trajetos", { panel = false }) {
        Heading("Período"); Choice(TripPeriod.entries, period, { it.label }, { period = it })
        Heading("Distância"); Choice(listOf(0, 5, 20, 100), minKm, { if (it == 0) "Qualquer" else "Mais de $it km" }, { minKm = it })
        Toggle("Só com arrancada", "Trajetos em que o PITDASH cronometrou uma saída ou retomada", accel) { accel = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Action("Ver ${found.size} ${if (found.size == 1) "trajeto" else "trajetos"}", { panel = false }); if (f.count > 0) Action("Limpar", { period = TripPeriod.ALL; minKm = 0; accel = false }, primary = false) }
    }
    Frame("Trajetos", onBack, {
        Tap(Ico.STAR, if (fav) "Mostrar todos" else "Só favoritos", { fav = !fav }, tint = if (fav) c.accentText else c.dim)
        Box { Tap(Ico.FILTER, "Filtrar", { panel = true }, tint = if (f.count > 0) c.accentText else c.text); if (f.count > 0) Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(8.dp).clip(RoundedCornerShape(4.dp)).background(c.accent)) }
    }) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(13.dp)).background(c.card).height(48.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ico.SEARCH, 20.dp, c.dim)
            Box(Modifier.weight(1f).padding(horizontal = 11.dp), Alignment.CenterStart) {
                if (query.isEmpty()) Text("Nome ou data, como 29/12", color = c.dim, fontSize = 15.sp, maxLines = 1)
                BasicTextField(query, { query = it.take(60) }, Modifier.fillMaxWidth().semantics { contentDescription = "Buscar trajetos" }, singleLine = true, textStyle = Body.copy(color = c.text), cursorBrush = SolidColor(c.accentText))
            }
            if (query.isNotEmpty()) Tap(Ico.CLOSE, "Limpar busca", { query = "" }, size = 18.dp, tint = c.dim)
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (live != null && !f.active) item("live") { Panel { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Gravando agora", fontWeight = FontWeight.Bold); Dim("Fecha sozinho 3 minutos depois de desligar o motor") }; Action("Encerrar", { g.drive.endTrip() }, primary = false) } } }
            if (days.isEmpty()) item("vazio") {
                if (f.active) Empty(Ico.SEARCH, "Nada encontrado", if (fav && f.count == 0 && query.isBlank()) "Toque na estrela de um trajeto para guardar aqui" else "Tente outra data, parte do nome ou menos filtros") { Action("Mostrar todos", { query = ""; fav = false; period = TripPeriod.ALL; minKm = 0; accel = false }, primary = false) }
                else if (live == null) Empty(Ico.CHART, "Nenhum trajeto ainda", "O PITDASH grava sozinho desde a partida do motor")
            }
            items(days, key = { it.key }) { d ->
                // Procurando algo, os dias já vêm abertos: o que se busca é o trajeto.
                val on = if (f.active) d.key !in closed else d.key in opened
                DayCard(d, on, now, { if (f.active) closed = if (on) closed + d.key else closed - d.key else opened = if (on) opened - d.key else opened + d.key }, { onShare(d.sum.counted.sortedBy { it.startedAt }) }, open)
            }
        }
    }
}

@Composable
private fun DayCard(d: TripDay, on: Boolean, now: Long, toggle: () -> Unit, share: () -> Unit, open: (TripMeta) -> Unit) {
    val c = LocalColors.current; val g = LocalGraph.current; val many = g.store.state.collectAsState().value.profile.garage.size > 1; val turn by animateFloatAsState(if (on) 180f else 0f, label = "seta")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.card).animateContentSize()) {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = if (on) "Fechar o dia" else "Ver os trajetos do dia", onClick = toggle).padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(TripLog.dayName(d.at, now), fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (d.trips.all { it.demo }) Tag("Demo", false)
                Dim(if (d.trips.size == 1) "1 trajeto" else "${d.trips.size} trajetos", Modifier.padding(horizontal = 9.dp)); Icon(Ico.DOWN, 22.dp, c.text, modifier = Modifier.rotate(turn))
            }
            Spacer(Modifier.height(8.dp))
            Row { Stat("Distância", num(d.sum.km, 1), Modifier.weight(1f), "km"); Stat("Tempo", duration(d.sum.ms), Modifier.weight(1f)); Stat("Média", d.sum.kml?.let { num(it, 1) } ?: "--", Modifier.weight(1.15f), "km/L"); Stat("Máxima", num(d.sum.top, 0), Modifier.weight(1.05f), "km/h") }
        }
        if (on) {
            d.trips.sortedBy { it.startedAt }.forEach { t ->
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(c.line))
                Row(Modifier.fillMaxWidth().clickable { open(t) }.padding(start = 16.dp, end = 4.dp).heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(t.title(), Modifier.weight(1f, false).padding(end = 8.dp), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); if (t.demo && !d.trips.all { it.demo }) Tag("Demo", false) }
                        Dim("${hour(t.startedAt)} às ${hour(t.endedAt)} · ${num(t.km, 1)} km · ${duration(t.endedAt - t.startedAt)}" + if (many && t.car.isNotBlank()) " · ${t.car}" else "")
                    }
                    Tap(Ico.STAR, if (t.favorite) "Tirar dos favoritos" else "Favoritar", { g.store.editTrip(t.id) { it.copy(favorite = !it.favorite) } }, tint = if (t.favorite) c.accentText else c.dim.copy(alpha = 0.6f), fill = t.favorite)
                }
            }
            Action("Compartilhar o dia", share, Modifier.fillMaxWidth().padding(14.dp), Ico.SHARE, primary = false)
        }
    }
}

private class Series(val name: String, val unit: String, val dec: Int, val color: Color, val max: Float, val get: (TripPoint) -> Float?)

@Composable
fun TripScreen(meta: TripMeta, onShare: (TripMeta, Piece) -> Unit = { _, _ -> }, onBack: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current
    val trips by g.store.trips.collectAsState(); val m = trips.firstOrNull { it.id == meta.id } ?: meta
    val pts by produceState<List<TripPoint>?>(null, m.id) { value = withContext(Dispatchers.IO) { g.store.tripPoints(m.id) } }
    var tab by rememberSaveable { mutableIntStateOf(0) }; var course by remember { mutableStateOf(false) }; var naming by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<String?>(null) }
    var cursor by remember { mutableIntStateOf(-1) }
    if (del) Confirm("Apagar trajeto?", "\"${m.title()}\", de ${dateTime(m.startedAt)}, some deste aparelho.", "Apagar", { del = false }) { g.store.deleteTrip(m.id); onBack() }
    if (naming) Prompt("Nome do trajeto", "Nome", m.name, "Salvar", { naming = false }, blank = m.name.isNotEmpty()) { n -> g.store.editTrip(m.id) { it.copy(name = n) } }
    if (course) Prompt("Transformar em percurso", "Nome do percurso", m.name.ifBlank { "Percurso ${dateTime(m.startedAt)}" }, "Criar", { course = false }) { n ->
        val p = pts.orEmpty().mapNotNull { x -> if (x.lat != null && x.lon != null) GeoPoint(x.lat!!, x.lon!!) else null }
        note = if (g.drive.routeFrom(n, p) != null) "Percurso criado. Ele está no menu Percursos" else "Trajeto curto demais para virar percurso"
    }
    Frame(m.title(), onBack, {
        Tap(Ico.STAR, if (m.favorite) "Tirar dos favoritos" else "Favoritar", { g.store.editTrip(m.id) { it.copy(favorite = !it.favorite) } }, tint = if (m.favorite) c.accentText else c.text, fill = m.favorite, box = 44.dp)
        Tap(Ico.PENCIL, "Renomear", { naming = true }, size = 20.dp, box = 44.dp); Tap(Ico.TRASH, "Apagar", { del = true }, box = 44.dp)
        Tap(Ico.SHARE, "Compartilhar", { onShare(m, listOf(Piece.MAP, Piece.CHART, Piece.ACCEL)[tab]) }, box = 44.dp)
    }) {
        val p = pts
        if (p == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = c.accent) }; return@Frame }
        Dim("${TripLog.longDate(m.startedAt)}, das ${hour(m.startedAt)} às ${hour(m.endedAt)}" + if (m.car.isNotBlank()) " · ${m.car}" else "", Modifier.padding(start = 6.dp, bottom = 10.dp))
        Choice(listOf(0, 1, 2), tab, { listOf("Mapa", "Gráficos", "Arrancada")[it] }, { tab = it }); note?.let { Text(it, Modifier.padding(top = 8.dp), color = c.accentText) }
        Spacer(Modifier.height(10.dp))
        when (tab) {
            0 -> {
                val geo = remember(p) { TripLog.legs(p).flatten() }
                if (geo.size < 2) { Empty(Ico.MAP, "Sem GPS neste trajeto", "Libere a localização para desenhar o caminho"); return@Frame }
                val gp = remember(geo) { geo.map { GeoPoint(it.lat!!, it.lon!!) } }
                val lines = remember(geo, c) { speedLines(geo, m.topSpeed.toFloat(), c) }
                FitMap(gp, lines, listOf(MapDot(gp.first(), Color(0xFF17B45B)), MapDot(gp.last(), c.warn)), Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)))
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Stat("Distância", num(m.km, 1), Modifier.weight(1f), "km"); Stat("Combustível", num(m.liters, 2), Modifier.weight(1f), "L"); Stat("Custo", money(m.cost), Modifier.weight(1.2f)); Stat("Média", num(m.avgSpeed, 0), Modifier.weight(1f), "km/h")
                }
                Action("Transformar em percurso", { course = true }, Modifier.fillMaxWidth().padding(bottom = 10.dp), Ico.ROUTE)
            }
            1 -> TripCharts(p, cursor) { cursor = it }
            else -> Scroll {
                if (m.accel.isEmpty()) Empty(Ico.CLOCK, "Nenhuma arrancada", "Saindo do zero ou retomando, o PITDASH cronometra sozinho") else Panel {
                    m.accel.sortedBy { AccelTimer.keys.indexOf(it.key) }.forEach { a -> Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(AccelTimer.label(a.key), Modifier.weight(1f), color = c.dim); Text("${num(a.seconds, 2)} s", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        if (g.store.state.collectAsState().value.profile.let { p -> p.garage.firstOrNull { it.id == m.carId } ?: p.main }.best[a.key]?.seconds == a.seconds) Box(Modifier.padding(start = 10.dp)) { Tag("Recorde", true) }
                    } }
                }
            }
        }
    }
}

/** Trechos coloridos: devagar neutro, rápido na cor do piloto. */
internal fun speedLines(p: List<TripPoint>, top: Float, c: GridColors): List<MapLine> {
    val out = ArrayList<MapLine>(); var bucket = -1; var cur = ArrayList<GeoPoint>()
    val lo = if (c.dark) Color(0xFF4C565E) else Color(0xFF8B949B)
    fun flush() { if (cur.size > 1) out += MapLine(cur, mix(lo, c.accent, bucket / 5f), 11f) }
    for (leg in TripLog.legs(p)) { for (x in leg) {
        val b = ((x.speed ?: 0f) / top.coerceAtLeast(20f) * 5.99f).toInt().coerceIn(0, 5); val q = GeoPoint(x.lat!!, x.lon!!)
        if (b != bucket) { if (cur.isNotEmpty()) cur += q; flush(); cur = arrayListOf(q); bucket = b } else cur += q
    }; flush(); cur = ArrayList(); bucket = -1 }
    return out
}

@Composable
internal fun ColumnScope.TripCharts(p: List<TripPoint>, cursor: Int, onCursor: (Int) -> Unit) {
    val c = LocalColors.current
    val all = remember(p, c) { listOf(
        Series("Velocidade", "km/h", 0, c.accentText, 200f) { it.speed }, Series("RPM", "rpm", 0, Color(0xFFF2A93B), 8000f) { it.rpm }, Series("Coletor", "kPa", 0, Color(0xFFA594F9), 105f) { it.map },
        Series("Borboleta", "%", 0, Color(0xFF4DA3FF), 100f) { it.throttle }, Series("Potência", "cv", 0, Color(0xFFFF6B6B), 180f) { it.power }, Series("Consumo", "km/L", 1, Color(0xFF4CC38A), 25f) { it.kml }, Series("Água", "°C", 0, Color(0xFFFF8FC7), 130f) { it.coolant },
    ).filter { s -> p.any { s.get(it) != null } } }
    if (all.isEmpty() || p.size < 2) { Empty(Ico.CHART, "Sem dados", "Este trajeto não tem leituras"); return }
    var on by remember { mutableStateOf(all.take(3).map { it.name }.toSet()) }
    var from by remember { mutableFloatStateOf(0f) }; var zoom by remember { mutableFloatStateOf(1f) }
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { all.forEach { s ->
        val k = s.name in on
        Row(Modifier.clip(RoundedCornerShape(9.dp)).background(if (k) c.raised else c.card).clickable { on = if (k) on - s.name else on + s.name }.padding(horizontal = 11.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(if (k) s.color else c.line)); Text("  ${s.name}", color = if (k) c.text else c.dim, fontSize = 13.sp)
        }
    } }
    val total = p.last().t.toFloat().coerceAtLeast(1f); val span = total / zoom; val start = from * (total - span)
    val i = if (cursor in p.indices) cursor else p.size / 2
    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp).clip(RoundedCornerShape(16.dp)).background(c.card).padding(12.dp)) {
        Canvas(Modifier.fillMaxSize().pointerInput(p, zoom, from) {
            fun pick(x: Float) { val t = start + x / size.width * span; onCursor(p.indices.minByOrNull { kotlin.math.abs(p[it].t - t) } ?: 0) }
            detectTapGestures { pick(it.x) }
        }.pointerInput(p, zoom, from) { detectDragGestures { ch, _ -> ch.consume(); val t = start + ch.position.x / size.width * span; onCursor(p.indices.minByOrNull { kotlin.math.abs(p[it].t - t) } ?: 0) } }) {
            for (k in 0..4) drawLine(c.line, Offset(0f, size.height * k / 4), Offset(size.width, size.height * k / 4), 1.dp.toPx())
            val stride = (p.size / zoom / size.width).toInt().coerceAtLeast(1)
            for (s in all) if (s.name in on) {
                val path = Path(); var pen = false
                for (k in p.indices step stride) {
                    val v = s.get(p[k]); val x = (p[k].t - start) / span * size.width
                    if (v == null) { pen = false; continue }
                    if (x < -60 || x > size.width + 60) { pen = false; continue }
                    val y = size.height * (1 - (v / s.max).coerceIn(0f, 1f))
                    if (pen) path.lineTo(x, y) else path.moveTo(x, y); pen = true
                }
                drawPath(path, s.color, style = Stroke(2.dp.toPx()))
                s.get(p[i])?.let { v -> val x = (p[i].t - start) / span * size.width; if (x in 0f..size.width) { val o = Offset(x, size.height * (1 - (v / s.max).coerceIn(0f, 1f))); drawLine(c.text.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx()); drawCircle(c.text, 6.dp.toPx(), o); drawCircle(s.color, 4.5.dp.toPx(), o) } }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Tap(Ico.MINUS, "Reduzir", { zoom = (zoom / 2).coerceAtLeast(1f) }); Slider(from, { from = it }, Modifier.weight(1f), enabled = zoom > 1f); Tap(Ico.PLUS, "Ampliar", { zoom = (zoom * 2).coerceAtMost(64f) })
    }
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Stat("Tempo", "%d:%02d".format(p[i].t / 60000, p[i].t / 1000 % 60)); all.forEach { s -> Stat(s.name, s.get(p[i])?.let { num(it.toDouble(), s.dec) } ?: "--", unit = s.unit) }
    }
}

