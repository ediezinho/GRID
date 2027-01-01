package app.grid

import android.graphics.Bitmap
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.grid.core.dash.Defaults
import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import app.grid.core.model.*
import app.grid.core.obd.*
import app.grid.core.race.Route
import app.grid.core.race.Run
import app.grid.core.telemetry.AccelResult
import app.grid.core.telemetry.ShiftAdvice
import app.grid.core.telemetry.ShiftState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import app.grid.data.GridJson
import app.grid.drive.AccelMark
import app.grid.drive.DemoTrack
import app.grid.drive.Fix
import app.grid.map.TileStore
import app.grid.share.*
import androidx.compose.ui.test.performTextInput
import app.grid.ui.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Monta cada tela com dados plausíveis. Falha se qualquer uma quebrar; com -Dgrid.shots=PASTA também salva as imagens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w1024dp-h600dp-land-mdpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private lateinit var g: Graph

    @Before fun setup() {
        g = Graph(ApplicationProvider.getApplicationContext(), object : TileStore(File("/nao-existe")) {
            override fun load(z: Int, x: Int, y: Int) = javaClass.getResourceAsStream("/tiles/$z-$x-$y.mvt")?.readBytes() ?: ByteArray(0)
        })
        val car = SimCar(DemoTrack.path); repeat(1100) { car.step(0.05); if (it % 5 == 0 && car.speed > 0) g.drive.addTrail(Fix(car.position, car.speed, car.heading, 740.0, 3.0, it.toLong())) }
        val t = g.drive.now()
        g.drive.onFix(Fix(car.position, 96.0, car.heading, 742.0, 3.0, t))
        g.drive.publishG(-0.31, 0.18, t)
        mapOf(S.RPM to 4246.0, S.SPEED to 96.0, S.V to 96.0, S.THROTTLE to 40.4, S.COOLANT to 91.0, S.MAP to 78.0, S.BOOST to -0.23, S.POWER to 74.0, S.TORQUE to 12.4, S.LPH to 8.1, S.LOAD to 62.0, S.VOLT to 14.1,
            S.TRIP_KM to 18.4, S.TRIP_KML to 11.2, S.TRIP_COST to 10.19, S.TRIP_AVG to 47.0, S.TOP_SPEED to 131.0, S.TRIP_TIME to 24.0, S.IAT to 34.0, S.TIMING to 28.0).forEach { (k, v) -> g.drive.telemetry.publish(k, v, t) }
        for (i in 0..200) g.drive.telemetry.publish(S.KML, 11.0 + 5 * Math.sin(i / 14.0) + 2 * Math.sin(i / 5.0), t - 60000 + i * 300L)
        g.drive.engine.setState(ObdState.Online("Leitor OBD2 v1.5", "ISO 9141-2", (0..0x20).toSet()))
        g.drive._accel.value = listOf(Triple("0-100", 11.24, true), Triple("0-60", 5.1, false), Triple("60-100", 6.9, true)).associate { (k, s, r) -> k to AccelMark(AccelResult(k, s, 0), r, if (r) null else 0.2) }
        val marks = mapOf("0-100" to AccelResult("0-100", 11.24, 1767100000000), "402m" to AccelResult("402m", 18.1, 1767100000000))
        g.store.update { it.copy(onboarded = true, theme = ThemeMode.DARK, profile = it.profile.copy(name = "Piloto", topSpeed = 172.0, totalKm = 1240.0, best = marks)).let { s -> Garage.edit(s, s.car.id) { c -> c.copy(topSpeed = 172.0, km = 1240.0, best = marks) } } }
    }

    private fun shot(name: String, dark: Boolean = true, accent: Long = 0xFF00D5C0, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { GridTheme(g, accent, dark) { content() } }
        repeat(12) { rule.mainClock.advanceTimeBy(200); Thread.sleep(60) }
        val view = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView ?: rule.activity.window.decorView
        val img = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(img)) }
        check(img.width > 100)
        System.getProperty("grid.shots")?.let { d -> File(d).mkdirs(); File(d, "$name.png").outputStream().use { img.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Composable private fun Dash(page: Int, car: Boolean = false) = g.store.state.collectAsState().value.let { s -> Dashboard(rememberPagerState(page) { s.pages.size }, {}, {}, car) }

    @Test fun painel() = shot("01_painel") { Dash(0) }
    @Test fun performance() = shot("02_performance", accent = 0xFFFFD600) { Dash(1) }
    @Test fun mapa() = shot("03_mapa") { Dash(2) }
    @Test fun consumo() = shot("04_consumo", accent = 0xFF2E9BFF) { Dash(3) }
    @Test fun camera() = shot("05_camera") { Dash(4) }
    @Test fun claro() { g.store.applyPreset(Defaults.presets()[2]); shot("06_claro", dark = false, accent = 0xFFE10600) { Dash(1) } }
    @Test fun noite() { g.store.applyPreset(Defaults.presets()[1]); shot("07_noite", accent = 0xFFFFD600) { Dash(0) } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun celular() = shot("08_celular") { Dash(0) }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun celularClaro() = shot("09_celular_claro", false, 0xFFE10600) { Dash(1) }
    @Test @Config(qualifiers = "w520dp-h480dp-mdpi") fun autoMeiaTela() = shot("10_auto_dividido") { Dash(0, true) }
    @Test @Config(qualifiers = "w280dp-h480dp-port-mdpi") fun autoColuna() = shot("11_auto_coluna") { Dash(0, true) }
    private fun ell(notch: Notch, edit: Boolean = false) { val p = Defaults.cockpit().pages; g.store.update { s -> s.copy(pages = p.map { x -> x.copy(cards = x.cards.map { if (it.isL) it.copy(notch = notch) else it }) } + DashPage("z", "Vazio", listOf(CardSpec("q", sensor = S.V, viz = Viz.ELL, w = 6, h = 6, notch = notch)))) } }
    @Test fun cockpit() { ell(Notch.BR); shot("33_cockpit", accent = 0xFF2E9BFF) { Dash(0) } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun cockpitCelular() { ell(Notch.BR); shot("34_cockpit_celular", accent = 0xFF2E9BFF) { Dash(0) } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun cockpitRota() { ell(Notch.TL); shot("35_cockpit_rota", dark = false, accent = 0xFFE10600) { Dash(1) } }
    @Test fun cockpitVazio() { ell(Notch.BL); shot("36_l_vazio", accent = 0xFFFFD600) { Dash(2) } }
    @Test fun cockpitTopo() { ell(Notch.TR); shot("37_l_normal", dark = false) { Dash(0) } }
    @Test @Config(qualifiers = "w280dp-h480dp-port-mdpi") fun cockpitColuna() { ell(Notch.BR); shot("38_l_coluna") { Dash(0, true) } }
    /** Tetris com o dedo: entra no canto livre do L, troca de lugar com quem está lá e o editor tira. */
    @Test fun arrastarParaDentroDoL() {
        fun n(id: String) = CardSpec(id, sensor = S.V, viz = Viz.NUMBER, w = 6, h = 2)
        g.store.update { it.copy(pages = listOf(DashPage("p", "T", listOf(CardSpec("L", sensor = S.RPM, viz = Viz.ELL, w = 6, h = 4), n("a"), n("b"))))) }
        rule.setContent { GridTheme(g, 0xFF00D5C0, true) { Dash(0) } }; rule.waitForIdle()
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Editar painel")).performClick(); rule.waitForIdle()
        fun inside(id: String) = g.store.state.value.pages[0].cards.first { it.id == id }.inside
        // Página de 1014 x ~538, com 8 linhas de ~90: o L ocupa as 4 primeiras e os cards vêm logo abaixo.
        fun drag(x0: Float, y0: Float, x1: Float, y1: Float) { rule.onAllNodes(androidx.compose.ui.test.isRoot())[0].performTouchInput { down(androidx.compose.ui.geometry.Offset(x0, y0)); for (i in 1..10) moveTo(androidx.compose.ui.geometry.Offset(x0 + (x1 - x0) * i / 10, y0 + (y1 - y0) * i / 10)); up() }; rule.waitForIdle() }
        check(inside("a") == null); drag(200f, 480f, 600f, 300f); check(inside("a") == "L") { "a não entrou: ${g.store.state.value.pages}" }
        drag(200f, 480f, 600f, 300f); check(inside("b") == "a" || inside("b") == "L" && inside("a") == null) { "b deveria trocar com a: ${g.store.state.value.pages}" }
        g.store.removeCard("p", "L"); rule.waitForIdle(); check(g.store.state.value.pages[0].cards.size == 2)
    }
    @Test fun menu() = shot("12_menu") { MenuScreen({}, {}) }
    @Test fun ajustes() = shot("13_ajustes") { SettingsScreen({}) }
    @Test fun piloto() = shot("14_piloto") { PilotScreen({}) }
    @Test fun diagnostico() = shot("15_diag") { DiagScreen({}) }
    @Test fun sensores() = shot("16_sensores") { SensorsScreen({}) }
    @Test fun combustivel() { val p1 = g.store.state.value.car.id; g.store.update { it.copy(fuel = listOf(FuelEntry("a", 1766000000000, 120400.0, 41.2, 6.19, station = "Shell", carId = p1), FuelEntry("b", 1766900000000, 120861.0, 40.1, 6.24, carId = p1))) }; shot("17_combustivel") { FuelScreen({}) } }
    @Test fun conexao() = shot("18_conexao") { LinkScreen({}) }
    @Test fun presets() = shot("19_presets") { PresetsScreen({}) }

    private val route = Route("r", "Interlagos", "Piloto", 0, DemoTrack.path, true)
    private fun run(id: String, who: String, ms: Long) = Run(id, "r", who, "Honda Civic 2001", 1766900000000, ms, listOf(0f, 4307f), listOf(0, ms.toInt()), listOf(0f, 148f))
    @Test fun percurso() { g.store.saveRoute(route); g.store.saveRun(run("1", "Piloto", 141230)); g.store.saveRun(run("2", "Rafa", 143900)); shot("20_percurso") { RouteScreen(route, {}, {}) } }
    @Test fun corrida() { g.store.saveRun(run("1", "Piloto", 141230)); g.drive.arm(route); g.drive.race.value = app.grid.core.race.RaceStatus(app.grid.core.race.RacePhase.RUNNING, 62340, -840, 0.46f, ghost = GeoPoint(-23.7020, -46.6983)); shot("21_corrida") { Dash(2) } }

    private fun trip(): TripMeta {
        val car = SimCar(DemoTrack.path); val f = g.store.tripFile("1766900000000"); f.parentFile!!.mkdirs()
        f.bufferedWriter().use { w -> for (i in 0 until 170) { repeat(20) { car.step(0.05) }; w.write(TripPoint(i * 1000, car.position.lat, car.position.lon, car.speed.toFloat(), car.rpm.toFloat(), car.map.toFloat(), car.throttle.toFloat(), 90f, 9f, 60f, 12f).encode()); w.newLine() } }
        return TripMeta("1766900000000", 1766900000000, 1766900170000, 4.3, 0.61, 3.78, 141.0, 91.0, listOf(AccelResult("0-100", 11.24, 0), AccelResult("0-60", 5.1, 0)))
    }
    @Test fun trajetoMapa() { val m = trip(); shot("22_trajeto") { TripScreen(m) {} } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun percursos() { g.store.saveRoute(route); shot("23_percursos") { RoutesScreen({}, {}) } }

    private fun trips(): List<TripMeta> {
        val now = System.currentTimeMillis(); val h = 3_600_000L; val a = AccelResult("0-100", 11.24, 0)
        val l = listOf(trip().copy(id = "1766900000000", startedAt = now - 30 * h, endedAt = now - 30 * h + 1_500_000, name = "Interlagos com a galera", favorite = true, km = 24.3, liters = 2.4, cost = 14.88),
            TripMeta("t2", now - 27 * h, now - 27 * h + 900_000, 8.2, 0.9, 5.6, 88.0, 33.0), TripMeta("t3", now - 25 * h, now - 25 * h + 2_400_000, 31.0, 2.6, 16.1, 121.0, 47.0, listOf(a), name = "Volta pra casa"),
            TripMeta("t4", now - 200 * h, now - 199 * h, 74.0, 6.1, 37.8, 132.0, 71.0), TripMeta("t5", now - 500 * h, now - 499 * h, 12.0, 1.3, 8.1, 92.0, 28.0, demo = true))
        g.store.trips.value = l; return l
    }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun trajetos() { trips(); shot("40_trajetos") { TripsScreen({}) {} } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-mdpi") fun trajetosAbrirBuscarFavoritar() {
        trips(); val out = ArrayList<Any>(); rule.setContent { GridTheme(g, 0xFF00D5C0, true) { TripsScreen({}, { out.add(it) }) { out.add(it) } } }
        fun has(t: String) = rule.onAllNodes(androidx.compose.ui.test.hasText(t, substring = true)).fetchSemanticsNodes().isNotEmpty()
        check(!has("Volta pra casa")) { "o dia começa fechado" }
        val day = app.grid.core.trip.TripLog.days(g.store.trips.value)[0]
        rule.onNode(androidx.compose.ui.test.hasText(app.grid.core.trip.TripLog.dayName(day.at, System.currentTimeMillis()))).performClick(); rule.waitForIdle()
        check(has("Compartilhar o dia"))
        rule.onNode(androidx.compose.ui.test.hasText("Compartilhar o dia")).performClick(); check((out[0] as List<*>).size == day.trips.size)
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Buscar trajetos")).performTextInput("volta PRA"); rule.waitForIdle()
        check(has("Volta pra casa") && !has("Interlagos com")) { "a busca abre o dia e mostra só o que bate" }
        rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Favoritar"))[0].performClick(); rule.waitForIdle()
        check(g.store.trips.value.first { it.id == "t3" }.favorite)
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Limpar busca")).performClick(); rule.onNode(androidx.compose.ui.test.hasContentDescription("Só favoritos")).performClick(); rule.waitForIdle()
        check(has("Volta pra casa") && has("Interlagos com"))
        rule.onNode(androidx.compose.ui.test.hasText("Volta pra casa")).performClick(); check((out[1] as TripMeta).id == "t3")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun trajetoCelular() { trips(); val m = g.store.trips.value.first { it.favorite }; shot("41_trajeto_celular", accent = 0xFFE10600) { TripScreen(m) {} } }

    /** Foto falsa com céu e chão, só para ver o texto por cima de algo claro e escuro. */
    private fun fakePhoto() = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888).also { b -> android.graphics.Canvas(b).apply { drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 0f, 1200f, intArrayOf(0xFF8EC5FF.toInt(), 0xFFFFE3B0.toInt(), 0xFF6B7A5A.toInt(), 0xFF2B2F2A.toInt()), null, android.graphics.Shader.TileMode.CLAMP) }); drawCircle(640f, 330f, 90f, android.graphics.Paint().apply { color = 0xFFFFF6D8.toInt() }) } }
    private fun poster(name: String, s: PosterSpec, t: TripMeta = trip(), photo: Bitmap? = null, moves: Map<Piece, Move> = emptyMap()) {
        val p = Poster(s.copy(title = s.title.ifEmpty { "Interlagos com a galera" }, subtitle = "29 de dezembro de 2026  ·  Honda Civic 2001"), PosterData(listOf(t), listOf(g.store.tripPoints(t.id))), PosterType(rule.activity))
        val map = kotlinx.coroutines.runBlocking { p.paintMap(g.tiles) }; val b = p.render(map, moves, photo, Move()); check(b.width == s.format.w && b.height == s.format.h)
        for (r in p.places.values) check(r.left >= 0 && r.top >= 0 && r.right <= b.width && r.bottom <= b.height && r.height() > 20) { "$name: peça fora da imagem $r" }
        val l = p.places.values.toList(); for (i in l.indices) for (j in 0 until i) check(!android.graphics.RectF.intersects(l[i], l[j])) { "$name: peças sobrepostas ${p.places}" }
        System.getProperty("grid.shots")?.let { d -> File(d).mkdirs(); File(d, "$name.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 100, o) } }
    }
    private val six = ShareInfo.entries.take(6)
    @Test fun imagensDeTrajeto() {
        poster("50_story_mapa", PosterSpec(accent = 0xFF00D5C0.toInt(), hideEnds = false))
        poster("51_story_foto", PosterSpec(backdrop = Backdrop.PHOTO, pieces = setOf(Piece.LOGO, Piece.TITLE, Piece.STATS, Piece.ROUTE), accent = 0xFFFFD600.toInt(), hideEnds = false), photo = fakePhoto())
        poster("52_story_mapa_fundo", PosterSpec(backdrop = Backdrop.MAP, pieces = Piece.entries.toSet() - Piece.ROUTE, infos = six, accent = 0xFFE10600.toInt()))
        poster("53_post_grafico", PosterSpec(ShareFormat.POST, Backdrop.LIGHT, setOf(Piece.LOGO, Piece.TITLE, Piece.STATS, Piece.CHART, Piece.MAP), accent = 0xFF2E9BFF.toInt()))
        poster("54_quadrado_cor", PosterSpec(ShareFormat.SQUARE, Backdrop.COLOR, setOf(Piece.LOGO, Piece.TITLE, Piece.STATS, Piece.ROUTE), accent = 0xFFE10600.toInt()))
        poster("55_story_arrancada", PosterSpec(backdrop = Backdrop.PHOTO, pieces = setOf(Piece.LOGO, Piece.TITLE, Piece.STATS, Piece.ACCEL, Piece.CHART), chart = ChartOf.RPM), photo = fakePhoto())
        // Tudo ligado em todo formato e fundo, com título comprido: nada pode sair da imagem nem se sobrepor.
        for (f in ShareFormat.entries) for (b in Backdrop.entries) poster("59_tudo_${f}_$b".lowercase(), PosterSpec(f, b, Piece.entries.toSet(), ShareInfo.entries, "Um nome de trajeto bem comprido que com certeza não cabe em duas linhas inteiras da imagem", accent = 0xFFFFFFFF.toInt()))
        // Trajeto de um ponto só e sem GPS não derrubam.
        poster("60_vazio", PosterSpec(pieces = Piece.entries.toSet()), TripMeta("nada", 1, 2, 0.0, 0.0, 0.0, 0.0, 0.0))
    }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun compartilhar() { val m = trip(); shot("42_compartilhar") { ShareScreen(listOf(m), Piece.MAP, {}) } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun compartilharFoto() { val m = trip(); g.store.update { it.copy(share = ShareLook(ShareFormat.POST)) }; val p = Media(android.net.Uri.EMPTY, fakePhoto()); shot("43_compartilhar_foto", dark = false, accent = 0xFFE10600) { ShareScreen(listOf(m), Piece.CHART, {}, p) { it.copy(backdrop = Backdrop.PHOTO) } } }
    /** Depois de salvar uma imagem os botões voltam: dá para mudar algo e salvar outra. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun compartilharDuasVezes() {
        val m = trip(); rule.setContent { GridTheme(g, 0xFF00D5C0, true) { ShareScreen(listOf(m), Piece.MAP, {}) } }
        fun button() = rule.onNode(androidx.compose.ui.test.hasText("Salvar") and androidx.compose.ui.test.hasClickAction())
        fun ready() = runCatching { button().assertIsEnabled() }.isSuccess
        repeat(2) { rule.waitUntil(20_000) { ready() }; button().performClick(); rule.waitUntil(20_000) { ready() } }
    }
    @Test fun compartilharMultimidia() { val m = trip(); shot("44_compartilhar_mm") { ShareScreen(listOf(m), Piece.ACCEL, {}) } }

    @Test fun trajetoGraficos() { val m = trip(); shot("24_graficos") { val p = androidx.compose.runtime.remember { g.store.tripPoints(m.id) }; Frame("Gráficos", {}) { TripCharts(p, 70) {} } } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun editar() { val c = g.store.state.value.pages[0].cards[0]; shot("25_editor") { CardEditor("p1", c) {} } }

    /** Gesto de verdade, com leituras chegando no meio: a página tem que passar e voltar. */
    @Test fun paginasPassamComODedo() {
        lateinit var pager: androidx.compose.foundation.pager.PagerState
        rule.mainClock.autoAdvance = false
        rule.setContent { GridTheme(g, 0xFF00D5C0, true) { val s by g.store.state.collectAsState(); pager = rememberPagerState(0) { s.pages.size }; Dashboard(pager, {}, {}) } }
        rule.mainClock.advanceTimeBy(600)
        fun drag(from: Float, to: Float) {
            val root = rule.onAllNodes(androidx.compose.ui.test.isRoot())[0]
            root.performTouchInput { down(androidx.compose.ui.geometry.Offset(from, 300f)) }
            for (i in 1..12) { g.drive.telemetry.publish(S.RPM, 1000.0 + i * 300, g.drive.now()); root.performTouchInput { moveTo(androidx.compose.ui.geometry.Offset(from + (to - from) * i / 12, 300f), 40) }; rule.mainClock.advanceTimeBy(40) }
            root.performTouchInput { up() }; rule.mainClock.advanceTimeBy(1500)
        }
        drag(500f, 60f); kotlin.test.assertEquals(1, pager.currentPage, "arrasto pelo velocímetro")
        drag(300f, 520f); kotlin.test.assertEquals(0, pager.currentPage, "volta")
        drag(900f, 460f); kotlin.test.assertEquals(1, pager.currentPage, "arrasto pelo minimapa")
    }

    /** O logo é largo: em celular estreito ele encolhe em vez de passar por baixo dos botões, qualquer que seja o aviso do leitor. */
    @Test fun logoNaoEncostaNosBotoes() {
        rule.mainClock.autoAdvance = false
        val w = androidx.compose.runtime.mutableIntStateOf(1024)
        app.grid.drive.Drive::class.java.getDeclaredField("_tripId").apply { isAccessible = true }.let { @Suppress("UNCHECKED_CAST") (it.get(g.drive) as kotlinx.coroutines.flow.MutableStateFlow<String?>).value = "x" }
        rule.setContent { GridTheme(g, 0xFF00D5C0, true) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.width(w.intValue.dp)) { Dash(0) } } }
        fun at(m: androidx.compose.ui.test.SemanticsMatcher) = rule.onNode(m, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val desc = { t: String -> androidx.compose.ui.test.hasContentDescription(t) }
        for (width in listOf(320, 360, 411, 600, 720, 899, 900, 1024)) for (st in listOf(ObdState.Online("a", "b", emptySet()), ObdState.WaitingEcu("a"), ObdState.Idle, ObdState.Connecting("a"))) {
            w.intValue = width; g.drive.engine.setState(st); repeat(4) { rule.mainClock.advanceTimeBy(100); Thread.sleep(5) }
            val logo = at(desc("PITDASH")); val menu = at(desc("Menu")); val next = if (width > 560) at(androidx.compose.ui.test.hasText(" Trajeto  ")) else at(desc("Conexão OBD"))
            check(logo.left >= menu.right - 1 && logo.right <= next.left) { "$width dp, $st: logo $logo, depois vem $next" }
            check(logo.height >= 8) { "$width dp, $st: logo com ${logo.height}" }
        }
    }

    /** Reproduz a queda da 0.1.1: criar página pelo editor e pular para ela, apagar a última, trocar por preset menor. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-mdpi") fun criarEApagarPaginasNaoDerruba() {
        rule.mainClock.autoAdvance = false
        rule.setContent { GridTheme(g, 0xFF00D5C0, true) { Root(g) } }
        fun tick() { repeat(6) { rule.mainClock.advanceTimeBy(150) } }
        fun see(m: androidx.compose.ui.test.SemanticsMatcher) { repeat(40) { if (rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()) return; tick(); Thread.sleep(10) }; rule.onNode(m).assertExists() }
        fun tapOn(m: androidx.compose.ui.test.SemanticsMatcher) { see(m); rule.onNode(m).performClick(); tick() }
        val desc = { t: String -> androidx.compose.ui.test.hasContentDescription(t) }; val text = { t: String -> androidx.compose.ui.test.hasText(t) }
        for (i in 1..3) {
            tapOn(desc("Editar painel")); tapOn(desc("Páginas")); tapOn(text("Nova página"))
            see(text("Página vazia")); kotlin.test.assertEquals(5 + i, g.store.state.value.pages.size)
            tapOn(desc("Concluir edição"))
        }
        g.store.addCard(g.store.state.value.pages.last().id, CardSpec("novo", CardType.SHIFT, w = 4, h = 2)); see(desc("Configurar Troca de marcha"))
        repeat(4) { g.store.update { s -> s.copy(pages = s.pages.dropLast(1)) }; tick() }
        g.store.update { s -> s.copy(pages = s.pages + DashPage("z", "Z", emptyList())) }; tick()
        g.store.applyPreset(Defaults.presets()[1]); tick()
        g.store.update { s -> s.copy(pages = s.pages.take(1)) }; tick()
        see(desc("Editar painel"))
    }

    /** Trocar a câmera do card tem que fechar a antiga e abrir a nova na hora, mesmo com a antiga ainda abrindo. */
    @Test fun trocarDeCameraAbreANova() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        org.robolectric.Shadows.shadowOf(ctx).grantPermissions(android.Manifest.permission.CAMERA)
        val mgr = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.hardware.camera2.CameraManager::class.java))
        for (id in listOf("0", "1")) mgr.addCamera(id, org.robolectric.shadows.ShadowCameraCharacteristics.newCameraCharacteristics())
        val hub = app.grid.camera.CameraHub(ctx, g.store, g.scope); val a = Any(); val b = Any()
        fun surface() = android.view.Surface(android.graphics.SurfaceTexture(0))
        fun idle() { val t = Thread.getAllStackTraces().keys.filterIsInstance<android.os.HandlerThread>().filter { it.name == "camera" }; repeat(4) { t.forEach { org.robolectric.Shadows.shadowOf(it.looper).idle() } } }
        hub.attach(a, "0", surface()); idle(); kotlin.test.assertEquals("0", hub.active.value); kotlin.test.assertEquals("0", hub.opened)
        hub.detach(a); hub.attach(b, "1", surface()); idle(); kotlin.test.assertEquals("1", hub.opened, "troca")
        // Troca dupla sem esperar abrir.
        hub.detach(b); hub.attach(a, "0", surface()); hub.detach(a); hub.attach(b, "1", surface()); idle(); kotlin.test.assertEquals("1", hub.opened, "troca rápida")
        // Dois cards: ao fechar o ativo, o outro assume.
        hub.attach(a, "0", surface()); idle(); kotlin.test.assertEquals("0", hub.opened); hub.detach(a); idle(); kotlin.test.assertEquals("1", hub.opened, "o que ficou assume")
        hub.detach(b); idle(); kotlin.test.assertNull(hub.opened); kotlin.test.assertNull(hub.active.value)
    }

    @Test fun alertasGuardamFalhasEAmigos() {
        val al = g.alerts
        al.faults(listOf(Dtc("P0420", DtcKind.STORED), Dtc("P0171", DtcKind.PENDING)), true, false); check(al.list.value.size == 2)
        al.faults(listOf(Dtc("P0420", DtcKind.STORED)), true, false); check(al.list.value.size == 2 && al.list.value.single { it.key == "dtc:P0171" }.resolvedAt != null)
        al.faults(emptyList(), false, false); check(al.list.value.single { it.key == "dtc:P0420" }.resolvedAt == null) { "leitura sem resposta não prova que a falha sumiu" }
        al.post(AlertKind.CAR, "Quente", "", "heat"); al.post(AlertKind.CAR, "Quente", "", "heat"); check(al.list.value.count { it.key == "heat" } == 1)
        al.resolve("heat"); al.post(AlertKind.CAR, "Quente", "", "heat"); check(al.list.value.count { it.key == "heat" } == 2)
        // Amigo manda o mesmo percurso com tempo melhor que o meu.
        g.store.saveRoute(route); g.store.saveRun(run("meu", "Piloto", 141230))
        val mine = g.store.exportRoute(route); val theirs = mine.replace(g.store.state.value.profile.id, "outro").replace("Piloto", "Rafa").replace("\"meu\"", "\"dele\"").replace("141230", "139800")
        g.store.import(theirs, al)
        val f = al.list.value.filter { it.kind == AlertKind.FRIEND }; check(f.any { it.title == "Rafa bateu seu tempo" } && f.any { "Rafa entrou" in it.title }) { "$f" }
        g.store.import(theirs, al); check(al.list.value.count { it.kind == AlertKind.FRIEND } == 2) { "reimportar não repete" }
        al.readAll(); check(al.list.value.none { !it.read }); al.clear(); check(al.list.value.single().key == "dtc:P0420")
    }

    /** Sem carro e sem trajeto não há serviço, logo não há notificação. A demonstração também não conta. */
    @Test fun semTrajetoSemNotificacao() {
        GridApp.graph = g; g.drive.engine.setState(ObdState.Idle)
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>(); val sh = org.robolectric.Shadows.shadowOf(ctx)
        sh.grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.BLUETOOTH_CONNECT)
        app.grid.drive.DriveService.keepAlive(ctx); check(sh.nextStartedService == null)
        g.drive.engine.setState(ObdState.Online("Leitor OBD2", "ISO 9141-2", emptySet()))
        app.grid.drive.DriveService.keepAlive(ctx); check(sh.nextStartedService != null)
    }

    private fun someAlerts() {
        g.alerts.post(AlertKind.RECORD, "Novo recorde: 0 a 100", "11,24 s, 0,31 s mais rápido que antes"); g.alerts.post(AlertKind.FRIEND, "Rafa bateu seu tempo", "Interlagos: 2:19.80, −1,43 s em relação ao seu 2:21.23")
        g.alerts.post(AlertKind.CAR, "Motor esquentando: 106 °C", "Pare em local seguro e desligue o motor. Não abra o reservatório quente.", "heat"); g.alerts.resolve("heat")
        g.alerts.faults(listOf(Dtc("P0420", DtcKind.STORED), Dtc("P0171", DtcKind.PENDING)), true, false)
    }
    private fun friends() = g.store.update { s -> s.copy(friends = listOf("Rafa Lima", "Bia", "Caio Reis").map { n -> Friend(s.profile.copy(id = n, name = n), 1766900000000) }) }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun alertas() { someAlerts(); shot("26_alertas") { AlertsScreen({}, {}) } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun menuCelular() { someAlerts(); friends(); shot("27_menu_celular", accent = 0xFFE10600) { MenuScreen({}, {}) } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun menuClaro() { friends(); shot("28_menu_claro", dark = false) { MenuScreen({}, {}) } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun pilotoCelular() { friends(); shot("29_piloto_celular", accent = 0xFFFFD600) { PilotScreen({}) } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun trocaDeMarcha() = shot("30_marcha") { ShiftSheet() }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun trocaDeMarchaClara() = shot("31_marcha_clara", dark = false) { ShiftSheet() }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun carroSheet() { val car = g.store.state.value.car; shot("32_carro") { CarSheet(car) {} } }

    @Composable private fun ShiftSheet() = androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().background(LocalColors.current.bg).padding(12.dp), androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
        Logo(64.dp); Logo(20.dp)
        for ((st, h) in listOf(ShiftState(0.35f) to 100, ShiftState(0.8f) to 100, ShiftState(1f, ShiftAdvice.UP) to 170, ShiftState(0.05f, ShiftAdvice.DOWN) to 170))
            androidx.compose.foundation.layout.BoxWithConstraints(androidx.compose.ui.Modifier.fillMaxWidth().height(h.dp).background(LocalColors.current.card)) { ShiftView(st, 3180.0, maxWidth, maxHeight) }
    }

    @Test fun androidAutoDesenhaEmQualquerFormato() {
        GridApp.graph = g
        rule.runOnUiThread {
            val ctx = androidx.car.app.testing.TestCarContext.createCarContext(ApplicationProvider.getApplicationContext())
            val life = androidx.lifecycle.LifecycleRegistry.createUnsafe(rule.activity)
            val r = app.grid.car.DashRenderer(ctx, life, androidx.compose.runtime.mutableStateOf(true))
            app.grid.car.DashScreen(ctx, r).onGetTemplate()
            for ((w, h) in listOf(1280 to 720, 800 to 480, 460 to 720, 300 to 720)) {
                val c = androidx.car.app.SurfaceContainer(android.view.Surface(android.graphics.SurfaceTexture(0)), w, h, 160)
                r.onSurfaceAvailable(c); r.onVisibleAreaChanged(android.graphics.Rect(0, 40, w, h)); check(r.drawing) { "não abriu em ${w}x$h" }
                r.turn(1); r.onScroll(200f, 5f); r.onFling(-900f, 0f); r.onSurfaceDestroyed(c); check(!r.drawing)
            }
        }
    }

    /** App inteiro ligado ao leitor simulado, com o relógio acelerado: conexão, leitura, trajeto, arrancada e volta. */
    @Test fun voltaCompletaComAdaptadorSimulado() {
        val g = Graph(ApplicationProvider.getApplicationContext(), g.tiles)
        g.store.update { it.copy(adapter = Adapter(LinkKind.DEMO, "demo", "Demo")) }
        g.drive.show(S.RPM); g.drive.show(S.SPEED); g.drive.show(S.KML)
        g.drive.start(); g.drive.arm(route)
        var laps = 0
        for (i in 0 until 1300) {
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(250)); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20)
            if (g.drive.race.value?.last != null) { laps++; break }
        }
        check(g.drive.obd.value is ObdState.Online) { "estado ${g.drive.obd.value}" }
        check(laps == 1) { "não fechou a volta: ${g.drive.race.value}" }
        check(g.drive.race.value!!.last!!.timeMs in 100_000..260_000) { "volta de ${g.drive.race.value!!.last!!.timeMs} ms" }
        check((g.drive.telemetry.latest(S.TRIP_KML)?.value ?: 0.0) in 2.0..25.0)
        check(g.drive.tripFlow.value != null); g.drive.stop(); Thread.sleep(600)
        val t = g.store.trips.value.single(); check(t.demo && t.km > 3) { "$t" }
        // O gravador acorda a cada 500 ms reais, que aqui valem uns 6 s de volta.
        val p = g.store.tripPoints(t.id); check(p.size >= 15 && p.count { it.lat != null && it.rpm != null } > p.size / 2) { "${p.size} pontos" }
        check(g.store.state.value.profile.topSpeed == 0.0 && g.store.runs.value.isEmpty()) { "a demonstração mexeu nos recordes" }
    }

    // ---- garagem ----
    private val mobi = CarProfile("Fiat", "Mobi Like", 2024, 74); private val gol = CarProfile("Volkswagen", "Gol GTI", 1994, 141)
    private fun garage() = g.store.update { s -> Garage.add(Garage.add(s, GarageCar("p2", gol, topSpeed = 191.0, best = mapOf("0-100" to AccelResult("0-100", 8.9, 1767100000000)), km = 320.0)), GarageCar("al", mobi, CarUse.RENTAL, "Localiza", km = 84.0)) }
    @Test @Config(qualifiers = "w411dp-h1500dp-port-xhdpi") fun garagem() { garage(); friends(); g.store.update { it.copy(driving = "al") }; shot("60_garagem") { PilotScreen({}) } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun outroCarro() { garage(); shot("61_outro_carro", dark = false, accent = 0xFFE10600) { OtherCarSheet {} } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun perfil() { kotlinx.coroutines.runBlocking { g.account.setPhoto(Bitmap.createBitmap(fakePhoto(), 0, 100, 900, 900)) }; shot("62_perfil") { ProfileSheet {} } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun enviarCard() { garage(); shot("63_enviar_card") { ShareCardSheet({}) {} } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun cortarFoto() = shot("64_cortar") { CropSheet(fakePhoto(), {}) {} }
    private fun back(b: CardBack, name: String = "Eduardo Cardoso") = g.store.update { it.copy(profile = it.profile.copy(back = b.key, name = name)) }
    private fun scenery() = Bitmap.createScaledBitmap(Bitmap.createBitmap(fakePhoto(), 0, 200, 900, 600), 960, 640, true)
    @Test @Config(qualifiers = "w411dp-h1500dp-port-xhdpi") fun cardEditar() { garage(); back(CardBack.CHAINS); shot("66_editar_card", accent = 0xFF2E36FF) { CardStudio({}) {} } }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun cardEditarClaro() { kotlinx.coroutines.runBlocking { g.account.setScene(scenery()) }; shot("66b_editar_card_claro", dark = false, accent = 0xFFE10600) { CardStudio({}) {} } }
    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi") fun cardEditarMultimidia() { garage(); back(CardBack.FLAG); shot("66c_editar_card_multimidia") { CardStudio({}) {} } }
    private fun plates(name: String, l: List<CardBack>, hue: Long) { val p = g.store.state.value.profile.copy(name = "Eduardo Cardoso", username = "eduardo", level = 6, accent = hue); val s = scenery(); val f = fakePhoto()
        shot(name, accent = hue) { androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) { l.forEach { b -> CallingCard(p.copy(back = b.key), null, own = f, scene = s) }; l.forEach { b -> CallingCardBig(p.copy(back = b.key), null, f) } } } }
    @Test @Config(qualifiers = "w411dp-h1700dp-port-xhdpi") fun fundos1() = plates("67_fundos_1", CardBack.entries.subList(1, 7) - CardBack.PHOTO, 0xFF2E36FF)
    @Test @Config(qualifiers = "w411dp-h1700dp-port-xhdpi") fun fundos2() = plates("67_fundos_2", CardBack.entries.subList(7, 13), 0xFFFFD600)
    /** A imagem do link usa o mesmo fundo, com e sem foto, e cabe no limite do WhatsApp. */
    @Test fun fundosNoLink() { val a = CardArt(rule.activity); val p = g.store.state.value.profile.copy(name = "Eduardo Cardoso"); val sheet = Bitmap.createBitmap(2000, 1000, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(sheet); val s = scenery(); val seen = HashSet<Int>()
        CardBack.entries.forEachIndexed { i, b -> val art = a.draw(p.copy(back = b.key), p.main, 8, 0xFF2E36FF.toInt(), if (i % 2 == 0) fakePhoto() else null, s); check(CardArt.jpeg(art, 290_000).size <= 290_000) { "$b: grande demais" }; check(seen.add(art.getPixel(980, 300) * 31 + art.getPixel(700, 260))) { "$b igual a outro" }
            c.drawBitmap(art, null, android.graphics.RectF(i % 5 * 400f, i / 5 * 333f, i % 5 * 400f + 330f, i / 5 * 333f + 330f), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)) }
        System.getProperty("grid.shots")?.let { d -> File(d).mkdirs(); File(d, "68_fundos_link.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    /** No card grande o fundo anda; na lista fica parado. Com -Dgrid.video grava os quadros. */
    @Test @Config(qualifiers = "w411dp-h700dp-port-xhdpi") fun cardAoVivo() { garage(); back(CardBack.CHAINS); val p = g.store.state.value.profile.copy(username = "eduardo", level = 6, accent = 0xFF2E36FF); val dir = System.getProperty("grid.video")?.let { File(it) }?.also { it.mkdirs() }
        shot("66d_garagem_correntes", accent = 0xFF2E36FF) { androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) { PlayerCard(carId = "eu", onCar = {}); CallingCardBig(p.copy(name = "Eduardo Cardoso", back = "flag"), null, fakePhoto()); CallingCard(p.copy(name = "Rafa Lima", back = "chains"), null) } }
        val v = rule.activity.window.decorView; fun frame() = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { b -> rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) } }
        val a = frame(); repeat(if (dir == null) 10 else 150) { i -> rule.mainClock.advanceTimeBy(32); if (dir != null) File(dir, "f%03d.jpg".format(i)).outputStream().use { frame().compress(Bitmap.CompressFormat.JPEG, 92, it) } }; val b = frame()
        fun part(x: Bitmap, from: Int, to: Int) = Bitmap.createBitmap(x, 0, from, x.width, to - from)
        val px = rule.activity.resources.displayMetrics.density; val end = rule.onNode(androidx.compose.ui.test.hasText("Rafa Lima")).fetchSemanticsNode().boundsInRoot
        check(!part(a, 0, (150 * px).toInt()).sameAs(part(b, 0, (150 * px).toInt()))) { "o card grande não anda" }; check(part(a, end.top.toInt(), end.bottom.toInt()).sameAs(part(b, end.top.toInt(), end.bottom.toInt()))) { "a lista não deveria andar" } }
    /** Os animados mudam de um instante para o outro, e a corrente volta ao começo sem salto. */
    @Test fun fundosAnimados() { val sheet = Bitmap.createBitmap(1440, 640, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(sheet)
        listOf(CardBack.CHAINS, CardBack.FLAG).forEachIndexed { y, b -> val d = CardScene.load(rule.activity.resources, b, 0xFF2E36FF.toInt(), null)!!
            fun at(t: Float) = Bitmap.createBitmap(480, 320, Bitmap.Config.ARGB_8888).also { d.draw(android.graphics.Canvas(it), 480f, 320f, t, false) }
            val l = listOf(at(0f), at(0.5f), at(1f)); check(!l[0].sameAs(l[1]) && !l[1].sameAs(l[2])); l.forEachIndexed { x, k -> c.drawBitmap(k, x * 480f, y * 320f, null) }
            if (b == CardBack.CHAINS) { val z = at(6.25f); var diff = 0L; for (i in 0 until 480 step 3) for (j in 0 until 320 step 3) diff += kotlin.math.abs((z.getPixel(i, j) and 0xFF) - (l[0].getPixel(i, j) and 0xFF)); check(diff / (160 * 107) < 3) { "salto na emenda: $diff" } }
            val big = Bitmap.createBitmap(1080, 720, Bitmap.Config.ARGB_8888); val k = android.graphics.Canvas(big); repeat(5) { d.draw(k, 1080f, 720f, it / 60f) }; val t0 = System.nanoTime(); repeat(60) { d.draw(k, 1080f, 720f, it / 60f) }; println("FUNDO $b ${(System.nanoTime() - t0) / 60 / 1000} us por quadro no processador") }
        System.getProperty("grid.shots")?.let { d -> File(d).mkdirs(); File(d, "69_animados.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    /** Níveis de um a quatro dígitos e cores difíceis de ler por cima. */
    @Test @Config(qualifiers = "w411dp-h1100dp-port-xhdpi") fun cardsDeJogador() { val p = g.store.state.value.profile; shot("65_cards") { androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
        CallingCardBig(p.copy(name = "Eduardo", username = "eduardo", level = 2, accent = 0xFF2E36FF), null, fakePhoto())
        listOf(Triple("a", 1, 0xFFE10600), Triple("b", 5, 0xFFFFFFFF), Triple("c", 9, 0xFFFFD600), Triple("d", 14, 0xFF39E75F), Triple("e", 120, 0xFF7C5CFF), Triple("f", 9999, 0L), Triple("g", 0, 0xFF9AA4AC)).forEachIndexed { i, (u, l, a) -> CallingCard(p.copy(name = if (i == 2) "Nome bem comprido que não cabe" else "Piloto $u", username = "piloto.$u", level = l, accent = a), null, own = if (i % 2 == 0) fakePhoto() else null) }
    } } }

    private fun press(t: String) { rule.onAllNodes(androidx.compose.ui.test.hasText(t) and androidx.compose.ui.test.hasClickAction())[0].performClick(); rule.runOnIdle { }; repeat(6) { rule.mainClock.advanceTimeBy(150) } }
    private fun again(name: String) { repeat(6) { rule.mainClock.advanceTimeBy(150); Thread.sleep(30) }; val v = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView ?: rule.activity.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }; System.getProperty("grid.shots")?.let { d -> File(d, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }

    /** As telas com mais escolhas, de ponta a ponta, em celular. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun editorCelular() { val p = g.store.state.value.pages[0]; val k = p.cards.first { it.sensor == S.RPM }; shot("70b_editor", dark = false, accent = 0xFF2E36FF) { CardEditor(p.id, g.store.state.collectAsState().value.pages[0].cards.first { it.id == k.id }) {} }; press("Velocímetro"); again("70c_editor_lista"); press("Barra"); kotlin.test.assertEquals(Viz.BAR, g.store.state.value.pages[0].cards.first { it.id == k.id }.viz) }
    @Test @Config(qualifiers = "w411dp-h1500dp-port-xhdpi") fun editorInteiro() { val p = g.store.state.value.pages[0]; shot("70d_editor_inteiro", accent = 0xFF2E36FF) { CardEditor(p.id, p.cards.first { it.sensor == S.RPM }) {} } }
    @Test @Config(qualifiers = "w411dp-h2300dp-port-xhdpi") fun ajustesInteiro() = shot("70e_ajustes", dark = false, accent = 0xFF2E36FF) { SettingsScreen({}) }
    @Test @Config(qualifiers = "w411dp-h2300dp-port-xhdpi") fun ajustesEscuro() = shot("70f_ajustes_escuro", accent = 0xFF2E36FF) { SettingsScreen({}) }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun compartilharAbas() { val m = trip(); shot("70g_fundo", dark = false, accent = 0xFF2E36FF) { ShareScreen(listOf(m), Piece.MAP, {}) }; press("Peças"); again("70h_pecas"); press("Textos"); again("70i_textos") }
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun conexaoCelular() { g.store.update { it.copy(adapter = Adapter(LinkKind.CLASSIC, "x", "OBDII")) }; shot("70j_conexao", accent = 0xFF2E36FF) { LinkScreen({}) } }
    /** Tela estreita com letra grande: nada pode derrubar nem sumir. */
    @Test @Config(qualifiers = "w320dp-h1900dp-port-xhdpi") fun letraGrande() = shot("70k_letra_grande", accent = 0xFF2E36FF) { val d = androidx.compose.ui.platform.LocalDensity.current; androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, 1.5f)) { SettingsScreen({}) } }

    /** O mapa da apresentação. Com -Dgrid.shots=PASTA sai intro_mapa.png; depois: ffmpeg -i intro_mapa.png -c:v libwebp -quality 80 app/src/main/res/drawable-nodpi/intro_mapa.webp */
    @Test fun introMapa() {
        val b = kotlinx.coroutines.runBlocking { app.grid.map.MapPainter.paint(g.tiles, StageMap.center, StageMap.ZOOM, 1f, StageMap.SIZE, app.grid.map.MapStyle.of(true)) }.bitmap; check(b.width == StageMap.SIZE)
        for (p in DemoTrack.path) StageMap.at(p).let { check(it.x in 60f..1140f && it.y in 60f..1140f) { "pista fora do mapa: $it" } }
        System.getProperty("grid.shots")?.let { d -> File(d).mkdirs(); File(d, "intro_mapa.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test fun imagemDoCard() {
        val p = g.store.state.value.profile; val a = CardArt(rule.activity); val long = p.copy(name = "Maximiliano Albuquerque Neto", totalKm = 184220.0); val c = p.main
        for ((n, b) in listOf("sem_foto" to a.draw(p.copy(name = "Eduardo Cardoso"), c, 8, 0xFF00D5C0.toInt(), null), "com_foto" to a.draw(long, c, 61, 0xFFE10600.toInt(), fakePhoto()), "vazio" to a.draw(DriverProfile("x"), GarageCar("x"), 1, 0xFFFFD600.toInt(), null))) {
            val j = CardArt.jpeg(b, 250_000); check(b.width == 1000 && j.size in 10_000..290_000) { "$n: ${j.size}" }
            System.getProperty("grid.shots")?.let { d -> File(d).mkdirs(); File(d, "65_card_$n.jpg").writeBytes(j) }
        }
    }

    /** O trajeto fecha no carro antigo, o próximo começa no novo e as marcas não se misturam. */
    @Test fun trocarDeCarroNoMeioDoCaminho() {
        garage(); val d = g.drive; val main = g.store.state.value.profile.main.id
        g.store.recordTop(180.0); check(g.store.state.value.car.topSpeed == 180.0 && g.store.state.value.profile.topSpeed == 180.0)
        d.useCar("al"); check(g.store.state.value.car.info == mobi && g.store.state.value.profile.car.model == "Civic") { "${g.store.state.value.car}" }
        check(g.store.recordAccel(AccelResult("0-100", 14.8, 5))) { "é a primeira marca neste carro" }
        g.store.recordTop(120.0); g.store.drove("al", 3.0, 0.3)
        val s = g.store.state.value; val p1 = s.profile.main; val al = s.profile.cars.first { it.id == "al" }
        check(p1.id == main && p1.best["0-100"]!!.seconds == 11.24 && p1.topSpeed == 180.0 && p1.km == 1240.0) { "$p1" }
        check(al.best["0-100"]!!.seconds == 14.8 && al.topSpeed == 120.0 && al.km == 87.0 && s.profile.totalKm == 1243.0 && s.profile.best["0-100"]!!.seconds == 11.24) { "$al" }
        val sent = g.store.exportRoute(route); check("Mobi" !in sent && "Localiza" !in sent && "Gol GTI" in sent) { "carro alugado não vai para os amigos" }
        d.useCar(main); check(g.store.state.value.driving == null)
    }

    @Test fun estadoSobreviveAoDisco() {
        g.store.savePreset("Meu"); g.store.flush()
        val s = GridJson.decodeFromString<AppState>(File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, "state.json").readText())
        check(s == g.store.state.value) { "estado lido difere do salvo" }
    }

    @Test fun importaDeAmigoERecusaLixo() {
        g.store.saveRoute(route); g.store.saveRun(run("1", "Piloto", 141230))
        val text = g.store.exportRoute(route).replace(g.store.state.value.profile.id, "outro")
        check("importado" in g.store.import(text)); check(g.store.state.value.friends.size == 1)
        for (bad in listOf("", "{}", "não é json", """{"from":{"id":"../../x"},"route":{"id":"../x","name":"a","author":"b","createdAt":0,"points":[]}}"""))
            check(runCatching { g.store.import(bad) }.exceptionOrNull() is IllegalArgumentException) { bad }
        check(Geo.cumulative(route.points).last() > 4000)
    }
}
