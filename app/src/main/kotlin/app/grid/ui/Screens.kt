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
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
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
            Tap(Ico.BACK, "Voltar", onBack); Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); actions()
        }
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), content = content)
    }
}

@Composable
internal fun Scroll(content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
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
fun shareText(ctx: Context, name: String, text: String) { val f = File(ctx.cacheDir, "share/" + name.filter { it.isLetterOrDigit() || it in " -_" }.trim().ifEmpty { "pitdash" } + ".pitdash"); f.parentFile?.mkdirs(); f.writeText(text); share(ctx, f, "application/octet-stream") }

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
                is ObdState.WaitingEcu -> "Leitor ok, ECU em silêncio" to "Ligue a chave na posição II. O PITDASH tenta de novo sozinho."
                is ObdState.Connecting -> st.step to "A primeira conexão pode levar uns 20 segundos em carros mais antigos."
                is ObdState.Failed -> st.message to "Nova tentativa em ${st.retryInMs / 1000} s"
                ObdState.Idle -> "Sem leitor" to "Escolha abaixo. Sem ele, o PITDASH usa só GPS e força G."
            }
            Text(t, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = if (st is ObdState.Failed) c.warn else c.text); Dim(d)
            if (s.adapter != null) Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                Action("Reconectar", { g.drive.reconnect() }, Modifier.weight(1f), Ico.REFRESH, primary = false)
                Action("Desconectar", { g.store.update { it.copy(adapter = null) }; g.drive.disconnect() }, Modifier.weight(1f), primary = false)
            }
        }
        if (!granted) Panel { Text("O PITDASH precisa do Bluetooth para falar com o leitor."); Spacer(Modifier.height(10.dp)); Action("Permitir Bluetooth", { ask.launch(Scanner.permissions) }, Modifier.fillMaxWidth(), Ico.BLUETOOTH) }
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
        Heading("Outros jeitos")
        Panel(pad = 8.dp) {
            Item(Ico.WIFI, "Leitor Wi-Fi", "Conecte pelo endereço dele", onClick = { wifi = true }); Line()
            Item(Ico.PLAY, "Demonstração", "Um carro simulado, sem mexer nos seus recordes", onClick = { use(Adapter(LinkKind.DEMO, "demo", "Demonstração")) })
        }
        Dim("O leitor OBD2 atende um aparelho por vez: se a multimídia estiver conectada, o celular não consegue, e vice-versa.")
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
        Action("Salvar", { g.store.update { it.copy(customPids = it.customPids + pid) }; onClose() }, Modifier.fillMaxWidth(), enabled = n.isNotBlank() && pid.toDef() != null && pid.max > pid.min)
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
            Action(if (rep == null) "Ler códigos" else "Ler de novo", ::read, Modifier.weight(1f), Ico.REFRESH, enabled = !busy)
            if (rep?.codes?.isNotEmpty() == true) Action("Apagar códigos", { ask = true }, Modifier.weight(1f), Ico.TRASH, primary = false, danger = true, enabled = !busy)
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
                Spacer(Modifier.height(10.dp)); Action("Marcar largada aqui", { g.drive.startDraft() }, Modifier.fillMaxWidth(), Ico.FLAG, enabled = fix != null); if (fix == null) Dim("Esperando o GPS", Modifier.padding(top = 6.dp))
            } else {
                Text("Largada marcada", fontWeight = FontWeight.Bold, fontSize = 17.sp); Dim("Dirija o trajeto. Terminando perto da largada, vira circuito.")
                Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Action("Cancelar", { g.drive.cancelDraft() }, Modifier.weight(1f), primary = false); Action("Marcar chegada", { naming = true }, Modifier.weight(1.4f), Ico.FLAG) }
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
internal fun ImportButton(onMsg: (String) -> Unit) {
    val g = LocalGraph.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { scope.launch { onMsg(importUri(ctx, g, it)) } } }
    Tap(Ico.IMPORT, "Importar arquivo do PITDASH", { runCatching { pick.launch(arrayOf("*/*")) }.onFailure { onMsg("Este aparelho não tem seletor de arquivos. Abra o arquivo pelo gerenciador de arquivos") } })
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
            Action("Ir até a largada", { val p = route.points.first(); runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }, Modifier.fillMaxWidth().padding(top = 8.dp), Ico.NAVIGATE, primary = false)
            Dim("Abre no Waze, no Maps ou no seu app de mapas", Modifier.padding(top = 6.dp, bottom = 6.dp))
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
    val cars = s.profile.garage; var pick by remember { mutableStateOf(s.car.id) }; val car = cars.firstOrNull { it.id == pick } ?: s.car; val log = remember(s.fuel, car.id) { s.fuel.filter { it.carId == car.id } }
    if (add) FuelSheet(car, log, { add = false }) { note = it }
    Frame("Combustível", onBack, { Tap(Ico.PLUS, "Novo abastecimento", { add = true }) }) { Scroll {
        if (cars.size > 1) Choice(cars, car, { "${Garage.tag(cars, it)} · ${it.info.model}" }, { pick = it.id; note = null })
        val st = remember(log) { FuelLog.stats(log, System.currentTimeMillis()) }
        Panel {
            Row { Stat("Média real", st.avgKml?.let { num(it, 1) } ?: "--", Modifier.weight(1f), "km/L"); Stat("Último tanque", st.lastKml?.let { num(it, 1) } ?: "--", Modifier.weight(1f), "km/L") }
            Spacer(Modifier.height(12.dp)); Row { Stat("Custo por km", st.costPerKm?.let(::money) ?: "--", Modifier.weight(1f)); Stat("Últimos 30 dias", money(st.spent30d), Modifier.weight(1f)) }
            Spacer(Modifier.height(12.dp)); Row { Stat("Preço médio pago", st.avgPrice?.let(::money) ?: "--", Modifier.weight(1f), "/L"); Stat("Desde o último tanque", num(car.litersSinceFill, 1), Modifier.weight(1f), "L") }
        }
        note?.let { Text(it, color = c.accentText) }
        Panel { NumBox("Preço da gasolina hoje (R$/L)", s.fuelPrice, 2) { v -> if (v in 0.5..50.0) g.store.update { it.copy(fuelPrice = v) } }; Dim("Usado para calcular o custo dos trajetos. Muda sozinho a cada abastecimento.", Modifier.padding(top = 6.dp)) }
        if (log.isEmpty()) Empty(Ico.FUEL, "Nenhum abastecimento", "Com dois tanques cheios o PITDASH mostra o consumo real e corrige o cálculo da ECU") { Action("Registrar abastecimento", { add = true }, icon = Ico.PLUS) }
        log.sortedByDescending { it.at }.forEach { e -> Panel { Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("${num(e.liters, 2)} L · ${money(e.total)}", fontWeight = FontWeight.Bold); Dim("${date(e.at)} · ${num(e.odometer, 0)} km · ${money(e.pricePerL)}/L${if (e.full) "" else " · parcial"}${if (e.station.isNotBlank()) " · ${e.station}" else ""}") }
            Tap(Ico.TRASH, "Apagar", { g.store.update { x -> x.copy(fuel = x.fuel.filterNot { it.id == e.id }) } }, size = 18.dp, tint = c.dim)
        } } }
    } }
}

@Composable
private fun FuelSheet(car: GarageCar, log: List<FuelEntry>, onClose: () -> Unit, onNote: (String) -> Unit) {
    val g = LocalGraph.current; val s by g.store.state.collectAsState(); val last = log.maxByOrNull { it.odometer }
    var odo by remember { mutableStateOf("") }; var lit by remember { mutableStateOf("") }; var pr by remember { mutableStateOf(num(s.fuelPrice, 2)) }; var full by remember { mutableStateOf(true) }; var st by remember { mutableStateOf(last?.station ?: "") }
    val o = parseNum(odo); val l = parseNum(lit); val p = parseNum(pr); val odoBad = o != null && last != null && o <= last.odometer
    Sheet("Abastecimento", onClose) {
        Field("Hodômetro (km)", odo, { odo = it }, number = true, error = odoBad); if (odoBad) Dim("O último registro foi com ${num(last!!.odometer, 0)} km")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Field("Litros", lit, { lit = it }, Modifier.weight(1f), true); Field("Preço por litro", pr, { pr = it }, Modifier.weight(1f), true) }
        if (l != null && p != null) Text("Total ${money(l * p)}", fontWeight = FontWeight.Bold)
        Field("Posto (opcional)", st, { st = it.take(40) }); Toggle("Enchi o tanque", "O consumo real só dá para medir entre dois tanques cheios", full) { full = it }
        Action("Salvar", {
            val e = FuelEntry(newId(), System.currentTimeMillis(), o!!, l!!, p!!, full, st.trim(), car.litersSinceFill, car.id)
            // Só corrige quando o app acompanhou o tanque inteiro: dois tanques cheios seguidos.
            val fix = if (full && last?.full == true) FuelLog.correction(car.info.fuelCorrection, l, car.litersSinceFill) else null
            g.store.update { x -> Garage.edit(x.copy(fuel = x.fuel + e, fuelPrice = p), car.id) { k -> k.copy(litersSinceFill = if (full) 0.0 else k.litersSinceFill, info = if (fix != null) k.info.copy(fuelCorrection = fix) else k.info) } }
            onNote(if (fix != null) "Salvo. O cálculo de consumo foi ajustado pela bomba em ${num((fix / car.info.fuelCorrection - 1) * 100, 1)}%" else "Abastecimento salvo"); onClose()
        }, Modifier.fillMaxWidth(), enabled = o != null && o > 0 && !odoBad && l != null && l in 0.5..300.0 && p != null && p in 0.5..50.0)
    }
}

// ---------------------------------------------------------------- Presets e ajustes

@Composable
fun PresetsScreen(onBack: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val s by g.store.state.collectAsState(); var naming by remember { mutableStateOf(false) }; var apply by remember { mutableStateOf<Preset?>(null) }
    if (naming) Prompt("Salvar painel atual", "Nome do preset", "", "Salvar", { naming = false }) { g.store.savePreset(it) }
    apply?.let { p -> Confirm("Usar \"${p.name}\"?", "As páginas, a cor e o tema atuais serão trocados. Salve o painel atual antes se quiser voltar a ele.", "Usar", { apply = null }, danger = false) { g.store.applyPreset(p) } }
    Frame("Presets", onBack) { Scroll {
        Action("Salvar painel atual", { naming = true }, Modifier.fillMaxWidth(), Ico.SAVE)
        s.presets.forEach { p -> Panel(onClick = { apply = p }) { Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(Color(p.accent.toInt()))); Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(p.name, fontWeight = FontWeight.Bold); Dim("${p.pages.joinToString(", ") { it.name }} · ${p.theme.label}") }
            if (!p.id.startsWith("f_")) Tap(Ico.TRASH, "Apagar", { g.store.update { x -> x.copy(presets = x.presets.filterNot { it.id == p.id }) } }, size = 18.dp, tint = c.dim)
        } } }
    } }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onJoin: () -> Unit = {}) = Frame("Ajustes", onBack) {
    val g = LocalGraph.current; val ctx = LocalContext.current; val s by g.store.state.collectAsState(); val c = LocalColors.current; val scope = rememberCoroutineScope()
    val up by Updater.state.collectAsState(); var msg by remember { mutableStateOf<String?>(null) }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) g.store.update { it.copy(autoRecord = true) } else msg = "Sem permissão de câmera não dá para gravar" }
    Scroll {
        msg?.let { Text(it, color = c.accentText) }
        val session by g.account.session.collectAsState()
        Panel {
            Heading("Conta"); Dim(session?.let { k -> k.username?.let { "@$it" } ?: s.profile.name.ifBlank { "Você entrou" } } ?: "Você está usando sem conta", Modifier.padding(bottom = 12.dp), size = 14)
            if (session != null) LeaveAccount() else Action("Entrar ou criar conta", onJoin, Modifier.fillMaxWidth(), Ico.USER)
        }
        Panel { Heading("Cor"); Spacer(Modifier.height(10.dp)); ColorPicker(s.accent) { v -> g.store.update { it.copy(accent = v) } } }
        Panel {
            Heading("Tema"); Spacer(Modifier.height(10.dp)); ThemePick(s.theme) { v -> g.store.update { it.copy(theme = v) } }
        }
        Panel {
            Heading("Direção")
            Toggle("Gravar trajetos sozinho", "Da partida do motor até desligar", s.autoTrip) { v -> g.store.update { it.copy(autoTrip = v) } }
            Toggle("Manter a tela ligada", null, s.keepScreenOn) { v -> g.store.update { it.copy(keepScreenOn = v) } }
            Toggle("Espelhar para o para-brisa", "Deite o celular no painel à noite e leia pelo reflexo", s.mirrorHud) { v -> g.store.update { it.copy(mirrorHud = v) } }
            Setting("Zerar força G", "Com o carro parado e o aparelho fixo", "Zerar") { g.drive.gmeter.calibrate(); msg = "Força G zerada" }
        }
        Panel {
            Heading("Notificações")
            Toggle("Amigos e desafios", "Amigo novo ou alguém que bateu o seu tempo", s.notifyFriends) { v -> g.store.update { it.copy(notifyFriends = v) } }
            Toggle("Problemas no carro", "Falha nova na ECU, motor quente ou bateria sem carga", s.notifyCar) { v -> g.store.update { it.copy(notifyCar = v) } }
            Dim("Tudo fica guardado em Alertas, mesmo desligado aqui. Com um trajeto em andamento e outro app na frente, o Android exige um aviso silencioso do PITDASH enquanto ele lê o carro.")
        }
        Panel {
            Heading("Câmera")
            Toggle("Gravar cada trajeto em vídeo", "Blocos de 3 minutos, sem som. Os mais antigos são apagados", s.autoRecord) { v -> if (v && !g.camera.allowed()) cam.launch(android.Manifest.permission.CAMERA) else g.store.update { it.copy(autoRecord = v) } }
            val cams = remember { g.camera.list() }
            if (cams.size > 1) { Dim("Câmera usada na gravação", Modifier.padding(top = 10.dp, bottom = 8.dp)); Choice(cams, cams.firstOrNull { it.id == s.recordCamera } ?: cams.first(), { it.name }, { v -> g.store.update { it.copy(recordCamera = v.id) } }) }
            Dim("Espaço máximo para os vídeos", Modifier.padding(top = 16.dp, bottom = 8.dp)); Steps(listOf(2, 4, 8, 16, 32), s.recordCapGb, { "$it GB" }, { v -> g.store.update { it.copy(recordCapGb = v) } }, "Espaço máximo para os vídeos")
            val vids = remember { g.camera.dir.listFiles { f -> f.name.endsWith(".mp4") }.orEmpty().sortedByDescending { it.lastModified() } }
            if (vids.isNotEmpty()) { Spacer(Modifier.height(16.dp)); Heading("Últimos vídeos"); vids.take(6).forEach { f -> Row(Modifier.fillMaxWidth().clickable { share(ctx, f, "video/mp4") }.padding(vertical = 9.dp)) { Text(dateTime(f.lastModified()), Modifier.weight(1f)); Dim("${f.length() / 1_000_000} MB") } } }
        }
        Panel {
            Heading("Mapa")
            var mb by remember { mutableStateOf<Long?>(null) }; LaunchedEffect(Unit) { mb = withContext(Dispatchers.IO) { g.tiles.diskBytes() / 1_000_000 } }
            Setting("Mapa salvo no aparelho", "${mb ?: "…"} MB. Por onde você passa fica disponível sem internet", "Limpar") { scope.launch(Dispatchers.IO) { g.tiles.clearDisk(); mb = 0 } }
        }
        Panel {
            Heading("Sobre"); Spacer(Modifier.height(6.dp)); val crash = remember { CrashLog.file(ctx).exists() }
            when (val u = up) {
                is UpdateState.Available -> Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) { Text("Versão ${u.info.version} disponível", fontWeight = FontWeight.Bold); if (u.info.notes.isNotBlank()) Dim(u.info.notes); Action("Baixar e instalar", { Updater.install(ctx, g.scope, u.info) }, Modifier.fillMaxWidth(), Ico.DOWNLOAD) }
                else -> if (Updater.enabled) Item(Ico.REFRESH, "Procurar atualização", when (u) { is UpdateState.Downloading -> "Baixando ${(u.progress * 100).toInt()}%"; is UpdateState.Message -> u.text; UpdateState.Checking -> "Verificando"; else -> "Você está na versão ${BuildConfig.VERSION_NAME}" }, onClick = { Updater.check(ctx, g.scope, false) })
            }
            if (crash) { if (Updater.enabled) Line(); Item(Ico.WARN, "Enviar relatório de falha", "O app fechou sozinho uma vez. O relatório ajuda a corrigir", onClick = { share(ctx, CrashLog.file(ctx), "text/plain") }) }
            Line(); Text("Respeite as leis de trânsito", Modifier.padding(top = 14.dp), fontWeight = FontWeight.Bold)
            Text(buildAnnotatedString { append("Configure o app com o carro parado e dirija com atenção. Quem dirige é o único responsável pelo que faz ao volante e pelo uso do app. O PITDASH não se responsabiliza por multas, acidentes, danos ou qualquer prejuízo. Leia os "); withLink(LinkAnnotation.Url("${BuildConfig.SITE}/termos", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) { append("Termos de uso") }; append(".") }, Modifier.padding(top = 4.dp, bottom = 4.dp), fontSize = 14.sp, lineHeight = 20.sp)
            Dim("PITDASH ${BuildConfig.VERSION_NAME}. Mapa © colaboradores do OpenStreetMap, servido por OpenFreeMap. Fonte Saira (OFL), ícones Lucide (ISC).", Modifier.padding(top = 10.dp), size = 12)
        }
    }
}
