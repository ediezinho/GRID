package app.grid.ui

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.*

/*
 * Os controles do app. Cada tipo de escolha tem sempre o mesmo:
 *   trocar entre poucas opções      Segment (Choice decide sozinho entre ele e o Picker)
 *   lista longa ou nomes compridos  Picker, que abre no lugar
 *   quantidade em degraus           Steps, a barra com a bolinha
 *   ajuste contínuo                 Wave, a barra de ondas
 *   ligar várias coisas             Tiles, blocos iguais
 *   ações lado a lado               Tools; em lista, Item
 *   sair e apagar                   HoldButton
 * O movimento segue os componentes Rubber Segment, Glide Select, Wake Slider e Hold Button do React Bits.
 */

internal val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
private val Corner = RoundedCornerShape(14.dp)

/** Fundo rebaixado onde o controle corre. */
internal val GridColors.well get() = if (dark) raised else mix(raised, text, 0.055f)
/** Bolinha sobre a cor de destaque: escura só quando a cor é quase branca. */
private val GridColors.ball get() = if (accent.luminance() > 0.7f) Color(0xFF14171A) else Color.White

/** Afunda de leve enquanto o dedo está em cima. */
@Composable
internal fun Modifier.press(src: MutableInteractionSource, to: Float = 0.97f): Modifier {
    val down by src.collectIsPressedAsState(); val k by animateFloatAsState(if (down) to else 1f, tween(160, easing = EaseOut), label = "aperto")
    return graphicsLayer { scaleX = k; scaleY = k }
}

/** Ícone que lê a cor na hora de desenhar, sem recompor a cada quadro. */
@Composable
private fun Live(i: Ico, size: Dp, tint: () -> Color) {
    val p = remember(i) { androidx.compose.ui.graphics.vector.PathParser().parsePathString(i.d).toPath() }
    Canvas(Modifier.size(size)) { val k = this.size.width / 24f; drawContext.transform.scale(k, k, Offset.Zero); drawPath(p, tint(), style = Stroke(2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
}

// ---------------------------------------------------------------- Uma entre poucas: segmento elástico

/** A peça colorida estica até a opção nova e assenta nela. Dá para tocar na opção ou arrastar a peça. */
@Composable
fun <T> Segment(options: List<T>, selected: T?, label: (T) -> String, onPick: (T) -> Unit, modifier: Modifier = Modifier, icon: ((T) -> Ico)? = null, size: TextUnit = 14.sp) {
    val c = LocalColors.current; val scope = rememberCoroutineScope(); val n = options.size
    val at by rememberUpdatedState(options.indexOf(selected)); val pick by rememberUpdatedState(onPick); val opts by rememberUpdatedState(options)
    // As duas bordas da peça, medidas em opções.
    val l = remember { Animatable(at.toFloat()) }; val r = remember { Animatable(at + 1f) }
    var grab by remember { mutableStateOf(false) }; var raw by remember { mutableFloatStateOf(0f) }; var slot by remember { mutableFloatStateOf(1f) }; val inset = with(LocalDensity.current) { 4.dp.toPx() }
    suspend fun land(to: Int) = coroutineScope {
        if (l.value == to.toFloat() && r.value == to + 1f) return@coroutineScope
        val right = to + 0.5f > (l.value + r.value) / 2; val lead = if (right) r else l; val trail = if (right) l else r
        val a = if (right) to + 1f else to.toFloat(); val b = if (right) to.toFloat() else to + 1f; val over = if (right) 0.03f else -0.03f
        launch { lead.animateTo(a, tween(190, easing = EaseOut)) }
        launch { trail.animateTo(b + over, tween(210, 50, EaseOut)); trail.animateTo(b, spring(1f, 900f)) }
    }
    LaunchedEffect(at, n) { if (at < 0) return@LaunchedEffect; if (l.value < 0f) { l.snapTo(at.toFloat()); r.snapTo(at + 1f) } else if (!grab) land(at) }
    fun rub(o: Float) = o * 0.55f / (1 + 0.55f * o) * 0.5f
    Row(modifier.fillMaxWidth().heightIn(min = if (icon != null) 62.dp else 48.dp).height(IntrinsicSize.Min).clip(Corner).background(c.well).border(1.dp, c.line, Corner).selectableGroup()
        .onSizeChanged { slot = ((it.width - 2 * inset) / n).coerceAtLeast(1f) }
        .draggable(rememberDraggableState { d ->
            if (!grab) return@rememberDraggableState
            raw += d / slot; val x = raw.coerceIn(0f, n - 1f)
            scope.launch { if (raw < 0) { l.snapTo(0f); r.snapTo(1f - rub(-raw)) } else if (raw > n - 1) { l.snapTo(n - 1 + rub(raw - n + 1)); r.snapTo(n.toFloat()) } else { l.snapTo(x); r.snapTo(x + 1f) } }
        }, Orientation.Horizontal, onDragStarted = { o -> val x = (o.x - inset) / slot; grab = at >= 0 && x in l.value..r.value; raw = l.value }, onDragStopped = { v ->
            if (grab) {
                grab = false; var to = (raw + v / slot * 0.12f).roundToInt().coerceIn(0, n - 1)
                if (to == at && abs(v) > slot * 1.2f) to = (to + sign(v).toInt()).coerceIn(0, n - 1)
                // Quem recebe pode recusar a troca: nesse caso a peça volta.
                scope.launch { land(to); if (to != at) { pick(opts[to]); delay(300); if (!grab && at >= 0) land(at) } }
            }
        })
        .drawBehind {
            val p = inset
            if (at >= 0) { val a = p + l.value * slot; drawRoundRect(c.accent, Offset(a, p), Size(max(0f, (r.value - l.value) * slot), this.size.height - 2 * p), CornerRadius(10.dp.toPx())) }
        }.padding(4.dp)) {
        options.forEachIndexed { i, o ->
            val src = remember { MutableInteractionSource() }
            fun ink(): Color { val k = if (at < 0) 0f else (min(r.value, i + 1f) - max(l.value, i.toFloat())).coerceIn(0f, 1f); return mix(c.text, c.onAccent, k) }
            Column(Modifier.weight(1f).fillMaxHeight().press(src, 0.95f).selectable(i == at, src, null, role = Role.RadioButton) { pick(o) }.padding(horizontal = 4.dp, vertical = 5.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                if (icon != null) Live(icon(o), 20.dp, ::ink)
                BasicText(label(o), style = Body.copy(fontSize = size, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, color = ::ink)
            }
        }
    }
}

/** Escolha única. Cabe lado a lado, vira segmento; não cabe, vira lista. Assim nenhum texto é cortado, em qualquer tela ou tamanho de letra. */
@Composable
fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit, modifier: Modifier = Modifier, icon: ((T) -> Ico)? = null) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val m = rememberTextMeasurer(); val d = LocalDensity.current; val names = options.map(label)
    val need = remember(names, d) { names.maxOfOrNull { m.measure(it, Body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), softWrap = false).size.width } ?: 0 }
    val room = with(d) { (maxWidth - 8.dp).toPx() / options.size.coerceAtLeast(1) - 10.dp.toPx() }
    val size = listOf(14f, 13f, 12.5f).firstOrNull { need * it / 14f <= room }
    if (options.size in 2..5 && size != null) Segment(options, selected, label, onPick, icon = icon, size = size.sp)
    else Picker(options, selected, label, onPick, mark = icon?.let { f -> { o, t -> Icon(f(o), 20.dp, t) } })
}

// ---------------------------------------------------------------- Uma entre muitas: lista que abre no lugar

/** Abre embaixo do próprio campo, empurrando o resto: nada fica coberto e não depende de outra janela. O realce desliza até a linha escolhida. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <T> Picker(options: List<T>, selected: T?, label: (T) -> String, onPick: (T) -> Unit, modifier: Modifier = Modifier, hint: String = "Escolher", mark: (@Composable (T, Color) -> Unit)? = null) {
    val c = LocalColors.current; val scope = rememberCoroutineScope(); var open by remember { mutableStateOf(false) }; var lit by remember { mutableIntStateOf(-1) }
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(200, easing = EaseOut), label = "seta"); val view = remember { BringIntoViewRequester() }; val src = remember { MutableInteractionSource() }
    val at = options.indexOf(selected); val y by animateFloatAsState((if (lit >= 0) lit else at).coerceAtLeast(0).toFloat(), tween(220, easing = EaseOut), label = "realce")
    LaunchedEffect(open) { if (open) { lit = -1; delay(200); view.bringIntoView() } }
    Column(modifier.fillMaxWidth().bringIntoViewRequester(view).clip(Corner).background(c.well).border(1.dp, if (open) c.accent.copy(alpha = 0.6f) else c.line, Corner)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(src, LocalIndication.current, role = Role.DropdownList, onClickLabel = if (open) "Fechar a lista" else "Abrir a lista") { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected != null && mark != null) { mark(selected, c.accentText); Spacer(Modifier.width(12.dp)) }
            Text(selected?.let(label) ?: hint, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (selected == null) c.dim else c.text)
            Icon(Ico.DOWN, 20.dp, c.dim, modifier = Modifier.rotate(turn))
        }
        AnimatedVisibility(open, enter = expandVertically(tween(200, easing = EaseOut)) + fadeIn(tween(180)), exit = shrinkVertically(tween(140, easing = EaseOut)) + fadeOut(tween(110))) {
            val row = 46.dp
            Box(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp)) {
                if (at >= 0 || lit >= 0) Box(Modifier.offset { IntOffset(0, (y * row.toPx()).roundToInt()) }.fillMaxWidth().height(row).clip(RoundedCornerShape(10.dp)).background(c.accent.copy(alpha = if (c.dark) 0.24f else 0.16f)))
                Column(Modifier.selectableGroup()) {
                    options.forEachIndexed { i, o ->
                        Row(Modifier.fillMaxWidth().height(row).clip(RoundedCornerShape(10.dp)).selectable(i == at, role = Role.RadioButton) { if (lit < 0) { lit = i; onPick(o); scope.launch { delay(190); open = false } } }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val on = i == (if (lit >= 0) lit else at)
                            if (mark != null) { mark(o, if (on) c.accentText else c.dim); Spacer(Modifier.width(12.dp)) }
                            Text(label(o), Modifier.weight(1f), fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (on) Icon(Ico.CHECK, 18.dp, c.accentText)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Quantidade: barra com a bolinha

/** A mesma bolinha do interruptor, numa barra inteira com paradas. */
@Composable
fun <T> Steps(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit, name: String, modifier: Modifier = Modifier) {
    val c = LocalColors.current; val scope = rememberCoroutineScope(); val buzz = LocalHapticFeedback.current; val n = options.size; val last = n - 1
    val at by rememberUpdatedState(options.indexOf(selected).coerceAtLeast(0)); val pick by rememberUpdatedState(onPick); val opts by rememberUpdatedState(options)
    val pos = remember { Animatable(at.toFloat()) }; var drag by remember { mutableStateOf(false) }; var near by remember { mutableIntStateOf(at) }; var w by remember { mutableIntStateOf(1) }; val d = LocalDensity.current
    val edge = with(d) { 22.dp.toPx() }; fun where(x: Float) = ((x - edge) / ((w - 2 * edge) / last)).coerceIn(0f, last.toFloat())
    LaunchedEffect(at) { near = at; if (!drag) pos.animateTo(at.toFloat(), spring(0.75f, 420f)) }
    fun go(i: Int) { near = i; scope.launch { pos.animateTo(i.toFloat(), spring(0.75f, 420f)) }; if (i != at) pick(opts[i]) }
    Column(modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = name; stateDescription = label(options[at]); progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..last.toFloat(), (n - 2).coerceAtLeast(0))
        setProgress { v -> go(v.roundToInt().coerceIn(0, last)); true }
    }) {
        Canvas(Modifier.fillMaxWidth().height(44.dp).onSizeChanged { w = it.width }.pointerInput(n) { detectTapGestures { go(where(it.x).roundToInt()) } }
            .draggable(rememberDraggableState { x -> val to = where(edge + pos.value * ((w - 2 * edge) / last) + x); scope.launch { pos.snapTo(to) }; val i = to.roundToInt(); if (i != near) { near = i; buzz.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }, Orientation.Horizontal,
                onDragStarted = { o -> drag = true; pos.animateTo(where(o.x), tween(90, easing = EaseOut)) }, onDragStopped = { drag = false; go(pos.value.roundToInt().coerceIn(0, last)) })) {
            val rad = size.height / 2; val step = (size.width - 2 * edge) / last; val x = edge + pos.value * step
            drawRoundRect(c.well, cornerRadius = CornerRadius(rad)); drawRoundRect(c.line, Offset(0.5.dp.toPx(), 0.5.dp.toPx()), Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()), CornerRadius(rad), Stroke(1.dp.toPx()))
            drawRoundRect(c.accent, Offset.Zero, Size(x + rad, size.height), CornerRadius(rad))
            for (i in 0..last) { val p = edge + i * step; if (abs(p - x) > rad) drawCircle(if (p < x) c.onAccent.copy(alpha = 0.55f) else c.dim.copy(alpha = 0.6f), 3.dp.toPx(), Offset(p, rad)) }
            // Estica um pouco quando corre, como a do interruptor.
            val long = min(abs(pos.velocity) * 1.1f.dp.toPx(), 12.dp.toPx()); val b = rad - 5.dp.toPx(); val left = (x - b - long / 2).coerceIn(5.dp.toPx(), size.width - 5.dp.toPx() - 2 * b - long)
            drawRoundRect(c.ball, Offset(left, rad - b), Size(2 * b + long, 2 * b), CornerRadius(b))
        }
        Layout({ options.forEachIndexed { i, o -> Text(label(o), color = if (i == near) c.text else c.dim, fontWeight = if (i == near) FontWeight.Bold else FontWeight.Normal, fontSize = 13.sp, maxLines = 1) } }, Modifier.fillMaxWidth().padding(top = 6.dp)) { ms, k ->
            val ps = ms.map { it.measure(Constraints()) }
            layout(k.maxWidth, ps.maxOf { it.height }) { ps.forEachIndexed { i, p -> p.place((edge + i * (k.maxWidth - 2 * edge) / last - p.width / 2f).roundToInt().coerceIn(0, max(0, k.maxWidth - p.width)), 0) } }
        }
    }
}

/** Interruptor: a bolinha estica no caminho. Quem recebe o toque é a linha inteira. */
@Composable
internal fun Knob(on: Boolean) {
    val c = LocalColors.current; val k = remember { Animatable(if (on) 1f else 0f) }; LaunchedEffect(on) { k.animateTo(if (on) 1f else 0f, spring(0.8f, 520f)) }
    Canvas(Modifier.size(54.dp, 32.dp)) {
        val t = k.value.coerceIn(0f, 1f); val off = if (c.dark) Color(0xFF3B4147) else Color(0xFFB3B9BF); val h = size.height; val b = h - 8.dp.toPx(); val w = b + 9.dp.toPx() * (1 - abs(2 * t - 1))
        drawRoundRect(mix(off, c.accent, t), cornerRadius = CornerRadius(h / 2)); val x = 4.dp.toPx() + (size.width - 8.dp.toPx() - w) * k.value.coerceIn(-0.04f, 1.04f)
        drawRoundRect(mix(if (c.dark) Color(0xFFC9CFD4) else Color.White, c.ball, t), Offset(x, 4.dp.toPx()), Size(w, b), CornerRadius(b / 2))
    }
}

// ---------------------------------------------------------------- Ajuste contínuo: barra de ondas

/** Barrinhas que levantam atrás do dedo conforme a velocidade. onDone avisa quando a pessoa solta. */
@Composable
fun Wave(value: Float, onChange: (Float) -> Unit, name: String, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f, enabled: Boolean = true, onDone: () -> Unit = {}) {
    val c = LocalColors.current; val span = (range.endInclusive - range.start).coerceAtLeast(1e-6f); val want by rememberUpdatedState(((value - range.start) / span).coerceIn(0f, 1f)); val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone); val lim by rememberUpdatedState(range)
    var head by remember { mutableFloatStateOf(want) }; var speed by remember { mutableFloatStateOf(0f) }; var w by remember { mutableIntStateOf(1) }
    val ctx = LocalContext.current; val calm = remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    // Mola sem balanço atrás do valor; a velocidade dela, suavizada, é que levanta a onda.
    LaunchedEffect(Unit) { snapshotFlow { want }.collectLatest { to ->
        if (calm) { head = to; return@collectLatest }
        var v = speed; var t = 0L
        while (abs(to - head) > 0.0006f || abs(speed) > 0.01f) withFrameNanos { now ->
            val dt = if (t == 0L) 0.016f else ((now - t) / 1e9f).coerceIn(0.001f, 0.034f); t = now
            repeat(4) { val h = dt / 4; v += (950f * (to - head) - 61.6f * v) * h; head += v * h }; speed += (v - speed) * (1 - exp(-20f * dt))
        }
        head = to; speed = 0f
    } }
    fun set(x: Float) = change(lim.start + (x / w).coerceIn(0f, 1f) * (lim.endInclusive - lim.start))
    var px by remember { mutableFloatStateOf(0f) }
    val touch = if (!enabled) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { set(it.x); done() } }
        .draggable(rememberDraggableState { px += it; set(px) }, Orientation.Horizontal, onDragStarted = { px = it.x; set(px) }, onDragStopped = { done() })
    Canvas(modifier.fillMaxWidth().height(48.dp).onSizeChanged { w = it.width.coerceAtLeast(1) }.semantics {
        contentDescription = name; progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range), range); if (!enabled) disabled() else setProgress { v -> change(v.coerceIn(range)); done(); true }
    }.then(touch).graphicsLayer { alpha = if (enabled) 1f else 0.4f }) {
        val n = (size.width / 9.dp.toPx()).toInt().coerceIn(12, 64); val cell = size.width / n; val bar = min(cell * 0.55f, 5.dp.toPx()); val low = 14.dp.toPx(); val high = size.height
        val s = min(abs(speed) * 100f / 320f, 1f); val amp = s * s * (3 - 2 * s); val reach = 1.5f + 4.5f * amp; val at = head * (n - 1)
        for (i in 0 until n) {
            val d = i - at; val behind = d * speed < 0; val r = reach * if (behind) 1.6f else 0.7f
            val lift = if (amp < 0.002f || abs(d) >= r) 0f else amp * cos(PI.toFloat() * d / (2 * r)).pow(2); val on = i <= at + 0.5f
            val near = (1 - abs(d)).coerceIn(0f, 1f); val h = low + (high - low) * max(lift, near * 0.42f)
            drawRoundRect(if (on) c.accent else if (c.dark) Color(0xFF3B4147) else Color(0xFFB9BFC5), Offset(i * cell + (cell - bar) / 2, (size.height - h) / 2), Size(bar, h), CornerRadius(bar / 2))
        }
    }
}

/** O arco-íris com a bolinha da própria cor. */
@Composable
fun HueBar(hue: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    var w by remember { mutableIntStateOf(1) }; var px by remember { mutableFloatStateOf(0f) }; val rad = with(LocalDensity.current) { 16.dp.toPx() }; val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone); val c = LocalColors.current
    fun set(x: Float) = change(((x - rad) / (w - 2 * rad)).coerceIn(0f, 1f) * 360f)
    Canvas(Modifier.fillMaxWidth().height(44.dp).onSizeChanged { w = it.width }.semantics { contentDescription = "Ajuste fino da cor"; progressBarRangeInfo = ProgressBarRangeInfo(hue, 0f..360f); setProgress { v -> change(v.coerceIn(0f, 360f)); done(); true } }
        .pointerInput(Unit) { detectTapGestures { set(it.x); done() } }.draggable(rememberDraggableState { px += it; set(px) }, Orientation.Horizontal, onDragStarted = { px = it.x; set(px) }, onDragStopped = { done() })) {
        val h = 20.dp.toPx(); val x = rad + hue / 360f * (size.width - 2 * rad); val m = size.height / 2
        drawRoundRect(Brush.horizontalGradient((0..6).map { Color.hsv(it * 59.9f, 0.85f, 1f) }, rad, size.width - rad), Offset(0f, m - h / 2), Size(size.width, h), CornerRadius(h / 2))
        drawCircle(Color.Black.copy(alpha = 0.25f), rad + 1.dp.toPx(), Offset(x, m)); drawCircle(Color.White, rad, Offset(x, m)); drawCircle(Color.hsv(hue.coerceIn(0f, 359.9f), 0.85f, 1f), rad - 4.dp.toPx(), Offset(x, m))
    }
}

// ---------------------------------------------------------------- Ligar várias coisas: blocos iguais

/** Grade de blocos do mesmo tamanho. Com multi, cada um liga e desliga e mostra a marca; sem, só um fica escolhido. */
@Composable
fun <T> Tiles(options: List<T>, on: (T) -> Boolean, label: (T) -> String, onPick: (T) -> Unit, modifier: Modifier = Modifier, multi: Boolean = false, min: Dp = 82.dp, slim: Boolean = false, mark: @Composable (T, Color) -> Unit) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val c = LocalColors.current; val gap = 8.dp; val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val fit = ((maxWidth + gap) / (min * scale + gap)).toInt().coerceIn(1, options.size.coerceAtLeast(1))
    // Sem sobra de um bloco sozinho na última linha.
    val cols = if (fit < options.size && options.size % fit == 1 && fit > 2) (fit - 1).takeIf { options.size % it != 1 } ?: fit else fit
    Column(if (multi) Modifier else Modifier.selectableGroup(), Arrangement.spacedBy(gap)) { options.chunked(cols).forEach { line -> Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
        line.forEach { o ->
            val x = on(o); val src = remember { MutableInteractionSource() }; val k by animateFloatAsState(if (x) 1f else 0f, tween(180), label = "bloco"); val ink = if (x) c.accentText else c.dim
            val box = Modifier.weight(1f).fillMaxHeight().press(src, 0.95f).clip(RoundedCornerShape(12.dp)).background(mix(c.card, c.accent, (if (c.dark) 0.22f else 0.13f) * k)).border(1.5.dp, if (k > 0.01f) c.accent.copy(alpha = k) else c.line, RoundedCornerShape(12.dp))
                .selectable(x, src, LocalIndication.current, role = if (multi) Role.Checkbox else Role.RadioButton) { onPick(o) }
            val text: @Composable () -> Unit = { Text(label(o), color = c.text, fontWeight = if (x) FontWeight.SemiBold else FontWeight.Normal, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
            if (slim) Row(box.heightIn(min = 40.dp).padding(horizontal = 6.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { mark(o, ink); text() }
            else Box(box.heightIn(min = 64.dp)) {
                Column(Modifier.fillMaxWidth().align(Alignment.Center).padding(horizontal = 4.dp, vertical = 9.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) { mark(o, ink); text() }
                if (multi && x) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(16.dp).clip(CircleShape).background(c.accent), Alignment.Center) { Icon(Ico.CHECK, 11.dp, c.onAccent) }
            }
        }
        repeat(cols - line.size) { Spacer(Modifier.weight(1f)) }
    } } }
}

// ---------------------------------------------------------------- Ações

class Tool(val icon: Ico, val label: String, val danger: Boolean = false, val onClick: () -> Unit)

/** Ações do mesmo peso, lado a lado e do mesmo tamanho. A que apaga vai por último, em vermelho. */
@Composable
fun Tools(vararg list: Tool?, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
    val c = LocalColors.current
    list.filterNotNull().forEach { t ->
        val src = remember { MutableInteractionSource() }; val ink = if (t.danger) c.warn else c.text
        Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 66.dp).press(src).clip(Corner).background(if (t.danger) mix(c.card, c.warn, 0.12f) else c.raised).clickable(src, LocalIndication.current, role = Role.Button, onClick = t.onClick).padding(horizontal = 6.dp, vertical = 10.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Icon(t.icon, 21.dp, if (t.danger) c.warn else c.accentText); Text(t.label, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2, textAlign = TextAlign.Center)
        }
    }
}

/** Linha de uma lista de ações: o que é, para que serve e a seta. */
@Composable
fun Item(icon: Ico, title: String, sub: String? = null, modifier: Modifier = Modifier, onClick: (() -> Unit)?, end: (@Composable () -> Unit)? = null) {
    val c = LocalColors.current
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).heightIn(min = 58.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(c.raised), Alignment.Center) { Icon(icon, 20.dp, c.accentText) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(title, fontWeight = FontWeight.SemiBold); if (sub != null) Dim(sub) }
        if (end != null) end() else if (onClick != null) Icon(Ico.NEXT, 20.dp, c.dim)
    }
}

/** Separa linhas de uma lista, alinhada ao texto. */
@Composable
fun Line(start: Dp = 52.dp) = Box(Modifier.fillMaxWidth().padding(start = start).height(1.dp).background(LocalColors.current.line))

/**
 * Para o que não dá para desfazer sem querer: só vale segurando até encher. Soltou antes, esvazia.
 * O texto já diz "Segure para", então ninguém precisa adivinhar.
 */
@Composable
fun HoldButton(text: String, onHold: () -> Unit, modifier: Modifier = Modifier, icon: Ico? = null, enabled: Boolean = true, holdMs: Int = 1300) {
    val c = LocalColors.current; val scope = rememberCoroutineScope(); val buzz = LocalHapticFeedback.current; val fire by rememberUpdatedState(onHold)
    val p = remember { Animatable(0f) }; var down by remember { mutableStateOf(false) }; var job by remember { mutableStateOf<Job?>(null) }; val k by animateFloatAsState(if (down) 0.97f else 1f, tween(160, easing = EaseOut), label = "aperto")
    fun press() { if (down) return; down = true; job?.cancel(); job = scope.launch { p.animateTo(1f, tween(((1 - p.value) * holdMs).toInt().coerceAtLeast(1), easing = LinearEasing)); buzz.performHapticFeedback(HapticFeedbackType.LongPress); down = false; fire(); delay(500); p.animateTo(0f, tween(200, easing = EaseOut)) } }
    fun release() { if (!down) return; down = false; job?.cancel(); job = scope.launch { p.animateTo(0f, tween(220, easing = EaseOut)) } }
    /** Borda líquida que avança da esquerda para a direita. */
    fun DrawScope.fill() = Path().apply {
        val a = 5.dp.toPx() * (1 - abs(2 * p.value - 1)).coerceIn(0f, 1f).let { min(1f, it * 4) }; val x = p.value * size.width; val ph = p.value * 11f; moveTo(0f, 0f)
        for (i in 0..12) { val y = size.height * i / 12; lineTo(x + a * sin(ph + i * 0.52f), y) }; lineTo(0f, size.height); close()
    }
    @Composable fun face(ink: Color, m: Modifier) = Row(m.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.Center, Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, 20.dp, ink); Spacer(Modifier.width(9.dp)) }; Text(text, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Box(modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 50.dp).graphicsLayer { scaleX = k; scaleY = k }.clip(Corner).background(mix(c.card, c.warn, 0.12f)).border(1.dp, c.warn.copy(alpha = 0.35f), Corner)
        .clearAndSetSemantics { contentDescription = text; this.text = androidx.compose.ui.text.AnnotatedString(text); role = Role.Button; if (!enabled) disabled() else onLongClick(text) { fire(); true } }
        .then(if (!enabled) Modifier else Modifier.onKeyEvent { e -> if (e.key == Key.Enter || e.key == Key.DirectionCenter || e.key == Key.NumPadEnter) { if (e.type == KeyEventType.KeyDown) press() else release(); true } else false }.focusable().pointerInput(Unit) { detectTapGestures(onPress = { press(); tryAwaitRelease(); release() }) })) {
        face(if (enabled) c.warn else c.dim, Modifier.fillMaxSize())
        if (enabled) face(Color.White, Modifier.fillMaxSize().drawWithContent { if (p.value > 0f) clipPath(fill()) { drawRect(Color(0xFFD3121B)); this@drawWithContent.drawContent() } })
    }
}
