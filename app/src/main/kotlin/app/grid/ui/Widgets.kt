package app.grid.ui

import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.grid.core.model.ThemeMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

@Composable
fun Tap(i: Ico, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = LocalColors.current.text, size: Dp = 22.dp, box: Dp = 48.dp, fill: Boolean = false) =
    Box(modifier.size(box).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), Alignment.Center) { Icon(i, size, tint, label, fill = fill) }

/** primary enche com a cor do app; só uma por grupo. danger sem primary fica em vermelho suave, para apagar e remover. */
@Composable
fun Action(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Ico? = null, primary: Boolean = true, danger: Boolean = false, enabled: Boolean = true) {
    val c = LocalColors.current; val src = remember { MutableInteractionSource() }
    val bg = when { danger && primary -> c.warn; danger -> mix(c.card, c.warn, 0.12f); primary -> c.accent; else -> c.raised }; val fg = when { danger && primary -> Color.White; danger -> c.warn; primary -> c.onAccent; else -> c.text }
    Row(modifier.heightIn(min = 50.dp).press(src).clip(RoundedCornerShape(14.dp)).background(if (enabled) bg else c.raised).clickable(src, LocalIndication.current, enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        Arrangement.Center, Alignment.CenterVertically) {
        val k = if (enabled) fg else c.dim
        if (icon != null) { Icon(icon, 20.dp, k); Spacer(Modifier.width(9.dp)) }
        Text(text, color = k, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, pad: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(LocalColors.current.card).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(pad), content = content)

@Composable fun Heading(t: String, modifier: Modifier = Modifier) = Text(t, modifier.padding(top = 6.dp), fontWeight = FontWeight.Bold, fontSize = 17.sp)
@Composable fun Dim(t: String, modifier: Modifier = Modifier, size: Int = 13) = Text(t, modifier, color = LocalColors.current.dim, fontSize = size.sp, lineHeight = (size * 1.35f).sp)

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, unit: String = "", color: Color = LocalColors.current.text) = Column(modifier) {
    Dim(label)
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = color, maxLines = 1)
        if (unit.isNotEmpty()) Text(" $unit", color = LocalColors.current.dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 2.dp))
    }
}

@Composable
fun Toggle(title: String, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 52.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 14.dp)) { Text(title, fontWeight = FontWeight.SemiBold); if (sub != null) Dim(sub) }
    Knob(on)
}

/** Linha de ajuste com um botão pequeno no fim. */
@Composable
fun Setting(title: String, sub: String?, action: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 14.dp)) { Text(title, fontWeight = FontWeight.SemiBold); if (sub != null) Dim(sub) }
    Action(action, onClick, Modifier.widthIn(min = 92.dp), primary = false)
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, number: Boolean = false, error: Boolean = false) = OutlinedTextField(
    value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, isError = error, shape = RoundedCornerShape(12.dp),
    keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
)

/** Janela central no carro (tela larga e baixa), quase tela cheia no celular em pé. */
@Composable
fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val c = LocalColors.current
    // A janela ocupa a tela toda e acompanha o teclado por conta própria. O tema padrão de alguns aparelhos pinta uma faixa clara atrás da barra de status.
    val win = (LocalView.current.parent as? DialogWindowProvider)?.window
    LaunchedEffect(win) { win?.let(::fullScreen) }
    CompositionLocalProvider(LocalContentColor provides c.text, LocalTextStyle provides Body) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } }.windowInsetsPadding(WindowInsets.safeDrawing), Alignment.Center) {
        Column(Modifier.padding(16.dp).widthIn(max = 620.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.card).border(1.dp, c.line, RoundedCornerShape(20.dp)).pointerInput(Unit) { detectTapGestures { } }) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Tap(Ico.CLOSE, "Fechar", onClose)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), Arrangement.spacedBy(12.dp), content = content)
        }
        }
    }
}

/** Mesma tela cheia do painel para as janelas por cima dele: sem barra de status, sem fundo próprio. */
@Suppress("DEPRECATION")
fun fullScreen(w: Window) {
    w.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
    w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    if (Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
    w.statusBarColor = android.graphics.Color.TRANSPARENT; w.navigationBarColor = android.graphics.Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= 29) { w.isStatusBarContrastEnforced = false; w.isNavigationBarContrastEnforced = false }
    WindowCompat.getInsetsController(w, w.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) }
}

/** hold: para o que não tem volta, confirma segurando. danger = false para trocas que não apagam nada. */
@Composable
fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, danger: Boolean = true, hold: Boolean = false, onYes: () -> Unit) = Sheet(title, onDismiss) {
    Dim(text, size = 15)
    if (hold) { HoldButton(action, { onYes(); onDismiss() }, icon = Ico.TRASH); Action("Cancelar", onDismiss, Modifier.fillMaxWidth(), primary = false) }
    else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Action("Cancelar", onDismiss, Modifier.weight(1f), primary = false); Action(action, { onYes(); onDismiss() }, Modifier.weight(1f), danger = danger) }
}

@Composable
fun Prompt(title: String, label: String, initial: String, action: String, onDismiss: () -> Unit, blank: Boolean = false, onOk: (String) -> Unit) {
    // Abre com o texto selecionado: digitar já substitui o nome antigo.
    var t by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    fun done() { if (blank || t.text.isNotBlank()) { onOk(t.text.trim()); onDismiss() } }
    Sheet(title, onDismiss) {
        OutlinedTextField(t, { if (it.text.length <= 60) t = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }))
        Action(action, ::done, Modifier.fillMaxWidth(), enabled = blank || t.text.isNotBlank())
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

@Composable
fun ColorPicker(selected: Long, onPick: (Long) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val c = LocalColors.current
    // Linhas completas de ponta a ponta, sem sobra à direita.
    BoxWithConstraints(Modifier.fillMaxWidth()) { val cols = if (maxWidth >= 620.dp) 12 else 6; val dot = if (maxWidth < 290.dp) 36.dp else 44.dp
        Column(Modifier.widthIn(max = 720.dp), Arrangement.spacedBy(12.dp)) { Swatches.chunked(cols).forEach { l -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { l.forEach { s ->
            val on = s == selected; val k by androidx.compose.animation.core.animateDpAsState(if (on) 4.dp else 0.dp, label = "cor")
            Box(Modifier.size(dot).border(2.dp, if (on) c.text else Color.Transparent, CircleShape).padding(k).clip(CircleShape).background(Color(s.toInt())).border(1.dp, c.line, CircleShape)
                .selectable(on, role = Role.RadioButton) { onPick(s) }.semantics { contentDescription = if (on) "Cor atual" else "Escolher cor" }, Alignment.Center) {
                if (on) Icon(Ico.CHECK, 18.dp, if (gridColors(Color(s.toInt()), true).onAccent == Color.White) Color.White else Color.Black)
            }
        } } } }
    }
    val hsv = remember(selected) { FloatArray(3).also { android.graphics.Color.colorToHSV(selected.toInt(), it) } }
    var hue by remember(selected) { mutableFloatStateOf(hsv[0]) }
    Dim("Ajuste fino da cor")
    HueBar(hue, { hue = it }) { onPick(android.graphics.Color.HSVToColor(floatArrayOf(hue, hsv[1].coerceAtLeast(0.6f), hsv[2].coerceAtLeast(0.7f))).toLong() and 0xFFFFFFFFL) }
}

/** Tema, com o que cada um faz logo embaixo. */
@Composable
fun ThemePick(theme: ThemeMode, onPick: (ThemeMode) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Choice(ThemeMode.entries, theme, { it.label }, onPick, icon = { when (it) { ThemeMode.DARK -> Ico.MOON; ThemeMode.LIGHT -> Ico.SUN; ThemeMode.HEADLIGHT -> Ico.CAR; ThemeMode.SUN -> Ico.SUNSET } })
    Dim(when (theme) {
        ThemeMode.HEADLIGHT -> "No Android Auto, escurece quando você acende o farol. No celular e na multimídia, segue o modo escuro do sistema."
        ThemeMode.SUN -> "Escurece no pôr do sol do lugar onde você está, pelo GPS."; ThemeMode.DARK -> "Fica sempre escuro."; ThemeMode.LIGHT -> "Fica sempre claro."
    })
}

/** Número com menos e mais, num bloco só. */
@Composable
fun Stepper(label: String, value: Int, range: IntRange, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    val c = LocalColors.current
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        Dim(label)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.well).border(1.dp, c.line, RoundedCornerShape(14.dp)), verticalAlignment = Alignment.CenterVertically) {
            Tap(Ico.MINUS, "Diminuir $label", { onChange((value - 1).coerceIn(range)) }, tint = if (value > range.first) c.text else c.dim.copy(alpha = 0.5f))
            Text("$value", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Tap(Ico.PLUS, "Aumentar $label", { onChange((value + 1).coerceIn(range)) }, tint = if (value < range.last) c.text else c.dim.copy(alpha = 0.5f))
        }
    }
}

@Composable
fun Empty(icon: Ico, title: String, text: String, action: (@Composable () -> Unit)? = null) = Column(Modifier.fillMaxWidth().padding(28.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
    Icon(icon, 40.dp, LocalColors.current.dim); Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
    Text(text, color = LocalColors.current.dim, textAlign = androidx.compose.ui.text.style.TextAlign.Center); action?.invoke()
}
