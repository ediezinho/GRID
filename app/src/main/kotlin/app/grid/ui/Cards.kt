package app.grid.ui

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import app.grid.core.geo.Geo
import app.grid.core.model.CardSpec
import app.grid.core.model.CardType
import app.grid.core.model.Viz
import app.grid.core.model.car
import app.grid.core.obd.*
import app.grid.core.race.RacePhase
import app.grid.core.telemetry.AccelTimer

fun CardSpec.title(): String = if (type == CardType.SENSOR) sensor?.let { Sensors[it]?.name } ?: "Sensor" else type.label
fun CardSpec.ico(): Ico = when (type) {
    CardType.SENSOR -> sensor?.let { Sensors[it]?.ico() } ?: Ico.GAUGE; CardType.GMETER -> Ico.GFORCE; CardType.MAP -> Ico.MAP; CardType.CAMERA -> Ico.CAMERA
    CardType.TRIP -> Ico.ROAD; CardType.ACCEL -> Ico.CLOCK; CardType.RACE -> Ico.FLAG; CardType.SHIFT -> Ico.GEAR; CardType.CHART -> Ico.CHART
}

@Composable
private fun u(dp: Dp): TextUnit = with(LocalDensity.current) { dp.toSp() }

@Composable
fun CardBody(card: CardSpec, onMenu: (() -> Unit)?, modifier: Modifier = Modifier, arm: Dp = 0.dp, full: Boolean = false) {
    val c = LocalColors.current
    val accent = card.color?.let { Color(it.toInt()) } ?: c.accent
    if (card.isL) { EllCard(card, accent, arm, full, onMenu, modifier); return }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(14.dp)).background(c.card)) {
        val w = maxWidth; val h = maxHeight
        val flat = h < 150.dp || h < w * 0.5f
        when (card.type) {
            CardType.SENSOR -> SensorCard(card, accent, w, h, onMenu != null)
            CardType.GMETER -> GBall(accent, Modifier.padding(10.dp))
            CardType.MAP -> MapCard(card, accent, onMenu != null)
            CardType.CAMERA -> CameraCard(card)
            CardType.TRIP -> TripCard(w, h)
            CardType.ACCEL -> AccelCard(accent)
            CardType.RACE -> RaceCard(accent, h)
            CardType.SHIFT -> ShiftCard(card, w, h)
            CardType.CHART -> ChartCard(card, accent, w, h)
        }
        val overlay = card.type == CardType.MAP || card.type == CardType.CAMERA
        val named = card.type == CardType.CHART || card.type == CardType.ACCEL || card.type == CardType.TRIP || card.type == CardType.RACE || (card.type == CardType.SHIFT && h >= 130.dp) || (card.type == CardType.SENSOR && (flat || card.viz in setOf(Viz.BAR, Viz.NUMBER, Viz.LEDS, Viz.GRAPH)))
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, top = if (flat) 5.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val s = if (min(w, h) < 110.dp) 18.dp else 23.dp
            if (overlay) Box(Modifier.clip(RoundedCornerShape(8.dp)).background(c.card.copy(alpha = 0.72f)).padding(4.dp)) { Icon(card.ico(), s, c.accentText) }
            else Icon(card.ico(), s, if (card.color != null) accent else c.accentText)
            if (named) Text(card.title(), Modifier.weight(1f).padding(start = 9.dp, end = if (onMenu != null) 44.dp else 10.dp), color = c.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onMenu != null) Box(Modifier.align(Alignment.TopEnd).size(48.dp, 40.dp).clickable(onClickLabel = "Configurar card", onClick = onMenu), Alignment.TopCenter) {
            Icon(Ico.MORE, 21.dp, if (overlay) Color.White else c.text, "Configurar ${card.title()}", Modifier.padding(top = 5.dp).then(if (overlay) Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.45f)) else Modifier))
        }
    }
}

/** O L ocupa só os dois braços: o canto livre é dos cards guardados nele. */
@Composable
private fun EllCard(card: CardSpec, accent: Color, arm: Dp, full: Boolean, onMenu: (() -> Unit)?, modifier: Modifier) {
    val c = LocalColors.current; val def = card.sensor?.let { Sensors[it] }
    val shape = if (full) remember(card.notch, arm) { EllShape(card.notch, arm) } else RoundedCornerShape(14.dp)
    Box(modifier.clip(shape).background(c.card)) {
        if (def != null) EllGauge(rememberLive(def, card), accent, card.notch, arm, full)
        // A curva deixa a quina de fora livre: é ali que ficam os três pontos.
        if (onMenu != null) Box(Modifier.align(if (card.notch.top) (if (card.notch.left) Alignment.BottomEnd else Alignment.BottomStart) else if (card.notch.left) Alignment.TopEnd else Alignment.TopStart).size(44.dp).clickable(onClickLabel = "Configurar card", onClick = onMenu), if (card.notch.top) (if (card.notch.left) Alignment.BottomEnd else Alignment.BottomStart) else if (card.notch.left) Alignment.TopEnd else Alignment.TopStart) {
            Icon(Ico.MORE, 20.dp, c.dim, "Configurar ${card.title()}", Modifier.padding(5.dp))
        }
    }
}

@Composable
private fun SensorCard(card: CardSpec, accent: Color, w: Dp, h: Dp, menu: Boolean) {
    val c = LocalColors.current
    val def = card.sensor?.let { Sensors[it] }
    if (def == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { Dim("Escolha um sensor") }; return }
    val live = rememberLive(def, card)
    when (card.viz) {
        Viz.GAUGE -> Gauge(live, accent, Modifier.padding(6.dp))
        Viz.ARC -> ArcGauge(live, accent, Modifier.padding(start = 10.dp, end = 10.dp, top = 24.dp, bottom = 8.dp))
        Viz.BAR, Viz.LEDS -> Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 28.dp, bottom = 10.dp), Arrangement.SpaceBetween) {
            val big = min(h * 0.36f, w * 0.17f).coerceIn(18.dp, 64.dp)
            Row(Modifier.align(Alignment.End).weight(1f), verticalAlignment = Alignment.CenterVertically) { Value(live, big) }
            val bh = (h * 0.2f).coerceIn(12.dp, 46.dp)
            if (card.viz == Viz.BAR) BarMeter(live, accent, Modifier.fillMaxWidth().height(bh)) else ShiftLights(live, accent, Modifier.fillMaxWidth().height((h * 0.3f).coerceIn(14.dp, 60.dp)))
        }
        Viz.NUMBER -> Row(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 28.dp, bottom = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            // Número e unidade cabem juntos na largura. Conta pelo menos 4 dígitos para o tamanho não pular enquanto o valor muda.
            val s = min(min(h * 0.5f, h - 38.dp), (w - 36.dp) / (0.6f * maxOf(4, live.text.length) + 0.32f * def.unit.length)).coerceIn(15.dp, 130.dp)
            Text(live.text, fontSize = u(s), lineHeight = u(s), fontWeight = FontWeight.Bold, color = if (live.alert) c.warn else c.text, maxLines = 1)
            Text(def.unit, fontSize = u((s * 0.5f).coerceAtMost(26.dp)), color = c.dim, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
        Viz.GRAPH -> Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 30.dp, bottom = 8.dp)) {
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) { Value(live, (h * 0.15f).coerceIn(18.dp, 40.dp)) }
            Sparkline(live, accent, Modifier.weight(1f))
        }
        Viz.ELL -> Unit
    }
}

@Composable
private fun Value(live: Live, size: Dp) = Row(verticalAlignment = Alignment.Bottom) {
    val c = LocalColors.current
    Text(live.text, Modifier.alignByBaseline(), fontSize = u(size), lineHeight = u(size), fontWeight = FontWeight.Bold, color = if (live.alert) c.warn else c.text, maxLines = 1)
    Text(" ${live.def.unit}", Modifier.alignByBaseline(), fontSize = u((size * 0.55f).coerceAtLeast(11.dp)), color = c.dim, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun MapCard(card: CardSpec, accent: Color, touch: Boolean) {
    val g = LocalGraph.current; val c = LocalColors.current
    val route by g.drive.raceRoute.collectAsState(); val race by g.drive.race.collectAsState()
    var zoom by remember(card.id, card.zoom) { mutableFloatStateOf(card.zoom) }
    val lines = remember(route, c) { route?.let { listOf(MapLine(it.points, c.text.copy(alpha = 0.85f), 14f)) } ?: emptyList() }
    Box(Modifier.fillMaxSize()) {
        MiniMap(zoom, card.headingUp, accent, Modifier.fillMaxSize(), lines, race?.ghost)
        if (touch) Column(Modifier.align(Alignment.BottomStart).padding(6.dp), Arrangement.spacedBy(4.dp)) {
            for ((i, d) in listOf(Ico.PLUS to 0.6f, Ico.MINUS to -0.6f)) Box(Modifier.size(38.dp).clip(RoundedCornerShape(9.dp)).background(c.card.copy(alpha = 0.78f)).clickable { zoom = (zoom + d).coerceIn(12f, 18f) }, Alignment.Center) {
                Icon(i, 18.dp, c.text, if (d > 0) "Aproximar" else "Afastar")
            }
        }
    }
}

@Composable
private fun CameraCard(card: CardSpec) {
    val g = LocalGraph.current; val c = LocalColors.current
    val rec by g.camera.recording.collectAsState(); val err by g.camera.error.collectAsState()
    var ok by remember { mutableStateOf(g.camera.allowed()) }
    LaunchedEffect(ok) { while (!ok) { kotlinx.coroutines.delay(1000); ok = g.camera.allowed() } }
    val info = remember(card.camera, ok) { g.camera.info(card.camera) }
    val activity = androidx.activity.compose.LocalActivity.current
    Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        when {
            !ok -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (activity != null) "O PITDASH ainda não pode usar a câmera" else "Libere a câmera abrindo o PITDASH no celular", color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                if (activity != null) Action("Permitir câmera", { androidx.core.app.ActivityCompat.requestPermissions(activity, arrayOf(android.Manifest.permission.CAMERA), 7) })
            }
            info == null -> Text("Nenhuma câmera disponível para apps neste aparelho", color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
            else -> {
              // Cada câmera tem a própria superfície: trocar recria a prévia na hora.
              key(info.id) {
                val key = remember { Any() }
                DisposableEffect(Unit) { onDispose { g.camera.detach(key) } }
                AndroidView({ ctx ->
                    TextureView(ctx).apply {
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            private var s: Surface? = null
                            override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
                                val z = g.camera.size(info); t.setDefaultBufferSize(z.width, z.height)
                                s = Surface(t).also { g.camera.attach(key, info.id, it) }; fit(w, h, z.width, z.height)
                            }
                            override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) { val z = g.camera.size(info); t.setDefaultBufferSize(z.width, z.height); fit(w, h, z.width, z.height) }
                            override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { g.camera.detach(key); s?.release(); s = null; return true }
                            override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
                            /** Preenche o card sem deformar, compensando a rotação da tela. */
                            private fun fit(w: Int, h: Int, bw: Int, bh: Int) {
                                val rot = (display?.rotation ?: 0) * 90
                                val m = Matrix(); val cx = w / 2f; val cy = h / 2f
                                val sideways = (info.orientation - rot + 360) % 180 != 0
                                val iw = (if (sideways) bh else bw).toFloat(); val ih = (if (sideways) bw else bh).toFloat()
                                val k = maxOf(w / iw, h / ih)
                                if (rot % 180 != 0) { m.postScale(ih * k / w, iw * k / h, cx, cy); m.postRotate(-rot.toFloat(), cx, cy) }
                                else { m.postScale(iw * k / w, ih * k / h, cx, cy); if (rot == 180) m.postRotate(180f, cx, cy) }
                                setTransform(m)
                            }
                        }
                    }
                }, Modifier.fillMaxSize())
              }
                val active by g.camera.active.collectAsState()
                if (active != null && active != info.id) Text(if (rec) "Gravando com outra câmera. Pare a gravação para ver esta" else "Outro card está usando a câmera", color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxSize().background(Color.Black).wrapContentHeight().padding(16.dp))
                err?.let { Text(it, color = Color.White, fontSize = 13.sp, modifier = Modifier.background(Color.Black.copy(alpha = 0.6f)).padding(8.dp)) }
                Row(Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(9.dp)).background(Color.Black.copy(alpha = 0.55f)).clickable { if (rec) g.camera.stopRecording() else g.camera.startRecording(info.id) }.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (rec) Ico.STOP else Ico.RECORD, 18.dp, if (rec) c.warn else Color.White); Spacer(Modifier.width(7.dp)); Text(if (rec) "Gravando" else "Gravar", color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun TripCard(w: Dp, h: Dp) {
    val ids = listOf(S.TRIP_KM, S.TRIP_KML, S.TRIP_COST, S.TRIP_AVG, S.TOP_SPEED, S.TRIP_TIME)
    val cols = if (w > h * 1.6f) 3 else 2
    val rows = ((h - 34.dp) / 46.dp).toInt().coerceIn(1, 3)
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 12.dp, top = 34.dp, bottom = 8.dp), Arrangement.SpaceEvenly) {
        ids.take(cols * rows).chunked(cols).forEach { r -> Row(Modifier.fillMaxWidth()) { r.forEach { id ->
            val d = Sensors[id]!!; val l = rememberLive(d, CardSpec("t", sensor = id))
            Column(Modifier.weight(1f)) { Dim(d.name, size = 11); Row { Text(l.text, Modifier.alignByBaseline(), fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1); Text(" ${d.unit}", Modifier.alignByBaseline(), color = LocalColors.current.dim, fontSize = 11.sp, maxLines = 1) } }
        } } }
    }
}

@Composable
private fun AccelCard(accent: Color) {
    val g = LocalGraph.current; val c = LocalColors.current
    DisposableEffect(Unit) { g.drive.show(S.SPEED); onDispose { g.drive.hide(S.SPEED) } }
    val marks by g.drive.accel.collectAsState(); val state by g.store.state.collectAsState(); val run by g.drive.accelElapsed.collectAsState()
    BoxWithConstraints(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 34.dp, bottom = 8.dp)) {
        val n = (maxHeight / 44.dp).toInt().coerceIn(1, 6)
        val keys = listOf("0-100", "0-60", "60-100", "80-120", "201m", "402m").take(n)
        Column(Modifier.fillMaxSize()) {
            keys.forEachIndexed { i, k ->
                val m = marks[k]; val best = state.car.best[k]?.seconds
                Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(AccelTimer.label(k), Modifier.weight(1f), color = c.dim, fontSize = 14.sp, maxLines = 1)
                    val live = k == "0-100" && run != null && m == null
                    val t = if (live) num(run!!, 1) else (m?.result?.seconds ?: best)?.let { num(it, 1) } ?: "--"
                    Text("$t s", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = if (live) c.accentText else if (m == null && best == null) c.dim else c.text, maxLines = 1)
                    Box(Modifier.width(66.dp).padding(start = 8.dp)) {
                        when {
                            live -> Unit
                            m != null && m.record -> Tag("Recorde", true, accent)
                            m?.delta != null -> Text("+" + num(m.delta.coerceAtLeast(0.0), 1), color = c.dim, fontSize = 13.sp)
                            best != null -> Tag("Melhor", false, accent)
                        }
                    }
                }
                if (i < keys.size - 1) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            }
        }
    }
}

@Composable
fun Tag(t: String, fill: Boolean, accent: Color = LocalColors.current.accent) {
    val c = LocalColors.current
    Text(t, Modifier.clip(RoundedCornerShape(5.dp)).then(if (fill) Modifier.background(accent) else Modifier.border(1.dp, c.accentText, RoundedCornerShape(5.dp))).padding(horizontal = 6.dp, vertical = 1.dp),
        color = if (fill) gridColors(accent, c.dark).onAccent else c.accentText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
}

@Composable
private fun RaceCard(accent: Color, h: Dp) {
    val g = LocalGraph.current; val c = LocalColors.current
    val route by g.drive.raceRoute.collectAsState(); val s by g.drive.race.collectAsState(); val routes by g.store.routes.collectAsState(); val fix by g.drive.fix.collectAsState()
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 32.dp, bottom = 8.dp), Arrangement.SpaceEvenly) {
        val r = route; val st = s
        if (r == null || st == null) {
            val near = fix?.let { f -> routes.minByOrNull { Geo.distance(it.points.first(), f.point) } }
            if (near == null) Dim("Crie um percurso no menu para correr contra o relógio") else {
                Dim("Mais perto: ${near.name}")
                Action("Correr", { g.drive.arm(near) }, icon = Ico.PLAY)
            }
        } else {
            Dim(r.name)
            val big = u((h * 0.3f).coerceIn(24.dp, 72.dp))
            when (st.phase) {
                RacePhase.APPROACH, RacePhase.LOST -> Text(if (st.toStartM > 950) num(st.toStartM / 1000, 1) + " km até a largada" else "${st.toStartM.toInt()} m até a largada", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                else -> {
                    Text(lapTime(st.elapsedMs), fontWeight = FontWeight.Bold, fontSize = big, lineHeight = big, maxLines = 1, color = if (st.phase == RacePhase.FINISHED) c.accentText else c.text)
                    st.deltaMs?.let { Text(delta(it), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = if (it <= 0) Color(0xFF17B45B) else c.warn) }
                }
            }
            if (st.phase == RacePhase.RUNNING) Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(c.ring)) { Box(Modifier.fillMaxHeight().fillMaxWidth(st.progress.coerceIn(0f, 1f)).background(accent)) }
        }
    }
}
