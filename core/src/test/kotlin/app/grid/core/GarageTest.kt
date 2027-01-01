package app.grid.core

import app.grid.core.geo.*
import app.grid.core.model.*
import app.grid.core.telemetry.AccelResult
import app.grid.core.trip.TripLog
import kotlin.test.*

class GarageTest {
    private fun r(s: Double) = mapOf("0-100" to AccelResult("0-100", s, 1))
    private val civic = CarProfile(); private val mobi = CarProfile("Fiat", "Mobi", 2024, 74)
    private var n = 0; private val id = { "id${n++}" }
    private val old = AppState(profile = DriverProfile("eu", "Ana", civic, 172.0, r(11.2), 1240.0), fuel = listOf(FuelEntry("f", 1, 100.0, 40.0, 6.0)), litersSinceFill = 12.5)
    private val two = Garage.migrate(old) { "p1" }.let { Garage.add(it, GarageCar("p2", mobi)) }

    @Test fun versaoAntigaViraP1SemPerderNada() {
        val s = Garage.migrate(old, id); val c = s.profile.cars.single()
        assertEquals(listOf<Any>(civic, 172.0, r(11.2), 1240.0, 12.5, CarUse.OWN), listOf(c.info, c.topSpeed, c.best, c.km, c.litersSinceFill, c.use)); assertEquals(c.id, s.fuel.single().carId); assertEquals(c, s.car)
        assertEquals(s, Garage.migrate(s, id), "a segunda abertura não muda nada")
    }

    @Test fun trocarDeCarroEDeP1() {
        val rent = Garage.add(two, GarageCar("al", mobi, CarUse.RENTAL)); val d = Garage.settle(rent.copy(driving = "al"))
        assertEquals("al", d.car.id); assertEquals(civic, d.profile.car, "o carro do perfil continua sendo o P1"); assertEquals(listOf("P1", "P2", "Alugado"), d.profile.cars.map { Garage.tag(d.profile.cars, it) })
        val p = Garage.settle(Garage.promote(d, "p2")); assertEquals(mobi, p.profile.car); assertEquals("P1", Garage.seat(p.profile.cars, "p2")); assertEquals("al", p.car.id)
        assertEquals(p, Garage.promote(p, "al"), "alugado não vira P1"); assertNull(Garage.settle(d.copy(driving = "p1")).driving); assertNull(Garage.settle(d.copy(driving = "sumiu")).driving)
    }

    @Test fun apagarCarro() {
        val s = Garage.settle(Garage.remove(two.copy(driving = "p2", fuel = two.fuel + FuelEntry("g", 1, 1.0, 1.0, 1.0, carId = "p2")), "p2"))
        assertEquals(listOf("p1"), s.profile.cars.map { it.id }); assertNull(s.driving); assertEquals(listOf("f"), s.fuel.map { it.id }); assertEquals(setOf("p2"), s.removedCars)
        assertEquals(s, Garage.remove(s, "p1"), "o último carro próprio fica")
    }

    @Test fun contaJuntaDoisAparelhosSemSomarNemRessuscitar() {
        val away = two.profile.copy(cars = listOf(GarageCar("p1", civic, topSpeed = 180.0, best = r(10.9), km = 1300.0), GarageCar("p2", mobi, km = 5.0), GarageCar("x", mobi)), totalKm = 1305.0)
        val here = Garage.remove(two, "p2"); val m = Garage.merge(here, away, setOf("x"), false)
        assertEquals(listOf("p1"), m.profile.cars.map { it.id }); assertEquals(1300.0, m.profile.cars[0].km); assertEquals(10.9, m.profile.cars[0].best["0-100"]!!.seconds); assertEquals(12.5, m.profile.cars[0].litersSinceFill); assertEquals(1305.0, m.profile.totalKm)
        assertEquals(m, Garage.merge(m, away, setOf("x"), false), "juntar de novo não muda nada")
    }

    @Test fun valeQuemMexeuPorUltimo() {
        val base = two.profile; val gol = mobi.copy(model = "Gol"); val away = base.copy(name = "Ana Souza", cars = listOf(base.cars[1].copy(info = gol), base.cars[0]))
        val quiet = Garage.merge(two, away, emptySet(), false, base); assertEquals("Ana Souza", quiet.profile.name); assertEquals(listOf("p2", "p1"), quiet.profile.cars.map { it.id }); assertEquals(gol, quiet.profile.car)
        val busy = Garage.edit(two, "p2") { it.copy(info = mobi.copy(year = 2020)) }.let { it.copy(profile = it.profile.copy(name = "Aninha")) }; val m = Garage.merge(busy, away, emptySet(), false, base)
        assertEquals("Aninha", m.profile.name); assertEquals(2020, m.profile.cars.first { it.id == "p2" }.info.year)
        val more = Garage.add(two, GarageCar("p3", gol)); assertEquals(listOf("p1", "p2", "p3"), Garage.merge(more, base, emptySet(), false, base).profile.cars.map { it.id })
    }

    @Test fun aparelhoNovoRecebeOCarroDaConta() {
        val novo = Garage.migrate(AppState(profile = DriverProfile("b")), id); val m = Garage.merge(novo, two.profile, emptySet(), true)
        assertEquals(listOf("p1", "p2"), m.profile.cars.map { it.id }); assertEquals("Ana", m.profile.name); assertEquals(1240.0, m.profile.totalKm)
        val usado = Garage.edit(novo, novo.car.id) { it.copy(km = 30.0) }; assertEquals(3, Garage.merge(usado, two.profile, emptySet(), true).profile.cars.size, "carro já usado aqui não some")
        assertEquals(novo.profile.cars, Garage.merge(novo, DriverProfile("c"), emptySet(), true).profile.cars, "conta vazia não apaga o carro daqui")
    }

    private fun p(east: Double, north: Double = 0.0) = GeoPoint(-23.55 + north / 111195, -46.63 + east / (111195 * Math.cos(Math.toRadians(23.55))))

    @Test fun rastroNaoLigaPulosDoGps() {
        val t = Trail(); t.add(p(-9000.0), 0) // última posição guardada, de outro lugar
        for (i in 0..20) t.add(p(i * 20.0), 1000L + i * 1000); assertEquals(1, t.legs().size); assertEquals(21, t.size); assertEquals(p(0.0), t.legs()[0][0])
        t.add(p(900.0, 700.0), 22_000); for (i in 21..30) t.add(p(i * 20.0), 2000L + i * 1000); assertEquals(listOf(21, 10), t.legs().map { it.size }, "ponto maluco no meio some")
        for (i in 0..5) t.add(p(4000 + i * 20.0), 120_000L + i * 1000); assertEquals(3, t.legs().size, "app parado por um tempo"); assertEquals(6, t.since(t.size - 6).size)
        val fast = Trail(); for (i in 0..50) fast.add(p(i * 70.0), i * 1000L); assertEquals(1, fast.legs().size, "250 km/h não é pulo"); t.clear(); assertTrue(t.legs().isEmpty() && t.size == 0)
    }

    @Test fun trajetoGravadoTambemSeparaOsPulos() {
        fun q(t: Int, e: Double?) = TripPoint(t, e?.let { p(it).lat }, e?.let { p(it).lon }, 60f, null, null, null, null, null, null, null)
        val l = TripLog.legs(listOf(q(0, -8000.0)) + (1..10).map { q(it * 1000, it * 16.0) } + listOf(q(11_000, null)) + (40..50).map { q(it * 1000, it * 16.0) })
        assertEquals(listOf(10, 11), l.map { it.size }); assertEquals(1, TripLog.legs((0..60).map { q(it * 1000, it * 30.0) }).size)
    }

    /** O fundo do card segue quem mexeu por último, e um fundo de versão mais nova não se perde. */
    @Test fun fundoDoCard() {
        assertEquals(CardBack.entries.size, CardBack.entries.map { it.key }.toSet().size); assertEquals(CardBack.LANES, CardBack.of("do futuro"))
        val s = Garage.migrate(AppState(profile = DriverProfile("a", "Ana"))) { "x" }; val p = s.profile; fun go(here: String, there: String, base: String?, fresh: Boolean = false) = Garage.merge(s.copy(profile = p.copy(back = here)), p.copy(back = there), emptySet(), fresh, base?.let { p.copy(back = it) }).profile.back
        assertEquals("rain", go("", "rain", "")); assertEquals("flag", go("flag", "rain", "rain")); assertEquals("flag", go("flag", "rain", "nuts")); assertEquals("do futuro", go("", "do futuro", "")); assertEquals("rain", go("flag", "rain", null, true))
    }
}
