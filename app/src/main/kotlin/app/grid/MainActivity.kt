package app.grid

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.grid.account.Accounts
import app.grid.core.geo.Geo
import app.grid.core.model.AlertKind
import app.grid.core.model.ThemeMode
import app.grid.core.model.TripMeta
import app.grid.core.race.Route
import app.grid.drive.DriveService
import app.grid.share.Piece
import app.grid.ui.*
import app.grid.update.UpdateState
import app.grid.update.Updater
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { GridApp.graph.drive.start() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val g = GridApp.graph
        setContent { App(g) }
        lifecycleScope.launch { g.store.state.map { it.keepScreenOn }.distinctUntilChanged().collect { on -> if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
        // Grava em vídeo só com o app aberto: o Android não deixa iniciar a câmera em segundo plano.
        lifecycleScope.launch { combine(g.drive.tripFlow, g.store.state.map { it.autoRecord to it.recordCamera }.distinctUntilChanged()) { t, (a, c) -> Triple(t != null, a, c) }.collectLatest { (trip, auto, cam) ->
            if (auto && trip && !g.drive.demo) { g.camera.startRecording(cam) } else if (auto && !trip && g.camera.recording.value) g.camera.stopRecording()
        } }
        lifecycleScope.launch { Updater.state.collect { u -> if (u is UpdateState.Available) g.alerts.post(AlertKind.APP, "Versão ${u.info.version} do PITDASH", "Toque para baixar em Ajustes", "update:${u.info.version}") } }
        // Na primeira vez a própria apresentação explica e pede, para a pergunta não cair em cima dela.
        if (g.store.state.value.onboarded && savedInstanceState == null) missing().let { if (it.isNotEmpty()) ask.launch(it.toTypedArray()) }
        if (savedInstanceState == null) { Updater.check(this, g.scope, silent = true); g.scope.launch { g.tiles.trim() }; receive(intent); g.account.refreshFriends() }
    }

    private fun missing() = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_CONNECT); add(Manifest.permission.BLUETOOTH_SCAN) }
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }

    // Com o PITDASH na frente ele lê direto, sem serviço e sem notificação. O serviço só assume quando outro app entra na frente.
    override fun onStart() { super.onStart(); GridApp.graph.run { onScreen = true; drive.start(); account.syncSoon() } }
    override fun onPause() { if (!isChangingConfigurations) DriveService.keepAlive(this); super.onPause() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }
    override fun onStop() {
        val g = GridApp.graph; g.store.flush(); if (!isChangingConfigurations) g.account.syncSoon()
        if (!isChangingConfigurations) { g.onScreen = false; if (g.inCar || DriveService.busy(g) || DriveService.arriving(g)) DriveService.keepAlive(this) else g.drive.stop() }
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) bars()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) { super.onConfigurationChanged(newConfig); bars() }

    /** Tela cheia de verdade, menos em janela dividida (lado a lado com o Spotify na multimídia). */
    private fun bars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isInMultiWindowMode) show(WindowInsetsCompat.Type.systemBars()) else hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    val imported = mutableStateOf<String?>(null)
    private val openAlerts = mutableStateOf(false)
    /** Card aberto por um link: pergunta antes de entrar na lista de amigos. */
    private val friendLink = mutableStateOf<String?>(null)
    private fun receive(i: Intent?) { if (i?.getStringExtra(OPEN) == ALERTS) { i.removeExtra(OPEN); openAlerts.value = true }; val u = i?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return; Accounts.usernameIn(u)?.let { friendLink.value = it; return }; if (u.scheme != "content") return; lifecycleScope.launch { imported.value = importUri(this@MainActivity, GridApp.graph, u) } }

    @Composable
    private fun App(g: Graph) {
        val s by g.store.state.collectAsState()
        val dark = darkFor(g, s.theme, isSystemInDarkTheme())
        // O fundo da janela segue o tema: aparece por um instante quando o teclado ou a divisão de tela mudam o tamanho.
        LaunchedEffect(dark) { window.setBackgroundDrawable(gridColors(androidx.compose.ui.graphics.Color.White, dark).bg.toArgb().toDrawable()); WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
        GridTheme(g, s.accent, dark) {
            Root(g, openAlerts.value) { openAlerts.value = false }
            if (s.onboarded && !s.gate) friendLink.value?.let { n -> FriendLinkSheet(n, null) { friendLink.value = null } }
            imported.value?.let { m -> Sheet("Importado", { imported.value = null }) { androidx.compose.material3.Text(m) } }
        }
    }

    companion object { const val OPEN = "abrir"; const val ALERTS = "alertas" }
}

/** Resolve o tema. system é o modo noturno do aparelho (multimídia) ou do carro (Android Auto, que segue o farol). */
@Composable
fun darkFor(g: Graph, mode: ThemeMode, system: Boolean): Boolean {
    var night by remember { mutableStateOf(system) }
    LaunchedEffect(mode) {
        if (mode == ThemeMode.SUN) while (true) { g.drive.fix.value?.let { night = Geo.sunElevation(it.point, System.currentTimeMillis()) < (if (night) 0.0 else -1.5) }; delay(20_000) }
    }
    return when (mode) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.HEADLIGHT -> system; ThemeMode.SUN -> night }
}

private sealed interface Nav { val key get() = when (this) { Home -> "home"; Menu -> "menu"; is To -> "to:$s"; is Trip -> "trip:${t.id}"; is Share -> "share"; is Course -> "course:${r.id}"; Join -> "join"; Search -> "search" }; data object Home : Nav; data object Menu : Nav; data object Search : Nav; data class To(val s: Screen) : Nav; data class Trip(val t: TripMeta) : Nav; data class Share(val l: List<TripMeta>, val p: Piece) : Nav; data class Course(val r: Route) : Nav; data object Join : Nav }

@Composable
fun Root(g: Graph, openAlerts: Boolean = false, onAlerts: () -> Unit = {}) {
    val stack = remember { mutableStateListOf<Nav>(Nav.Home) }
    val s by g.store.state.collectAsState()
    if (!s.onboarded || s.gate) { Welcome(setup = !s.onboarded, onDone = { link -> while (stack.size > 1) stack.removeAt(stack.lastIndex); g.store.update { it.copy(onboarded = true, gate = false) }; if (link) stack += Nav.To(Screen.LINK) }); return }
    // Lê o mesmo valor que desenha as páginas: contagem e conteúdo mudam juntos, nunca um antes do outro.
    val pager = rememberPagerState { s.pages.size }
    // Quem volta encontra a lista como deixou: busca, dia aberto e rolagem.
    val saved = rememberSaveableStateHolder()
    fun back() { if (stack.size > 1) saved.removeState(stack.removeAt(stack.lastIndex).key) }
    BackHandler(stack.size > 1) { back() }
    LaunchedEffect(openAlerts) { if (openAlerts) { if (stack.last() != Nav.To(Screen.ALERTS)) stack += Nav.To(Screen.ALERTS); onAlerts() } }
    AnimatedContent(stack.last(), transitionSpec = {
        val fwd = if (initialState == Nav.Home || targetState !is Nav.Home && targetState != Nav.Menu) 1 else -1
        (slideInHorizontally(tween(220)) { it / 8 * fwd } + fadeIn(tween(180))) togetherWith (slideOutHorizontally(tween(180)) { -it / 10 * fwd } + fadeOut(tween(120)))
    }, label = "nav") { n -> saved.SaveableStateProvider(n.key) {
        when (n) {
            Nav.Home -> Dashboard(pager, { stack += Nav.Menu }, { stack += Nav.To(Screen.LINK) }, onAlerts = { stack += Nav.To(Screen.ALERTS) }, hud = s.mirrorHud)
            Nav.Menu -> MenuScreen(::back) { stack += Nav.To(it) }
            is Nav.Trip -> TripScreen(n.t, { t, p -> stack += Nav.Share(listOf(t), p) }, ::back)
            is Nav.Share -> ShareScreen(n.l, n.p, ::back)
            Nav.Join -> Welcome(Step.AUTH, setup = false, onDone = { back() }, onLeave = ::back)
            Nav.Search -> SearchScreen(::back) { stack += Nav.Join }
            is Nav.Course -> RouteScreen(n.r, ::back) { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
            is Nav.To -> when (n.s) {
                Screen.ROUTES -> RoutesScreen(::back) { stack += Nav.Course(it) }; Screen.TRIPS -> TripsScreen(::back, { stack += Nav.Share(it, Piece.MAP) }) { stack += Nav.Trip(it) }
                Screen.FUEL -> FuelScreen(::back); Screen.DIAG -> DiagScreen(::back); Screen.SENSORS -> SensorsScreen(::back); Screen.PILOT -> PilotScreen(::back, { stack += Nav.Join }) { stack += Nav.Search }
                Screen.PRESETS -> PresetsScreen(::back); Screen.LINK -> LinkScreen(::back); Screen.SETTINGS -> SettingsScreen(::back) { stack += Nav.Join }
                Screen.ALERTS -> AlertsScreen(::back) { stack += Nav.To(it) }
            }
        }
    } }
}
