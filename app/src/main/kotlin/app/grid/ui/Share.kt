package app.grid.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.grid.core.model.*
import app.grid.core.trip.TripLog
import app.grid.map.Raster
import app.grid.share.*
import kotlinx.coroutines.*

private fun clock(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

/** Editor da imagem de um trajeto ou de um dia: escolhe fundo e peças e arruma tudo com o dedo na própria prévia. */
@Composable
fun ShareScreen(trips: List<TripMeta>, first: Piece = Piece.MAP, onBack: () -> Unit, media0: Media? = null, spec0: ((PosterSpec) -> PosterSpec)? = null) {
    val g = LocalGraph.current; val c = LocalColors.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val state by g.store.state.collectAsState(); val look = state.share
    fun keep(f: (ShareLook) -> ShareLook) = g.store.update { it.copy(share = f(it.share)) }
    val data by produceState<PosterData?>(null, trips) { value = withContext(Dispatchers.IO) { PosterData(trips, trips.filter { t -> trips.all { it.demo } || !t.demo }.map { g.store.tripPoints(it.id) }).also { it.path(true) } } }
    val d = data
    if (d == null) { Frame("Compartilhar", onBack) { Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = c.accent) } }; return }

    val one = trips.singleOrNull(); val at = trips.first().startedAt
    var title by remember { mutableStateOf(one?.title() ?: TripLog.longDate(at)) }
    val carName = trips.map { it.car }.filter { it.isNotBlank() }.distinct().ifEmpty { listOf(state.profile.car.title) }.joinToString(" e ")
    val subtitle = listOfNotNull(TripLog.longDate(at).takeIf { look.showDate && one != null }, carName.takeIf { look.showCar }, "demo".takeIf { trips.all { it.demo } }).joinToString("  ·  ")
    val start = remember { if (d.has(first, look.hideEnds)) first else listOf(Piece.MAP, Piece.CHART, Piece.ACCEL).firstOrNull { d.has(it, look.hideEnds) } }
    var spec by remember { mutableStateOf(PosterSpec(pieces = setOfNotNull(Piece.LOGO, Piece.TITLE, Piece.STATS, start), accent = c.accent.toArgb()).let { spec0?.invoke(it) ?: it }) }
    val full = spec.copy(format = look.format, infos = look.infos, hideEnds = look.hideEnds, title = title, subtitle = subtitle)
    val type = remember { PosterType(ctx) }; val poster = remember(full, d) { Poster(full, d, type) }

    var moves by remember { mutableStateOf(mapOf<Piece, Move>()) }; var bg by remember { mutableStateOf(Move()) }; var picked by remember { mutableStateOf<Piece?>(null) }
    var photo by remember { mutableStateOf(media0?.takeIf { !it.video }) }; var video by remember { mutableStateOf(media0?.takeIf { it.video }) }
    var from by remember { mutableLongStateOf(0L) }; var length by remember { mutableLongStateOf(15_000L) }; var sound by remember { mutableStateOf(true) }
    var tab by remember { mutableIntStateOf(0) }; var note by remember { mutableStateOf<String?>(null) }; var job by remember { mutableStateOf<Job?>(null) }; var busy by remember { mutableStateOf(false) }; var progress by remember { mutableIntStateOf(-1) }
    LaunchedEffect(look.format) { moves = emptyMap(); bg = Move() }
    val media = when (full.backdrop) { Backdrop.PHOTO -> photo; Backdrop.VIDEO -> video; else -> null }

    // O mapa só é repintado quando o enquadramento muda, não a cada toque.
    val v = poster.mapView
    val map by produceState<Raster?>(null, v?.zoom, v?.rect, full.backdrop == Backdrop.MAP, look.format, full.light, look.hideEnds) {
        value = null
        repeat(4) { try { value = withContext(Dispatchers.Default) { poster.paintMap(g.tiles) } } catch (e: CancellationException) { throw e } catch (e: Throwable) { android.util.Log.w("PITDASH", "mapa da imagem", e) }; if (value == null || value?.complete == true) return@produceState; delay(6000) }
    }

    fun load(u: Uri, isVideo: Boolean) { note = null; scope.launch { runCatching { if (isVideo) MediaBox.video(ctx, u) else MediaBox.photo(ctx, u) }.onSuccess { bg = Move(); if (isVideo) { video = it; from = 0; spec = spec.copy(backdrop = Backdrop.VIDEO) } else { photo = it; spec = spec.copy(backdrop = Backdrop.PHOTO) } }.onFailure { if (it is CancellationException) throw it; note = it.message ?: "Não foi possível abrir" } } }
    val pickPhoto = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let { u -> load(u, false) } }
    val pickVideo = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let { u -> load(u, true) } }
    fun choose(b: Backdrop) { picked = null; when { b == Backdrop.PHOTO && photo == null -> pickPhoto.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)); b == Backdrop.VIDEO && video == null -> pickVideo.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly)); else -> { bg = Move(); spec = spec.copy(backdrop = b) } } }
    LaunchedEffect(from) { val x = video ?: return@LaunchedEffect; delay(250); runCatching { MediaBox.video(ctx, x.uri, from) }.onSuccess { video = it }.onFailure { if (it is CancellationException) throw it } }

    fun export(then: suspend (java.io.File) -> Unit) {
        if (busy) return
        note = null; picked = null; busy = true
        job = scope.launch {
            try {
                val m = media
                val f = if (full.backdrop == Backdrop.VIDEO && m != null) { progress = 0; val art = withContext(Dispatchers.Default) { poster.render(map, moves, null, bg) }; VideoMaker.make(ctx, m.uri, from, minOf(length, m.videoMs - from).coerceAtLeast(500), sound, art, bg) { progress = it } }
                else withContext(Dispatchers.Default) { poster.render(map, moves, m?.frame, bg).let { b -> MediaBox.write(ctx, b, full.backdrop == Backdrop.CLEAR).also { b.recycle() } } }
                then(f)
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { android.util.Log.e("PITDASH", "imagem do trajeto", e); note = if (full.backdrop == Backdrop.VIDEO) "Este aparelho não conseguiu montar o vídeo. Tente um trecho menor ou outro vídeo" else "Não foi possível criar a imagem" } finally { progress = -1; busy = false }
        }
    }
    if (progress >= 0) Sheet("Montando o vídeo", { job?.cancel() }) {
        LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth(), color = c.accent, trackColor = c.ring); Dim("$progress%. Deixe o PITDASH aberto até terminar."); Action("Cancelar", { job?.cancel() }, Modifier.fillMaxWidth(), primary = false)
    }

    val preview = @Composable { m: Modifier -> Preview(poster, map, media, moves, bg, picked, { picked = it }, { p, x -> moves = moves + (p to x) }, { x -> media?.let { bg = poster.keep(x, it.frame.width, it.frame.height) } }, m) }
    val controls = @Composable { m: Modifier ->
        Column(m) {
            val sel = picked
            if (sel != null) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(sel.label, fontWeight = FontWeight.Bold); val mv = moves[sel] ?: Move()
                Wave(mv.scale, { moves = moves + (sel to mv.copy(scale = it)) }, "Tamanho", Modifier.weight(1f).padding(horizontal = 10.dp), 0.4f..2f)
                Tap(Ico.TRASH, "Tirar ${sel.label}", { spec = spec.copy(pieces = spec.pieces - sel); picked = null }, tint = c.warn, size = 20.dp); Tap(Ico.CHECK, "Pronto", { picked = null })
            } else Segment(listOf(0, 1, 2), tab, { listOf("Fundo", "Peças", "Textos")[it] }, { tab = it }, Modifier.padding(bottom = 4.dp))
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState(), enabled = true).padding(vertical = 8.dp), Arrangement.spacedBy(11.dp)) {
                note?.let { Text(it, color = c.warn, fontWeight = FontWeight.SemiBold) }
                when (tab) {
                    0 -> {
                        Tiles(Backdrop.entries.filter { it != Backdrop.MAP || d.has(Piece.MAP, look.hideEnds) }, { it == full.backdrop }, { if (it == Backdrop.CLEAR) "Sem fundo" else it.label }, ::choose, min = 74.dp) { b, ink -> BackMark(b, Color(full.accent), ink) }
                        if (full.backdrop == Backdrop.PHOTO) { Dim("Arraste a foto na prévia para enquadrar. Com dois dedos ela aproxima."); Action("Trocar foto", { pickPhoto.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth(), Ico.IMAGE, primary = false) }
                        if (full.backdrop == Backdrop.CLEAR) Dim("Sai um PNG sem fundo, para colar como adesivo em cima dos seus stories.")
                        val vid = video
                        if (full.backdrop == Backdrop.VIDEO && vid != null) {
                            val len = minOf(length, vid.videoMs)
                            Dim("A prévia mostra um quadro. O vídeo vai de ${clock(from)} a ${clock(minOf(from + len, vid.videoMs))}.")
                            if (vid.videoMs > 5_000) Wave(from.toFloat(), { from = it.toLong() }, "Início do vídeo", range = 0f..(vid.videoMs - 3_000).coerceAtLeast(1).toFloat())
                            Segment(listOf(15_000L, 30_000L, 60_000L), length, { "${it / 1000} s" }, { length = it })
                            Toggle("Som do vídeo", null, sound) { sound = it }
                            Action("Trocar vídeo", { pickVideo.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly)) }, Modifier.fillMaxWidth(), Ico.CAMERA, primary = false)
                        }
                        Dim("Cor de destaque"); Swatch(full.accent) { spec = spec.copy(accent = it) }
                        Dim("Formato"); Choice(ShareFormat.entries, look.format, { it.label }, { x -> keep { it.copy(format = x) } })
                    }
                    1 -> {
                        Dim("Arraste qualquer peça na prévia. Toque nela para mudar o tamanho.")
                        Checks(Piece.entries.filter { d.has(it, false) && (full.backdrop != Backdrop.MAP || it != Piece.MAP && it != Piece.ROUTE) }, full.pieces, { it.label }, { it.ico() }) { p ->
                            // Mapa e traçado mostram o mesmo caminho: ligar um troca pelo outro.
                            val twin = if (p == Piece.MAP) Piece.ROUTE else if (p == Piece.ROUTE) Piece.MAP else null
                            moves = moves - p; spec = spec.copy(pieces = if (p in spec.pieces) spec.pieces - p else spec.pieces - setOfNotNull(twin) + p)
                        }
                        if (Piece.CHART in full.pieces && d.has(Piece.CHART, false)) { Dim("Gráfico de"); Choice(ChartOf.entries.filter(d::has), full.chart, { it.label }, { x -> spec = spec.copy(chart = x) }) }
                        if (d.has(Piece.MAP, false)) Toggle("Esconder perto da saída e da chegada", "Tira do mapa os 300 m em volta delas, para ninguém descobrir onde você mora", look.hideEnds) { x -> keep { it.copy(hideEnds = x) } }
                        if (look.hideEnds && d.has(Piece.MAP, false) && !d.has(Piece.MAP, true)) Dim("Este trajeto é curto demais para mostrar o mapa com essa proteção.")
                        if (moves.isNotEmpty()) Action("Arrumar sozinho", { moves = emptyMap(); picked = null }, Modifier.fillMaxWidth(), Ico.REFRESH, primary = false)
                    }
                    else -> {
                        Field("Título", title, { title = it.take(70) })
                        Dim("Informações"); Checks(ShareInfo.entries.filter { d.value(it) != null && (it != ShareInfo.COUNT || trips.size > 1) }, look.infos.toSet(), { it.label }, { it.ico() }) { i -> keep { l -> l.copy(infos = if (i in l.infos) l.infos - i else (l.infos + i).sortedBy { it.ordinal }) } }
                        if (one != null) Toggle("Data", null, look.showDate) { x -> keep { it.copy(showDate = x) } }
                        Toggle("Carro", carName, look.showCar) { x -> keep { it.copy(showCar = x) } }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
                Action("Compartilhar", { export { f -> share(ctx, f, MediaBox.mime(f)) } }, Modifier.weight(1f), Ico.SHARE, enabled = !busy)
                if (MediaBox.canSave) Action("Salvar", { export { f -> saved(ctx, MediaBox.save(ctx, f)) } }, Modifier.weight(0.62f), Ico.DOWNLOAD, primary = false, enabled = !busy)
            }
        }
    }
    Frame("Compartilhar", onBack, { if (one != null) Tap(Ico.LIST, "Exportar dados em CSV", { share(ctx, g.store.tripFile(one.id), "text/csv") }, tint = c.dim, size = 20.dp) }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val ratio = look.format.w / look.format.h.toFloat()
            if (maxWidth > maxHeight) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp)) {
                Box(Modifier.fillMaxHeight().padding(bottom = 12.dp).widthIn(max = this@BoxWithConstraints.maxWidth * 0.46f), Alignment.Center) { preview(Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = true)) }
                controls(Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1.35f).padding(bottom = 12.dp), Alignment.Center) { preview(Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = this@BoxWithConstraints.maxHeight * 0.57f * ratio < this@BoxWithConstraints.maxWidth)) }
                controls(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

private fun saved(ctx: Context, ok: Boolean) = android.widget.Toast.makeText(ctx, if (ok) "Salvo na galeria, na pasta PITDASH" else "Não foi possível salvar", android.widget.Toast.LENGTH_SHORT).show()

/** A mesma pintura da imagem final, em escala. Um dedo move a peça tocada (ou a foto), dois dedos mudam o tamanho. */
@Composable
private fun Preview(poster: Poster, map: Raster?, media: Media?, moves: Map<Piece, Move>, bg: Move, picked: Piece?, onPick: (Piece?) -> Unit, onMove: (Piece, Move) -> Unit, onBg: (Move) -> Unit, modifier: Modifier) {
    val c = LocalColors.current; val po by rememberUpdatedState(poster); val mv by rememberUpdatedState(moves); val back by rememberUpdatedState(bg); val sel by rememberUpdatedState(picked)
    val pick by rememberUpdatedState(onPick); val move by rememberUpdatedState(onMove); val moveBg by rememberUpdatedState(onBg)
    Canvas(modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, c.line, RoundedCornerShape(14.dp)).semantics { contentDescription = "Prévia da imagem" }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false); val k = po.w / size.width; val x = down.position.x * k; val y = down.position.y * k
            // A peça já escolhida tem preferência; depois a menor embaixo do dedo, que é a mais difícil de acertar.
            val hit = po.places.keys.filter { p -> po.boxOf(p, mv[p])?.let { b -> android.graphics.RectF(b).apply { inset(-18f, -18f) }.contains(x, y) } == true }.let { l -> l.firstOrNull { it == sel } ?: l.minByOrNull { p -> po.boxOf(p, mv[p])!!.let { it.width() * it.height() } } }
            var moved = false; var far = 0f
            while (true) {
                val e = awaitPointerEvent(); if (e.changes.none { it.pressed }) break
                val pan = e.calculatePan(); val zoom = e.calculateZoom(); far += pan.getDistance()
                if (!moved && far < viewConfiguration.touchSlop && zoom == 1f) continue
                moved = true
                if (hit != null) { val o = mv[hit] ?: Move(); move(hit, Move(o.dx + pan.x * k, o.dy + pan.y * k, (o.scale * zoom).coerceIn(0.4f, 2f))) } else back.let { moveBg(Move(it.dx + pan.x * k, it.dy + pan.y * k, it.scale * zoom)) }
                e.changes.forEach { if (it.positionChanged()) it.consume() }
            }
            if (!moved) pick(if (hit == sel) null else hit)
        }
    }) {
        val k = size.width / poster.w
        if (poster.spec.backdrop == Backdrop.CLEAR) { val q = 14.dp.toPx(); drawRect(Color(0xFF3A3F44)); var j = 0; while (j * q < size.height) { var i = j % 2; while (i * q < size.width) { drawRect(Color(0xFF50565C), Offset(i * q, j * q), Size(q, q)); i += 2 }; j++ } }
        drawIntoCanvas { cv ->
            val n = cv.nativeCanvas; n.save(); n.scale(k, k)
            if (media != null) poster.media(n, media.frame, bg) else if (poster.spec.backdrop == Backdrop.PHOTO || poster.spec.backdrop == Backdrop.VIDEO) n.drawColor(0xFF14171A.toInt())
            poster.backdrop(n, map); poster.pieces(n, map, moves); n.restore()
        }
        picked?.let { p -> poster.boxOf(p, moves[p])?.let { b -> drawRoundRect(Color.White, Offset(b.left * k - 5.dp.toPx(), b.top * k - 5.dp.toPx()), Size(b.width() * k + 10.dp.toPx(), b.height() * k + 10.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()), Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))) } }
    }
}

@Composable
private fun <T> Checks(all: List<T>, on: Set<T>, label: (T) -> String, icon: (T) -> Ico, toggle: (T) -> Unit) = Tiles(all, { it in on }, label, toggle, multi = true) { o, ink -> Icon(icon(o), 20.dp, ink) }

private fun Piece.ico() = when (this) { Piece.LOGO -> Ico.STAR; Piece.TITLE -> Ico.PENCIL; Piece.STATS -> Ico.LIST; Piece.MAP -> Ico.MAP; Piece.ROUTE -> Ico.ROUTE; Piece.CHART -> Ico.CHART; Piece.ACCEL -> Ico.CLOCK }
private fun ShareInfo.ico() = when (this) { ShareInfo.KM -> Ico.ROAD; ShareInfo.TIME -> Ico.CLOCK; ShareInfo.AVG -> Ico.GAUGE; ShareInfo.TOP -> Ico.TOP; ShareInfo.KML -> Ico.DROP; ShareInfo.LITERS -> Ico.FUEL; ShareInfo.COST -> Ico.MONEY; ShareInfo.COUNT -> Ico.LIST }

/** Amostra de como o fundo fica: a cor de verdade, ou o ícone de onde ele vem. */
@Composable
private fun BackMark(b: Backdrop, accent: Color, ink: Color) {
    val c = LocalColors.current; val shape = RoundedCornerShape(7.dp); val m = Modifier.size(34.dp, 24.dp).clip(shape)
    when (b) {
        Backdrop.DARK -> Box(m.background(Color(0xFF0B0E11)).border(1.dp, c.dim.copy(alpha = 0.6f), shape)); Backdrop.LIGHT -> Box(m.background(Color(0xFFF4F5F7)).border(1.dp, c.dim.copy(alpha = 0.6f), shape)); Backdrop.COLOR -> Box(m.background(accent).border(1.dp, c.line, shape))
        Backdrop.CLEAR -> Canvas(m.border(1.dp, c.dim.copy(alpha = 0.6f), shape)) { val q = size.height / 4; for (i in 0..(size.width / q).toInt()) for (j in 0..3) drawRect(if ((i + j) % 2 == 0) Color(0xFF9AA1A7) else Color(0xFFDDE1E4), Offset(i * q, j * q), Size(q, q)) }
        else -> Box(Modifier.height(24.dp), Alignment.Center) { Icon(when (b) { Backdrop.MAP -> Ico.MAP; Backdrop.PHOTO -> Ico.IMAGE; else -> Ico.CAMERA }, 22.dp, ink) }
    }
}

@Composable
private fun Swatch(selected: Int, onPick: (Int) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(9.dp)) {
    val c = LocalColors.current
    (listOf(c.accent.toArgb()) + Swatches.map { it.toInt() }).distinct().forEach { s -> Box(Modifier.size(40.dp).clip(CircleShape).background(Color(s)).border(if (s == selected) 3.dp else 1.dp, if (s == selected) c.text else c.line, CircleShape).clickable(role = Role.RadioButton, onClickLabel = "Escolher cor") { onPick(s) }) }
}
