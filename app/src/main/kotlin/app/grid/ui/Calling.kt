package app.grid.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.grid.account.PublicCard
import app.grid.core.model.*
import app.grid.data.BRAND
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Card de jogador

private val Pale = Color(0xFFC3CAD0)

/** A cor que a pessoa escolheu no app dela. */
internal fun DriverProfile.hue() = Color((0xFF000000 or ((if (accent == 0L) BRAND else accent) and 0xFFFFFF)).toInt())
internal fun DriverProfile.rank() = if (level > 0) level.coerceAtMost(9999) else Level.of(totalKm, best.size, 0).number

/** Foto, nome, carro e nível de um piloto, na cor dele. */
@Composable
private fun Head(p: DriverProfile, photo: String?, own: Bitmap?, ink: CardInk, end: (@Composable () -> Unit)?) = Row(verticalAlignment = Alignment.CenterVertically) {
    val a = LocalGraph.current.account; val got by produceState<Bitmap?>(null, photo) { value = photo?.let { a.face(it) } }; val hue = p.hue(); val f = own ?: got
    Box(Modifier.size(74.dp, 66.dp).clip(Slant).background(hue), Alignment.Center) {
        if (f != null) Image(remember(f) { f.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(initials(p.name), color = if (hue.luminance() > 0.35f) Color(0xFF07090A) else Color.White, fontFamily = Display, fontWeight = FontWeight.Black, fontSize = 27.sp, maxLines = 1, style = flat())
    }
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Text(p.name.ifBlank { "Piloto" }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.username.isNotEmpty()) Text("@${p.username}", color = ink.hi, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(p.main.info.title, color = if (ink.over) ink.soft else Pale, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    CardLevel(p.rank(), ink); end?.invoke()
}

/** Foto de fundo: a daqui, no meu card, ou a da conta da outra pessoa. */
@Composable
private fun DriverProfile.sceneNow(own: Bitmap?): Bitmap? { val a = LocalGraph.current.account; val u = scene.takeIf { back == CardBack.PHOTO.key }; val got by produceState<Bitmap?>(null, u) { value = u?.let { a.face(it) } }; return own ?: got }

/** Card em faixa, para listas. */
@Composable
fun CallingCard(p: DriverProfile, photo: String?, modifier: Modifier = Modifier, own: Bitmap? = null, scene: Bitmap? = null, onClick: (() -> Unit)? = null, end: (@Composable () -> Unit)? = null) =
    CardPlate(CardBack.of(p.back), p.hue(), p.sceneNow(scene), modifier.fillMaxWidth(), 16.dp, live = false) { ink -> Box(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClickLabel = "Ver o card", onClick = onClick) else Modifier).padding(start = 12.dp, top = 11.dp, bottom = 11.dp, end = if (end == null) 16.dp else 2.dp)) { Head(p, photo, own, ink, end) } }

/** O mesmo card com as marcas, de quando se abre o de alguém. */
@Composable
fun CallingCardBig(p: DriverProfile, photo: String?, own: Bitmap? = null) =
    CardPlate(CardBack.of(p.back), p.hue(), p.sceneNow(null), Modifier.fillMaxWidth()) { ink -> Column(Modifier.fillMaxWidth().padding(18.dp), Arrangement.spacedBy(16.dp)) { Head(p, photo, own, ink, null); CardStats(p.main, ink.soft) } }

// ---------------------------------------------------------------- Procurar pilotos

@Composable
fun SearchScreen(onBack: () -> Unit, onJoin: () -> Unit) = Frame("Procurar pilotos", onBack) {
    val g = LocalGraph.current; val c = LocalColors.current; val scope = rememberCoroutineScope(); val s by g.store.state.collectAsState(); val session by g.account.session.collectAsState(); val photo by g.account.photo.collectAsState(); val scene by g.account.scene.collectAsState(); val keys = LocalSoftwareKeyboardController.current
    val me = session
    if (me == null) { Empty(Ico.USERS, "Entre para procurar", "Com a sua conta você acha outros pilotos pelo @, vê o card deles e adiciona aos amigos") { Action("Entrar ou criar conta", onJoin) }; return@Frame }
    var q by rememberSaveable { mutableStateOf("") }; var found by remember { mutableStateOf<List<PublicCard>?>(null) }; var msg by remember { mutableStateOf<String?>(null) }; var turn by remember { mutableIntStateOf(0) }; var open by remember { mutableStateOf<PublicCard?>(null) }; var busy by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }; LaunchedEffect(Unit) { if (q.isEmpty()) runCatching { focus.requestFocus() } }
    LaunchedEffect(q, turn) { msg = null; if (q.length < 2) found = null else { delay(300); msg = attempt { found = g.account.search(q) }; if (msg != null) found = null } }
    open?.let { k -> FriendLinkSheet(k.profile.username, k) { open = null } }
    OutlinedTextField(q, { found = null; q = it.lowercase().filter { x -> x in 'a'..'z' || x in '0'..'9' || x == '.' || x == '_' }.take(20) }, Modifier.typing().fillMaxWidth().padding(bottom = 12.dp).focusRequester(focus), placeholder = { Text("nome de usuário", color = c.dim) },
        prefix = { Text("@", color = c.accentText, fontWeight = FontWeight.Bold) }, leadingIcon = { Icon(Ico.SEARCH, 20.dp, c.dim) }, trailingIcon = if (q.isNotEmpty()) ({ Tap(Ico.CLOSE, "Limpar", { q = ""; found = null }, size = 18.dp, tint = c.dim) }) else null, singleLine = true, shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keys?.hide() }))
    Scroll {
        val l = found
        when {
            q.length < 2 -> {
                Heading("Seu card"); CallingCard(s.profile.copy(level = g.account.level(s), accent = s.accent), null, own = photo, scene = scene)
                if (me.listed) Dim("Você aparece na busca. Para sair dela, desligue em Editar perfil.", size = 14)
                else Panel {
                    Text("Você não aparece na busca", fontWeight = FontWeight.Bold, fontSize = 16.sp); Dim(if (me.username == null) "Escolha um nome de usuário em Editar perfil para os amigos acharem você." else "Quem procurar por @${me.username} não vai te achar. Ao ligar, qualquer pessoa com conta no PITDASH pode ver seu nome, foto, nível, carros próprios e marcas.", Modifier.padding(vertical = 6.dp), size = 14)
                    if (me.username != null) Action(if (busy) "Ligando" else "Aparecer na busca", { scope.launch { busy = true; msg = attempt { g.account.setListed(true) }; busy = false } }, Modifier.fillMaxWidth(), icon = Ico.SEARCH, enabled = !busy); msg?.let { Text(it, Modifier.padding(top = 8.dp), color = c.warn) }
                }
            }
            msg != null -> { Text(msg!!, color = c.warn, fontWeight = FontWeight.SemiBold); Action("Tentar de novo", { turn++ }, icon = Ico.REFRESH, primary = false) }
            l == null -> Dim("Procurando", size = 15)
            l.isEmpty() -> Empty(Ico.SEARCH, "Ninguém encontrado", "Nenhum @ que começa com $q aparece na busca. Se for um amigo, peça para ele ligar Aparecer na busca ou mandar o link do card.")
            else -> l.forEach { k -> key(k.profile.id) {
                val mine = k.profile.id == me.id; val have = s.friends.any { it.profile.id == k.profile.id }
                CallingCard(k.profile, k.photo, onClick = { keys?.hide(); open = k }) { if (mine) Text("Você", Modifier.padding(horizontal = 12.dp), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) else if (have) Box(Modifier.size(48.dp), Alignment.Center) { Icon(Ico.CHECK, 22.dp, Color.White, "Já é seu amigo") } else Tap(Ico.PLUS, "Adicionar ${k.profile.name} aos amigos", { g.account.befriend(k) }, tint = Color.White) }
            } }
        }
    }
}

/** Alguém abriu um link de card ou tocou num resultado: mostra quem é e só entra na lista se a pessoa quiser. */
@Composable
fun FriendLinkSheet(username: String, seed: PublicCard? = null, onClose: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val session by g.account.session.collectAsState(); val s by g.store.state.collectAsState()
    var card by remember { mutableStateOf(seed) }; var msg by remember { mutableStateOf<String?>(null) }; var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(username, turn) { if (card == null) { msg = null; msg = attempt { card = g.account.find(username) } } }
    Sheet(card?.profile?.name ?: "@$username", onClose) {
        val k = card
        if (k == null) { Dim(msg ?: "Abrindo o card", size = 15); if (msg != null) Action("Tentar de novo", { turn++ }, icon = Ico.REFRESH, primary = false) }
        else {
            CallingCardBig(k.profile, k.photo); if (k.profile.garage.size > 1) k.profile.garage.forEach { x -> Dim("${Garage.tag(k.profile.garage, x)} · ${x.info.title} · ${x.info.powerCv} cv", size = 14) }
            if (k.profile.id == session?.id) Dim("Este é o seu card, do jeito que os outros veem.", size = 15)
            else {
                val have = s.friends.any { it.profile.id == k.profile.id }
                if (have) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Ico.CHECK, 20.dp, c.accentText); Text("Está nos seus amigos", Modifier.padding(start = 8.dp), fontWeight = FontWeight.SemiBold) } else Action("Adicionar aos amigos", { g.account.befriend(k) }, Modifier.fillMaxWidth(), Ico.PLUS)
                Heading("Você e ${k.profile.name}"); Versus(s.profile.main, k.profile.main)
            }
        }
    }
}
