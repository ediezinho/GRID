package app.grid

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.grid.core.dash.Defaults
import app.grid.core.model.*
import app.grid.core.obd.*
import app.grid.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.sin
import app.grid.data.GridJson
import kotlin.test.assertEquals

/** Card de análise: os quatro desenhos em vários tamanhos, as opções e a escolha dos sensores. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w1024dp-h600dp-land-mdpi")
class ChartTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val g by lazy { Graph(RuntimeEnvironment.getApplication(), object : app.grid.map.TileStore(File("/nao-existe")) { override fun load(z: Int, x: Int, y: Int) = ByteArray(0) }) }
    private val five = listOf(S.RPM, S.V, S.THROTTLE, S.LOAD, S.COOLANT)
    private val eight = five + listOf(S.VOLT, S.BOOST, S.IAT)

    private fun feed() {
        val t = g.drive.now()
        val base = mapOf(S.RPM to (3600.0 to 1900.0), S.V to (78.0 to 38.0), S.THROTTLE to (38.0 to 30.0), S.LOAD to (55.0 to 25.0), S.COOLANT to (91.0 to 2.0), S.VOLT to (14.1 to 0.3), S.BOOST to (-0.35 to 0.3), S.IAT to (34.0 to 4.0))
        base.entries.forEachIndexed { k, (id, b) -> for (i in 0..300) g.drive.telemetry.publish(id, b.first + b.second * sin(i / (16.0 + k * 3) + k), t - 60000 + i * 200L) }
        g.drive.engine.setState(ObdState.Online("Leitor OBD2 v1.5", "ISO 9141-2", (0..0x20).toSet()))
    }
    private fun card(id: String, k: ChartKind, s: List<String>, w: Int, h: Int, f: CardSpec.() -> CardSpec = { this }) = CardSpec(id, CardType.CHART, sensors = s, chart = k, w = w, h = h).f()
    private fun pages(vararg c: CardSpec) { feed(); g.store.update { it.copy(onboarded = true, pages = listOf(DashPage("p", "Análise", c.toList()))) } }
    private fun save(name: String) {
        repeat(12) { rule.mainClock.advanceTimeBy(200); rule.runOnIdle { }; Thread.sleep(40) }
        val v = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView ?: rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        System.getProperty("grid.shots")?.let { d -> File(d).mkdirs(); File(d, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    private fun shot(name: String, dark: Boolean = true, accent: Long = 0xFFE10600, content: @Composable () -> Unit) { rule.mainClock.autoAdvance = false; rule.setContent { GridTheme(g, accent, dark) { content() } }; save(name) }
    private fun tap(m: SemanticsMatcher) { rule.onAllNodes(m and hasClickAction())[0].performSemanticsAction(SemanticsActions.OnClick); rule.runOnIdle { }; repeat(6) { rule.mainClock.advanceTimeBy(150) } }
    @Composable private fun Dash() = g.store.state.collectAsState().value.let { s -> Dashboard(rememberPagerState(0) { s.pages.size }, {}, {}, false) }
    private fun now() = g.store.state.value.pages[0].cards[0]

    @Test fun central() { pages(card("a", ChartKind.RADAR, five, 4, 4), card("b", ChartKind.LINE, five.take(4), 4, 4), card("c", ChartKind.COLUMN, five, 4, 4), card("d", ChartKind.BAR, five, 4, 2), card("e", ChartKind.BAR, five.take(3), 2, 2)); shot("80_central") { Dash() } }
    @Test fun centralClaro() { pages(card("a", ChartKind.RADAR, eight, 6, 8) { copy(mean = true) }, card("b", ChartKind.LINE, eight, 6, 8)); shot("81_central_claro", false, 0xFF2E36FF) { Dash() } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun celular() { pages(card("a", ChartKind.RADAR, five, 4, 4) { copy(mean = true) }, card("b", ChartKind.LINE, five.take(4), 4, 4)); shot("82_celular") { Dash() } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun celularClaro() { pages(card("a", ChartKind.COLUMN, eight, 4, 4) { copy(mean = true) }, card("b", ChartKind.BAR, eight, 4, 4) { copy(mean = true) }); shot("83_celular_claro", false, 0xFF2E36FF) { Dash() } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun pequenos() { pages(*ChartKind.entries.map { card(it.name, it, five, 2, 2) }.toTypedArray(), card("x", ChartKind.RADAR, five.take(2), 2, 2), card("y", ChartKind.BAR, emptyList(), 2, 2)); shot("84_pequenos", accent = 0xFF00D5C0) { Dash() } }
    @Test @Config(qualifiers = "w280dp-h480dp-port-mdpi") fun coluna() { pages(card("a", ChartKind.RADAR, eight, 4, 4)); shot("85_coluna") { Dash() } }

    @Test @Config(qualifiers = "w411dp-h1500dp-port-xhdpi") fun editor() {
        pages(card("a", ChartKind.RADAR, five, 4, 4))
        shot("86_editor") { CardEditor("p", g.store.state.collectAsState().value.pages[0].cards[0]) {} }
        for (k in ChartKind.entries.reversed()) { tap(hasText(k.label)); assertEquals(k, now().chart) }
        tap(hasText("5 sensores")); save("87_escolha")
        tap(hasText("Borboleta")); tap(hasText("Usar 4 sensores")); assertEquals(five - S.THROTTLE, now().sensors)
        tap(hasText("Linhas")); save("88_editor_linhas")
    }

    /** O limite trava os demais, e desmarcar libera. */
    @Test @Config(qualifiers = "w411dp-h3000dp-port-xhdpi") fun limite() {
        feed(); var out: List<String>? = null
        shot("89_limite", false, 0xFF2E36FF) { ChartSensors(eight, {}) { out = it } }
        rule.onAllNodes(hasText("Avanço de ignição"))[0].assertIsNotEnabled()
        tap(hasText("Borboleta")); rule.onAllNodes(hasText("Avanço de ignição"))[0].assertIsEnabled()
        tap(hasText("Avanço de ignição")); tap(hasText("Usar 8 sensores")); assertEquals(eight - S.THROTTLE + S.TIMING, out)
    }

    @Test @Config(qualifiers = "w411dp-h1500dp-port-xhdpi") fun adicionar() {
        feed(); var out: CardSpec? = null
        shot("90_adicionar") { AddCard({}) { out = it } }
        tap(hasText("Análise")); tap(hasText("Usar 5 sensores")); assertEquals(CardType.CHART, out!!.type); assertEquals(five, out!!.sensors)
    }

    /** Trocar de desenho e de sensores com o painel aberto não derruba nem deixa sensor preso na leitura. */
    @Test fun trocas() {
        pages(card("a", ChartKind.RADAR, five, 4, 4)); rule.mainClock.autoAdvance = false; rule.setContent { GridTheme(g, 0xFFE10600, true) { Dash() } }
        for (k in ChartKind.entries + ChartKind.RADAR) for (l in listOf(eight, five.take(1), emptyList(), listOf("sumiu", S.RPM, S.RPM), five.reversed())) { g.store.updateCard("p", "a") { it.copy(chart = k, sensors = l) }; repeat(3) { rule.mainClock.advanceTimeBy(150); rule.runOnIdle { } } }
    }

    /** O card de análise vai e volta no arquivo, e um desenho que esta versão não conhece vira o padrão. */
    @Test fun cardDeAnaliseNoArquivo() {
        val c = CardSpec("x", CardType.CHART, sensors = listOf(S.RPM, S.V, "sumiu"), chart = ChartKind.BAR, seconds = 30, mean = true)
        assertEquals(c, GridJson.decodeFromString<CardSpec>(GridJson.encodeToString(CardSpec.serializer(), c)))
        assertEquals(ChartKind.RADAR, GridJson.decodeFromString<CardSpec>("""{"id":"y","type":"CHART","chart":"PIZZA"}""").chart)
        assertEquals(emptyList(), GridJson.decodeFromString<CardSpec>("""{"id":"z","sensor":"rpm"}""").sensors)
    }

    /** Em qualquer tamanho e quantidade: nomes dentro do card, sem encostar uns nos outros, e um radar que ainda dá para ler. */
    @Test fun radarSempreCabe() {
        var named = 0
        for (n in 3..8) for ((w, h) in listOf(156f to 170f, 180f to 200f, 260f to 180f, 360f to 320f, 600f to 260f, 300f to 560f, 980f to 460f)) {
            fun box(x: Float, y: Float) = androidx.compose.ui.geometry.Size(x, y)
            val long = planRadar(box(w, h), List(n) { box(minOf(w * 0.36f, 50f + 9 * (it % 4)), 28f) }, 7f); if (long != null) named++
            val p = long ?: planRadar(box(w, h), List(n) { box(30f, 27f) }, 5f) ?: error("$n em ${w}x$h não coube nem com ícones")
            p.boxes.forEachIndexed { i, b -> check(b.left >= -0.5f && b.top >= -0.5f && b.right <= w + 0.5f && b.bottom <= h + 0.5f) { "$n em ${w}x$h: $b" }; for (k in 0 until i) check(!b.overlaps(p.boxes[k])) { "$n em ${w}x$h: $i e $k" } }
            check(p.r >= minOf(w, h) * 0.17f) { "$n em ${w}x$h: raio ${p.r}" }
        }
        check(named >= 30) { "nomes em só $named de 42" }
    }

    private fun later() = org.robolectric.shadows.ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS)
    /** O estado da barra vale para o app todo: tira o que outro teste deixou. */
    private fun calm() { rule.runOnIdle { Bars.field(true); Bars.field(false) }; later(); check(!Bars.typing) }

    /** A barra de status volta com o campo em foco e sai depois que ninguém mais digita, mesmo fechando a janela com o campo aberto. */
    @Test fun barraEnquantoDigita() {
        val two = androidx.compose.runtime.mutableStateOf(true)
        rule.setContent { GridTheme(g, 0xFFE10600, true) { androidx.compose.foundation.layout.Column { Field("A", "", {}); if (two.value) Field("B", "", {}) } } }
        fun typing() = rule.runOnIdle { Bars.typing }
        calm()
        rule.onNodeWithText("A").performClick(); check(typing()); rule.onNodeWithText("B").performClick(); check(typing())
        later(); check(typing()) { "trocar de campo não pode esconder a barra" }
        two.value = false; rule.waitForIdle(); later(); check(!typing()) { "sem campo a tela cheia volta" }
    }

    /** O campo dentro de uma janela traz a barra nela, mesmo depois de uma limpeza de memória. */
    @Test fun barraNaJanela() {
        calm(); val asked = ArrayList<Boolean>()
        rule.setContent { GridTheme(g, 0xFFE10600, true) { Sheet("Teste", {}) { Field("A", "", {}) } } }; rule.waitForIdle()
        val root = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        repeat(3) { System.gc(); System.runFinalization(); Thread.sleep(50) }
        fun shown() = rule.runOnIdle { root.rootWindowInsets.isVisible(android.view.WindowInsets.Type.statusBars()) }
        asked += shown(); rule.onNodeWithText("A").performClick(); asked += shown()
        assertEquals(listOf(false, true), asked)
    }
}
