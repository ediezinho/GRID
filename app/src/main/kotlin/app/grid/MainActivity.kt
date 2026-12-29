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
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.grid.core.geo.Geo
import app.grid.core.model.ThemeMode
import app.grid.core.model.TripMeta
import app.grid.core.race.Route
import app.grid.drive.DriveService
import app.grid.ui.*
import app.grid.update.Updater
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { DriveService.start(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val g = GridApp.graph
        setContent { App(g) }
        lifecycleScope.launch { g.store.state.map { it.keepScreenOn }.distinctUntilChanged().collect { on -> if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
        // Grava em vídeo só com o app aberto: o Android não deixa iniciar a câmera em segundo plano.
        lifecycleScope.launch { combine(g.drive.tripFlow, g.store.state.map { it.autoRecord to it.recordCamera }.distinctUntilChanged()) { t, (a, c) -> Triple(t != null, a, c) }.collectLatest { (trip, auto, cam) ->
            if (auto && trip && !g.drive.demo) { g.camera.startRecording(cam); delay(500); DriveService.start(this@MainActivity) } else if (auto && !trip && g.camera.recording.value) g.camera.stopRecording()
        } }
        val need = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_CONNECT); add(Manifest.permission.BLUETOOTH_SCAN) }
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (need.isNotEmpty() && savedInstanceState == null) ask.launch(need.toTypedArray())
        if (savedInstanceState == null) { Updater.check(this, g.scope, silent = true); g.scope.launch { g.tiles.trim() }; receive(intent) }
    }

    override fun onStart() { super.onStart(); DriveService.start(this) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }
    override fun onStop() { GridApp.graph.store.flush(); super.onStop() }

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
    private fun receive(i: Intent?) { val u = i?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return; lifecycleScope.launch { imported.value = importUri(this@MainActivity, GridApp.graph, u) } }

    @Composable
    private fun App(g: Graph) {
        val s by g.store.state.collectAsState()
        val dark = darkFor(g, s.theme, isSystemInDarkTheme())
        LaunchedEffect(dark) { WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
        GridTheme(g, s.accent, dark) {
            Root(g)
            imported.value?.let { m -> Sheet("Importado", { imported.value = null }) { androidx.compose.material3.Text(m) } }
        }
    }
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

private sealed interface Nav { data object Home : Nav; data object Menu : Nav; data class To(val s: Screen) : Nav; data class Trip(val t: TripMeta) : Nav; data class Course(val r: Route) : Nav }

@Composable
fun Root(g: Graph) {
    val stack = remember { mutableStateListOf<Nav>(Nav.Home) }
    val s by g.store.state.collectAsState()
    val pager = rememberPagerState { g.store.state.value.pages.size }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    BackHandler(stack.size > 1) { back() }
    AnimatedContent(stack.last(), transitionSpec = {
        val fwd = if (initialState == Nav.Home || targetState !is Nav.Home && targetState != Nav.Menu) 1 else -1
        (slideInHorizontally(tween(220)) { it / 8 * fwd } + fadeIn(tween(180))) togetherWith (slideOutHorizontally(tween(180)) { -it / 10 * fwd } + fadeOut(tween(120)))
    }, label = "nav") { n ->
        when (n) {
            Nav.Home -> Dashboard(pager, { stack += Nav.Menu }, { stack += Nav.To(Screen.LINK) }, hud = s.mirrorHud)
            Nav.Menu -> MenuScreen(::back) { stack += Nav.To(it) }
            is Nav.Trip -> TripScreen(n.t, ::back)
            is Nav.Course -> RouteScreen(n.r, ::back) { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
            is Nav.To -> when (n.s) {
                Screen.ROUTES -> RoutesScreen(::back) { stack += Nav.Course(it) }; Screen.TRIPS -> TripsScreen(::back) { stack += Nav.Trip(it) }
                Screen.FUEL -> FuelScreen(::back); Screen.DIAG -> DiagScreen(::back); Screen.SENSORS -> SensorsScreen(::back); Screen.PILOT -> PilotScreen(::back)
                Screen.PRESETS -> PresetsScreen(::back); Screen.LINK -> LinkScreen(::back); Screen.SETTINGS -> SettingsScreen(::back)
            }
        }
    }
}
