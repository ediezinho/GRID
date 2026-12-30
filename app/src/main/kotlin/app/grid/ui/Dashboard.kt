package app.grid.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import app.grid.core.dash.GridPacker
import app.grid.core.dash.Shape
import app.grid.core.dash.Slot
import app.grid.core.model.*
import app.grid.core.obd.ObdState
import app.grid.data.newId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Painel de páginas. Em modo carro (Android Auto) não há menus nem edição: só ver e trocar de página.
 */
@Composable
fun Dashboard(pager: PagerState, onMenu: () -> Unit, onConnect: () -> Unit, car: Boolean = false, hud: Boolean = false, onAlerts: () -> Unit = {}, onPages: (Int) -> Unit = {}) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val g = LocalGraph.current; val c = LocalColors.current
    val state by g.store.state.collectAsState()
    var edit by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Pair<String, String>?>(null) }
    var adding by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var pageMenu by remember { mutableStateOf(false) }
    val shape = if (car) carShape(maxWidth, maxHeight) else null
    val pages = if (shape == null) state.pages else remember(state.pages, shape, maxWidth, maxHeight) {
        val rows = if (shape == Shape.WIDE || shape == Shape.DUO) 6 else max(3, (maxHeight / (maxWidth / 6 * 0.8f)).toInt())
        state.pages.flatMap { p -> GridPacker.split(p.cards, shape, rows).mapIndexed { i, l -> p.copy(id = "${p.id}#$i", cards = l) } }
    }
    SideEffect { onPages(pages.size) }
    // A página escolhida só é aberta depois que existe na tela: criar e pular no mesmo instante derrubava o app.
    var goTo by remember { mutableStateOf<String?>(null) }
    val known = pages.map { it.id }
    LaunchedEffect(goTo, known) { val i = known.indexOf(goTo ?: return@LaunchedEffect); if (i >= 0) { snapshotFlow { pager.pageCount }.first { it > i }; pager.scrollToPage(i); goTo = null } }
    Column(Modifier.fillMaxSize().background(c.bg).then(if (car) Modifier else Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom))).then(if (hud) Modifier.graphicsLayer { scaleX = -1f } else Modifier)) {
        if (!car) Header(pages.getOrNull(pager.currentPage)?.name ?: "", edit, onMenu, onConnect, onAlerts, { edit = !edit }, { pageMenu = true })
        HorizontalPager(pager, Modifier.weight(1f), key = { pages.getOrNull(it)?.id ?: it }, beyondViewportPageCount = 0, userScrollEnabled = !edit,
            // Com o carro andando o gesto sai curto: 15% da tela já troca de página.
            flingBehavior = PagerDefaults.flingBehavior(pager, snapPositionalThreshold = 0.15f)) { i ->
            pages.getOrNull(i)?.let { p -> Page(p, edit, shape, if (car) null else { cardId -> menu = p.id to cardId }, { l -> adding = p.id to l }) }
        }
        if (pages.size > 1) Row(Modifier.fillMaxWidth().padding(bottom = 6.dp, top = 1.dp), Arrangement.Center) {
            pages.indices.forEach { i ->
                val w by animateDpAsState(if (i == pager.currentPage) 22.dp else 7.dp, label = "dot")
                Box(Modifier.padding(horizontal = 3.dp).size(w, 5.dp).clip(CircleShape).background(if (i == pager.currentPage) c.accent else c.dim.copy(alpha = 0.45f)))
            }
        }
    }
    menu?.let { (p, id) -> pages.firstOrNull { it.id == p }?.cards?.firstOrNull { it.id == id }?.let { CardEditor(p, it) { menu = null } } ?: run { menu = null } }
    adding?.let { (p, l) -> AddCard({ adding = null }) { card -> g.store.addCard(p, card); if (l != null) g.store.dropCard(p, card.id, l, true); adding = null } }
    if (pageMenu) PageEditor({ goTo = it }) { pageMenu = false }
    if (!car) AlertBanner(Modifier.align(Alignment.TopCenter), onAlerts)
}

/** Formatos do Android Auto: tela cheia, meia tela e coluna. */
private fun carShape(w: Dp, h: Dp): Shape = when {
    w >= 420.dp && w > h * 1.3f -> Shape.WIDE
    w >= 420.dp -> Shape.DUO
    else -> Shape.SLIM
}

@Composable
private fun Header(page: String, edit: Boolean, onMenu: () -> Unit, onConnect: () -> Unit, onAlerts: () -> Unit, onEdit: () -> Unit, onPages: () -> Unit) {
    val c = LocalColors.current; val g = LocalGraph.current
    val obd by g.drive.obd.collectAsState(); val trip by g.drive.tripFlow.collectAsState()
    BoxWithConstraints(Modifier.fillMaxWidth().background(if (c.dark) c.card else c.bg).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        val wide = maxWidth > 560.dp; val roomy = maxWidth >= 900.dp; val tight = maxWidth < 380.dp
        Row(Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Ico.MENU, "Menu", onMenu)
            // Sem folga para centralizar, o logo entra na fila e encolhe até caber entre o menu e os botões.
            val inline = !roomy && !(wide && edit)
            if (inline) BoxWithConstraints(Modifier.weight(1f).padding(start = 4.dp, end = 6.dp)) { Logo(minOf(20.dp, maxWidth * (100f / LogoPath.WIDTH)), accent = c.accentText) }
            if (wide && edit) Dim("Arraste para trocar, puxe o canto para mudar o tamanho")
            else if (wide) Text(page, Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onPages).padding(8.dp), color = c.dim, fontSize = 14.sp, maxLines = 1)
            if (!inline) Spacer(Modifier.weight(1f))
            if (trip != null && wide) { Box(Modifier.size(8.dp).clip(CircleShape).background(c.warn)); Dim(" Trajeto  ") }
            if (wide || !edit) Link(obd, tight, onConnect)
            Bell(onAlerts)
            if (wide) Clock()
            if (edit && !wide) Tap(Ico.LIST, "Páginas", onPages)
            Tap(if (edit) Ico.CHECK else Ico.EDIT, if (edit) "Concluir edição" else "Editar painel", onEdit, tint = if (edit) c.accentText else c.text)
        }
        if (roomy) Box(Modifier.align(Alignment.Center)) { Logo(24.dp, accent = c.accentText) }
    }
}

@Composable
private fun Link(s: ObdState, tight: Boolean, onClick: () -> Unit) {
    val c = LocalColors.current; val g = LocalGraph.current
    val busy = s is ObdState.Connecting
    val a = if (busy) rememberInfiniteTransition(label = "link").animateFloat(0.3f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "link").value else 1f
    val col = when (s) { is ObdState.Online -> c.accentText; is ObdState.Failed -> c.warn; is ObdState.WaitingEcu -> androidx.compose.ui.graphics.Color(0xFFE59500); else -> c.dim }
    Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Conexão", onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ico.BLUETOOTH, 18.dp, col.copy(alpha = a), "Conexão OBD")
        val t = when (s) { is ObdState.Online -> if (g.drive.demo) "Demo" else "ECU"; is ObdState.WaitingEcu -> if (tight) "Chave" else "Ligue a chave"; is ObdState.Failed, ObdState.Idle -> "Conectar"; is ObdState.Connecting -> "" }
        if (t.isNotEmpty()) Text(t, Modifier.padding(start = 5.dp), color = col, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Sino com a quantidade de alertas não lidos. Vermelho quando há falha da ECU ou problema no carro. */
@Composable
private fun Bell(onClick: () -> Unit) {
    val c = LocalColors.current; val g = LocalGraph.current
    val list by g.alerts.list.collectAsState()
    val n = list.count { !it.read }; val bad = list.any { !it.read && (it.kind == AlertKind.FAULT || it.kind == AlertKind.CAR) }
    Box {
        Tap(Ico.BELL, if (n == 0) "Alertas" else "Alertas, $n não lidos", onClick, tint = if (n == 0) c.dim else c.text)
        if (n > 0) Box(Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 4.dp).defaultMinSize(17.dp, 17.dp).clip(CircleShape).background(if (bad) c.warn else c.accent).padding(horizontal = 4.dp), Alignment.Center) {
            Text(if (n > 9) "9+" else "$n", fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = if (bad) androidx.compose.ui.graphics.Color.White else c.onAccent)
        }
    }
}

/** Faixa que desce no painel quando algo acontece. Some sozinha, e deslizar para cima dispensa. */
@Composable
private fun AlertBanner(modifier: Modifier, onOpen: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current
    var a by remember { mutableStateOf<Alert?>(null) }; var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { g.alerts.fresh.collect { a = it; show = true; delay(if (it.kind == AlertKind.CAR) 9000 else 6000); show = false; delay(300) } }
    AnimatedVisibility(show, modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp).widthIn(max = 520.dp), enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
        a?.let { x ->
            val col = x.kind.color()
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.raised).border(1.5.dp, col.copy(alpha = 0.8f), RoundedCornerShape(16.dp))
                .pointerInput(x.id) { detectVerticalDragGestures { ch, dy -> if (dy < -6) { ch.consume(); show = false } } }.clickable { show = false; onOpen() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(x.kind.ico(), 26.dp, col)
                Column(Modifier.weight(1f).padding(start = 13.dp)) { Text(x.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(x.text, color = c.dim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
private fun Clock() {
    val ctx = LocalContext.current
    var t by remember { mutableStateOf("") }; var b by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) { while (true) { t = java.text.SimpleDateFormat("HH:mm", Br).format(java.util.Date()); delay(5000) } }
    DisposableEffect(ctx) {
        val r = object : BroadcastReceiver() { override fun onReceive(x: Context, i: Intent) { read(i) }
            fun read(i: Intent) { b = if (!i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) -1 else i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } }
        runCatching { ctx.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { r.read(it) } }
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
    Text(if (b >= 0) "$t  |  $b%" else t, Modifier.padding(horizontal = 6.dp), fontSize = 14.sp, maxLines = 1)
}

@Composable
private fun Page(p: DashPage, edit: Boolean, forced: Shape?, onCard: ((String) -> Unit)?, onAdd: (String?) -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val d = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(5.dp)) {
        if (p.cards.isEmpty()) {
            Empty(Ico.EDIT, "Página vazia", "Escolha o que quer ver aqui") { Action("Adicionar card", { onAdd(null) }, icon = Ico.PLUS) }
            return@BoxWithConstraints
        }
        val shape = forced ?: GridPacker.shapeOf(maxWidth.value, maxHeight.value)
        val packed = remember(p.cards, shape) { GridPacker.pack(p.cards, shape) }
        val cw = maxWidth / 6
        // Tela larga: tudo cabe sem rolar, até 6 linhas. Em pé: altura natural e rolagem.
        val rh = when {
            forced != null -> maxHeight / packed.rows
            shape == Shape.WIDE -> maxHeight / packed.rows.coerceIn(1, 6)
            else -> max(cw.value * (if (shape == Shape.SLIM) 0.95f else 0.86f), 44f).dp.let { n -> if (n * packed.rows < maxHeight) maxHeight / packed.rows else n }.coerceAtMost(cw * 1.25f)
        }
        var drag by remember { mutableStateOf<String?>(null) }; var off by remember { mutableStateOf(Offset.Zero) }
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().then(if (rh * packed.rows > maxHeight + 1.dp || edit) Modifier.verticalScroll(scroll) else Modifier)) {
            Box(Modifier.fillMaxWidth().height(rh * packed.rows)) {
                // Cada card na posição final, já com os que moram dentro de um L, que vem antes deles e fica por baixo.
                val slots = remember(p.cards, packed, cw, rh) { GridPacker.slots(p.cards, packed, cw.value, rh.value) }
                slots.forEach { it0 ->
                    key(it0.card.id) {
                        val it by rememberUpdatedState(it0)
                        val x by animateDpAsState(it.x.dp, spring(stiffness = 500f), label = "x"); val y by animateDpAsState(it.y.dp, spring(stiffness = 500f), label = "y")
                        val w by animateDpAsState(it.w.dp, spring(stiffness = 500f), label = "w"); val h by animateDpAsState(it.h.dp, spring(stiffness = 500f), label = "h")
                        val mine = drag == it.card.id
                        Box(Modifier.offset { IntOffset(x.roundToPx(), y.roundToPx()) }.size(w, h).zIndex(if (mine) 2f else 0f)
                            .graphicsLayer { if (mine) { translationX = off.x; translationY = off.y; scaleX = 1.04f; scaleY = 1.04f; alpha = 0.9f } }.padding(4.dp)
                            .then(if (onCard != null && !edit) Modifier.pointerInput(it.card.id) { detectTapGestures(onLongPress = { _ -> onCard(it.card.id) }) } else Modifier)) {
                            CardBody(it.card, if (onCard != null && !edit) ({ onCard(it.card.id) }) else null, Modifier.fillMaxSize(), (it.arm - 8).dp, it.full || edit && it.card.isL)
                            if (edit) EditOverlay(p.id, it, slots, shape, { drag = it; if (it == null) off = Offset.Zero }, { o -> off += o }, { off }, onCard, onAdd)
                        }
                    }
                }
            }
            if (edit) Row(Modifier.fillMaxWidth().padding(10.dp), Arrangement.Center) { Action("Adicionar card", { onAdd(null) }, icon = Ico.PLUS) }
        }
    }
}

@Composable
private fun EditOverlay(page: String, me: Slot, all: List<Slot>, shape: Shape, setDrag: (String?) -> Unit, move: (Offset) -> Unit, offset: () -> Offset, onCard: ((String) -> Unit)?, onAdd: (String?) -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val d = LocalDensity.current
    val cur by rememberUpdatedState(me); val list by rememberUpdatedState(all)
    val l = me.card.isL; val arm = (me.arm - 8).dp
    val outline = if (l) remember(me.card.notch, me.arm) { EllShape(me.card.notch, arm) } else RoundedCornerShape(14.dp)
    Box(Modifier.fillMaxSize().pointerInput(me.card.id) {
        detectDragGestures({ setDrag(cur.card.id) }, {
            val o = offset(); val cx = cur.x + cur.w / 2 + o.x / d.density; val cy = cur.y + cur.h / 2 + o.y / d.density
            // Do mais interno para o de fora: o canto livre de um L recebe o card, um braço ou outro card troca de lugar.
            val t = list.lastOrNull { it.card.id != cur.card.id && it.has(cx, cy) }
            when {
                t != null -> g.store.dropCard(page, cur.card.id, t.card.id, t.inNotch(cx, cy))
                list.none { it.has(cx, cy) } -> g.store.dropCard(page, cur.card.id, null, false)
            }
            setDrag(null)
        }, { setDrag(null) }) { ch, a -> ch.consume(); move(a) }
    }) {
        Box(Modifier.fillMaxSize().clip(outline).background(c.bg.copy(alpha = 0.45f)).border(2.dp, c.accent, outline))
        val at = if (!l) Modifier.align(Alignment.Center) else Modifier.align(if (me.card.notch.top) Alignment.BottomCenter else Alignment.TopCenter).height(arm)
        Row(at, verticalAlignment = Alignment.CenterVertically) {
            val chip = Modifier.clip(CircleShape).background(c.bg.copy(alpha = 0.6f))
            Tap(Ico.SETTINGS, "Configurar", { onCard?.invoke(me.card.id) }, if (l) chip else Modifier, tint = c.text)
            Tap(Ico.TRASH, "Remover", { g.store.removeCard(page, me.card.id) }, if (l) chip else Modifier, tint = c.warn)
        }
        if (l && !me.full) {
            val n = me.card.notch
            Column(Modifier.align(if (n.top) (if (n.left) Alignment.TopStart else Alignment.TopEnd) else if (n.left) Alignment.BottomStart else Alignment.BottomEnd).size((me.w - me.arm - 8).dp, (me.h - me.arm - 8).dp).clip(RoundedCornerShape(14.dp)).border(1.5.dp, c.dim.copy(alpha = 0.6f), RoundedCornerShape(14.dp)).padding(8.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Text("Arraste um card para cá", color = c.dim, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center); Action("Adicionar aqui", { onAdd(me.card.id) }, icon = Ico.PLUS, primary = false)
            }
        }
        if (shape == Shape.WIDE && !l) {
            var acc by remember { mutableStateOf(Offset.Zero) }
            Box(Modifier.align(Alignment.BottomEnd).size(48.dp).pointerInput(me.card.id) {
                detectDragGestures({ acc = Offset.Zero }) { ch, a ->
                    ch.consume(); acc += a
                    val px = with(d) { cur.cellW.dp.toPx() }; val py = with(d) { cur.cellH.dp.toPx() }
                    val dx = (acc.x / px).roundToInt(); val dy = (acc.y / py).roundToInt()
                    if (dx != 0 || dy != 0) {
                        acc = Offset(acc.x - dx * px, acc.y - dy * py)
                        g.store.updateCard(page, cur.card.id) { it.copy(w = (it.w + dx).coerceIn(1, 6), h = (it.h + dy).coerceIn(1, 6)) }
                    }
                }
            }, Alignment.Center) { Icon(Ico.RESIZE, 24.dp, c.accentText, "Mudar tamanho") }
        }
    }
}
