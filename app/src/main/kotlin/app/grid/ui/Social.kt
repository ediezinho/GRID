package app.grid.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.grid.core.model.*

// ---------------------------------------------------------------- Cartão do piloto

private val Night = Color(0xFF0D1013)
private val Soft = Color(0xFFA9B1B8)

/** Inclinação das letras do logo, repetida no avatar e nas barras. */
internal val Slant = GenericShape { s, _ -> val k = s.height * 0.21f; moveTo(k, 0f); lineTo(s.width, 0f); lineTo(s.width - k, s.height); lineTo(0f, s.height); close() }

fun initials(name: String): String = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.let { w -> if (w.isEmpty()) "?" else if (w.size == 1) w[0].take(2) else "${w.first()[0]}${w.last()[0]}" }.uppercase()

/** Fundo de todo card de piloto: a cor da pessoa e as faixas de pista, na mesma inclinação do logo. */
internal fun Modifier.plate(hue: Color, radius: Dp = 20.dp) = clip(RoundedCornerShape(radius)).background(Brush.linearGradient(listOf(mix(Night, hue, 0.42f), mix(Night, hue, 0.10f), Night)))
    .drawBehind {
        for (i in 0..2) { val x = size.width * (0.70f + i * 0.13f); val w = size.width * 0.055f; val k = size.height * 0.21f
            drawPath(Path().apply { moveTo(x + k, 0f); lineTo(x + k + w, 0f); lineTo(x + w - k, size.height); lineTo(x - k, size.height); close() }, hue.copy(alpha = 0.16f - i * 0.045f)) }
    }
    .border(1.5.dp, Brush.linearGradient(listOf(hue, hue.copy(alpha = 0.15f))), RoundedCornerShape(radius))

/** A cor da pessoa, clara o bastante para escrever por cima do card. */
internal fun Color.onPlate() = if (luminanceOk()) this else mix(this, Color.White, 0.35f)

@Composable
internal fun CardLevel(level: Int, hue: Color, modifier: Modifier = Modifier) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Text("NÍVEL", color = Soft, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    Text("$level", color = hue.onPlate(), fontFamily = Display, fontWeight = FontWeight.Black, fontSize = if (level > 999) 24.sp else 34.sp, lineHeight = 36.sp, maxLines = 1)
}

@Composable
internal fun CardStats(car: GarageCar) = Row {
    @Composable fun stat(t: String, v: String, u: String) = Column(Modifier.weight(1f)) {
        Text(t, color = Soft, fontSize = 12.sp, maxLines = 1)
        Row { Text(v, Modifier.alignByBaseline(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 1); Text(" $u", Modifier.alignByBaseline(), color = Soft, fontSize = 12.sp, maxLines = 1) }
    }
    stat("0 a 100", car.best["0-100"]?.let { num(it.seconds, 1) } ?: "--", "s"); stat("Máxima", if (car.topSpeed > 0) num(car.topSpeed, 0) else "--", "km/h"); stat("Rodados", num(car.km, 0), "km")
}

/** Cartão de jogador: quem é, com que carro, em que nível e quem corre junto. Escuro nos dois temas, com a cor escolhida pelo piloto. */
@Composable
fun PlayerCard(modifier: Modifier = Modifier, carId: String? = null, onCar: ((String) -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val g = LocalGraph.current; val c = LocalColors.current
    val s by g.store.state.collectAsState(); val runs by g.store.runs.collectAsState(); val p = s.profile
    val mine = p.name.ifBlank { "Eu" }
    val level = remember(p.totalKm, p.best, runs, mine) { Level.of(p.totalKm, p.best.size, runs.count { it.driver == mine }) }
    val cars = p.garage; val car = cars.firstOrNull { it.id == carId } ?: s.car; val photo by g.account.photo.collectAsState()
    val hi = c.accent.onPlate()
    Column(modifier.fillMaxWidth().plate(c.accent)
        .then(if (onClick != null) Modifier.clickable(onClickLabel = "Abrir piloto e amigos", onClick = onClick) else Modifier).padding(18.dp), Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(74.dp, 66.dp).clip(Slant).background(c.accent), Alignment.Center) {
                val face = photo
                if (face != null) Image(remember(face) { face.asImageBitmap() }, "Sua foto", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Text(initials(p.name), color = c.onAccent, fontFamily = Display, fontWeight = FontWeight.Black, fontSize = 27.sp, maxLines = 1)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(p.name.ifBlank { "Seu nome" }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.username.isNotEmpty()) Text("@${p.username}", color = hi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${if (cars.size > 1) Garage.tag(cars, car) + " · " else ""}${car.info.title}", color = Soft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${car.info.powerCv} cv", color = Soft, fontSize = 14.sp, maxLines = 1)
            }
            CardLevel(level.number, c.accent)
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.fillMaxWidth().height(9.dp).clip(Slant).background(Color.White.copy(alpha = 0.14f))) { Box(Modifier.fillMaxHeight().fillMaxWidth(level.progress.coerceIn(0.02f, 1f)).clip(Slant).background(hi)) }
            Text("${num(level.points.toDouble(), 0)} pontos, faltam ${num((level.next - level.points).toDouble(), 0)} para o nível ${level.number + 1}", color = Soft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CardStats(car)
        // P1 é o principal. Tocar mostra as marcas de cada carro.
        if (onCar != null && cars.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { cars.forEach { k ->
            val on = k.id == car.id
            Text(if (k.mine) "${Garage.seat(cars, k.id)} ${k.info.model}" else "${k.info.model} · ${k.use.tag}", Modifier.clip(RoundedCornerShape(9.dp)).background(if (on) c.accent else Color.White.copy(alpha = 0.12f)).clickable(onClickLabel = "Ver este carro") { onCar(k.id) }.padding(horizontal = 13.dp, vertical = 10.dp),
                color = if (on) c.onAccent else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        } }
        if (s.driving != null) Row(Modifier.clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ico.CAR, 18.dp, hi); Text("Dirigindo agora: ${s.car.info.title}", Modifier.padding(start = 9.dp), color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onClick != null) Row(verticalAlignment = Alignment.CenterVertically) {
            s.friends.take(5).forEachIndexed { i, f -> Avatar(f.profile.name, Modifier.offset(x = (-8 * i).dp), f.photo) }
            val n = s.friends.size
            Text(if (n == 0) "Chame um amigo para comparar tempos" else if (n == 1) "1 amigo" else "$n amigos", Modifier.weight(1f).padding(start = if (n == 0) 0.dp else (10 - 8 * (n.coerceAtMost(5) - 1)).coerceAtLeast(0).dp), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Icon(Ico.NEXT, 22.dp, Color.White)
        }
    }
}

private fun Color.luminanceOk() = (0.299f * red + 0.587f * green + 0.114f * blue) > 0.4f

private val People = listOf(0xFF2E9BFF, 0xFFFF7A00, 0xFF7C5CFF, 0xFF17B45B, 0xFFFF2E93, 0xFFE0A800)

@Composable
fun Avatar(name: String, modifier: Modifier = Modifier, photo: String? = null) = Box(modifier.size(34.dp).clip(CircleShape).background(Night).padding(2.dp).clip(CircleShape).background(Color(People[(name.hashCode() and 0x7fffffff) % People.size].toInt())), Alignment.Center) {
    val a = LocalGraph.current.account; val face by produceState<android.graphics.Bitmap?>(null, photo) { value = photo?.let { a.face(it) } }
    val f = face
    if (f != null) Image(remember(f) { f.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Text(initials(name), color = Color.White, fontSize = 12.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

// ---------------------------------------------------------------- Alertas

fun AlertKind.ico(): Ico = when (this) { AlertKind.FAULT -> Ico.ENGINE; AlertKind.CAR -> Ico.WARN; AlertKind.FRIEND -> Ico.USERS; AlertKind.RECORD -> Ico.TROPHY; AlertKind.APP -> Ico.DOWNLOAD }

@Composable
fun AlertKind.color(): Color = LocalColors.current.let { if (this == AlertKind.FAULT || this == AlertKind.CAR) it.warn else it.accentText }

@Composable
fun AlertsScreen(onBack: () -> Unit, go: (Screen) -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val all by g.alerts.list.collectAsState()
    var kind by remember { mutableStateOf<AlertKind?>(null) }; var clear by remember { mutableStateOf(false) }
    // Guarda quais eram novos ao abrir: o destaque continua enquanto a tela está aberta.
    val unread = remember { all.filter { !it.read }.map { it.id }.toMutableSet() }
    LaunchedEffect(all) { unread += all.filter { !it.read }.map { it.id }; g.alerts.readAll() }
    if (clear) Confirm("Limpar alertas?", "O histórico some deste aparelho. Falhas que ainda estão na ECU continuam na lista.", "Limpar", { clear = false }) { g.alerts.clear() }
    Frame("Alertas", onBack, { if (all.isNotEmpty()) Tap(Ico.TRASH, "Limpar alertas", { clear = true }) }) {
        val list = all.filter { kind == null || it.kind == kind }
        LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxSize().align(Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            val kinds = all.map { it.kind }.distinct().sorted()
            if (kinds.size > 1) item { Choice(listOf<AlertKind?>(null) + kinds, kind, { it?.label ?: "Todos" }, { kind = it }) }
            if (list.isEmpty()) item { Empty(Ico.BELL, "Tudo em ordem", "Falhas da ECU, motor quente, recordes e tempos dos amigos ficam registrados aqui") }
            items(list, key = { it.id }) { a ->
                Panel(onClick = { go(when (a.kind) { AlertKind.FAULT -> Screen.DIAG; AlertKind.CAR -> if (a.key?.startsWith("other:") == true) Screen.PILOT else Screen.SENSORS; AlertKind.FRIEND -> if (a.key?.startsWith("beat") == true) Screen.ROUTES else Screen.PILOT; AlertKind.RECORD -> Screen.PILOT; AlertKind.APP -> Screen.SETTINGS }) }) {
                    Row {
                        Icon(a.kind.ico(), 26.dp, if (a.resolvedAt != null) c.dim else a.kind.color())
                        Column(Modifier.weight(1f).padding(start = 14.dp), Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) { Text(a.title, Modifier.weight(1f), fontWeight = FontWeight.Bold); if (a.id in unread) Box(Modifier.padding(start = 8.dp).size(9.dp).clip(CircleShape).background(c.accent)) }
                            Text(a.text, fontSize = 14.sp, color = c.dim)
                            Dim(dateTime(a.at) + (a.resolvedAt?.let { " · resolvido em ${dateTime(it)}" } ?: "") + if (a.demo) " · demonstração" else "", size = 12)
                        }
                    }
                }
            }
        }
    }
}
