package app.grid.ui

import app.grid.core.obd.SensorDef
import app.grid.core.obd.SensorIcon
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

val Br: Locale = Locale.Builder().setLanguage("pt").setRegion("BR").build()

fun num(v: Double, decimals: Int): String = String.format(Br, "%.${decimals}f", if (v == 0.0) 0.0 else v)
fun money(v: Double): String = "R$ " + num(v, 2)
fun date(ms: Long): String = SimpleDateFormat("dd/MM/yyyy", Br).format(Date(ms))
fun dateTime(ms: Long): String = SimpleDateFormat("dd/MM · HH:mm", Br).format(Date(ms))

fun lapTime(ms: Long): String { val m = ms / 60000; val s = ms / 1000 % 60; return if (m > 0) "%d:%02d.%02d".format(m, s, ms % 1000 / 10) else "%d.%02d".format(s, ms % 1000 / 10) }
fun delta(ms: Long): String = (if (ms > 0) "+" else "−") + num(abs(ms) / 1000.0, 2)
fun duration(ms: Long): String { val m = ms / 60000; return if (m >= 60) "%dh%02d".format(m / 60, m % 60) else "$m min" }

fun parseNum(s: String): Double? = s.trim().replace(" ", "").let { if (',' in it) it.replace(".", "").replace(',', '.') else it }.toDoubleOrNull()

/** Passo "redondo" (1, 2, 5 ×10ⁿ) para a escala dos instrumentos. */
fun niceStep(range: Double, target: Int): Double {
    if (range <= 0) return 1.0
    val raw = range / target; val mag = 10.0.pow(floor(log10(raw)))
    return mag * when { raw / mag <= 1.0 -> 1.0; raw / mag <= 2.0 -> 2.0; raw / mag <= 5.0 -> 5.0; else -> 10.0 }
}

fun SensorDef.ico(): Ico = when (icon) {
    SensorIcon.GAUGE, SensorIcon.SPEED -> Ico.GAUGE; SensorIcon.TURBO -> Ico.TURBO; SensorIcon.PEDAL -> Ico.PEDAL; SensorIcon.THERMO -> Ico.THERMO
    SensorIcon.FUEL -> Ico.FUEL; SensorIcon.BOLT -> Ico.BOLT; SensorIcon.AIR -> Ico.AIR; SensorIcon.PRESSURE -> Ico.PRESSURE; SensorIcon.CLOCK -> Ico.CLOCK
    SensorIcon.MOUNTAIN -> Ico.MOUNTAIN; SensorIcon.COMPASS -> Ico.COMPASS; SensorIcon.MONEY -> Ico.MONEY; SensorIcon.ROAD -> Ico.ROAD; SensorIcon.GFORCE -> Ico.GFORCE
    SensorIcon.ENGINE -> Ico.ENGINE; SensorIcon.LAMBDA -> Ico.LAMBDA; SensorIcon.SPARK -> Ico.SPARK; SensorIcon.POWER -> Ico.POWER; SensorIcon.FLAG -> Ico.FLAG
}
