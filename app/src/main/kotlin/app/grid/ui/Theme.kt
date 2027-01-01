package app.grid.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.grid.Graph
import app.grid.R

@Immutable
data class GridColors(
    val dark: Boolean, val accent: Color, val onAccent: Color, val bg: Color, val card: Color, val raised: Color,
    val text: Color, val dim: Color, val line: Color, val ring: Color, val tick: Color, val warn: Color,
    /** Cor de destaque legível como texto sobre o card. */
    val accentText: Color,
)

fun gridColors(accent: Color, dark: Boolean): GridColors {
    val on = if (accent.luminance() > 0.35f) Color(0xFF07090A) else Color.White
    return if (dark) GridColors(true, accent, on, Color(0xFF000000), Color(0xFF111315), Color(0xFF1D2023), Color(0xFFF1F3F4), Color(0xFF8C9399),
        Color(0xFF2A2E32), Color(0xFF232629), accent.copy(alpha = 0.45f), Color(0xFFFF2D2D), if (accent.luminance() < 0.12f) mix(accent, Color.White, 0.4f) else accent)
    else GridColors(false, accent, on, Color(0xFFDFE1E3), Color(0xFFF4F5F7), Color(0xFFE6E8EB), Color(0xFF16191B), Color(0xFF666D73),
        Color(0xFFD0D4D8), mix(accent, Color(0xFFF4F5F7), 0.72f), Color(0xFF16191B).copy(alpha = 0.45f), Color(0xFFD00000), if (accent.luminance() > 0.3f) mix(accent, Color.Black, 0.45f) else accent)
}

fun mix(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t)

val LocalColors = staticCompositionLocalOf { gridColors(Color(0xFF00D5C0), true) }
val LocalGraph = staticCompositionLocalOf<Graph> { error("sem Graph") }

val Saira = FontFamily(Font(R.font.saira_regular, FontWeight.Normal), Font(R.font.saira_semibold, FontWeight.SemiBold), Font(R.font.saira_bold, FontWeight.Bold))
val Display = FontFamily(Font(R.font.saira_display, FontWeight.Black))

/** Algarismos de largura fixa: o número muda sem o texto tremer. */
val Body = TextStyle(fontFamily = Saira, fontFeatureSettings = "tnum", fontSize = 15.sp)

val Swatches = listOf(0xFFE10600, 0xFF00D5C0, 0xFFFFD600, 0xFFFF7A00, 0xFF2E9BFF, 0xFF7C5CFF, 0xFFFF2E93, 0xFF39E75F, 0xFFB6FF00, 0xFFFFFFFF, 0xFF9AA4AC, 0xFFC8A45C)

@Composable
fun GridTheme(graph: Graph, accent: Long, dark: Boolean, content: @Composable () -> Unit) {
    val a by animateColorAsState(Color(accent.toInt()), tween(350), label = "accent")
    val c = gridColors(a, dark)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.accent, onPrimary = c.onAccent, secondary = c.accent, onSecondary = c.onAccent, background = c.bg, onBackground = c.text,
        surface = c.card, onSurface = c.text, surfaceVariant = c.raised, onSurfaceVariant = c.dim, outline = c.line, outlineVariant = c.line,
        primaryContainer = c.accent, onPrimaryContainer = c.onAccent, secondaryContainer = c.accent, onSecondaryContainer = c.onAccent,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.raised, surfaceContainerLow = c.card, error = c.warn,
    )
    MaterialTheme(scheme, typography = Typography().let { t -> t.copy(bodyLarge = Body.copy(fontSize = 16.sp), bodyMedium = Body, bodySmall = Body.copy(fontSize = 13.sp), labelLarge = Body.copy(fontWeight = FontWeight.SemiBold), titleLarge = Body.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold)) }) {
        CompositionLocalProvider(LocalColors provides c, LocalGraph provides graph, LocalTextStyle provides Body, LocalContentColor provides c.text, content = content)
    }
}

private val icoCache = HashMap<Ico, androidx.compose.ui.graphics.Path>()
private fun icoPath(i: Ico) = icoCache.getOrPut(i) { PathParser().parsePathString(i.d).toPath() }

/** O mesmo ícone dentro de um desenho. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.icon(i: Ico, at: androidx.compose.ui.geometry.Offset, px: Float, tint: Color) =
    withTransform({ translate(at.x, at.y); scale(px / 24f, px / 24f, androidx.compose.ui.geometry.Offset.Zero) }) { drawPath(icoPath(i), tint, style = Stroke(2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }

@Composable
fun Icon(i: Ico, size: Dp, tint: Color = LocalColors.current.text, label: String? = null, modifier: Modifier = Modifier, fill: Boolean = false) {
    val p = remember(i) { icoPath(i) }
    Canvas(modifier.size(size).then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)) {
        scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) { if (fill) drawPath(p, tint); drawPath(p, tint, style = Stroke(2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
}


@Composable
fun Logo(height: Dp, color: Color = LocalColors.current.text, accent: Color = color) {
    val ps = remember { LogoPath.letters.map { PathParser().parsePathString(it).toPath() } }
    Canvas(Modifier.size(height * LogoPath.WIDTH / 100f, height).semantics { contentDescription = "PITDASH" }) {
        val k = size.height / 100f
        withTransform({ scale(k, k, androidx.compose.ui.geometry.Offset.Zero) }) { ps.forEachIndexed { i, p -> drawPath(p, if (i == 1) accent else color) } }
    }
}
