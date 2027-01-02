package app.grid.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.grid.core.model.CardBack
import kotlinx.coroutines.launch

/** Editar meu card: a prévia é o próprio card, sempre à vista, e cada toque já vale. */
@Composable
fun CardStudio(onJoin: () -> Unit, onBack: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val s by g.store.state.collectAsState(); val scene by g.account.scene.collectAsState(); val session by g.account.session.collectAsState()
    var send by remember { mutableStateOf(false) }; var drop by remember { mutableStateOf(false) }; var msg by remember { mutableStateOf<String?>(null) }; val now = CardBack.of(s.profile.back)
    val pick = rememberPhotoPick({ msg = it }, 960, 640) { g.account.setScene(it) }
    BackHandler(onBack = onBack)
    if (send) ShareCardSheet(onJoin) { send = false }
    if (drop) Confirm("Remover a foto de fundo?", "O card volta para o fundo padrão. Dá para colocar outra quando quiser.", "Remover", { drop = false }) { g.scope.launch { msg = attempt { g.account.clearScene() } } }

    @Composable fun Options(m: Modifier) = Column(m.verticalScroll(rememberScrollState()).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
        msg?.let { Text(it, color = c.warn, fontWeight = FontWeight.SemiBold) }
        CardBack.Group.entries.forEach { k ->
            val all = CardBack.entries.filter { it.group == k }; fun choose(b: CardBack) { msg = null; if (b == CardBack.PHOTO && scene == null) pick() else g.account.setBack(b) }
            Heading(k.label); if (k == CardBack.Group.LIVE) Reel(all, now, ::choose) else Grid(all, now, ::choose)
            if (k == CardBack.Group.OWN && scene != null && now == CardBack.PHOTO) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action("Trocar foto", pick, Modifier.weight(1f), Ico.IMAGE, primary = false)
                Box(Modifier.size(50.dp).clip(RoundedCornerShape(14.dp)).background(mix(c.card, c.warn, 0.12f)).clickable(role = Role.Button, onClickLabel = "Remover foto de fundo") { drop = true }, Alignment.Center) { Icon(Ico.CLOSE, 20.dp, c.warn, "Remover foto de fundo") }
            }
            if (k == CardBack.Group.OWN && session?.public == true && now == CardBack.PHOTO) Dim("Quem abre o seu card também vê esta foto.")
        }
        Dim("Padrão, Correntes, Cromado, Carbono e Esferas acompanham a cor do app, que você muda nos Ajustes. Nas listas de amigos e na busca, os animados ficam parados.")
        Action("Enviar meu card", { send = true }, Modifier.fillMaxWidth(), Ico.SHARE, primary = false)
    }
    Frame("Editar meu card", onBack) { BoxWithConstraints(Modifier.fillMaxSize()) {
        // Deitado, na multimídia e no tablet, a prévia fica ao lado.
        if (maxWidth > 700.dp) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Column(Modifier.weight(0.85f).verticalScroll(rememberScrollState())) { PlayerCard() }; Options(Modifier.weight(1f).fillMaxHeight()) }
        else Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { PlayerCard(); Options(Modifier.weight(1f).fillMaxWidth()) }
    } }
}

@Composable
private fun Grid(all: List<CardBack>, now: CardBack, onPick: (CardBack) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val cols = if (all.size <= 2) 2 else if (maxWidth > 560.dp) 4 else 3
    Column(Modifier.selectableGroup(), Arrangement.spacedBy(12.dp)) { all.chunked(cols).forEach { l -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { l.forEach { b -> Swatch(b, b == now, Modifier.weight(1f)) { onPick(b) } }; repeat(cols - l.size) { Spacer(Modifier.weight(1f)) } } } }
}

/** Carrossel dos animados: arrasta com o dedo e para alinhado. O próximo aparece pela metade, para mostrar que tem mais. */
@Composable
private fun Reel(all: List<CardBack>, now: CardBack, onPick: (CardBack) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val gap = 10.dp; val n = if (maxWidth > 560.dp) 3.4f else 2.35f; val fits = all.size <= n.toInt(); val w = if (fits) (maxWidth - gap * (all.size - 1)) / all.size else (maxWidth - gap * n.toInt()) / n
    val at = rememberLazyListState(all.indexOf(now).coerceAtLeast(0).let { if (it <= 1) 0 else it })
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), at, horizontalArrangement = Arrangement.spacedBy(gap), flingBehavior = rememberSnapFlingBehavior(at, SnapPosition.Start)) { items(all, { it.key }) { b -> Swatch(b, b == now, Modifier.width(w)) { onPick(b) } } }
}

/** Miniatura do fundo de verdade, sem o escurecido do texto. */
@Composable
private fun Swatch(b: CardBack, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val scene by g.account.scene.collectAsState(); val src = remember { MutableInteractionSource() }; val shape = RoundedCornerShape(12.dp)
    val d = rememberBackdrop(b, c.accent, scene, true); val k by animateFloatAsState(if (on) 1f else 0f, label = "fundo")
    Column(modifier.press(src, 0.95f).clip(shape).selectable(on, src, LocalIndication.current, role = Role.RadioButton, onClick = onClick), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        val pic = Modifier.fillMaxWidth().aspectRatio(1.5f).border((1 + 1.5f * k).dp, mix(c.line, c.accent, k), shape).padding((4 * k).dp).clip(RoundedCornerShape((12 - 3 * k).dp))
        @Composable fun BoxScope.Marks() {
            if (b == CardBack.PHOTO && d == null) Icon(Ico.IMAGE, 24.dp, c.accentText)
            if (on) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).clip(CircleShape).background(c.accent).border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape), Alignment.Center) { Icon(Ico.CHECK, 13.dp, c.onAccent) }
        }
        if (d != null) Scenery(d, b.group == CardBack.Group.LIVE, false, pic, Alignment.Center) { Marks() } else Box(pic.then(if (b == CardBack.LANES) Modifier.plate(c.accent, (12 - 3 * k).dp) else Modifier.background(c.raised)), Alignment.Center) { Marks() }
        Text(b.label, Modifier.padding(bottom = 4.dp), fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) c.text else c.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
