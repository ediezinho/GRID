package app.grid.core.telemetry

import app.grid.core.model.ShiftMode
import kotlin.math.pow

enum class ShiftAdvice { NONE, UP, DOWN }

/** level vai de 0 (rotação baixa) a 1 (hora de trocar). target é a rotação de troca neste instante. */
data class ShiftState(val level: Float = 0f, val advice: ShiftAdvice = ShiftAdvice.NONE, val target: Int = 0)

/**
 * Diz quando avançar ou reduzir a marcha só com rotação, velocidade e pedal.
 * No modo automático a rotação de troca acompanha o pedal: pé leve troca cedo, pé no fundo leva perto do corte.
 */
class ShiftAdvisor {
    private var lastT = 0L; private var lastRpm = 0.0; private var slope = 0.0
    private var push = 0.0; private var up = false; private var lowSince = 0L

    fun update(t: Long, rpm: Double?, speed: Double?, throttle: Double?, redline: Int, mode: ShiftMode, custom: Double? = null): ShiftState {
        if (rpm == null) { up = false; lowSince = 0; lastT = 0; return ShiftState() }
        val dt = (t - lastT) / 1000.0
        if (lastT == 0L || dt > 2) { slope = 0.0; push = pedal(throttle); lastT = t; lastRpm = rpm }
        else if (rpm != lastRpm && dt > 0) { slope = (rpm - lastRpm) / dt; lastRpm = rpm; lastT = t }
        val p = pedal(throttle)
        // Pisou, vale na hora. Aliviou, volta aos poucos: a troca em si tira o pé do pedal.
        push = if (p > push) p else push + (p - push) * 0.04

        val sport = custom ?: (redline - 250.0)
        val v = speed ?: 0.0
        val ratio = if (v > 8) rpm / v else 0.0
        val moving = ratio in 22.0..400.0      // abaixo disso é ponto morto ou embreagem
        val top = moving && ratio < 33         // última marcha: não há para onde avançar, a barra mede até o corte
        val target = if (top) sport else when (mode) {
            ShiftMode.SPORT -> sport
            ShiftMode.ECO -> ECO.coerceAtMost(sport)
            ShiftMode.AUTO -> ECO.coerceAtMost(sport).let { it + (sport - it) * push.pow(1.3) }
        }
        // A leitura chega atrasada: antecipa o que o motor sobe em 0,3 s.
        val soon = rpm + slope.coerceIn(0.0, 2500.0) * 0.3
        up = moving && !top && (soon >= target || up && rpm > target - 300)

        val lug = when (mode) { ShiftMode.SPORT -> 1300 + p * 1900; else -> 1150 + p * 900 }
        val low = moving && ratio < 100 && rpm < lug && !up
        if (!low) lowSince = 0 else if (lowSince == 0L) lowSince = t
        val down = low && t - lowSince >= 600
        val floor = target * 0.35
        return ShiftState(((rpm - floor) / (target - floor)).coerceIn(0.0, 1.0).toFloat(), if (up) ShiftAdvice.UP else if (down) ShiftAdvice.DOWN else ShiftAdvice.NONE, target.toInt())
    }

    /** O sensor de borboleta marca uns 14% com o pé fora. */
    private fun pedal(thr: Double?) = if (thr == null) 0.6 else ((thr - 16) / 60).coerceIn(0.0, 1.0)

    private companion object { const val ECO = 2500.0 }
}
