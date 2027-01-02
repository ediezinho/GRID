package app.grid

import android.graphics.Bitmap
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.grid.core.dash.Defaults
import app.grid.core.geo.Geo
import app.grid.core.model.*
import app.grid.core.obd.*
import app.grid.core.race.RacePhase
import app.grid.core.race.RaceStatus
import app.grid.core.race.Route
import app.grid.core.telemetry.AccelResult
import app.grid.drive.AccelMark
import app.grid.drive.DemoTrack
import app.grid.drive.Fix
import app.grid.map.TileStore
import app.grid.ui.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

private const val FPS = 30

/**
 * Grava os vídeos do site com o app de verdade: um carro simulado anda e cada quadro da tela vira um quadro do vídeo.
 * Só roda com -Dgrid.site=PASTA e precisa do ffmpeg. Nada aqui testa o app; quem testa é o ScreensTest.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w1024dp-h600dp-land-hdpi")
class SiteMediaTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private lateinit var g: Graph
    private val out = System.getProperty("grid.site")
    private val car = SimCar(DemoTrack.path)
    private val accent = mutableLongStateOf(0xFF00D5C0)
    private val dark = mutableStateOf(true)
    private var pager: PagerState? = null
    /** Onde o dedo está, em pixels, para aparecer no vídeo. */
    private var finger: Offset? = null
    /** Estrada tranquila em vez de volta rápida, para o clipe de consumo. */
    private var calm = false; private var clock = 0.0

    @Before fun setup() {
        assumeTrue("sem -Dgrid.site", out != null)
        g = Graph(ApplicationProvider.getApplicationContext(), object : TileStore(File("/nao-existe")) {
            override fun load(z: Int, x: Int, y: Int) = javaClass.getResourceAsStream("/tiles/$z-$x-$y.mvt")?.readBytes() ?: ByteArray(0)
        })
        g.drive.engine.setState(ObdState.Online("Leitor OBD2", "ISO 9141-2", (0..0x20).toSet()))
        g.drive._accel.value = listOf(Triple("0-60", 5.1, false), Triple("0-100", 11.24, true), Triple("60-100", 6.9, true)).associate { (k, s, r) -> k to AccelMark(AccelResult(k, s, 0), r, if (r) null else 0.2) }
        val marks = mapOf("0-100" to AccelResult("0-100", 11.24, 1767100000000), "402m" to AccelResult("402m", 18.1, 1767100000000))
        g.store.update { it.copy(onboarded = true, theme = ThemeMode.DARK, profile = it.profile.copy(name = "Piloto", topSpeed = 172.0, totalKm = 1240.0, best = marks)).let { s -> Garage.edit(s, s.car.id) { c -> c.copy(topSpeed = 172.0, km = 1240.0, best = marks) } } }
    }

    /** Um passo do carro, com tudo que o painel leria dele. O relógio do Android anda junto. */
    private fun step(ms: Long, thenDraw: Boolean = true) {
        car.step(ms / 1000.0); ShadowSystemClock.advanceBy(Duration.ofMillis(ms)); val t = g.drive.now(); val tel = g.drive.telemetry
        clock += ms / 1000.0
        val v = if (calm) 82 + 9 * Math.sin(clock / 7) + 3 * Math.sin(clock / 2.1) else car.speed
        val rpm = if (calm) v * 29.0 else car.rpm; val map = if (calm) 47 + 10 * Math.cos(clock / 7) + 6 * Math.sin(clock / 1.7) else car.map
        mapOf(S.RPM to rpm, S.SPEED to v, S.THROTTLE to car.throttle, S.MAP to map, S.COOLANT to car.coolant, S.IAT to 34.0, S.VOLT to 14.1,
            S.LOAD to (map - 15), S.TIMING to 14 + rpm / 300).forEach { (k, x) -> tel.publish(k, x, t) }
        g.drive.derived.tick(t); val f = Fix(car.position, car.speed, car.heading, 742.0, 3.0, t)
        g.drive.onFix(f); g.drive.addTrail(f); g.drive.publishG(car.gLat, car.gLon, t)
        if (thenDraw) rule.mainClock.advanceTimeBy(ms)
    }
    private fun drive(seconds: Double) { repeat((seconds * 20).toInt()) { step(50, false) } }
    private fun screen(content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { GridTheme(g, accent.longValue, dark.value) { content() } }
        repeat(20) { step(33); Thread.sleep(40) }
    }
    @Composable private fun Dash(page: Int, inCar: Boolean = false) { val s by g.store.state.collectAsState(); Dashboard(rememberPagerState(page) { s.pages.size }.also { pager = it }, {}, {}, inCar) }

    private fun frame(): Bitmap {
        val view = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView ?: rule.activity.window.decorView
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(b)) }; return b
    }
    private fun still(name: String) { File(out!!).mkdirs(); File(out, "$name.png").outputStream().use { frame().compress(Bitmap.CompressFormat.PNG, 100, it) } }

    /** Grava sem perda; o corte, a emenda e o tamanho final ficam para o site/scripts/media.sh. */
    private fun film(name: String, seconds: Double, each: (Int) -> Unit = {}) {
        File(out!!).mkdirs(); val first = frame(); val buf = java.nio.ByteBuffer.allocate(first.byteCount)
        val p = ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgra", "-s", "${first.width}x${first.height}", "-r", "$FPS", "-i", "-",
            "-c:v", "libx264", "-preset", "ultrafast", "-qp", "8", "-pix_fmt", "yuv444p", File(out, "$name.mkv").path).redirectErrorStream(true).redirectOutput(File(out, "$name.log")).start()
        p.outputStream.use { o -> for (i in 0 until (seconds * FPS).toInt()) { each(i); step(if (i % 3 == 2) 34 else 33); Thread.sleep(3); val b = frame()
            finger?.let { f -> val c = android.graphics.Canvas(b); val r = 26f * rule.density.density; val q = android.graphics.Paint(1); q.color = 0x55FFFFFF; c.drawCircle(f.x, f.y, r, q); q.color = 0xE6FFFFFF.toInt(); q.style = android.graphics.Paint.Style.STROKE; q.strokeWidth = r / 9; c.drawCircle(f.x, f.y, r, q) }
            buf.rewind(); b.copyPixelsToBuffer(buf); o.write(buf.array()); b.recycle() } }
        check(p.waitFor() == 0) { "ffmpeg falhou em $name: ${File(out, "$name.log").readText()}" }
    }
    private fun mix(a: Long, b: Long, t: Float): Long { var r = 0xFFL; for (s in listOf(16, 8, 0)) { val x = a shr s and 0xFF; val y = b shr s and 0xFF; r = r shl 8 or (x + ((y - x) * t).toLong()) }; return r }

    /** O destaque da página inicial. As cores e os tempos são os mesmos de site/src/data/hero.ts. */
    @Test @Config(qualifiers = "w960dp-h432dp-land-xhdpi") fun abertura() {
        drive(33.0)
        val colors = listOf(0xFF00D5C0, 0xFFE10600, 0xFFFFD600, 0xFF2E9BFF); accent.longValue = colors[0]
        screen { Dash(0) }
        film("abertura", 12.5) { i -> val k = i / (3 * FPS); val f = i % (3 * FPS); val from = colors[k % 4]; accent.longValue = if (f < 3 * FPS - 12) from else mix(from, colors[(k + 1) % 4], (f - (3 * FPS - 12)) / 12f) }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun celular() {
        drive(30.0); screen { Dash(0) }
        fun swipe(f: Int) = rule.onAllNodes(isRoot())[0].performTouchInput { val p = Offset(width * (0.86f - 0.075f * f), height * 0.6f); finger = p.takeIf { f < 10 }; when (f) { 0 -> down(p); 10 -> up(); else -> moveTo(p) } }
        film("celular", 12.5) { i -> val f = i % 90; if (i >= 60 && f in 60..70 && i < 270) swipe(f - 60); if (i == 330) rule.runOnUiThread { kotlinx.coroutines.runBlocking { pager!!.scrollToPage(0) } } }
    }

    @Test fun mapa() { drive(52.0); accent.longValue = 0xFF00D5C0; screen { Dash(2) }; film("mapa", 9.0) }

    @Test @Config(qualifiers = "w700dp-h170dp-land-xhdpi") fun marcha() {
        g.store.update { it.copy(pages = listOf(DashPage("x", "Marcha", listOf(CardSpec("s", CardType.SHIFT, w = 6, h = 2))))) }
        drive(3.6); screen { Dash(0, true) }; film("marcha", 9.0)
    }

    @Test @Config(qualifiers = "w600dp-h440dp-land-xhdpi") fun forca() {
        g.store.update { it.copy(pages = listOf(DashPage("x", "G", listOf(CardSpec("g", CardType.GMETER, w = 3, h = 6), CardSpec("p", sensor = S.POWER, viz = Viz.ARC, w = 3, h = 6))))) }
        accent.longValue = 0xFFFFD600; drive(40.0); screen { Dash(0, true) }; film("forca", 9.0)
    }

    @Test @Config(qualifiers = "w600dp-h440dp-land-xhdpi") fun consumo() {
        g.store.update { it.copy(pages = listOf(DashPage("x", "C", listOf(CardSpec("k", sensor = S.KML, viz = Viz.GRAPH, w = 6, h = 4), CardSpec("m", sensor = S.TRIP_KML, viz = Viz.NUMBER, w = 3, h = 2), CardSpec("r", sensor = S.TRIP_COST, viz = Viz.NUMBER, w = 3, h = 2))))) }
        accent.longValue = 0xFF2E9BFF; calm = true; drive(900.0); screen { Dash(0, true) }; film("consumo", 9.0)
    }

    /** Dois carros na mesma volta: o seu e o fantasma, que saiu com um pouco de vantagem. */
    @Test fun corrida() {
        val route = Route("r", "Interlagos", "Piloto", 0, DemoTrack.path, true); val rival = SimCar(DemoTrack.path)
        drive(24.0); repeat((25.4 * 20).toInt()) { rival.step(0.05) }
        g.drive.arm(route); accent.longValue = 0xFFE10600
        val cum = Geo.cumulative(DemoTrack.path); var ms = 20_000L; var km = 0.0
        fun race(i: Int) { rival.step(1.0 / FPS); ms += 33; km += car.speed / 3.6 / FPS; g.drive.race.value = RaceStatus(RacePhase.RUNNING, ms, (1400 - i * 9).toLong(), ((420 + km) / cum.last()).toFloat(), ghost = rival.position) }
        race(0); screen { Dash(2) }; film("corrida", 9.0, ::race)
    }

    /** Metade da tela é o radar de análise; na outra, o dedo entra na edição e leva os cards de um lugar para o outro até voltar ao começo. */
    @Test fun encaixe() {
        fun n(id: String, s: String) = CardSpec(id, sensor = s, viz = Viz.NUMBER, w = 1, h = 2)
        g.store.update { it.copy(pages = listOf(DashPage("p", "Análise", listOf(
            CardSpec("radar", CardType.CHART, sensors = listOf(S.RPM, S.V, S.THROTTLE, S.LOAD, S.COOLANT), chart = ChartKind.RADAR, w = 3, h = 6),
            CardSpec("v", sensor = S.V, viz = Viz.GAUGE, w = 2, h = 4), n("a", S.THROTTLE), n("b", S.VOLT), CardSpec("r", sensor = S.RPM, viz = Viz.BAR, w = 3, h = 2))))) }
        drive(62.0); accent.longValue = 0xFF39E75F; screen { Dash(0) }
        fun button(name: String) = rule.onNode(androidx.compose.ui.test.hasContentDescription(name))
        // Centro do card e do lugar onde ele cai, em dp.
        val moves = listOf(Offset(681f, 231f) to Offset(934f, 143f), Offset(596f, 143f) to Offset(765f, 495f), Offset(681f, 407f) to Offset(765f, 143f), Offset(934f, 319f) to Offset(934f, 143f))
        val edit = Offset(996f, 25f) * rule.density.density; val grab = Offset(0f, 52f)
        film("encaixe", 12.5) { i ->
            when (i) { 52, 346 -> finger = edit; 56 -> button("Editar painel").performTouchInput { down(center); up() }; 350 -> button("Concluir edição").performTouchInput { down(center); up() }; 62, 356 -> finger = null }
            val k = (i - 84) / 64; val f = (i - 84) % 64
            if (i >= 84 && k < moves.size && f <= 42) rule.onAllNodes(isRoot())[0].performTouchInput {
                val e = ((f - 6) / 28f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }; val (from, to) = moves[k]
                val p = (from + grab + (to - from) * e) * density; finger = p.takeIf { f < 42 }; when (f) { 0 -> down(p); 42 -> up(); else -> moveTo(p) }
            }
        }
        check(g.store.state.value.pages[0].cards.map { it.id } == listOf("radar", "v", "r", "a", "b")) { "um card não caiu no lugar" }
    }

    /** Vídeo em pé para as redes: anda, arrasta cards, muda a cor e passa as páginas. A moldura e os textos entram na montagem. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun reel() {
        val colors = listOf(0xFFE10600, 0xFFFFD600, 0xFF2E9BFF, 0xFF00D5C0); val base = g.store.state.value.pages
        val radar = DashPage("an", "Análise", listOf(CardSpec("ra", CardType.CHART, sensors = listOf(S.RPM, S.V, S.THROTTLE, S.LOAD, S.COOLANT), chart = ChartKind.RADAR, w = 4, h = 4), CardSpec("li", CardType.CHART, sensors = listOf(S.RPM, S.V, S.THROTTLE, S.LOAD), chart = ChartKind.LINE, w = 4, h = 4)))
        g.store.update { it.copy(pages = listOf(base[0], radar) + base.drop(1)) }
        drive(62.0); accent.longValue = colors[0]; screen { Dash(0) }
        fun gear(k: Int): Offset { val n = rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Configurar"))[k].fetchSemanticsNode().boundsInRoot; val t = rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Remover"))[k].fetchSemanticsNode().boundsInRoot; return Offset((n.left + t.right) / 2, n.center.y) }
        fun button(name: String) = rule.onNode(androidx.compose.ui.test.hasContentDescription(name))
        fun touch(block: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) = rule.onAllNodes(isRoot())[0].performTouchInput(block)
        var from = Offset.Zero; var to = Offset.Zero; val grab = Offset(0f, 96f)
        // Pega o card de número k e solta sobre o de número t.
        fun drag(f: Int, k: Int, t: Int) {
            if (f == 0) { from = gear(k); to = gear(t) }
            val e = ((f - 5) / 26f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }; val p = from + grab + (to - from) * e
            finger = p.takeIf { f < 36 }; touch { when (f) { 0 -> down(p); 36 -> up(); else -> moveTo(p) } }
        }
        fun swipe(f: Int) = touch { val p = Offset(width * (0.86f - 0.075f * f), height * 0.45f); finger = p.takeIf { f < 10 }; when (f) { 0 -> down(p); 10 -> up(); else -> moveTo(p) } }
        film("reel", 16.0) { i ->
            when (i) { 78 -> button("Editar painel").performTouchInput { down(center); up() }; 212 -> button("Concluir edição").performTouchInput { down(center); up() } }
            when (i) { in 95..131 -> drag(i - 95, 1, 0); in 155..191 -> drag(i - 155, 3, 4); in 360..370 -> swipe(i - 360); in 420..430 -> swipe(i - 420) }
            if (i in 232..352) { val k = (i - 232) / 30; val f = (i - 232) % 30; accent.longValue = if (k > 2) colors[3] else if (f < 18) colors[k] else mix(colors[k], colors[k + 1], (f - 18) / 12f) }
        }
    }

    /** Telas paradas para as artes das redes. */
    @Test @Config(qualifiers = "w411dp-h891dp-port-xhdpi") fun telas() {
        drive(62.0); val page = mutableStateOf(0)
        screen { androidx.compose.runtime.key(page.value) { if (page.value == 9) { LinkScreen({}) } else Dash(page.value) } }
        for ((n, a, p) in listOf(Triple("vermelho", 0xFFE10600, 0), Triple("amarelo", 0xFFFFD600, 0), Triple("ciano", 0xFF00D5C0, 0), Triple("azul", 0xFF2E9BFF, 0), Triple("mapa", 0xFFE10600, 2), Triple("consumo", 0xFFE10600, 3), Triple("conexao", 0xFFFFD600, 9))) {
            accent.longValue = a; page.value = p; repeat(20) { step(33); Thread.sleep(30) }; still("tela_$n")
        }
    }

    @Test fun cores() {
        drive(33.0); screen { Dash(0) }
        for ((n, a) in listOf("ciano" to 0xFF00D5C0, "amarelo" to 0xFFFFD600, "vermelho" to 0xFFE10600, "azul" to 0xFF2E9BFF, "verde" to 0xFFB6FF00, "rosa" to 0xFFFF2E93)) for (d in listOf(true, false)) {
            accent.longValue = a; dark.value = d; repeat(14) { rule.mainClock.advanceTimeBy(60); Thread.sleep(25) }; still("cor_${n}_${if (d) "escuro" else "claro"}")
        }
    }

    @Test @Config(qualifiers = "w800dp-h480dp-land-hdpi") fun android() { drive(33.0); screen { Dash(0, true) }; still("auto") }
}
