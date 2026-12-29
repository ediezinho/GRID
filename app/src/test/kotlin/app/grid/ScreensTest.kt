package app.grid

import android.graphics.Bitmap
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import app.grid.data.GridJson
import app.grid.drive.AccelMark
import app.grid.drive.DemoTrack
import app.grid.drive.Fix
import app.grid.map.TileStore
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
        g.store.update { it.copy(theme = ThemeMode.DARK, profile = it.profile.copy(name = "Piloto", topSpeed = 172.0, totalKm = 1240.0, best = mapOf("0-100" to AccelResult("0-100", 11.24, 1767100000000), "402m" to AccelResult("402m", 18.1, 1767100000000)))) }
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
    @Test fun menu() = shot("12_menu") { MenuScreen({}, {}) }
    @Test fun ajustes() = shot("13_ajustes") { SettingsScreen({}) }
    @Test fun piloto() = shot("14_piloto") { PilotScreen({}) }
    @Test fun diagnostico() = shot("15_diag") { DiagScreen({}) }
    @Test fun sensores() = shot("16_sensores") { SensorsScreen({}) }
    @Test fun combustivel() { g.store.update { it.copy(fuel = listOf(FuelEntry("a", 1766000000000, 120400.0, 41.2, 6.19, station = "Shell"), FuelEntry("b", 1766900000000, 120861.0, 40.1, 6.24))) }; shot("17_combustivel") { FuelScreen({}) } }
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
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun carroSheet() = shot("32_carro") { CarSheet {} }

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
