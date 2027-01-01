package app.grid.core.telemetry

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap

data class Reading(val value: Double, val t: Long)

/** Último valor e histórico curto de cada sensor. Único ponto de troca entre leitura, cálculo e tela. */
class Telemetry(private val historySize: Int = 2400) {
    private class Slot(n: Int) {
        val flow = MutableStateFlow<Reading?>(null)
        val v = FloatArray(n); val t = LongArray(n); var head = 0; var size = 0
    }

    private val slots = ConcurrentHashMap<String, Slot>()
    private fun slot(id: String) = slots.getOrPut(id) { Slot(historySize) }

    fun flow(id: String): StateFlow<Reading?> = slot(id).flow
    fun latest(id: String): Reading? = slots[id]?.flow?.value

    /** Valor só se for recente. */
    fun fresh(id: String, now: Long, maxAgeMs: Long = 3000): Double? = latest(id)?.takeIf { now - it.t <= maxAgeMs }?.value

    fun publish(id: String, value: Double, t: Long) {
        if (!value.isFinite()) return
        val s = slot(id)
        synchronized(s) {
            s.v[s.head] = value.toFloat(); s.t[s.head] = t
            s.head = (s.head + 1) % historySize
            if (s.size < historySize) s.size++
        }
        s.flow.value = Reading(value, t)
    }

    fun history(id: String, since: Long): List<Reading> {
        val s = slots[id] ?: return emptyList()
        synchronized(s) {
            val out = ArrayList<Reading>()
            for (i in 0 until s.size) {
                val k = (s.head - s.size + i + historySize) % historySize
                if (s.t[k] >= since) out += Reading(s.v[k].toDouble(), s.t[k])
            }
            return out
        }
    }

    private inline fun Slot.each(since: Long, f: (Float, Long) -> Unit) = synchronized(this) { for (i in 0 until size) { val k = (head - size + i + historySize) % historySize; if (t[k] >= since) f(v[k], t[k]) } }

    /** Média de cada pedaço de tempo a partir de [from], sem criar objetos. Pedaço sem leitura fica NaN. */
    fun buckets(id: String, from: Long, stepMs: Long, out: FloatArray) {
        out.fill(Float.NaN); val s = slots[id] ?: return; var at = -1; var sum = 0.0; var n = 0
        s.each(from) { x, t -> val k = ((t - from) / stepMs).toInt(); if (k != at) { if (n > 0 && at in out.indices) out[at] = (sum / n).toFloat(); at = k; sum = 0.0; n = 0 }; sum += x; n++ }
        if (n > 0 && at in out.indices) out[at] = (sum / n).toFloat()
    }

    /** Maior valor e média desde [since]. Null sem leitura no período. */
    fun summary(id: String, since: Long): Pair<Float, Float>? {
        val s = slots[id] ?: return null; var top = Float.NEGATIVE_INFINITY; var sum = 0.0; var n = 0
        s.each(since) { x, _ -> if (x > top) top = x; sum += x; n++ }
        return if (n == 0) null else top to (sum / n).toFloat()
    }

    fun clear() { slots.values.forEach { s -> synchronized(s) { s.size = 0; s.head = 0 }; s.flow.value = null } }
}
