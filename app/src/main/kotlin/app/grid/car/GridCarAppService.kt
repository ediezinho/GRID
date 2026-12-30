package app.grid.car

import android.app.Presentation
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.util.Log
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.*
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.grid.GridApp
import app.grid.R
import app.grid.darkFor
import app.grid.drive.DriveService
import app.grid.ui.Dashboard
import app.grid.ui.GridTheme
import app.grid.ui.LocalColors
import kotlinx.coroutines.launch
import kotlin.math.abs

/** PITDASH no Android Auto. Entra na vaga do app de mapa, então a música segue tocando ao lado. */
class GridCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    override fun onCreateSession(info: SessionInfo): Session = GridSession()
}

class GridSession : Session() {
    private val dark = mutableStateOf(true)

    override fun onCreateScreen(intent: Intent): Screen {
        dark.value = carContext.isDarkMode
        val g = GridApp.graph
        g.inCar = true; g.drive.start(); DriveService.keepAlive(carContext)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) { g.inCar = false; if (!g.onScreen && !DriveService.busy(g)) g.drive.stop() }
        })
        val renderer = DashRenderer(carContext, lifecycle, dark)
        return DashScreen(carContext, renderer)
    }

    override fun onCarConfigurationChanged(newConfiguration: Configuration) { dark.value = carContext.isDarkMode }
}

class DashScreen(ctx: CarContext, private val r: DashRenderer) : Screen(ctx) {
    private fun btn(icon: Int, f: () -> Unit) = Action.Builder().setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, icon)).build()).setOnClickListener(f).build()

    override fun onGetTemplate(): Template = NavigationTemplate.Builder()
        .setActionStrip(ActionStrip.Builder().addAction(btn(R.drawable.ic_prev) { r.turn(-1) }).addAction(btn(R.drawable.ic_next) { r.turn(1) }).build())
        .setMapActionStrip(ActionStrip.Builder().addAction(Action.PAN).build())
        .build()
}

/**
 * Desenha o mesmo painel Compose do celular na superfície que o Android Auto entrega, por meio de uma tela virtual.
 * O tamanho muda quando o motorista troca o formato (cheio, dividido, coluna) e o painel se rearruma sozinho.
 */
class DashRenderer(private val car: CarContext, private val lifecycle: Lifecycle, private val dark: State<Boolean>) : SurfaceCallback, DefaultLifecycleObserver {
    private var display: VirtualDisplay? = null
    private var screen: Presentation? = null
    private var owner: Owner? = null
    private val area = mutableStateOf<Rect?>(null)
    private val count = mutableIntStateOf(1)
    private val pager = object : PagerState(0) { override val pageCount get() = count.intValue }
    private var pulled = 0f
    internal val drawing get() = screen != null

    init { lifecycle.addObserver(this) }

    override fun onCreate(owner: LifecycleOwner) { car.getCarService(AppManager::class.java).setSurfaceCallback(this) }
    override fun onDestroy(owner: LifecycleOwner) = release()

    override fun onSurfaceAvailable(c: SurfaceContainer) {
        release()
        val s = c.surface ?: return
        if (c.width <= 0 || c.height <= 0) return
        try {
            val vd = car.getSystemService(DisplayManager::class.java).createVirtualDisplay("PITDASH", c.width, c.height, c.dpi, s, 0) ?: return
            display = vd
            val o = Owner().also { owner = it }
            val g = GridApp.graph
            val view = ComposeView(car).apply {
                setViewTreeLifecycleOwner(o); setViewTreeSavedStateRegistryOwner(o)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    val st by g.store.state.collectAsState()
                    GridTheme(g, st.accent, darkFor(g, st.theme, dark.value)) {
                        val a = area.value; val d = LocalDensity.current
                        // Respeita a área livre: a barra do Android Auto e os botões cobrem parte da superfície.
                        val pad = if (a == null || a.isEmpty) Modifier else with(d) {
                            Modifier.padding(a.left.coerceAtLeast(0).toDp(), a.top.coerceAtLeast(0).toDp(), (c.width - a.right).coerceAtLeast(0).toDp(), (c.height - a.bottom).coerceAtLeast(0).toDp())
                        }
                        Box(Modifier.fillMaxSize().background(LocalColors.current.bg).then(pad)) { Dashboard(pager, {}, {}, car = true) { count.intValue = it } }
                    }
                }
            }
            screen = Presentation(car, vd.display).apply { setContentView(view); show() }
            o.resume()
        } catch (e: Exception) { Log.e("PITDASH", "painel no carro", e); release() }
    }

    override fun onVisibleAreaChanged(r: Rect) { area.value = Rect(r) }
    override fun onSurfaceDestroyed(c: SurfaceContainer) { release(); runCatching { c.surface?.release() } }

    override fun onScroll(dx: Float, dy: Float) { if (abs(dx) > abs(dy)) { pulled += dx; if (abs(pulled) > 160) { turn(if (pulled > 0) 1 else -1); pulled = 0f } } }
    override fun onFling(vx: Float, vy: Float) { if (abs(vx) > abs(vy) && abs(vx) > 500) { pulled = 0f; turn(if (vx < 0) 1 else -1) } }

    fun turn(d: Int) { val o = owner ?: return; val n = pager.pageCount; if (n > 0) o.scope?.launch { pager.animateScrollToPage((pager.currentPage + d + n) % n) } }

    private fun release() {
        owner?.destroy(); owner = null
        runCatching { screen?.dismiss() }; screen = null
        runCatching { display?.release() }; display = null
    }

    /** Dono do ciclo de vida que o Compose exige e que uma Presentation não tem. */
    private class Owner : SavedStateRegistryOwner {
        private val reg = LifecycleRegistry(this)
        private val ctl = SavedStateRegistryController.create(this).apply { performRestore(null as Bundle?) }
        override val lifecycle: Lifecycle get() = reg
        override val savedStateRegistry: SavedStateRegistry get() = ctl.savedStateRegistry
        var scope: kotlinx.coroutines.CoroutineScope? = null; private set
        fun resume() { reg.currentState = Lifecycle.State.RESUMED; scope = kotlinx.coroutines.CoroutineScope(lifecycleScope.coroutineContext + androidx.compose.ui.platform.AndroidUiDispatcher.Main) }
        fun destroy() { if (reg.currentState != Lifecycle.State.INITIALIZED) reg.currentState = Lifecycle.State.DESTROYED }
    }
}
