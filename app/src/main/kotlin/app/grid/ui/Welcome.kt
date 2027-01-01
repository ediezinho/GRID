package app.grid.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.grid.BuildConfig
import app.grid.account.AccountError
import app.grid.account.googleToken
import app.grid.core.model.*
import app.grid.data.BRAND
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Step { INTRO, AUTH, CODE, NAME, PROFILE, CAR, LOOK, READY }

/**
 * Primeira vez no app: apresentação, entrar ou criar conta e a configuração. Sem setup, é só o caminho da conta:
 * começa na apresentação para quem saiu da conta, ou direto em entrar quando aberto pela tela do piloto.
 * onDone recebe true quando a pessoa quer escolher o leitor em seguida.
 */
@Composable
fun Welcome(start: Step = Step.INTRO, setup: Boolean, onDone: (Boolean) -> Unit, onLeave: () -> Unit = {}) {
    val g = LocalGraph.current; val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableStateOf(start) }; var login by rememberSaveable { mutableStateOf(false) }
    var phone by rememberSaveable { mutableStateOf(false) }; var to by rememberSaveable { mutableStateOf("") }; var codeId by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { if (g.account.options.value == null) attempt { g.account.loadOptions() } }

    /** Entrou. Quem já tinha conta traz nome e carro prontos e pula o que não precisa responder de novo. */
    val gate = start == Step.INTRO
    /** Aparelho já configurado vai para o painel. Uma pessoa nova nele ainda diz quem é e qual é o carro. */
    fun known() = !setup && (!gate || g.store.state.value.profile.name.isNotBlank())
    fun entered(isNew: Boolean) {
        val s = g.store.state.value
        step = when { g.account.session.value?.username == null -> Step.NAME; known() -> { onDone(false); return }; isNew || s.profile.name.isBlank() -> Step.PROFILE; else -> Step.LOOK }
    }
    val back: (() -> Unit)? = when (step) {
        Step.INTRO, Step.NAME -> null; Step.AUTH -> { { if (gate) step = Step.INTRO else onLeave() } }; Step.CODE -> { { step = Step.AUTH } }
        Step.PROFILE -> if (g.account.session.collectAsState().value == null) { { step = Step.INTRO } } else null; Step.CAR -> { { step = Step.PROFILE } }; Step.LOOK -> { { step = Step.CAR } }; Step.READY -> { { step = Step.LOOK } }
    }
    // Na troca de tela a anterior ainda aparece por um instante, já sem ter para onde voltar.
    val goBack: () -> Unit = { back?.invoke() }
    BackHandler(back != null, goBack)
    val skip = { if (known()) onDone(false) else step = Step.PROFILE }; val dark = LocalColors.current.dark
    // Até entrar, a tela é da marca: vermelho do ícone. A cor da pessoa volta na configuração.
    @Composable fun brand(on: Boolean, f: @Composable () -> Unit) = if (on) GridTheme(g, BRAND, dark, f) else f()
    Crossfade(step, animationSpec = tween(220), label = "passo") { st -> brand(gate && st <= Step.NAME) {
        when (st) {
            Step.INTRO -> Intro({ login = it; step = Step.AUTH }, skip)
            Step.AUTH -> Auth(login, phone, to, { phone = it; to = "" }, { to = it }, goBack, { login = !login }, if (gate) skip else null, { codeId = it; step = Step.CODE }, ::entered)
            Step.CODE -> Code(phone, to, codeId, { codeId = it }, goBack, ::entered)
            Step.NAME -> Username(skip)
            Step.PROFILE -> ProfileStep(goBack.takeIf { back != null }) { step = Step.CAR }
            Step.CAR -> CarStep(goBack) { step = Step.LOOK }
            Step.LOOK -> LookStep(goBack) { step = Step.READY }
            Step.READY -> ReadyStep(goBack) { link -> scope.launch { g.account.syncSoon(); onDone(link) } }
        }
    } }
}

private val Night = Color(0xFF0B0D0F)

// ---------------------------------------------------------------- Apresentação

private val slides = listOf(
    Scene.PANEL to "O painel do seu carro, do seu jeito.", Scene.FAULTS to "Veja as falhas e os sensores do carro pela OBD2.", Scene.TRIP to "Cada trajeto gravado sozinho, com mapa e consumo.",
    Scene.RACE to "Corra contra o seu melhor tempo e o dos amigos.", Scene.CARD to "Seus carros e suas marcas num card só seu.",
)

@Composable
private fun Intro(onAuth: (Boolean) -> Unit, onSkip: () -> Unit) = GridTheme(LocalGraph.current, BRAND, true) {
    val g = LocalGraph.current; val c = LocalColors.current; val opt by g.account.options.collectAsState(); val session by g.account.session.collectAsState(); val pager = rememberPagerState { slides.size }
    // Passa sozinho; quem arrasta manda, e a contagem recomeça.
    val held by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(pager.settledPage, held) { if (!held) { delay(6500); pager.animateScrollToPage((pager.settledPage + 1) % slides.size, animationSpec = tween(600)) } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Night)) {
        val full = maxHeight; val wide = maxWidth > maxHeight
        /** Logo em cima e o aparelho embaixo dele, com a altura que sobrar em cada tela. */
        @Composable fun hero(m: Modifier) = Box(m.clipToBounds()) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.verticalGradient(listOf(mix(Night, c.accent, 0.62f), mix(Night, c.accent, 0.22f), Night)))
                for (i in 0..3) { val x = size.width * (0.12f + i * 0.26f); val w = size.width * 0.1f; val k = size.height * 0.21f; drawPath(Path().apply { moveTo(x + k, 0f); lineTo(x + k + w, 0f); lineTo(x + w - k, size.height); lineTo(x - k, size.height); close() }, Brush.verticalGradient(listOf(c.accent.copy(alpha = 0.26f), Color.Transparent))) }
            }
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(if (wide) WindowInsetsSides.Top + WindowInsetsSides.Start else WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.padding(vertical = if (full < 560.dp) 14.dp else 22.dp)) { Logo(if (full < 560.dp) 20.dp else 25.dp, Color.White) }
                HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1) { i -> BoxWithConstraints(Modifier.fillMaxSize(), Alignment.TopCenter) {
                    Stage(slides[i].first, pager.currentPage == i, minOf(maxWidth * 0.7f, maxOf(maxHeight * 0.72f, 180.dp), 420.dp), Modifier.fillMaxHeight())
                } }
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(90.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Night))))
        }
        @Composable fun words(m: Modifier) = Column(m.verticalScroll(rememberScrollState()), Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.heightIn(min = 66.dp), Alignment.Center) { Crossfade(pager.currentPage, label = "frase") { Text(slides[it].second, Modifier.fillMaxWidth(), color = Color.White, fontSize = 23.sp, lineHeight = 31.sp, textAlign = TextAlign.Center, style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading)) } }
                Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(11.dp)) { slides.indices.forEach { Box(Modifier.size(7.dp).clip(CircleShape).background(if (it == pager.currentPage) c.accent else Color(0xFF7D858B))) } }
            }
            Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                // Sem nenhum jeito de entrar ligado no servidor, a conta nem aparece.
                if (opt?.any == false || session != null) Pill("Começar", onSkip) else { Pill("Entrar gratuitamente", { onAuth(false) }); Quiet("Fazer login", { onAuth(true) }, mix(c.accent, Color.White, 0.35f)); Quiet("Continuar sem conta", onSkip) }
            }
        }
        if (wide) Row(Modifier.fillMaxSize()) { hero(Modifier.weight(1f).fillMaxHeight()); words(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)).padding(24.dp)) }
        else Column(Modifier.fillMaxSize()) { hero(Modifier.weight(1f).fillMaxWidth()); words(Modifier.heightIn(max = full).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 14.dp)) }
    }
}

@Composable
private fun Pill(text: String, onClick: () -> Unit, enabled: Boolean = true, outline: Boolean = false, icon: (@Composable () -> Unit)? = null) {
    val c = LocalColors.current; val shape = RoundedCornerShape(27.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(shape).then(if (outline) Modifier.border(1.5.dp, c.dim.copy(alpha = 0.7f), shape) else Modifier.background(if (enabled) c.accent else c.accent.copy(alpha = 0.35f))).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp), Arrangement.Center, Alignment.CenterVertically) {
        icon?.let { it(); Spacer(Modifier.width(14.dp)) }
        Text(text, color = if (outline) c.text else if (enabled) c.onAccent else c.text.copy(alpha = 0.55f), fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
    }
}

@Composable
private fun Quiet(text: String, onClick: () -> Unit, color: Color = Color(0xFFB4BCC2)) = Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp), Alignment.Center) { Text(text, color = color, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }

/** Página de um passo: seta, título grande e o conteúdo, centrado em telas largas. */
@Composable
private fun Page(title: String, onBack: (() -> Unit)?, sub: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalColors.current
    Box(Modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Box(Modifier.height(64.dp), Alignment.CenterStart) { if (onBack != null) Tap(Ico.BACK, "Voltar", onBack, Modifier.offset(x = (-13).dp), size = 26.dp) }
            Text(title, fontSize = 31.sp, lineHeight = 37.sp, fontWeight = FontWeight.Bold)
            if (sub != null) Dim(sub, Modifier.padding(top = 8.dp), size = 15)
            Column(Modifier.padding(top = 26.dp, bottom = 28.dp), Arrangement.spacedBy(16.dp), content = content)
        }
    }
}

@Composable private fun Trouble(m: String?) { if (m != null) Text(m, color = LocalColors.current.warn, fontWeight = FontWeight.SemiBold) }

// ---------------------------------------------------------------- Conta

private val GoogleG = listOf(
    0xFFEA4335 to "M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z", 0xFF4285F4 to "M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z",
    0xFFFBBC05 to "M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z", 0xFF34A853 to "M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z",
)

@Composable
private fun Auth(login: Boolean, phone: Boolean, to: String, onPhone: (Boolean) -> Unit, onTo: (String) -> Unit, onBack: () -> Unit, onFlip: () -> Unit, onSkip: (() -> Unit)?, onCode: (String) -> Unit, onEnter: (Boolean) -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val opt by g.account.options.collectAsState()
    var busy by remember { mutableStateOf(false) }; var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(opt) { opt?.let { if (it.phone && !it.email && !phone) onPhone(true) } }
    fun run(f: suspend () -> Unit) { if (!busy) scope.launch { busy = true; msg = attempt(f); busy = false } }
    val ready = if (phone) to.count { it.isDigit() } in 10..13 else Regex("\\S+@\\S+\\.\\S{2,}").matches(to.trim())
    fun send() { if (ready) run { onCode(g.account.askCode(phone, to.trim())) } }
    Page(if (login) "Fazer login" else "Criar uma conta", onBack) {
        val o = opt
        if (o == null) { Dim(msg ?: "Conectando", size = 15); LaunchedEffect(Unit) { msg = attempt { g.account.loadOptions() } }; if (msg != null) Pill("Tentar de novo", { run { g.account.loadOptions() } }) }
        else if (!o.any) Dim("O cadastro ainda não abriu. Você pode usar o app inteiro sem conta.", size = 15)
        else {
            if (o.google != null) Pill("Continuar com o Google", { run { googleToken(ctx as? Activity ?: throw AccountError("O Google não abriu neste aparelho"), o.google)?.let { onEnter(g.account.enterGoogle(it)) } } }, outline = true, enabled = !busy, icon = { val ps = remember { GoogleG.map { Color(it.first) to PathParser().parsePathString(it.second).toPath() } }; Canvas(Modifier.size(21.dp)) { scale(size.width / 48f, pivot = Offset.Zero) { ps.forEach { (k, p) -> drawPath(p, k) } } } })
            if (o.google != null && (o.email || o.phone)) Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f).height(1.dp).background(c.line)); Text("ou", Modifier.padding(horizontal = 22.dp), fontSize = 16.sp); Box(Modifier.weight(1f).height(1.dp).background(c.line)) }
            if (o.email || o.phone) {
                OutlinedTextField(to, { onTo(it.take(120)); msg = null }, Modifier.fillMaxWidth(), label = { Text(if (phone) "Celular com DDD" else "E-mail") }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = if (phone) KeyboardType.Phone else KeyboardType.Email, imeAction = ImeAction.Go, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onGo = { send() }))
                Pill(if (busy) "Um momento" else if (login) "Entrar" else "Inscreva-se", ::send, enabled = ready && !busy)
                Dim("Mandamos um código de 6 números para você ${if (login) "entrar" else "confirmar"}. Não tem senha para lembrar.")
            }
            Trouble(msg)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (o.email && o.phone) Quiet(if (phone) "Usar e-mail" else "Usar telefone", { onPhone(!phone) }, c.accentText)
                Quiet(if (login) "Ainda não tenho conta" else "Já tenho conta", onFlip, c.accentText)
            }
            val link = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
            Text(buildAnnotatedString { append("Ao continuar, você concorda com os "); withLink(LinkAnnotation.Url("${BuildConfig.SITE}/termos", link)) { append("Termos de uso") }; append(" e a "); withLink(LinkAnnotation.Url("${BuildConfig.SITE}/privacidade", link)) { append("Política de privacidade") }; append(".") }, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 21.sp)
        }
        if (onSkip != null) Box(Modifier.fillMaxWidth(), Alignment.Center) { Quiet("Continuar sem conta", onSkip, c.dim) }
    }
}

@Composable
private fun Code(phone: Boolean, to: String, id: String, onId: (String) -> Unit, onBack: () -> Unit, onEnter: (Boolean) -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val scope = rememberCoroutineScope(); var code by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var msg by remember { mutableStateOf<String?>(null) }; var wait by remember(id) { mutableIntStateOf(60) }
    LaunchedEffect(id) { while (wait > 0) { delay(1000); wait-- } }
    fun check(v: String) { if (!busy) scope.launch { busy = true; msg = attempt { onEnter(g.account.enter(id, v)) }; busy = false; if (msg != null) code = "" } }
    Page("Digite o código", onBack, "Mandamos 6 números para ${to.trim()}." + if (phone) "" else " Se não chegar em um minuto, olhe o spam.") {
        OutlinedTextField(code, { v -> val d = v.filter { it.isDigit() }.take(6); if (d != code) { code = d; if (d.isNotEmpty()) msg = null; if (d.length == 6) check(d) } }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(12.dp), enabled = !busy, label = { Text("Código") },
            textStyle = TextStyle(fontFamily = Saira, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = 10.sp, textAlign = TextAlign.Center, color = c.text), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { if (code.length == 6) check(code) }))
        Trouble(msg)
        Pill(if (busy) "Conferindo" else "Continuar", { check(code) }, enabled = code.length == 6 && !busy)
        Box(Modifier.fillMaxWidth(), Alignment.Center) { if (wait > 0) Dim("Pedir outro código em $wait s", size = 15) else Quiet("Mandar outro código", { scope.launch { msg = attempt { onId(g.account.askCode(phone, to.trim())); code = "" } } }, c.accentText) }
    }
}

/** Sugestão a partir do nome: "João da Silva" vira joaodasilva. */
internal fun usernameFrom(name: String) = app.grid.core.trip.TripLog.fold(name).filter { it in 'a'..'z' || it in '0'..'9' }.take(20)

@Composable
private fun Username(onNext: () -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val scope = rememberCoroutineScope()
    var u by rememberSaveable { mutableStateOf(usernameFrom(g.store.state.value.profile.name)) }; var free by remember { mutableStateOf<Boolean?>(null) }; var msg by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }; var seen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(u) { free = null; msg = null; if (u.length >= 3) { delay(450); msg = attempt { free = g.account.isFree(u) } } }
    fun save() { if (free == true && !busy) scope.launch { busy = true; msg = attempt { g.account.setUsername(u); if (seen) g.account.setListed(true); onNext() }; busy = false } }
    Page("Escolha seu nome de usuário", null, "Ele aparece no seu card e no link que você manda para os amigos. Dá para trocar depois.") {
        OutlinedTextField(u, { u = it.lowercase().filter { x -> x in 'a'..'z' || x in '0'..'9' || x == '.' || x == '_' }.take(20) }, Modifier.fillMaxWidth(), label = { Text("Nome de usuário") }, prefix = { Text("@", color = c.dim) }, singleLine = true, shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }))
        if (msg != null) Trouble(msg) else Text(when { u.length < 3 -> "Use de 3 a 20 letras, números, ponto ou _"; free == null -> "Conferindo"; free == true -> "Disponível: pitdash.app/p/$u"; else -> "Este nome já é de outra pessoa" }, color = if (free == true) c.accentText else c.dim, fontSize = 14.sp)
        Toggle("Aparecer na busca", "Outros pilotos acham você pelo @ e veem seu nome, foto, nível, carros e marcas. Dá para mudar depois", seen) { seen = it }
        Pill(if (busy) "Salvando" else "Continuar", ::save, enabled = free == true && !busy)
    }
}

// ---------------------------------------------------------------- Configuração

@Composable
private fun ProfileStep(onBack: (() -> Unit)?, onNext: () -> Unit) {
    val g = LocalGraph.current; var n by rememberSaveable { mutableStateOf(g.store.state.value.profile.name) }; var msg by remember { mutableStateOf<String?>(null) }
    Page("Quem está no volante?", onBack, "Seu nome e sua foto aparecem no card de piloto.") {
        PhotoEdit(n) { msg = it }; Field("Seu nome ou apelido", n, { n = it.take(30) }); Trouble(msg)
        Pill("Continuar", { g.store.update { it.copy(profile = it.profile.copy(name = n.trim())) }; onNext() })
    }
}

@Composable
private fun CarStep(onBack: () -> Unit, onNext: () -> Unit) {
    val g = LocalGraph.current; val s by g.store.state.collectAsState(); val car = s.profile.main
    // Um P1 que ninguém editou ainda é só o exemplo de fábrica: começa em branco.
    val f = remember { CarForm(car.info.takeIf { it != CarProfile() }) }
    Page("Qual é o seu carro?", onBack, "Ele é o seu P1. Depois dá para colocar outros carros na garagem.") {
        CarFields(f, false); val built = f.build()
        Pill("Continuar", { g.store.update { x -> Garage.edit(x, car.id) { it.copy(info = built!!) } }; onNext() }, enabled = built != null)
        Box(Modifier.fillMaxWidth(), Alignment.Center) { Quiet("Preencher depois", onNext, LocalColors.current.dim) }
    }
}

@Composable
private fun LookStep(onBack: () -> Unit, onNext: () -> Unit) {
    val g = LocalGraph.current; val s by g.store.state.collectAsState()
    Page("Deixe com a sua cara", onBack, "A cor vale para o painel, o mapa e o seu card.") {
        PlayerCard(); ColorPicker(s.accent) { v -> g.store.update { it.copy(accent = v) } }
        Heading("Tema"); Choice(ThemeMode.entries, s.theme, { it.label }, { v -> g.store.update { it.copy(theme = v) } })
        Pill("Continuar", onNext)
    }
}

@Composable
private fun ReadyStep(onBack: () -> Unit, onDone: (Boolean) -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current; val ctx = LocalContext.current
    val gps = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION); val blue = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN) else emptyList(); val bell = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
    fun ok(l: List<String>) = l.all { ContextCompat.checkSelfPermission(ctx, it) == 0 }
    var turn by remember { mutableIntStateOf(0) }; val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { turn++; g.drive.start() }
    @Composable fun line(i: Ico, t: String, d: String, on: Boolean) = Row(verticalAlignment = Alignment.CenterVertically) { Icon(i, 26.dp, c.accentText); Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(t, fontWeight = FontWeight.SemiBold); Dim(d) }; if (on) Icon(Ico.CHECK, 22.dp, c.accentText, "Liberado") }
    Page("Tudo pronto para ligar", onBack, "O PITDASH pede só o que usa no carro.") {
        key(turn) {
            line(Ico.PIN, "Localização", "Velocidade por GPS, mapa e trajetos", ok(gps)); if (blue.isNotEmpty()) line(Ico.BLUETOOTH, "Aparelhos por perto", "Falar com o leitor OBD2", ok(blue)); if (bell.isNotEmpty()) line(Ico.BELL, "Notificações", "Falha no carro e trajeto em andamento", ok(bell))
            val need = (gps + blue + bell).filter { !ok(listOf(it)) }
            if (need.isNotEmpty() && turn == 0) Pill("Permitir", { ask.launch(need.toTypedArray()) }) else Pill("Escolher meu leitor OBD2", { onDone(true) })
        }
        Box(Modifier.fillMaxWidth(), Alignment.Center) { Quiet("Ir para o painel", { onDone(false) }, c.dim) }
    }
}
