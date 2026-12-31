package app.grid.core.trip

import app.grid.core.model.TripMeta
import app.grid.core.model.TripPoint
import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import app.grid.core.telemetry.AccelResult
import java.text.Normalizer
import java.util.Calendar
import java.util.TimeZone

enum class TripPeriod(val label: String) { ALL("Tudo"), TODAY("Hoje"), WEEK("7 dias"), MONTH("30 dias"), YEAR("Este ano") }

data class TripFilter(val query: String = "", val favorites: Boolean = false, val period: TripPeriod = TripPeriod.ALL, val minKm: Int = 0, val accel: Boolean = false) {
    /** Quantos filtros do painel estão ligados, sem contar a busca e os favoritos. */
    val count get() = (if (period != TripPeriod.ALL) 1 else 0) + (if (minKm > 0) 1 else 0) + (if (accel) 1 else 0)
    val active get() = query.isNotBlank() || favorites || count > 0
}

/** Soma de vários trajetos. Num dia com trajetos reais, os da demonstração aparecem mas não contam. */
class TripSum(trips: List<TripMeta>) {
    val counted = trips.filterNot { it.demo }.ifEmpty { trips }
    val km = counted.sumOf { it.km }
    val ms = counted.sumOf { (it.endedAt - it.startedAt).coerceAtLeast(0) }
    val liters = counted.sumOf { it.liters }
    val cost = counted.sumOf { it.cost }
    val top = counted.maxOfOrNull { it.topSpeed } ?: 0.0
    val avg = if (ms > 0) counted.sumOf { it.avgSpeed * (it.endedAt - it.startedAt).coerceAtLeast(0) } / ms else 0.0
    val kml: Double? = counted.filter { it.liters > 0.05 }.let { l -> l.sumOf { it.liters }.takeIf { it > 0 }?.let { lt -> l.sumOf { it.km } / lt } }
    val accel: List<AccelResult> = counted.flatMap { it.accel }.groupBy { it.key }.map { (_, l) -> l.minBy { it.seconds } }
}

/** Um dia de uso. O trajeto que passa da meia-noite fica no dia em que começou. */
class TripDay(val year: Int, val month: Int, val day: Int, val trips: List<TripMeta>) {
    val key = "$year-$month-$day"
    val at = trips.first().startedAt
    val sum = TripSum(trips)
}

object TripLog {
    private val months = listOf("janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro")
    private val week = listOf("domingo", "segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado")

    private fun cal(ms: Long, tz: TimeZone) = Calendar.getInstance(tz).apply { timeInMillis = ms }
    private fun dayStart(ms: Long, tz: TimeZone) = cal(ms, tz).apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }

    fun days(trips: List<TripMeta>, tz: TimeZone = TimeZone.getDefault()): List<TripDay> = trips.sortedByDescending { it.startedAt }
        .groupBy { val c = cal(it.startedAt, tz); Triple(c[Calendar.YEAR], c[Calendar.MONTH] + 1, c[Calendar.DAY_OF_MONTH]) }
        .map { (d, l) -> TripDay(d.first, d.second, d.third, l) }

    /** "Hoje", "Ontem" ou "Segunda, 29 de dezembro", com o ano só quando não é o atual. */
    fun dayName(ms: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = cal(ms, tz); val n = cal(now, tz)
        return when (daysAgo(ms, now, tz)) {
            0 -> "Hoje"; 1 -> "Ontem"
            else -> week[c[Calendar.DAY_OF_WEEK] - 1].substringBefore('-').replaceFirstChar { it.uppercase() } + ", ${c[Calendar.DAY_OF_MONTH]} de ${months[c[Calendar.MONTH]]}" + if (c[Calendar.YEAR] != n[Calendar.YEAR]) " de ${c[Calendar.YEAR]}" else ""
        }
    }
    fun longDate(ms: Long, tz: TimeZone = TimeZone.getDefault()): String { val c = cal(ms, tz); return "${c[Calendar.DAY_OF_MONTH]} de ${months[c[Calendar.MONTH]]} de ${c[Calendar.YEAR]}" }

    private fun daysAgo(ms: Long, now: Long, tz: TimeZone): Int { val d = dayStart(now, tz).timeInMillis - dayStart(ms, tz).timeInMillis; return Math.round(d / 86_400_000.0).toInt() }

    fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }

    fun filter(trips: List<TripMeta>, f: TripFilter, now: Long, tz: TimeZone = TimeZone.getDefault()): List<TripMeta> {
        val words = fold(f.query).split(' ', ',').filter { it.isNotEmpty() && it != "de" && it != "do" && it != "da" }
        return trips.filter { t ->
            (!f.favorites || t.favorite) && t.km >= f.minKm && (!f.accel || t.accel.isNotEmpty()) && when (f.period) {
                TripPeriod.ALL -> true; TripPeriod.TODAY -> daysAgo(t.startedAt, now, tz) == 0
                TripPeriod.WEEK -> daysAgo(t.startedAt, now, tz) < 7; TripPeriod.MONTH -> daysAgo(t.startedAt, now, tz) < 30
                TripPeriod.YEAR -> cal(t.startedAt, tz)[Calendar.YEAR] == cal(now, tz)[Calendar.YEAR]
            } && matches(t, words, now, tz)
        }
    }

    private fun matches(t: TripMeta, words: List<String>, now: Long, tz: TimeZone): Boolean {
        if (words.isEmpty()) return true
        val c = cal(t.startedAt, tz); val d = c[Calendar.DAY_OF_MONTH]; val m = c[Calendar.MONTH] + 1; val y = c[Calendar.YEAR]
        val name = fold(t.name); val month = fold(months[m - 1]); val wd = fold(week[c[Calendar.DAY_OF_WEEK] - 1]); val ago = daysAgo(t.startedAt, now, tz)
        return words.all { w ->
            val p = w.split('/', '-', '.')
            // 29/12, 29/12/26 e 12/2026 são datas; um número solto é o dia, o ano ou parte do nome.
            val nums = p.map { it.toIntOrNull() }
            when {
                p.size in 2..3 && p[0].isNotEmpty() && nums.withIndex().all { (i, n) -> n != null || (i == p.lastIndex && p[i].isEmpty()) } -> {
                    if (p.size == 2 && nums[1] != null && nums[1]!! > 31) nums[0] == m && nums[1] == y
                    else nums[0] == d && (nums[1] == null || nums[1] == m || p.size == 2 && p[1].length == 1 && m.toString().startsWith(p[1])) && (p.size < 3 || nums[2] == null || nums[2] == y || nums[2] == y % 100 || y.toString().startsWith(p[2])) || w in name
                }
                nums.size == 1 && nums[0] != null -> nums[0] == d || nums[0] == y || w in name
                else -> w in name || month.startsWith(w) || wd.startsWith(w) || wd.replace("-", " ").startsWith(w) || w == "hoje" && ago == 0 || w == "ontem" && ago == 1 || t.demo && "demo".startsWith(w)
            }
        }
    }

    /** Separa o caminho onde o GPS pulou, para o mapa não ligar os dois lados com uma reta. */
    fun legs(p: List<TripPoint>): List<List<TripPoint>> {
        val out = ArrayList<ArrayList<TripPoint>>()
        for (x in p) {
            if (x.lat == null || x.lon == null) continue
            val l = out.lastOrNull()?.last()
            if (l == null || Geo.jump(GeoPoint(l.lat!!, l.lon!!), GeoPoint(x.lat, x.lon), (x.t - l.t).toLong())) out += arrayListOf(x) else out.last() += x
        }
        return out.filter { it.size > 1 }
    }

    /**
     * Some com tudo perto da saída e da chegada, para uma imagem pública não mostrar onde a pessoa mora. A distância é em linha reta e vale para as pontas
     * de todos os trajetos. O caminho volta em trechos separados: ligar os dois lados do que sumiu apontaria para lá.
     */
    fun hideEnds(legs: List<List<TripPoint>>, meters: Double): List<List<TripPoint>> {
        val geo = legs.map { l -> l.filter { it.lat != null && it.lon != null } }.filter { it.size > 1 }
        fun at(x: TripPoint) = GeoPoint(x.lat!!, x.lon!!)
        val ends = geo.flatMap { listOf(at(it.first()), at(it.last())) }; val out = ArrayList<List<TripPoint>>()
        for (l in geo) {
            var cur = ArrayList<TripPoint>(); var last: TripPoint? = null
            fun close() { if (cur.size > 1) out += cur; cur = ArrayList() }
            for (p in l) {
                val far = ends.none { Geo.distance(it, at(p)) <= meters }
                if (!far || last?.let { p.t - it.t > 60_000 } == true) close()
                if (far) cur.add(p)
                last = p
            }
            close()
        }
        return out
    }
}
