package app.grid.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.grid.BuildConfig
import app.grid.CrashLog
import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import app.grid.core.model.*
import app.grid.core.obd.*
import app.grid.core.race.Route
import app.grid.core.race.RacePhase
import app.grid.core.telemetry.AccelTimer
import app.grid.data.newId
import app.grid.link.Found
import app.grid.link.Scanner
import app.grid.update.UpdateState
import app.grid.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Screen(val title: String, val ico: Ico, val sub: String) {
    PILOT("Piloto e amigos", Ico.USER, "Carro, recordes e comparação"), ALERTS("Alertas", Ico.BELL, "Falhas, avisos e recordes"),
    ROUTES("Percursos", Ico.ROUTE, "Crie, corra e bata tempos"), TRIPS("Trajetos", Ico.CHART, "Tudo que você já rodou"),
    FUEL("Combustível", Ico.FUEL, "Abastecimentos e gasto"), DIAG("Diagnóstico", Ico.WRENCH, "Códigos de falha da ECU"),
    SENSORS("Sensores", Ico.LIST, "Todos os dados ao vivo"), 
    PRESETS("Presets", Ico.SAVE, "Painéis salvos"), LINK("Conexão", Ico.BLUETOOTH, "Leitor OBD2"), SETTINGS("Ajustes", Ico.SETTINGS, "Cor, tema, gravação"),
}

@Composable
fun Frame(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalColors.current
    Column(Modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Ico.BACK, "Voltar", onBack); Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 1); actions()
        }
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), content = content)
    }
}

@Composable
private fun Scroll(content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp), content = content)
}

@Composable
fun MenuScreen(onBack: () -> Unit, go: (Screen) -> Unit) = Frame("Menu", onBack) {
    val c = LocalColors.current
    LazyVerticalGrid(GridCells.Adaptive(210.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { PlayerCard(onClick = { go(Screen.PILOT) }) }
        items(Screen.entries - Screen.PILOT) { s ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.card).clickable { go(s) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(s.ico, 26.dp, c.accentText); Column(Modifier.padding(start = 14.dp)) { Text(s.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp); Dim(s.sub) }
            }
        }
    }
}

fun share(ctx: Context, f: File, mime: String) = runCatching {
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).apply { clipData = ClipData.newRawUri("", uri) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Enviar").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
fun shareText(ctx: Context, name: String, text: String) { val f = File(ctx.cacheDir, "share/" + name.filter { it.isLetterOrDigit() || it in " -_" }.trim().ifEmpty { "grid" } + ".grid"); f.parentFile?.mkdirs(); f.writeText(text); share(ctx, f, "application/octet-stream") }

// ---------------------------------------------------------------- Conexão

@Composable
fun LinkScreen(onBack: () -> Unit) = Frame("Conexão", onBack) {
    val g = LocalGraph.current; val c = LocalColors.current; val ctx = LocalContext.current
    val s by g.store.state.collectAsState(); val obd by g.drive.obd.collectAsState(); val rate by g.drive.engine.rate.collectAsState()
    var granted by remember { mutableStateOf(Scanner.permissions.all { androidx.core.content.ContextCompat.checkSelfPermission(ctx, it) == 0 }) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> granted = r.values.all { it }; g.drive.start() }
    var found by remember { mutableStateOf<List<Found>>(emptyList()) }
    var wifi by remember { mutableStateOf(false) }
    LaunchedEffect(granted) { if (granted) Scanner.scan(ctx).collect { found = it } }
    fun use(a: Adapter) { g.store.update { it.copy(adapter = a, protocol = null) }; g.drive.reconnect(); g.drive.start() }
    if (wifi) { Prompt("Leitor Wi-Fi", "Endereço e porta", "192.168.0.10:35000", "Conectar", { wifi = false }) { use(Adapter(LinkKind.WIFI, it, "OBD Wi-Fi")) } }
    Scroll {
        Panel {
            val st = obd
            val (t, d) = when (st) {
                is ObdState.Online -> "Conectado ao carro" to "${st.adapter} · ${st.protocol} · ${st.supported.size} sensores · ${num(rate, 1)} leituras/s"
                is ObdState.WaitingEcu -> "Leitor ok, ECU em silêncio" to "Ligue a chave na posição II. O GRID tenta de novo sozinho."
                is ObdState.Connecting -> st.step to "A primeira conexão pode levar uns 20 segundos em carros mais antigos."
                is ObdState.Failed -> st.message to "Nova tentativa em ${st.retryInMs / 1000} s"
                ObdState.Idle -> "Sem leitor" to "Escolha abaixo. Sem ele, o GRID usa só GPS e força G."
            }
            Text(t, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = if (st is ObdState.Failed) c.warn else c.text); Dim(d)
            if (s.adapter != null) Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                Action("Reconectar", { g.drive.reconnect() }, icon = Ico.REFRESH, primary = false)
                Action("Desconectar", { g.store.update { it.copy(adapter = null) }; g.drive.disconnect() }, primary = false)
            }
        }
        if (!granted) Panel { Text("O GRID precisa do Bluetooth para falar com o leitor."); Spacer(Modifier.height(10.dp)); Action("Permitir Bluetooth", { ask.launch(Scanner.permissions) }) }
        else {
            Heading("Aparelhos por perto")
            if (found.isEmpty()) Dim("Procurando. Deixe o leitor no conector com a chave ligada. Se pedir senha, tente 1234 ou 0000.", size = 14)
            else Panel(pad = 6.dp) { found.forEach { f ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { use(f.adapter) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ico.BLUETOOTH, 22.dp, if (f.likely) c.accentText else c.dim)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(f.adapter.name, fontWeight = FontWeight.SemiBold); Dim(f.adapter.kind.label + if (f.paired) " · pareado" else "") }
                    if (f.adapter.address == s.adapter?.address) Tag("Em uso", true) else if (f.likely) Tag("Parece OBD", false)
                }
            } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Leitor Wi-Fi", { wifi = true }, icon = Ico.WIFI, primary = false)
            Action("Demonstração", { use(Adapter(LinkKind.DEMO, "demo", "Demonstração")) }, icon = Ico.PLAY, primary = false)
        }
        Dim("A demonstração usa um carro simulado. Ela não mexe nos seus recordes. O leitor OBD2 atende um aparelho por vez: se a multimídia estiver conectada, o celular não consegue, e vice-versa.")
    }
}

// ---------------------------------------------------------------- Sensores

@Composable
fun SensorsScreen(onBack: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val s by g.store.state.collectAsState(); val obd by g.drive.obd.collectAsState()
    var custom by remember { mutableStateOf(false) }
    if (custom) CustomPidSheet { custom = false }
    Frame("Sensores", onBack, { Tap(Ico.PLUS, "Novo PID", { custom = true }) }) {
        val sup = (obd as? ObdState.Online)?.supported
        val list = remember(sup, s.customPids) { (Sensors.customDefs + Sensors.all).filter { sup == null || it.pid == null || it.pid in sup } }
        LazyVerticalGrid(GridCells.Adaptive(250.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            items(list, key = { it.id }) { d ->
                val l = rememberLive(d, CardSpec("x", sensor = d.id))
                Column(Modifier.clip(RoundedCornerShape(12.dp)).background(c.card).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(d.ico(), 18.dp, c.accentText); Text(d.name, Modifier.weight(1f).padding(horizontal = 8.dp), color = c.dim, fontSize = 13.sp, maxLines = 1)
                        Text(l.text, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = if (l.alert) c.warn else c.text); Dim(" ${d.unit}")
                        if (s.customPids.any { it.id == d.id }) Tap(Ico.TRASH, "Apagar", { g.store.update { x -> x.copy(customPids = x.customPids.filterNot { it.id == d.id }) } }, size = 16.dp, box = 32.dp)
                    }
                    BarMeter(l, c.accent, Modifier.fillMaxWidth().padding(top = 6.dp).height(7.dp))
                }
            }
        }
    }
}

@Composable
private fun CustomPidSheet(onClose: () -> Unit) {
    val g = LocalGraph.current
    var n by remember { mutableStateOf("") }; var cmd by remember { mutableStateOf("") }; var f by remember { mutableStateOf("A") }; var u by remember { mutableStateOf("") }; var lo by remember { mutableStateOf("0") }; var hi by remember { mutableStateOf("100") }
    val pid = CustomPid("c_" + remember { newId() }, n.trim(), u.trim(), cmd, f, parseNum(lo) ?: 0.0, parseNum(hi) ?: 100.0)
    Sheet("Novo PID", onClose) {
        Dim("Para dados que o seu fabricante usa fora do padrão. A resposta vem em bytes A, B, C…")
        Field("Nome", n, { n = it.take(40) }); Field("Comando em hexadecimal (ex.: 22 1101)", cmd, { cmd = it.take(16) }, error = cmd.isNotBlank() && pid.copy(formula = "A").toDef() == null)
        Field("Fórmula (ex.: (A*256+B)/4)", f, { f = it }, error = Formula.parse(f) == null)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field("Unidade", u, { u = it.take(8) }, Modifier.weight(1f)); Field("Mínimo", lo, { lo = it }, Modifier.weight(1f), true); Field("Máximo", hi, { hi = it }, Modifier.weight(1f), true) }
        Action("Salvar", { g.store.update { it.copy(customPids = it.customPids + pid) }; onClose() }, enabled = n.isNotBlank() && pid.toDef() != null && pid.max > pid.min)
    }
}

// ---------------------------------------------------------------- Diagnóstico

@Composable
fun DiagScreen(onBack: () -> Unit) = Frame("Diagnóstico", onBack) {
    val g = LocalGraph.current; val c = LocalColors.current; val scope = rememberCoroutineScope(); val obd by g.drive.obd.collectAsState()
    var rep by remember { mutableStateOf<DiagnosticReport?>(null) }; var busy by remember { mutableStateOf(false) }; var msg by remember { mutableStateOf<String?>(null) }; var ask by remember { mutableStateOf(false) }
    val online = obd as? ObdState.Online
    fun read() { if (busy || online == null) return; busy = true; msg = null; scope.launch {
        try { rep = withContext(Dispatchers.Default) { g.drive.engine.exclusive { Diagnostics.read(it, g.drive.engine.isCan, online.supported) } }.also { r ->
            g.alerts.faults(r.codes.filter { it.kind != DtcKind.PERMANENT }.distinctBy { it.code }, !r.milOn || r.codes.any { it.kind == DtcKind.STORED }, g.drive.demo) } }
        catch (e: Exception) { msg = if (e is ElmException) e.message else "A leitura falhou" } finally { busy = false }
    } }
    LaunchedEffect(online != null) { if (online != null && rep == null) read() }
    if (ask) Confirm("Apagar códigos?", "A luz da injeção apaga e os monitores de emissões voltam ao zero. Se o defeito continuar, o código volta. Faça com o motor desligado e a chave ligada.", "Apagar", { ask = false }) {
        busy = true; scope.launch {
            try { val ok = withContext(Dispatchers.Default) { g.drive.engine.exclusive { Diagnostics.clear(it) } }; msg = if (ok) "Códigos apagados" else "A ECU recusou. Desligue o motor, deixe a chave ligada e tente de novo" }
            catch (e: Exception) { msg = "Não foi possível apagar" } finally { busy = false; read() }
        }
    }
    Scroll {
        if (online == null) { Empty(Ico.WRENCH, "Sem contato com a ECU", "Conecte o leitor e ligue a chave para ler os códigos"); return@Scroll }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Action(if (rep == null) "Ler códigos" else "Ler de novo", ::read, icon = Ico.REFRESH, enabled = !busy)
            if (rep?.codes?.isNotEmpty() == true) Action("Apagar", { ask = true }, icon = Ico.TRASH, danger = true, enabled = !busy)
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = c.accent, strokeWidth = 3.dp)
        }
        msg?.let { Text(it, fontWeight = FontWeight.SemiBold) }
        rep?.let { r ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (r.codes.isEmpty()) Ico.CHECK else Ico.WARN, 28.dp, if (r.codes.isEmpty()) c.accentText else c.warn)
                    Column(Modifier.padding(start = 12.dp)) { Text(if (r.codes.isEmpty()) "Nenhuma falha registrada" else "${r.codes.size} ${if (r.codes.size == 1) "código" else "códigos"}", fontWeight = FontWeight.Bold, fontSize = 18.sp); Dim(if (r.milOn) "Luz da injeção acesa" else "Luz da injeção apagada") }
                }
            }
            r.codes.forEach { d -> Panel { Row(verticalAlignment = Alignment.CenterVertically) { Text(d.code, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = c.warn); Spacer(Modifier.width(12.dp)); Tag(d.kind.label, false) }; Text(d.description, Modifier.padding(top = 4.dp)) } }
            if (r.freeze.isNotEmpty()) Panel {
                Heading("Quando ${r.freezeCode} apareceu"); Spacer(Modifier.height(8.dp))
                r.freeze.forEach { (d, v) -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) { Text(d.name, Modifier.weight(1f), color = c.dim); Text("${num(v, d.decimals)} ${d.unit}", fontWeight = FontWeight.SemiBold) } }
            }
            if (r.monitors.isNotEmpty()) Panel {
                Heading("Monitores de emissões"); Spacer(Modifier.height(8.dp))
                r.monitors.forEach { m -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { Text(m.name, Modifier.weight(1f)); Text(if (m.ready) "Pronto" else "Incompleto", color = if (m.ready) c.accentText else c.dim) } }
            }
            Dim(if (r.vin != null) "Chassi: ${r.vin}" else "Esta ECU não informa o chassi")
        }
    }
}

// ---------------------------------------------------------------- Trajetos

@Composable
fun TripsScreen(onBack: () -> Unit, open: (TripMeta) -> Unit) = Frame("Trajetos", onBack) {
    val g = LocalGraph.current; val trips by g.store.trips.collectAsState(); val live by g.drive.tripFlow.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (live != null) item { Panel { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Gravando agora", fontWeight = FontWeight.Bold); Dim("Fecha sozinho 3 minutos depois de desligar o motor") }; Action("Encerrar", { g.drive.endTrip() }, primary = false) } } }
        if (trips.isEmpty() && live == null) item { Empty(Ico.CHART, "Nenhum trajeto ainda", "O GRID grava sozinho desde a partida do motor") }
        items(trips, key = { it.id }) { t -> Panel(onClick = { open(t) }) {
            Row { Text(dateTime(t.startedAt), Modifier.weight(1f), fontWeight = FontWeight.Bold); if (t.demo) Tag("Demo", false) }
            Spacer(Modifier.height(6.dp))
            Row { Stat("Distância", num(t.km, 1), Modifier.weight(1f), "km"); Stat("Tempo", duration(t.endedAt - t.startedAt), Modifier.weight(1.2f)); Stat("Média", if (t.liters > 0.05) num(t.km / t.liters, 1) else "--", Modifier.weight(1f), "km/L"); Stat("Máxima", num(t.topSpeed, 0), Modifier.weight(1f), "km/h") }
        } }
    }
}

private class Series(val name: String, val unit: String, val dec: Int, val color: Color, val max: Float, val get: (TripPoint) -> Float?)

@Composable
fun TripScreen(meta: TripMeta, onBack: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val ctx = LocalContext.current
    val trips by g.store.trips.collectAsState(); val m = trips.firstOrNull { it.id == meta.id } ?: meta
    val pts by produceState<List<TripPoint>?>(null, m.id) { value = withContext(Dispatchers.IO) { g.store.tripPoints(m.id) } }
    var tab by remember { mutableIntStateOf(0) }; var naming by remember { mutableStateOf(false) }; var del by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<String?>(null) }
    var cursor by remember { mutableIntStateOf(-1) }
    if (del) Confirm("Apagar trajeto?", "O registro de ${dateTime(m.startedAt)} some deste aparelho.", "Apagar", { del = false }) { g.store.deleteTrip(m.id); onBack() }
    if (naming) Prompt("Transformar em percurso", "Nome do percurso", "Percurso ${dateTime(m.startedAt)}", "Criar", { naming = false }) { n ->
        val p = pts.orEmpty().mapNotNull { x -> if (x.lat != null && x.lon != null) GeoPoint(x.lat!!, x.lon!!) else null }
        note = if (g.drive.routeFrom(n, p) != null) "Percurso criado. Ele está no menu Percursos" else "Trajeto curto demais para virar percurso"
    }
    Frame(dateTime(m.startedAt), onBack, {
        Tap(Ico.SHARE, "Exportar CSV", { share(ctx, g.store.tripFile(m.id), "text/csv") }); Tap(Ico.TRASH, "Apagar", { del = true })
    }) {
        val p = pts
        if (p == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = c.accent) }; return@Frame }
        Choice(listOf(0, 1, 2), tab, { listOf("Mapa", "Gráficos", "Arrancada")[it] }, { tab = it }); note?.let { Text(it, Modifier.padding(top = 8.dp), color = c.accentText) }
        Spacer(Modifier.height(10.dp))
        when (tab) {
            0 -> {
                val geo = remember(p) { p.filter { it.lat != null && it.lon != null } }
                if (geo.size < 2) { Empty(Ico.MAP, "Sem GPS neste trajeto", "Libere a localização para desenhar o caminho"); return@Frame }
                val gp = remember(geo) { geo.map { GeoPoint(it.lat!!, it.lon!!) } }
                val lines = remember(geo, c) { speedLines(geo, m.topSpeed.toFloat(), c) }
                FitMap(gp, lines, listOf(MapDot(gp.first(), Color(0xFF17B45B)), MapDot(gp.last(), c.warn)), Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)))
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Stat("Distância", num(m.km, 1), Modifier.weight(1f), "km"); Stat("Combustível", num(m.liters, 2), Modifier.weight(1f), "L"); Stat("Custo", money(m.cost), Modifier.weight(1.2f)); Stat("Média", num(m.avgSpeed, 0), Modifier.weight(1f), "km/h")
                }
                Action("Transformar em percurso", { naming = true }, Modifier.fillMaxWidth().padding(bottom = 10.dp), Ico.ROUTE)
            }
            1 -> TripCharts(p, cursor) { cursor = it }
            else -> Scroll {
                if (m.accel.isEmpty()) Empty(Ico.CLOCK, "Nenhuma arrancada", "Saindo do zero ou retomando, o GRID cronometra sozinho") else Panel {
                    m.accel.sortedBy { AccelTimer.keys.indexOf(it.key) }.forEach { a -> Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(AccelTimer.label(a.key), Modifier.weight(1f), color = c.dim); Text("${num(a.seconds, 2)} s", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        if (g.store.state.collectAsState().value.profile.best[a.key]?.seconds == a.seconds) Box(Modifier.padding(start = 10.dp)) { Tag("Recorde", true) }
                    } }
                }
            }
        }
    }
}

/** Trechos coloridos: devagar neutro, rápido na cor do piloto. */
private fun speedLines(p: List<TripPoint>, top: Float, c: GridColors): List<MapLine> {
    val out = ArrayList<MapLine>(); var bucket = -1; var cur = ArrayList<GeoPoint>()
    val lo = if (c.dark) Color(0xFF4C565E) else Color(0xFF8B949B)
    fun flush() { if (cur.size > 1) out += MapLine(cur, mix(lo, c.accent, bucket / 5f), 11f) }
    for (x in p) {
        val b = ((x.speed ?: 0f) / top.coerceAtLeast(20f) * 5.99f).toInt().coerceIn(0, 5); val q = GeoPoint(x.lat!!, x.lon!!)
        if (b != bucket) { if (cur.isNotEmpty()) cur += q; flush(); cur = arrayListOf(q); bucket = b } else cur += q
    }
    flush(); return out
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

// ---------------------------------------------------------------- Percursos

@Composable
fun RoutesScreen(onBack: () -> Unit, open: (Route) -> Unit) {
    val g = LocalGraph.current; val routes by g.store.routes.collectAsState(); val runs by g.store.runs.collectAsState(); val draft by g.drive.drafting.collectAsState(); val fix by g.drive.fix.collectAsState()
    var naming by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<String?>(null) }
    if (naming) Prompt("Marcar a chegada", "Nome do percurso", "Percurso ${routes.size + 1}", "Salvar percurso", { naming = false }) { n -> note = if (g.drive.finishDraft(n) != null) "Percurso salvo" else "Ande pelo menos 150 m com GPS entre a largada e a chegada" }
    Frame("Percursos", onBack, { ImportButton { note = it } }) { Scroll {
        note?.let { Text(it, color = LocalColors.current.accentText) }
        Panel {
            if (draft == null) {
                Text("Criar na hora", fontWeight = FontWeight.Bold, fontSize = 17.sp); Dim("Marque a largada onde você está, dirija até o fim e marque a chegada.")
                Spacer(Modifier.height(10.dp)); Action("Marcar largada aqui", { g.drive.startDraft() }, icon = Ico.FLAG, enabled = fix != null); if (fix == null) Dim("Esperando o GPS", Modifier.padding(top = 6.dp))
            } else {
                Text("Largada marcada", fontWeight = FontWeight.Bold, fontSize = 17.sp); Dim("Dirija o trajeto. Terminando perto da largada, vira circuito.")
                Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Action("Marcar chegada", { naming = true }, icon = Ico.CHECK); Action("Cancelar", { g.drive.cancelDraft() }, primary = false) }
            }
        }
        if (routes.isEmpty()) Dim("Você também pode abrir um trajeto gravado e transformá-lo em percurso, ou importar o de um amigo.", size = 14)
        routes.forEach { r -> Panel(onClick = { open(r) }) {
            val best = runs.firstOrNull { it.routeId == r.id }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(r.name, fontWeight = FontWeight.Bold, fontSize = 17.sp); Dim("${num(r.lengthM / 1000, 2)} km · ${if (r.circuit) "circuito" else "ponto a ponto"} · por ${r.author}") }
                Column(horizontalAlignment = Alignment.End) { Text(best?.let { lapTime(it.timeMs) } ?: "--", fontWeight = FontWeight.Bold, fontSize = 20.sp); Dim(best?.driver ?: "sem tempo") }
            }
        } }
        Dim("Use para medir o seu próprio tempo, respeitando a via. Para andar no limite, só em pista fechada.")
    } }
}

@Composable
private fun ImportButton(onMsg: (String) -> Unit) {
    val g = LocalGraph.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { scope.launch { onMsg(importUri(ctx, g, it)) } } }
    Tap(Ico.IMPORT, "Importar arquivo .grid", { runCatching { pick.launch(arrayOf("*/*")) }.onFailure { onMsg("Este aparelho não tem seletor de arquivos. Abra o .grid pelo gerenciador de arquivos") } })
}

suspend fun importUri(ctx: Context, g: app.grid.Graph, uri: Uri): String = withContext(Dispatchers.IO) {
    try {
        val b = ctx.contentResolver.openInputStream(uri)?.use { i -> val o = java.io.ByteArrayOutputStream(); val buf = ByteArray(65536); while (o.size() < 8_000_000) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n) }; o.toByteArray() } ?: return@withContext "Não foi possível abrir o arquivo"
        g.store.import(b.decodeToString(), g.alerts)
    } catch (e: IllegalArgumentException) { e.message ?: "Arquivo inválido" } catch (e: Exception) { "Não foi possível abrir o arquivo" }
}

@Composable
fun RouteScreen(route: Route, onBack: () -> Unit, onRace: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val ctx = LocalContext.current; val runs by g.store.runs.collectAsState(); var del by remember { mutableStateOf(false) }
    val mine = runs.filter { it.routeId == route.id }
    if (del) Confirm("Apagar percurso?", "\"${route.name}\" e ${mine.size} tempos somem deste aparelho.", "Apagar", { del = false }) { g.store.deleteRoute(route.id); onBack() }
    Frame(route.name, onBack, { Tap(Ico.SHARE, "Enviar a um amigo", { shareText(ctx, route.name, g.store.exportRoute(route)) }); Tap(Ico.TRASH, "Apagar", { del = true }) }) {
        val lines = remember(route, c) { listOf(MapLine(route.points, c.accent, 13f, true)) }
        val dots = remember(route) { listOf(MapDot(route.points.last(), c.warn), MapDot(route.points.first(), Color(0xFF17B45B))) }
        val times: @Composable ColumnScope.() -> Unit = {
            Action("Correr", { g.drive.arm(route); onRace() }, Modifier.fillMaxWidth(), Ico.PLAY)
            Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable { val p = route.points.first(); runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ico.NAVIGATE, 18.dp, c.accentText); Text("  Ir até a largada com Waze ou Maps", color = c.accentText) }
            if (mine.isEmpty()) Dim("Ninguém marcou tempo aqui ainda. O melhor vira fantasma para os próximos.", size = 14)
            mine.take(30).forEachIndexed { i, r -> Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", Modifier.width(30.dp), color = if (i == 0) c.accentText else c.dim, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Column(Modifier.weight(1f)) { Text(r.driver, fontWeight = FontWeight.SemiBold); Dim("${r.car} · ${date(r.at)} · máx. ${num(r.maxSpeed.toDouble(), 0)} km/h") }
                Column(horizontalAlignment = Alignment.End) { Text(lapTime(r.timeMs), fontWeight = FontWeight.Bold, fontSize = 18.sp); if (i > 0) Dim(delta(r.timeMs - mine[0].timeMs)) }
            } }
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = 10.dp)) {
            if (maxWidth > maxHeight) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { FitMap(route.points, lines, dots, Modifier.weight(1.3f).fillMaxHeight().clip(RoundedCornerShape(16.dp))); Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), content = times) }
            else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { FitMap(route.points, lines, dots, Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp))); Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), content = times) }
        }
    }
}

// ---------------------------------------------------------------- Combustível

@Composable
fun FuelScreen(onBack: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val s by g.store.state.collectAsState(); var add by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<String?>(null) }
    if (add) FuelSheet({ add = false }) { note = it }
    Frame("Combustível", onBack, { Tap(Ico.PLUS, "Novo abastecimento", { add = true }) }) { Scroll {
        val st = remember(s.fuel) { FuelLog.stats(s.fuel, System.currentTimeMillis()) }
        Panel {
            Row { Stat("Média real", st.avgKml?.let { num(it, 1) } ?: "--", Modifier.weight(1f), "km/L"); Stat("Último tanque", st.lastKml?.let { num(it, 1) } ?: "--", Modifier.weight(1f), "km/L") }
            Spacer(Modifier.height(12.dp)); Row { Stat("Custo por km", st.costPerKm?.let(::money) ?: "--", Modifier.weight(1f)); Stat("Últimos 30 dias", money(st.spent30d), Modifier.weight(1f)) }
            Spacer(Modifier.height(12.dp)); Row { Stat("Preço médio pago", st.avgPrice?.let(::money) ?: "--", Modifier.weight(1f), "/L"); Stat("Desde o último tanque", num(s.litersSinceFill, 1), Modifier.weight(1f), "L") }
        }
        note?.let { Text(it, color = c.accentText) }
        Panel { NumBox("Preço da gasolina hoje (R$/L)", s.fuelPrice, 2) { v -> if (v in 0.5..50.0) g.store.update { it.copy(fuelPrice = v) } }; Dim("Usado para calcular o custo dos trajetos. Muda sozinho a cada abastecimento.", Modifier.padding(top = 6.dp)) }
        if (s.fuel.isEmpty()) Empty(Ico.FUEL, "Nenhum abastecimento", "Com dois tanques cheios o GRID mostra o consumo real e corrige o cálculo da ECU") { Action("Registrar abastecimento", { add = true }, icon = Ico.PLUS) }
        s.fuel.sortedByDescending { it.at }.forEach { e -> Panel { Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("${num(e.liters, 2)} L · ${money(e.total)}", fontWeight = FontWeight.Bold); Dim("${date(e.at)} · ${num(e.odometer, 0)} km · ${money(e.pricePerL)}/L${if (e.full) "" else " · parcial"}${if (e.station.isNotBlank()) " · ${e.station}" else ""}") }
            Tap(Ico.TRASH, "Apagar", { g.store.update { x -> x.copy(fuel = x.fuel.filterNot { it.id == e.id }) } }, size = 18.dp, tint = c.dim)
        } } }
    } }
}

@Composable
private fun FuelSheet(onClose: () -> Unit, onNote: (String) -> Unit) {
    val g = LocalGraph.current; val s by g.store.state.collectAsState(); val last = s.fuel.maxByOrNull { it.odometer }
    var odo by remember { mutableStateOf("") }; var lit by remember { mutableStateOf("") }; var pr by remember { mutableStateOf(num(s.fuelPrice, 2)) }; var full by remember { mutableStateOf(true) }; var st by remember { mutableStateOf(last?.station ?: "") }
    val o = parseNum(odo); val l = parseNum(lit); val p = parseNum(pr); val odoBad = o != null && last != null && o <= last.odometer
    Sheet("Abastecimento", onClose) {
        Field("Hodômetro (km)", odo, { odo = it }, number = true, error = odoBad); if (odoBad) Dim("O último registro foi com ${num(last!!.odometer, 0)} km")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Field("Litros", lit, { lit = it }, Modifier.weight(1f), true); Field("Preço por litro", pr, { pr = it }, Modifier.weight(1f), true) }
        if (l != null && p != null) Text("Total ${money(l * p)}", fontWeight = FontWeight.Bold)
        Field("Posto (opcional)", st, { st = it.take(40) }); Toggle("Enchi o tanque", "O consumo real só dá para medir entre dois tanques cheios", full) { full = it }
        Action("Salvar", {
            val e = FuelEntry(newId(), System.currentTimeMillis(), o!!, l!!, p!!, full, st.trim(), s.litersSinceFill)
            // Só corrige quando o app acompanhou o tanque inteiro: dois tanques cheios seguidos.
            val fix = if (full && last?.full == true) FuelLog.correction(s.profile.car.fuelCorrection, l, s.litersSinceFill) else null
            g.store.update { x -> x.copy(fuel = x.fuel + e, fuelPrice = p, litersSinceFill = if (full) 0.0 else x.litersSinceFill, profile = if (fix != null) x.profile.copy(car = x.profile.car.copy(fuelCorrection = fix)) else x.profile) }
            onNote(if (fix != null) "Salvo. O cálculo de consumo foi ajustado pela bomba em ${num((fix / s.profile.car.fuelCorrection - 1) * 100, 1)}%" else "Abastecimento salvo"); onClose()
        }, enabled = o != null && o > 0 && !odoBad && l != null && l in 0.5..300.0 && p != null && p in 0.5..50.0)
    }
}

// ---------------------------------------------------------------- Piloto e amigos

@Composable
fun PilotScreen(onBack: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val ctx = LocalContext.current; val s by g.store.state.collectAsState(); val p = s.profile
    var edit by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<String?>(null) }; var versus by remember { mutableStateOf<Friend?>(null) }
    if (edit) CarSheet { edit = false }
    versus?.let { f -> Sheet("Você e ${f.profile.name}", { versus = null }) { Versus(p, f.profile); Action("Remover amigo", { g.store.update { x -> x.copy(friends = x.friends.filterNot { it.profile.id == f.profile.id }) }; versus = null }, primary = false) } }
    Frame("Piloto e amigos", onBack, { ImportButton { note = it }; Tap(Ico.SHARE, "Enviar meu cartão", { shareText(ctx, "Piloto ${p.name}", g.store.exportProfile()) }) }) { Scroll {
        note?.let { Text(it, color = c.accentText) }
        PlayerCard()
        Action("Editar piloto e carro", { edit = true }, icon = Ico.CAR, primary = false)
        if (p.best.isNotEmpty()) Panel { Heading("Melhores marcas"); AccelTimer.keys.mapNotNull { p.best[it] }.forEach { a -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Text(AccelTimer.label(a.key), Modifier.weight(1f), color = c.dim); Dim(date(a.at) + "   "); Text("${num(a.seconds, 2)} s", fontWeight = FontWeight.Bold) } } }
        Heading("Amigos")
        if (s.friends.isEmpty()) Dim("Troquem cartões: toque em enviar aqui em cima e mande o arquivo pelo WhatsApp. Quando seu amigo abrir no GRID, vocês comparam tempos, e os percursos dele viram fantasma para você.", size = 14)
        s.friends.forEach { f -> Panel(onClick = { versus = f }) { Row(verticalAlignment = Alignment.CenterVertically) { Avatar(f.profile.name); Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(f.profile.name, fontWeight = FontWeight.Bold); Dim("${f.profile.car.title} · ${f.profile.car.powerCv} cv") }; Stat("0 a 100", f.profile.best["0-100"]?.let { num(it.seconds, 1) } ?: "--", unit = "s") } } }
    } }
}

@Composable
private fun Versus(a: DriverProfile, b: DriverProfile) {
    val c = LocalColors.current
    @Composable fun row(n: String, x: Double?, y: Double?, dec: Int, unit: String, low: Boolean) = Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        val win = if (x == null || y == null || x == y) 0 else if ((x < y) == low) 1 else 2
        Text(x?.let { num(it, dec) } ?: "--", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = if (win == 1) c.accentText else c.text); Dim("$n ($unit)", Modifier.weight(1.4f)); Text(y?.let { num(it, dec) } ?: "--", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = if (win == 2) c.accentText else c.text, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
    row("Potência", a.car.powerCv.toDouble(), b.car.powerCv.toDouble(), 0, "cv", false); row("Máxima", a.topSpeed.takeIf { it > 0 }, b.topSpeed.takeIf { it > 0 }, 0, "km/h", false)
    AccelTimer.keys.forEach { k -> if (a.best[k] != null || b.best[k] != null) row(AccelTimer.label(k), a.best[k]?.seconds, b.best[k]?.seconds, 2, "s", true) }
}

@Composable
fun CarSheet(onClose: () -> Unit) {
    val g = LocalGraph.current; val p = remember { g.store.state.value.profile }; val k = p.car
    var n by remember { mutableStateOf(p.name) }; var b by remember { mutableStateOf(k.brand) }; var m by remember { mutableStateOf(k.model) }; var y by remember { mutableStateOf("${k.year}") }; var cv by remember { mutableStateOf("${k.powerCv}") }
    var l by remember { mutableStateOf(num(k.displacementL, 3)) }; var kg by remember { mutableStateOf("${k.massKg}") }; var tk by remember { mutableStateOf(num(k.tankL, 0)) }; var rl by remember { mutableStateOf("${k.redline}") }; var fuel by remember { mutableStateOf(k.fuel) }
    val yy = y.toIntOrNull()?.takeIf { it in 1950..2100 }; val pc = cv.toIntOrNull()?.takeIf { it in 10..3000 }; val ll = parseNum(l)?.takeIf { it in 0.3..10.0 }; val kk = kg.toIntOrNull()?.takeIf { it in 300..8000 }; val tt = parseNum(tk)?.takeIf { it in 5.0..300.0 }; val rr = rl.toIntOrNull()?.takeIf { it in 2000..14000 }
    Sheet("Piloto e carro", onClose) {
        Field("Seu nome ou apelido", n, { n = it.take(30) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field("Marca", b, { b = it.take(20) }, Modifier.weight(1f)); Field("Modelo", m, { m = it.take(24) }, Modifier.weight(1f)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field("Ano", y, { y = it }, Modifier.weight(1f), true, yy == null); Field("Potência (cv)", cv, { cv = it }, Modifier.weight(1f), true, pc == null) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field("Motor (litros)", l, { l = it }, Modifier.weight(1f), true, ll == null); Field("Corte (rpm)", rl, { rl = it }, Modifier.weight(1f), true, rr == null) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field("Peso (kg)", kg, { kg = it }, Modifier.weight(1f), true, kk == null); Field("Tanque (L)", tk, { tk = it }, Modifier.weight(1f), true, tt == null) }
        Dim("Cilindrada e combustível entram no cálculo de consumo e potência."); Choice(FuelType.entries, fuel, { it.label }, { fuel = it })
        Action("Salvar", { g.store.update { x -> x.copy(profile = x.profile.copy(name = n.trim(), car = x.profile.car.copy(brand = b.trim(), model = m.trim(), year = yy!!, powerCv = pc!!, displacementL = ll!!, massKg = kk!!, tankL = tt!!, redline = rr!!, fuel = fuel, fuelCorrection = if (fuel != k.fuel || ll != k.displacementL) 1.0 else x.profile.car.fuelCorrection))) }; onClose() },
            enabled = yy != null && pc != null && ll != null && kk != null && tt != null && rr != null)
    }
}

// ---------------------------------------------------------------- Presets e ajustes

@Composable
fun PresetsScreen(onBack: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val s by g.store.state.collectAsState(); var naming by remember { mutableStateOf(false) }; var apply by remember { mutableStateOf<Preset?>(null) }
    if (naming) Prompt("Salvar painel atual", "Nome do preset", "", "Salvar", { naming = false }) { g.store.savePreset(it) }
    apply?.let { p -> Confirm("Usar \"${p.name}\"?", "As páginas, a cor e o tema atuais serão trocados. Salve o painel atual antes se quiser voltar a ele.", "Usar", { apply = null }) { g.store.applyPreset(p) } }
    Frame("Presets", onBack) { Scroll {
        Action("Salvar painel atual", { naming = true }, icon = Ico.SAVE)
        s.presets.forEach { p -> Panel(onClick = { apply = p }) { Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(Color(p.accent.toInt()))); Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(p.name, fontWeight = FontWeight.Bold); Dim("${p.pages.joinToString(", ") { it.name }} · ${p.theme.label}") }
            if (!p.id.startsWith("f_")) Tap(Ico.TRASH, "Apagar", { g.store.update { x -> x.copy(presets = x.presets.filterNot { it.id == p.id }) } }, size = 18.dp, tint = c.dim)
        } } }
    } }
}

@Composable
fun SettingsScreen(onBack: () -> Unit) = Frame("Ajustes", onBack) {
    val g = LocalGraph.current; val ctx = LocalContext.current; val s by g.store.state.collectAsState(); val c = LocalColors.current; val scope = rememberCoroutineScope()
    val up by Updater.state.collectAsState(); var msg by remember { mutableStateOf<String?>(null) }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) g.store.update { it.copy(autoRecord = true) } else msg = "Sem permissão de câmera não dá para gravar" }
    Scroll {
        msg?.let { Text(it, color = c.accentText) }
        Panel { Heading("Cor"); Spacer(Modifier.height(10.dp)); ColorPicker(s.accent) { v -> g.store.update { it.copy(accent = v) } } }
        Panel {
            Heading("Tema"); Spacer(Modifier.height(10.dp)); Choice(ThemeMode.entries, s.theme, { it.label }, { v -> g.store.update { it.copy(theme = v) } })
            Dim(when (s.theme) {
                ThemeMode.HEADLIGHT -> "No Android Auto, escurece quando você acende o farol. Na multimídia, segue o modo noturno do sistema: funciona se ela tiver o fio de iluminação ligado."
                ThemeMode.SUN -> "Escurece no pôr do sol do lugar onde você está, pelo GPS."; else -> "Fica sempre assim."
            }, Modifier.padding(top = 10.dp))
        }
        Panel {
            Heading("Direção")
            Toggle("Gravar trajetos sozinho", "Da partida do motor até desligar", s.autoTrip) { v -> g.store.update { it.copy(autoTrip = v) } }
            Toggle("Manter a tela ligada", null, s.keepScreenOn) { v -> g.store.update { it.copy(keepScreenOn = v) } }
            Toggle("Espelhar para o para-brisa", "Deite o celular no painel à noite e leia pelo reflexo", s.mirrorHud) { v -> g.store.update { it.copy(mirrorHud = v) } }
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Zerar força G"); Dim("Com o carro parado e o aparelho fixo") }; Action("Zerar", { g.drive.gmeter.calibrate(); msg = "Força G zerada" }, primary = false) }
        }
        Panel {
            Heading("Notificações")
            Toggle("Amigos e desafios", "Amigo novo ou alguém que bateu o seu tempo", s.notifyFriends) { v -> g.store.update { it.copy(notifyFriends = v) } }
            Toggle("Problemas no carro", "Falha nova na ECU, motor quente ou bateria sem carga", s.notifyCar) { v -> g.store.update { it.copy(notifyCar = v) } }
            Dim("Tudo fica guardado em Alertas, mesmo desligado aqui. Com um trajeto em andamento e outro app na frente, o Android exige um aviso silencioso do GRID enquanto ele lê o carro.")
        }
        Panel {
            Heading("Câmera")
            Toggle("Gravar cada trajeto em vídeo", "Blocos de 3 minutos, sem som. Os mais antigos são apagados", s.autoRecord) { v -> if (v && !g.camera.allowed()) cam.launch(android.Manifest.permission.CAMERA) else g.store.update { it.copy(autoRecord = v) } }
            val cams = remember { g.camera.list() }
            if (cams.size > 1) { Dim("Câmera usada na gravação", Modifier.padding(vertical = 6.dp)); Choice(cams, cams.firstOrNull { it.id == s.recordCamera } ?: cams.first(), { it.name }, { v -> g.store.update { it.copy(recordCamera = v.id) } }) }
            Dim("Espaço máximo", Modifier.padding(vertical = 6.dp)); Choice(listOf(2, 4, 8, 16, 32), s.recordCapGb, { "$it GB" }, { v -> g.store.update { it.copy(recordCapGb = v) } })
            val vids = remember { g.camera.dir.listFiles { f -> f.name.endsWith(".mp4") }.orEmpty().sortedByDescending { it.lastModified() } }
            if (vids.isNotEmpty()) { Heading("Últimos vídeos"); vids.take(6).forEach { f -> Row(Modifier.fillMaxWidth().clickable { share(ctx, f, "video/mp4") }.padding(vertical = 9.dp)) { Text(dateTime(f.lastModified()), Modifier.weight(1f)); Dim("${f.length() / 1_000_000} MB") } } }
        }
        Panel {
            Heading("Mapa")
            var mb by remember { mutableStateOf<Long?>(null) }; LaunchedEffect(Unit) { mb = withContext(Dispatchers.IO) { g.tiles.diskBytes() / 1_000_000 } }
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Mapa salvo no aparelho"); Dim("${mb ?: "…"} MB. Por onde você passa fica disponível sem internet") }; Action("Limpar", { scope.launch(Dispatchers.IO) { g.tiles.clearDisk(); mb = 0 } }, primary = false) }
        }
        Panel {
            Heading("Sobre"); Dim("GRID ${BuildConfig.VERSION_NAME}. Mapa © colaboradores do OpenStreetMap, servido por OpenFreeMap. Fonte Saira (OFL), ícones Lucide (ISC).", Modifier.padding(vertical = 6.dp))
            when (val u = up) {
                is UpdateState.Available -> { Text("Versão ${u.info.version} disponível", fontWeight = FontWeight.Bold); if (u.info.notes.isNotBlank()) Dim(u.info.notes); Spacer(Modifier.height(8.dp)); Action("Baixar e instalar", { Updater.install(ctx, g.scope, u.info) }, icon = Ico.DOWNLOAD) }
                is UpdateState.Downloading -> Text("Baixando ${(u.progress * 100).toInt()}%"); is UpdateState.Message -> Text(u.text); UpdateState.Checking -> Text("Verificando"); UpdateState.None -> Unit
            }
            if (Updater.enabled && up !is UpdateState.Available) Action("Procurar atualização", { Updater.check(ctx, g.scope, false) }, icon = Ico.REFRESH, primary = false)
            if (remember { CrashLog.file(ctx).exists() }) Action("Enviar relatório de falha", { share(ctx, CrashLog.file(ctx), "text/plain") }, Modifier.padding(top = 8.dp), Ico.WARN, primary = false)
        }
    }
}
