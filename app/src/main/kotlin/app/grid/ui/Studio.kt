package app.grid.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
            Heading(k.label); Grid(CardBack.entries.filter { it.group == k }, now) { b -> msg = null; if (b == CardBack.PHOTO && scene == null) pick() else g.account.setBack(b) }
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

/** Miniatura do fundo de verdade, sem o escurecido do texto. */
@Composable
private fun Swatch(b: CardBack, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val scene by g.account.scene.collectAsState(); val src = remember { MutableInteractionSource() }; val shape = RoundedCornerShape(12.dp)
    val d = rememberBackdrop(b, c.accent, scene, true); val k by animateFloatAsState(if (on) 1f else 0f, label = "fundo")
    Column(modifier.press(src, 0.95f).clip(shape).selectable(on, src, LocalIndication.current, role = Role.RadioButton, onClick = onClick), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.5f).border((1 + 1.5f * k).dp, mix(c.line, c.accent, k), shape).padding((4 * k).dp).clip(RoundedCornerShape((12 - 3 * k).dp))
            .then(if (d != null) Modifier.backdrop(d, b.group == CardBack.Group.LIVE, false) else if (b == CardBack.LANES) Modifier.plate(c.accent, (12 - 3 * k).dp) else Modifier.background(c.raised)), Alignment.Center) {
            if (b == CardBack.PHOTO && d == null) Icon(Ico.IMAGE, 24.dp, c.accentText)
            if (on) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).clip(CircleShape).background(c.accent).border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape), Alignment.Center) { Icon(Ico.CHECK, 13.dp, c.onAccent) }
        }
        Text(b.label, Modifier.padding(bottom = 4.dp), fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) c.text else c.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
