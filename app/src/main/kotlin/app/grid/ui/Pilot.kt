package app.grid.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.grid.account.AccountError
import app.grid.account.PublicCard
import app.grid.core.model.*
import app.grid.core.telemetry.AccelTimer
import app.grid.data.newId
import app.grid.share.MediaBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/** Roda algo da conta e devolve a mensagem de erro para mostrar, ou null quando deu certo. */
internal suspend fun attempt(f: suspend () -> Unit): String? = try { f(); null } catch (e: CancellationException) { throw e } catch (e: AccountError) { e.message } catch (e: Exception) { android.util.Log.w("PITDASH", "conta", e); "Algo deu errado. Tente de novo" }

private enum class Pane { PROFILE, ADD, OTHER, SHARE }

@Composable
fun PilotScreen(onBack: () -> Unit, onJoin: () -> Unit = {}) {
    val g = LocalGraph.current; val c = LocalColors.current; val s by g.store.state.collectAsState(); val p = s.profile; val cars = p.garage
    val session by g.account.session.collectAsState(); val opt by g.account.options.collectAsState()
    var pane by remember { mutableStateOf<Pane?>(null) }; var edit by remember { mutableStateOf<String?>(null) }; var note by remember { mutableStateOf<String?>(null) }; var versus by remember { mutableStateOf<Friend?>(null) }
    var shown by remember(s.driving) { mutableStateOf(s.car.id) }; val car = cars.firstOrNull { it.id == shown } ?: s.car
    LaunchedEffect(Unit) { if (opt == null) attempt { g.account.loadOptions() } }
    when (pane) { Pane.PROFILE -> ProfileSheet { pane = null }; Pane.ADD -> CarSheet(null) { pane = null }; Pane.OTHER -> OtherCarSheet { pane = null }; Pane.SHARE -> ShareCardSheet(onJoin) { pane = null }; null -> Unit }
    cars.firstOrNull { it.id == edit }?.let { CarSheet(it) { edit = null } }
    versus?.let { f -> VersusSheet(f) { versus = null } }
    Frame("Piloto e amigos", onBack, { ImportButton { note = it }; Tap(Ico.SHARE, "Enviar meu card", { pane = Pane.SHARE }) }) { Scroll {
        note?.let { Text(it, color = c.accentText) }
        PlayerCard(carId = car.id, onCar = { shown = it })
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Action("Enviar meu card", { pane = Pane.SHARE }, Modifier.weight(1f), Ico.SHARE); Action("Editar perfil", { pane = Pane.PROFILE }, Modifier.weight(1f), Ico.PENCIL, primary = false) }
        if (session == null && opt?.any == true) Panel(onClick = onJoin) { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Crie sua conta grátis", fontWeight = FontWeight.Bold); Dim("Guarde seu perfil, use em outro aparelho e mande seu card por link") }; Icon(Ico.NEXT, 22.dp) } }

        Heading("Garagem")
        cars.forEach { k -> CarRow(k, Garage.tag(cars, k), k.id == s.car.id, { edit = k.id }) { g.drive.useCar(k.id); shown = k.id } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Action("Estou em outro carro", { pane = Pane.OTHER }, Modifier.weight(1.25f), primary = false); Action("Novo carro", { pane = Pane.ADD }, Modifier.weight(1f), Ico.PLUS, primary = false) }

        if (car.best.isNotEmpty()) Panel { Heading(if (cars.size > 1) "Melhores marcas no ${car.info.model}" else "Melhores marcas"); AccelTimer.keys.mapNotNull { car.best[it] }.forEach { a -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Text(AccelTimer.label(a.key), Modifier.weight(1f), color = c.dim); Dim(date(a.at) + "   "); Text("${num(a.seconds, 2)} s", fontWeight = FontWeight.Bold) } } }
        Heading("Amigos")
        if (s.friends.isEmpty()) Dim("Mande seu card pelo WhatsApp. Quando um amigo abrir o dele aqui, vocês comparam tempos, e os percursos que ele enviar viram fantasma para você.", size = 14)
        s.friends.forEach { f -> Panel(onClick = { versus = f }) { Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(f.profile.name, photo = f.photo)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(f.profile.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); f.profile.garage.filter { it.mine }.let { l -> Dim("${if (l.size > 1) "P1 · " else ""}${f.profile.main.info.title} · ${f.profile.main.info.powerCv} cv${if (l.size > 1) " · mais ${l.size - 1}" else ""}") } }
            Stat("0 a 100", f.profile.main.best["0-100"]?.let { num(it.seconds, 1) } ?: "--", unit = "s")
        } } }
    } }
}

@Composable
private fun CarRow(k: GarageCar, tag: String, using: Boolean, onEdit: () -> Unit, onUse: () -> Unit) {
    val c = LocalColors.current
    Panel(onClick = onEdit) { Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp, 42.dp).clip(Slant).background(if (k.mine) c.accent else c.raised), Alignment.Center) { if (k.mine) Text(tag, color = c.onAccent, fontWeight = FontWeight.Bold, fontSize = 17.sp) else Icon(Ico.CAR, 22.dp, c.dim) }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(k.info.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Dim(listOfNotNull(k.use.tag.takeIf { !k.mine }, k.note.takeIf { it.isNotBlank() }, "${k.info.powerCv} cv", "${num(k.km, 0)} km").joinToString(" · "))
        }
        if (using) Tag("Em uso", true) else Action("Usar", onUse, primary = false)
    } }
}

// ---------------------------------------------------------------- Dados do carro

/** Campos de um carro. Marca, modelo e ano bastam; o resto melhora a conta de consumo e potência. */
internal class CarForm(private val k: CarProfile?) {
    private val d = k ?: CarProfile("", "", 0, 100, 1.6, 1100, 50.0, redline = 6500)
    var brand by mutableStateOf(d.brand); var model by mutableStateOf(d.model); var year by mutableStateOf(if (d.year > 0) "${d.year}" else ""); var cv by mutableStateOf(if (k != null) "${d.powerCv}" else "")
    var liters by mutableStateOf(num(d.displacementL, if (k != null && num(d.displacementL, 1) != num(d.displacementL, 3).trimEnd('0')) 3 else 1)); var kg by mutableStateOf("${d.massKg}"); var tank by mutableStateOf(num(d.tankL, 0)); var red by mutableStateOf("${d.redline}"); var fuel by mutableStateOf(d.fuel)
    private val y get() = year.toIntOrNull()?.takeIf { it in 1950..2100 }; private val p get() = if (cv.isBlank()) d.powerCv else cv.toIntOrNull()?.takeIf { it in 10..3000 }
    private val l get() = parseNum(liters)?.takeIf { it in 0.3..10.0 }; private val w get() = kg.toIntOrNull()?.takeIf { it in 300..8000 }; private val t get() = parseNum(tank)?.takeIf { it in 5.0..300.0 }; private val r get() = red.toIntOrNull()?.takeIf { it in 2000..14000 }
    val badYear get() = year.length >= 4 && y == null; val badCv get() = p == null; val badLiters get() = l == null; val badKg get() = w == null; val badTank get() = t == null; val badRed get() = r == null
    fun build(): CarProfile? {
        if (brand.isBlank() || model.isBlank()) return null
        // Outro motor ou combustível: a correção feita pela bomba deixa de valer.
        return d.copy(brand = brand.trim(), model = model.trim(), year = y ?: return null, powerCv = p ?: return null, displacementL = l ?: return null, massKg = w ?: return null, tankL = t ?: return null, redline = r ?: return null, fuel = fuel).let { if (it.fuel != d.fuel || it.displacementL != d.displacementL) it.copy(fuelCorrection = 1.0) else it }
    }
}

@Composable
internal fun CarFields(f: CarForm, details: Boolean) {
    var open by remember { mutableStateOf(details) }; val gap = Arrangement.spacedBy(8.dp)
    Row(horizontalArrangement = gap) { Field("Marca", f.brand, { f.brand = it.take(20) }, Modifier.weight(1f)); Field("Modelo", f.model, { f.model = it.take(24) }, Modifier.weight(1f)) }
    Row(horizontalArrangement = gap) { Field("Ano", f.year, { f.year = it.take(4) }, Modifier.weight(1f), true, f.badYear); Field("Potência (cv)", f.cv, { f.cv = it.take(4) }, Modifier.weight(1f), true, f.badCv) }
    if (!open) Action("Motor, peso e combustível", { open = true }, icon = Ico.DOWN, primary = false)
    else {
        Row(horizontalArrangement = gap) { Field("Motor (litros)", f.liters, { f.liters = it.take(6) }, Modifier.weight(1f), true, f.badLiters); Field("Corte (rpm)", f.red, { f.red = it.take(5) }, Modifier.weight(1f), true, f.badRed) }
        Row(horizontalArrangement = gap) { Field("Peso (kg)", f.kg, { f.kg = it.take(4) }, Modifier.weight(1f), true, f.badKg); Field("Tanque (L)", f.tank, { f.tank = it.take(4) }, Modifier.weight(1f), true, f.badTank) }
        Dim("Entram no cálculo de consumo e potência. Se não souber algum, deixe como está."); Choice(FuelType.entries, f.fuel, { it.label }, { f.fuel = it })
    }
}

/** car nulo cria um carro próprio novo, que entra como P2, P3... */
@Composable
fun CarSheet(car: GarageCar?, onClose: () -> Unit) {
    val g = LocalGraph.current; val s by g.store.state.collectAsState(); val f = remember(car?.id) { CarForm(car?.info) }; val seat = car?.let { Garage.seat(s.profile.garage, it.id) }
    var gone by remember { mutableStateOf(false) }; var note by remember { mutableStateOf(car?.note.orEmpty()) }
    if (gone && car != null) Confirm("Apagar ${car.info.title}?", "As marcas e os abastecimentos dele somem. Os trajetos continuam na lista.", "Apagar", { gone = false }) { if (car.id == s.driving) g.drive.useCar(null); g.store.update { Garage.remove(it, car.id) }; g.account.syncSoon(); onClose() }
    Sheet(if (car == null) "Novo carro" else if (seat != null) "$seat · ${car.info.model}" else car.info.title, onClose) {
        CarFields(f, car != null)
        if (car != null && !car.mine) Field(noteLabel(car.use), note, { note = it.take(40) })
        val built = f.build()
        Action("Salvar", { g.store.update { x -> if (car == null) Garage.add(x, GarageCar(newId(), built!!)) else Garage.edit(x, car.id) { it.copy(info = built!!, note = note.trim()) } }; g.account.syncSoon(); onClose() }, Modifier.fillMaxWidth(), enabled = built != null)
        if (car != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (car.mine && seat != "P1") Action("Tornar P1", { g.store.update { Garage.promote(it, car.id) }; g.account.syncSoon(); onClose() }, primary = false)
            if (Garage.removable(s, car.id)) Action("Apagar carro", { gone = true }, icon = Ico.TRASH, primary = false)
        }
    }
}

private fun noteLabel(u: CarUse) = when (u) { CarUse.RENTAL -> "Locadora (opcional)"; CarUse.FRIEND -> "De quem é (opcional)"; CarUse.TEST -> "Concessionária (opcional)"; else -> "Observação (opcional)" }

/** Alugado, de amigo ou test drive: trajetos e tempos ficam no perfil da pessoa, no carro certo. */
@Composable
fun OtherCarSheet(onClose: () -> Unit) {
    val g = LocalGraph.current; val s by g.store.state.collectAsState(); val f = remember { CarForm(null) }; var use by remember { mutableStateOf(CarUse.RENTAL) }; var note by remember { mutableStateOf("") }
    fun drive(id: String?) { g.drive.useCar(id); onClose() }
    val known = s.profile.garage.filter { it.id != s.car.id }
    Sheet("Em qual carro você está?", onClose) {
        if (known.isNotEmpty()) { known.forEach { k -> CarRow(k, Garage.tag(s.profile.garage, k), false, { drive(k.id) }) { drive(k.id) } }; Heading("Outro carro") }
        Choice(CarUse.entries - CarUse.OWN, use, { it.label }, { use = it })
        CarFields(f, false); Field(noteLabel(use), note, { note = it.take(40) })
        val built = f.build()
        Action("Dirigir este carro", { val id = newId(); g.store.update { Garage.add(it, GarageCar(id, built!!, use, note.trim())) }; g.account.syncSoon(); drive(id) }, Modifier.fillMaxWidth(), Ico.CAR, enabled = built != null)
        Dim("Os próximos trajetos, percursos e marcas ficam no seu perfil com este carro, sem misturar com as marcas do seu. Quando voltar, toque em Usar no P1.")
    }
}

// ---------------------------------------------------------------- Perfil e foto

/** Escolher na galeria e enquadrar. Devolve a função que abre o seletor. */
@Composable
internal fun rememberPhotoPick(onError: (String) -> Unit): () -> Unit {
    val g = LocalGraph.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var raw by remember { mutableStateOf<Bitmap?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) scope.launch { try { raw = MediaBox.photo(ctx, u).frame } catch (e: CancellationException) { throw e } catch (e: Exception) { onError("Não foi possível abrir esta foto. Tente outra") } } }
    raw?.let { b -> CropSheet(b, { raw = null }) { out -> raw = null; g.scope.launch { attempt { g.account.setPhoto(out) } } } }
    return { runCatching { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.onFailure { onError("Este aparelho não tem galeria de fotos") } }
}

@Composable
fun CropSheet(b: Bitmap, onClose: () -> Unit, onDone: (Bitmap) -> Unit) = Sheet("Ajuste a foto", onClose) {
    var zoom by remember { mutableFloatStateOf(1f) }; var move by remember { mutableStateOf(Offset.Zero) }; var side by remember { mutableIntStateOf(1) }; val img = remember(b) { b.asImageBitmap() }
    fun scale() = side / min(b.width, b.height).toFloat() * zoom
    /** A foto cobre sempre o quadro inteiro. */
    fun keep(o: Offset): Offset { val mx = max(0f, (b.width * scale() - side) / 2); val my = max(0f, (b.height * scale() - side) / 2); return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my)) }
    Canvas(Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(16.dp)).clipToBounds().onSizeChanged { side = it.width }.pointerInput(b) { detectTransformGestures { _, pan, z, _ -> zoom = (zoom * z).coerceIn(1f, 5f); move = keep(move + pan) } }) {
        val k = scale(); val w = b.width * k; val h = b.height * k
        drawImage(img, dstOffset = IntOffset(((size.width - w) / 2 + move.x).toInt(), ((size.height - h) / 2 + move.y).toInt()), dstSize = IntSize(w.toInt() + 1, h.toInt() + 1))
    }
    Dim("Arraste para posicionar e use dois dedos para ampliar.")
    Action("Usar esta foto", {
        val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888); val q = 512f / side; val k = scale() * q; val w = b.width * k; val h = b.height * k
        android.graphics.Canvas(out).drawBitmap(b, null, android.graphics.RectF((512 - w) / 2 + move.x * q, (512 - h) / 2 + move.y * q, (512 + w) / 2 + move.x * q, (512 + h) / 2 + move.y * q), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)); onDone(out)
    }, Modifier.fillMaxWidth())
}

/** Foto grande com o lápis, usada no perfil e na primeira configuração. */
@Composable
internal fun PhotoEdit(name: String, onError: (String) -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val photo by g.account.photo.collectAsState(); val open = rememberPhotoPick(onError)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(108.dp, 96.dp).clip(Slant).background(c.accent).clickable(onClickLabel = "Trocar foto", onClick = open), Alignment.Center) { photo?.let { Image(remember(it) { it.asImageBitmap() }, "Sua foto", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Text(initials(name), color = c.onAccent, fontFamily = Display, fontWeight = FontWeight.Black, fontSize = 38.sp) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Action(if (photo == null) "Colocar foto" else "Trocar foto", open, icon = Ico.IMAGE, primary = false)
            if (photo != null) Action("Remover foto", { g.scope.launch { attempt { g.account.clearPhoto() }?.let(onError) } }, primary = false)
        }
    }
}

@Composable
fun ProfileSheet(onClose: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val scope = rememberCoroutineScope(); val s by g.store.state.collectAsState(); val session by g.account.session.collectAsState()
    var n by remember { mutableStateOf(s.profile.name) }; var user by remember { mutableStateOf(session?.username.orEmpty()) }; var msg by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }; var out by remember { mutableStateOf(false) }; var erase by remember { mutableStateOf(false) }
    if (out) Confirm("Sair da conta?", "Seus trajetos, carros e marcas continuam neste aparelho.", "Sair", { out = false }) { g.scope.launch { g.account.leave() }; onClose() }
    if (erase) Confirm("Apagar a conta?", "Seu perfil, sua foto e o link do card somem do servidor na hora, sem volta. O que está neste aparelho continua aqui.", "Apagar conta", { erase = false }) { scope.launch { busy = true; val e = attempt { g.account.erase() }; busy = false; if (e == null) onClose() else msg = e } }
    Sheet("Seu perfil", onClose) {
        PhotoEdit(n) { msg = it }
        Field("Seu nome ou apelido", n, { n = it.take(30) })
        if (session != null) Field("Nome de usuário", user, { user = it.lowercase().trim().take(20) })
        msg?.let { Text(it, color = c.accentText) }
        Action(if (busy) "Salvando" else "Salvar", {
            scope.launch {
                busy = true; g.store.update { x -> x.copy(profile = x.profile.copy(name = n.trim())) }
                val e = if (session != null && user != session?.username.orEmpty()) attempt { g.account.setUsername(user) } else null
                busy = false; if (e == null) { g.account.syncSoon(); onClose() } else msg = e
            }
        }, Modifier.fillMaxWidth(), enabled = !busy)
        session?.let { k ->
            Toggle("Meu card abre por link", "Quem tiver o link vê seu nome, foto, carros e marcas. Trajetos nunca aparecem", k.public) { on -> scope.launch { msg = if (on && k.username == null) "Escolha um nome de usuário primeiro" else attempt { g.account.setPublic(on); g.account.syncSoon() } } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Action("Sair da conta", { out = true }, primary = false); Action("Apagar conta", { erase = true }, primary = false) }
        }
    }
}

// ---------------------------------------------------------------- Enviar o card e receber o de um amigo

internal fun sendLink(ctx: Context, text: String) = runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Enviar meu card").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

@Composable
fun ShareCardSheet(onJoin: () -> Unit, onClose: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val s by g.store.state.collectAsState(); val session by g.account.session.collectAsState(); val opt by g.account.options.collectAsState(); val photo by g.account.photo.collectAsState()
    val art by produceState<Bitmap?>(null, s.profile, s.accent, photo) { value = withContext(Dispatchers.Default) { g.account.drawCard() } }
    var msg by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    Sheet("Enviar meu card", onClose) {
        // Como chega na conversa: capa grande, nome, carro e o endereço.
        Column(Modifier.widthIn(max = 320.dp).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(14.dp)).background(c.raised)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).background(c.line)) { art?.let { Image(remember(it) { it.asImageBitmap() }, "Seu card de piloto", Modifier.fillMaxSize()) } }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) { Text(s.profile.name.ifBlank { "Piloto" }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Dim("${s.profile.main.info.title} · Nível ${g.account.level(s)} · Piloto"); Dim("pitdash.app", Modifier.padding(top = 5.dp)) }
        }
        msg?.let { Text(it, color = c.accentText) }
        if (session != null) {
            Action(if (busy) "Preparando" else "Enviar link", { scope.launch { busy = true; msg = attempt { sendLink(ctx, g.account.link()) }; busy = false } }, Modifier.fillMaxWidth(), Ico.SHARE, enabled = !busy)
            if (session?.public != true) Dim("Ao enviar, quem tiver o link passa a ver seu nome, foto, carros e marcas. Você pode fechar em Editar perfil.")
        } else if (opt?.any == true) { Action("Criar conta para enviar o link", { onClose(); onJoin() }, Modifier.fillMaxWidth()); Dim("Com a conta, o card chega no WhatsApp como uma prévia grande que abre no app do seu amigo.") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Imagem", { art?.let { a -> scope.launch { val f = withContext(Dispatchers.IO) { MediaBox.write(ctx, a, false) }; share(ctx, f, "image/jpeg") } } }, Modifier.weight(1f), Ico.IMAGE, primary = session == null && opt?.any != true, enabled = art != null)
            Action("Arquivo", { shareText(ctx, "Piloto ${s.profile.name}", g.store.exportProfile()) }, Modifier.weight(1f), Ico.SAVE, primary = false)
        }
        Dim("O arquivo funciona sem internet: seu amigo abre com o PITDASH e vocês comparam tempos.")
    }
}

/** Alguém abriu um link de card: mostra quem é e só entra na lista se a pessoa quiser. */
@Composable
fun FriendLinkSheet(username: String, onClose: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val session by g.account.session.collectAsState(); val s by g.store.state.collectAsState()
    var card by remember { mutableStateOf<PublicCard?>(null) }; var msg by remember { mutableStateOf<String?>(null) }; var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(username, turn) { msg = null; msg = attempt { card = g.account.find(username) } }
    Sheet(card?.profile?.name ?: "@$username", onClose) {
        val k = card
        if (k == null) { Dim(msg ?: "Abrindo o card", size = 15); if (msg != null) Action("Tentar de novo", { turn++ }, icon = Ico.REFRESH, primary = false) }
        else {
            Row(verticalAlignment = Alignment.CenterVertically) { Avatar(k.profile.name, Modifier.size(56.dp), k.photo); Column(Modifier.padding(start = 14.dp)) { Text("@${k.profile.username}", color = c.accentText, fontWeight = FontWeight.SemiBold); k.profile.garage.forEach { x -> Dim("${Garage.tag(k.profile.garage, x)} · ${x.info.title} · ${x.info.powerCv} cv") } } }
            if (k.profile.id == session?.id) Dim("Este é o seu card, do jeito que os outros veem.", size = 15)
            else { Versus(s.profile.main, k.profile.main); val have = s.friends.any { it.profile.id == k.profile.id }; Action(if (have) "Atualizar amigo" else "Adicionar aos amigos", { g.account.befriend(k); onClose() }, Modifier.fillMaxWidth(), Ico.USERS) }
        }
    }
}

@Composable
private fun VersusSheet(f: Friend, onClose: () -> Unit) {
    val g = LocalGraph.current; val s by g.store.state.collectAsState(); val mine = s.profile.garage; val theirs = f.profile.garage
    var a by remember { mutableStateOf(s.profile.main.id) }; var b by remember { mutableStateOf(f.profile.main.id) }
    val x = mine.firstOrNull { it.id == a } ?: s.profile.main; val y = theirs.firstOrNull { it.id == b } ?: f.profile.main
    Sheet("Você e ${f.profile.name}", onClose) {
        if (mine.size > 1) { Dim("Seu carro"); Choice(mine, x, { "${Garage.tag(mine, it)} · ${it.info.model}" }, { a = it.id }) }
        if (theirs.size > 1) { Dim("Carro de ${f.profile.name}"); Choice(theirs, y, { "${Garage.tag(theirs, it)} · ${it.info.model}" }, { b = it.id }) }
        Versus(x, y); Action("Remover amigo", { g.store.update { k -> k.copy(friends = k.friends.filterNot { it.profile.id == f.profile.id }) }; onClose() }, primary = false)
    }
}

@Composable
private fun Versus(a: GarageCar, b: GarageCar) {
    val c = LocalColors.current
    @Composable fun row(n: String, x: Double?, y: Double?, dec: Int, unit: String, low: Boolean) = Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        val win = if (x == null || y == null || x == y) 0 else if ((x < y) == low) 1 else 2
        Text(x?.let { num(it, dec) } ?: "--", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = if (win == 1) c.accentText else c.text); Dim("$n ($unit)", Modifier.weight(1.4f)); Text(y?.let { num(it, dec) } ?: "--", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = if (win == 2) c.accentText else c.text, textAlign = TextAlign.End)
    }
    Column {
        row("Potência", a.info.powerCv.toDouble(), b.info.powerCv.toDouble(), 0, "cv", false); row("Máxima", a.topSpeed.takeIf { it > 0 }, b.topSpeed.takeIf { it > 0 }, 0, "km/h", false)
        AccelTimer.keys.forEach { k -> if (a.best[k] != null || b.best[k] != null) row(AccelTimer.label(k), a.best[k]?.seconds, b.best[k]?.seconds, 2, "s", true) }
    }
}
