package app.grid.core

import app.grid.core.dash.*
import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import app.grid.core.model.*
import app.grid.core.obd.S
import app.grid.core.telemetry.AccelResult
import app.grid.core.trip.*
import java.util.*
import kotlin.test.*

class TripsAndCardsTest {
    private val tz = TimeZone.getTimeZone("America/Sao_Paulo")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) = Calendar.getInstance(tz).apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis
    private fun trip(id: String, start: Long, km: Double, min: Int, name: String = "", fav: Boolean = false, demo: Boolean = false, l: Double = km / 10, accel: List<AccelResult> = emptyList()) =
        TripMeta(id, start, start + min * 60000L, km, l, l * 6, 100.0 + km, km / min * 60, accel, demo, name, fav)
    private val now = at(2026, 12, 30, 21)
    private val all = listOf(
        trip("a", at(2026, 12, 30, 8), 10.0, 20, "Trabalho"), trip("b", at(2026, 12, 30, 23, 50), 30.0, 40, fav = true, accel = listOf(AccelResult("0-100", 11.2, 0))),
        trip("c", at(2026, 12, 29, 9), 5.0, 10, "Padaria São João"), trip("d", at(2026, 12, 29, 10), 50.0, 60, demo = true), trip("e", at(2025, 11, 2, 7), 420.0, 300, "Viagem Santos 2"))

    @Test fun diasSomamSeusTrajetos() {
        val d = TripLog.days(all.shuffled(Random(3)), tz)
        assertEquals(listOf(listOf("b", "a"), listOf("d", "c"), listOf("e")), d.map { x -> x.trips.map { it.id } }, "a madrugada fica no dia da partida")
        assertEquals(40.0, d[0].sum.km, 1e-9); assertEquals(60 * 60000L, d[0].sum.ms); assertEquals(10.0, d[0].sum.kml!!, 1e-9); assertEquals(130.0, d[0].sum.top)
        assertEquals(40.0, d[0].sum.avg, 1e-6); assertEquals(5.0, d[1].sum.km, 1e-9, "demonstração não entra na soma do dia")
        assertEquals(listOf("Hoje", "Ontem", "Domingo, 2 de novembro de 2025"), d.map { TripLog.dayName(it.at, now, tz) })
    }

    @Test fun buscaPorDataENome() {
        fun q(s: String) = TripLog.filter(all, TripFilter(s), now, tz).map { it.id }.joinToString("")
        for ((s, want) in listOf("" to "abcde", "trabalho" to "a", "sao joao" to "c", "PADÁRIA" to "c", "29/12" to "cd", "29/12/2026" to "cd", "29/12/26" to "cd", "2/11" to "e", "29/1" to "cd", "30/" to "ab", "29 de dezembro" to "cd", "dezembro" to "abcd", "dez 2026" to "abcd",
            "11/2025" to "e", "2025" to "e", "hoje" to "ab", "ontem" to "cd", "terça" to "cd", "terça-feira" to "cd", "santos 2" to "e", "30/11" to "", "xyz" to "", "demo" to "d")) assertEquals(want, q(s), "busca \"$s\"")
    }

    @Test fun filtrosSeCombinam() {
        fun f(x: TripFilter) = TripLog.filter(all, x, now, tz).joinToString("") { it.id }
        assertEquals("b", f(TripFilter(favorites = true))); assertEquals("ab", f(TripFilter(period = TripPeriod.TODAY))); assertEquals("abcd", f(TripFilter(period = TripPeriod.WEEK)))
        assertEquals("abcd", f(TripFilter(period = TripPeriod.YEAR))); assertEquals("bde", f(TripFilter(minKm = 20))); assertEquals("b", f(TripFilter(accel = true))); assertEquals("", f(TripFilter("trabalho", favorites = true)))
        assertEquals(2, TripFilter("x", true, TripPeriod.WEEK, 5).count); assertFalse(TripFilter(" ").active)
    }

    @Test fun esconderPontasTiraACasa() {
        val p = (0..400).map { TripPoint(it * 1000, -23.70 + it * 0.0001, -46.69, 40f, null, null, null, null, null, null, null) }
        val home = GeoPoint(p[0].lat!!, p[0].lon!!); val end = GeoPoint(p.last().lat!!, p.last().lon!!)
        fun far(r: List<List<TripPoint>>) = r.flatten().all { Geo.distance(home, GeoPoint(it.lat!!, it.lon!!)) > 300 && Geo.distance(end, GeoPoint(it.lat!!, it.lon!!)) > 300 }
        val r = TripLog.hideEnds(listOf(p), 300.0)
        assertEquals(1, r.size); assertTrue(r[0].size in 300..350, "${r[0].size}"); assertTrue(far(r))
        assertTrue(TripLog.hideEnds(listOf(p.take(20)), 300.0).isEmpty(), "trajeto curto não mostra nada")
        // Ida e volta para casa: nenhum ponto perto dela, nem no meio, e nenhuma linha ligando os dois lados do que sumiu.
        val back = TripLog.hideEnds(listOf(p + p.reversed() + p), 300.0)
        assertTrue(far(back)); assertEquals(3, back.size)
        for (l in back) for ((a, b) in l.zipWithNext()) assertTrue(Geo.distance(GeoPoint(a.lat!!, a.lon!!), GeoPoint(b.lat!!, b.lon!!)) < 100)
        // A saída de um trajeto também some do outro.
        assertTrue(far(TripLog.hideEnds(listOf(p, p.drop(40)), 300.0)))
    }

    private val l = CardSpec("L", sensor = S.RPM, viz = Viz.ELL, w = 6, h = 6)
    private fun n(id: String, w: Int = 2, h: Int = 2, inside: String? = null) = CardSpec(id, sensor = S.V, viz = Viz.NUMBER, w = w, h = h, inside = inside)
    private fun slots(c: List<CardSpec>, s: Shape, cw: Float, rh: Float) = GridPacker.slots(c, GridPacker.pack(c, s), cw, rh)

    @Test fun cardsPreenchemOCantoDoL() {
        for (notch in Notch.entries) for (thick in 0..2) for (k in 1..5) for ((shape, cw, rh) in listOf(Triple(Shape.WIDE, 169f, 89f), Triple(Shape.TALL, 67f, 58f), Triple(Shape.SLIM, 46f, 44f), Triple(Shape.DUO, 86f, 79f))) {
            val cards = listOf(l.copy(notch = notch, thick = thick)) + (1..k).map { n("$it", w = 1 + it % 3 * 2, h = 1 + it % 4, inside = "L") } + n("fora")
            val s = slots(cards, shape, cw, rh); assertEquals(cards.size, s.size); assertEquals("L", s[0].card.id)
            val big = s[0]; val kids = s.filter { it.depth == 1 }; assertEquals(k, kids.size); assertTrue(big.full)
            assertEquals((big.w - big.arm) * (big.h - big.arm), kids.sumOf { (it.w * it.h).toDouble() }.toFloat(), 2f, "$notch $shape $k: sobrou ou sobrepôs")
            for (x in kids) { assertTrue(big.inNotch(x.x + x.w / 2, x.y + x.h / 2)); assertTrue(x.x >= big.x - .01f && x.x + x.w <= big.x + big.w + .01f && x.y >= big.y - .01f && x.y + x.h <= big.y + big.h + .01f) }
            for (a in kids) for (b in kids) if (a !== b) assertFalse(a.x + .1f < b.x + b.w && b.x + .1f < a.x + a.w && a.y + .1f < b.y + b.h && b.y + .1f < a.y + a.h)
        }
    }

    @Test fun soltarCards() {
        fun List<CardSpec>.s() = joinToString(" ") { it.id + (it.inside?.let { i -> "<$i" } ?: "") }
        val c = listOf(l, n("a"), n("b"), n("c", inside = "L"))
        assertEquals("L b c<L a<L", CardTree.drop(c, "a", "L", true).s()); assertEquals("L c b a<L", CardTree.drop(c, "a", "c", false).s(), "troca de dentro com fora")
        assertEquals("L a b c", CardTree.drop(c, "c", null, false).s()); assertEquals("a L b c<L", CardTree.drop(c, "a", "L", false).s())
        assertEquals(c, CardTree.drop(c, "L", "L", true)); assertEquals(c, CardTree.drop(c, "L", "c", false), "o L não entra em si mesmo"); assertEquals(c, CardTree.drop(c, "c", "L", false))
        val two = c + l.copy(id = "M") + l.copy(id = "N")
        val nested = CardTree.drop(two, "M", "L", true); assertEquals("L", nested.first { it.id == "M" }.inside)
        assertEquals(nested, CardTree.drop(nested, "L", "M", true))
        val deep = CardTree.drop(nested, "a", "M", true); assertEquals("M", deep.first { it.id == "a" }.inside)
        assertEquals(deep.size, slots(deep, Shape.TALL, 67f, 58f).size, "nenhum card some")
    }

    @Test fun nadaSomeComDadosEstranhos() {
        val odd = listOf(l.copy(inside = "M"), l.copy(id = "M", inside = "L"), n("a", inside = "sumiu"), n("b", inside = "M"), n("c", inside = "a"), n("d", inside = "d"))
        assertEquals(odd.size, slots(odd, Shape.WIDE, 100f, 80f).map { it.card.id }.toSet().size)
        val gone = listOf(l, n("a", inside = "L")).drop(1); assertEquals(1, slots(gone, Shape.TALL, 60f, 50f).size, "sem o L o card volta para a grade")
        for (p in Defaults.presets().flatMap { it.pages }) for (s in Shape.entries) { assertEquals(p.cards.size, slots(p.cards, s, 80f, 70f).size); for (r in 3..8) assertEquals(p.cards.toSet(), GridPacker.split(p.cards, s, r).flatten().toSet()) }
    }

    @Test fun picoMediaEPedacosDeTempo() {
        val t = app.grid.core.telemetry.Telemetry(8); val out = FloatArray(4)
        assertNull(t.summary("a", 0)); t.buckets("a", 0, 100, out); assertTrue(out.all { it.isNaN() })
        for ((v, at) in listOf(10.0 to 0L, 20.0 to 50L, 90.0 to 120L, 30.0 to 310L)) t.publish("a", v, at)
        t.buckets("a", 0, 100, out); assertEquals(listOf(15f, 90f), out.take(2)); assertTrue(out[2].isNaN()); assertEquals(30f, out[3])
        assertEquals(90f to 37.5f, t.summary("a", 0)); assertEquals(30f to 30f, t.summary("a", 200), "fora do período não conta"); assertNull(t.summary("a", 999))
        for (i in 0..20) t.publish("a", i.toDouble(), 1000L + i); assertEquals(20f to 16.5f, t.summary("a", 0), "só cabe o que o histórico guarda")
    }
}
