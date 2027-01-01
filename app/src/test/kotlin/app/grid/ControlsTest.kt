package app.grid

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.grid.core.model.*
import app.grid.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Os controles com o dedo de verdade: tocar, arrastar, soltar cedo e falta de espaço. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xhdpi")
class ControlsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val g = Graph(ApplicationProvider.getApplicationContext())

    private fun show(c: @Composable () -> Unit) { rule.mainClock.autoAdvance = false; rule.setContent { GridTheme(g, 0xFF2E36FF, true) { Column(Modifier.padding(12.dp)) { c() } } }; go(300) }
    private fun go(ms: Long) { rule.runOnIdle { }; rule.mainClock.advanceTimeBy(ms); rule.runOnIdle { } }
    private fun on(t: String) = rule.onNode(hasText(t) and isSelectable())
    private fun snap(n: String) { val v = rule.activity.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }; System.getProperty("grid.shots")?.let { d -> File(d).mkdirs(); File(d, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }

    @Test fun segmentoTocaEArrasta() {
        var v by mutableStateOf("Fundo"); val l = listOf("Fundo", "Peças", "Textos"); show { Segment(l, v, { it }, { v = it }) }
        on("Textos").performClick(); go(80); snap("c1_esticando"); go(700); assertEquals("Textos", v); on("Textos").assertIsSelected()
        on("Textos").performTouchInput { down(center); for (i in 1..10) moveBy(Offset(-width * 0.2f, 0f), 16); advanceEventTime(200); up() }; go(800); assertEquals("Fundo", v, "arrastar a peça por duas opções")
        on("Peças").performTouchInput { down(center); for (i in 1..8) moveBy(Offset(width * 0.1f, 0f), 16); up() }; go(800); assertEquals("Fundo", v, "arrastar fora da peça não escolhe")
    }
    @Test fun segmentoVoltaSeATrocaForRecusada() {
        var asked = ""; show { Segment(listOf("A", "B"), "A", { it }, { asked = it }) }
        on("A").performTouchInput { down(center); for (i in 1..8) moveBy(Offset(width * 0.13f, 0f), 16); advanceEventTime(200); up() }; go(1500); assertEquals("B", asked); on("A").assertIsSelected(); snap("c2_recusada")
    }
    @Test fun escolhaViraListaQuandoNaoCabe() {
        var w by mutableIntStateOf(360); var v by mutableStateOf(ShiftMode.AUTO); show { Box(Modifier.width(w.dp)) { Choice(ShiftMode.entries, v, { it.label }, { v = it }) } }
        on("Esportivo").assertExists(); w = 200; go(300); on("Esportivo").assertDoesNotExist(); rule.onNode(hasText("Automático")).performClick(); go(500); on("Esportivo").performClick(); go(600); assertEquals(ShiftMode.SPORT, v); on("Econômico").assertDoesNotExist()
    }
    @Test fun barraComBolinha() {
        var v by mutableIntStateOf(8); show { Steps(listOf(2, 4, 8, 16, 32), v, { "$it GB" }, { v = it }, "Espaço") }; val n = rule.onNode(hasContentDescription("Espaço")); snap("c3_barra")
        n.performTouchInput { click(Offset(width - 10f, 30f)) }; go(600); assertEquals(32, v)
        n.performTouchInput { down(Offset(width - 40f, 30f)); for (i in 1..20) moveBy(Offset(-width / 20f, 0f), 16); up() }; go(600); assertEquals(2, v)
        n.performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }; go(600); assertEquals(16, v)
    }
    @Test fun barraDeOndas() {
        var v by mutableFloatStateOf(0.5f); var done = 0; show { Wave(v, { v = it }, "Zoom") { done++ } }; val n = rule.onNode(hasContentDescription("Zoom"))
        n.performTouchInput { down(Offset(width * 0.2f, 40f)); for (i in 1..10) moveBy(Offset(width * 0.05f, 0f), 16) }; go(90); snap("c4_onda"); n.performTouchInput { up() }; go(1500); assertTrue(v in 0.6f..0.75f, "$v"); assertEquals(1, done); n.assertRangeInfoEquals(ProgressBarRangeInfo(v, 0f..1f))
    }
    @Test fun segurarSoValeAteOFim() {
        var n = 0; show { HoldButton("Segure para sair", { n++ }, icon = Ico.EXIT) }; val b = rule.onNode(hasText("Segure para sair"))
        b.performClick(); go(400); assertEquals(0, n, "um toque não sai")
        b.performTouchInput { down(center) }; go(800); snap("c5_segurando"); b.performTouchInput { up() }; go(1500); assertEquals(0, n, "soltou antes")
        b.performTouchInput { down(center) }; go(1500); assertEquals(1, n); go(2000); b.performTouchInput { up() }; go(2000); assertEquals(1, n, "uma vez só")
        b.performSemanticsAction(SemanticsActions.OnLongClick); assertEquals(2, n, "leitor de tela")
    }
    @Test fun blocosLigamEDesligam() {
        var s by mutableStateOf(setOf("a")); show { Tiles(listOf("a", "b", "c", "d", "e"), { it in s }, { it }, { s = if (it in s) s - it else s + it }, multi = true) { _, ink -> Icon(Ico.MAP, 20.dp, ink) } }
        on("b").performClick(); go(300); on("a").performClick(); go(300); assertEquals(setOf("b"), s)
    }
}
