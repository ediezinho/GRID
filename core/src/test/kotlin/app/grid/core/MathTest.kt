package app.grid.core

import app.grid.core.dash.*
import app.grid.core.geo.*
import app.grid.core.model.*
import app.grid.core.obd.S
import app.grid.core.obd.SimCar
import app.grid.core.race.*
import app.grid.core.telemetry.*
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.*

class MathTest {
    @Test fun civicIdleAndCruiseConsumptionIsPlausible() {
        val c = CarProfile()
        val idle = EngineMath.litersPerHour(EngineMath.airflow(750.0, 32.0, 40.0, c.displacementL, 0.75), c.fuel, 0.0)
        assertTrue(idle in 0.5..1.3, "marcha lenta $idle L/h")
        val cruise = EngineMath.litersPerHour(EngineMath.airflow(2900.0, 50.0, 35.0, c.displacementL, c.volumetricEfficiency), c.fuel, 0.0)
        assertTrue(100 / cruise in 9.0..18.0, "100 km/h: ${100 / cruise} km/L")
        val peak = EngineMath.powerCv(EngineMath.airflow(6100.0, 98.0, 35.0, c.displacementL, c.volumetricEfficiency))
        assertTrue(peak in 90.0..135.0, "pico $peak cv")
    }

    @Test fun accelTimerInterpolates() {
        val out = HashMap<String, Double>()
        val a = AccelTimer { out[it.key] = it.seconds }
        // 10 km/h por segundo, amostrado a cada 230 ms e arredondado como a ECU faz
        var t = 0L
        while (t < 16000) { a.feed(t + 1, if (t < 2000) 0.0 else Math.floor((t - 2000) / 100.0)); t += 230 }
        assertEquals(10.0, out["0-100"]!!, 0.25); assertEquals(4.0, out["60-100"]!!, 0.15)
        assertNotNull(out["201m"])
    }

    @Test fun accelTimerAbortsWhenDriverLifts() {
        val out = ArrayList<String>(); val a = AccelTimer { out += it.key }
        listOf(0, 0, 20, 45, 30, 50, 70, 90, 105).forEachIndexed { i, v -> a.feed(i * 500L + 1, v.toDouble()) }
        assertTrue("0-100" !in out && "0-40" in out)
    }

    @Test fun accelTimerDiscardsRunAfterReadingGap() {
        val out = ArrayList<String>(); val a = AccelTimer { out += it.key }
        a.feed(1, 0.0); a.feed(301, 5.0); a.feed(601, 12.0); a.feed(5000, 70.0); for (i in 1..20) a.feed(5000L + i * 300, 70.0 + i * 3)
        assertEquals(emptyList(), out.filter { it.startsWith("0-") })
    }

    @Test fun gMeterIgnoresTilt() {
        for (tilt in listOf(0.0, 25.0, 60.0, 90.0)) {
            val g = GMeter(); val r = Math.toRadians(tilt)
            // aparelho reclinado: "cima" fica entre y e z
            val uy = cos(r); val uz = sin(r)
            repeat(200) { g.feed(0.0, 9.81 * uy, 9.81 * uz) }
            assertEquals(0.0, g.total, 0.01)
            // aceleração para frente de 0,4 G: frente = cima × direita
            val fy = uz; val fz = -uy
            repeat(60) { g.feed(0.2 * 9.81, 9.81 * (uy + 0.4 * fy), 9.81 * (uz + 0.4 * fz)) }
            assertEquals(0.4, g.longitudinal, 0.06, "tilt $tilt"); assertEquals(0.2, g.lateral, 0.04)
        }
    }

    @Test fun tripIntegration() {
        val tel = Telemetry(); val d = DerivedEngine(tel, { CarProfile() }, { 6.0 })
        for (i in 0..3600) { val t = 1L + i * 1000L; tel.publish(S.SPEED, 60.0, t); tel.publish(S.RPM, 2200.0, t); tel.publish(S.MAP, 45.0, t); d.tick(t) }
        assertEquals(60.0, d.trip.km, 0.1); assertTrue(d.trip.kml in 8.0..25.0, "${d.trip.kml}")
        assertEquals(d.trip.liters * 6, tel.latest(S.TRIP_COST)!!.value, 0.01)
    }

    @Test fun fuelLog() {
        val e = listOf(FuelEntry("a", 0, 1000.0, 40.0, 6.0), FuelEntry("b", 1, 1200.0, 10.0, 6.0, full = false), FuelEntry("c", 2, 1500.0, 40.0, 6.0))
        assertEquals(10.0, FuelLog.stats(e, 3).avgKml!!, 0.001)
        assertNull(FuelLog.stats(e.take(1), 3).avgKml)
        assertEquals(1.1, FuelLog.correction(1.0, 33.0, 30.0)!!, 0.001); assertNull(FuelLog.correction(1.0, 3.0, 3.0))
    }

    /** Civic 1.7 manual: relações reais aproximadas, em rpm por km/h. */
    @Test fun shiftAdvisorOnAManualCivic() {
        fun run(gear: Double, from: Double, to: Double, rate: Double, thr: Double, mode: ShiftMode = ShiftMode.AUTO): Pair<Double?, Double?> {
            val a = ShiftAdvisor(); var t = 1000L; var rpm = from; var up: Double? = null; var down: Double? = null
            while (if (rate >= 0) rpm <= to else rpm >= to) {
                val s = a.update(t, rpm, rpm / gear, thr, 6800, mode)
                if (s.advice == ShiftAdvice.UP && up == null) up = rpm; if (s.advice == ShiftAdvice.DOWN && down == null) down = rpm
                assertTrue(s.level in 0f..1f); t += 200; rpm += rate * 0.2
                if (rate == 0.0 && t > 5000) break
            }
            return up to down
        }
        val full = run(74.0, 2000.0, 6800.0, 1200.0, 85.0).first!!; assertTrue(full in 5900.0..6550.0, "pé no fundo $full")
        val calm = run(74.0, 1500.0, 6800.0, 500.0, 24.0).first!!; assertTrue(calm in 2300.0..3400.0, "pé leve $calm")
        assertTrue(run(74.0, 1500.0, 6800.0, 500.0, 85.0, ShiftMode.ECO).first!! < 2600)
        assertTrue(run(74.0, 1500.0, 6800.0, 500.0, 24.0, ShiftMode.SPORT).first!! > 6000)
        assertNull(run(29.0, 2500.0, 6500.0, 300.0, 85.0).first, "última marcha não tem para onde subir")
        assertNotNull(run(37.0, 1000.0, 1000.0, 0.0, 60.0).second, "quarta a 27 km/h pede redução")
        assertNull(run(134.0, 1000.0, 1000.0, 0.0, 60.0).second, "primeira não reduz")
        assertTrue(ShiftAdvisor().update(1000, 3500.0, 3500 / 29.0, 30.0, 6800, ShiftMode.AUTO).level < 0.4f, "em quinta a barra mede até o corte")
        val idle = ShiftAdvisor(); for (i in 1..20) assertEquals(ShiftAdvice.NONE, idle.update(i * 200L, 750.0, 0.0, 14.0, 6800, ShiftMode.AUTO).advice)
        assertEquals(ShiftState(), idle.update(9000, null, null, null, 6800, ShiftMode.AUTO))
    }

    @Test fun levelGrowsWithDistance() {
        assertEquals(1, Level.of(0.0, 0, 0).number); assertEquals(2, Level.of(50.0, 0, 0).number); assertEquals(2, Level.of(0.0, 2, 0).number)
        var last = 0; for (km in 0..200_000 step 37) { val l = Level.of(km.toDouble(), 0, 0); assertTrue(l.number >= last && l.progress in 0f..1f, "$l"); last = l.number }
    }

    @Test fun raceTimesLapAndGhost() {
        val mid = GeoPoint(-23.700, -46.695)
        val lap = listOf(mid) + loop.subList(1, 5) + mid
        val route = Route("r", "Quadra", "eu", 0, lap, circuit = true)
        val cum = Geo.cumulative(lap); var ids = 0
        fun drive(speed: Double, ghost: Run?): Pair<Run, Long?> {
            val r = RouteRunner(route, ghost, "eu", "Civic") { "${ids++}" }
            var last: RaceStatus? = null; var delta: Long? = null; var t = 1L
            r.feed(t, GeoPoint(-23.700, -46.6955), 50.0)
            var d = 5.0
            while (last?.last == null && t < 1_000_000) {
                t += 1000; last = r.feed(t, Geo.along(lap, cum, d % cum.last()).first, speed * 3.6)
                last.deltaMs?.let { delta = it }; d += speed
            }
            return last!!.last!! to delta
        }
        val slow = drive(20.0, null).first
        assertEquals(cum.last() / 20, slow.timeMs / 1000.0, 0.5)
        val (fast, delta) = drive(25.0, slow)
        assertTrue(fast.timeMs < slow.timeMs, "fast=${fast.timeMs} slow=${slow.timeMs}"); assertTrue(delta!! < 0, "delta=$delta")
    }

    @Test fun wrongWayDoesNotStart() {
        val r = RouteRunner(Route("r", "x", "eu", 0, loop), null, "", "") { "" }
        r.feed(1, GeoPoint(-23.700, -46.6995), 50.0)
        assertEquals(RacePhase.APPROACH, r.feed(1001, GeoPoint(-23.700, -46.7005), 50.0).phase)
    }

    @Test fun packerFillsPageWithoutOverlap() {
        for (p in Defaults.presets().flatMap { it.pages }) for (s in Shape.entries) {
            val k = GridPacker.pack(p.cards, s)
            assertEquals(CardTree.roots(p.cards).size, k.items.size)
            val cells = HashSet<Pair<Int, Int>>()
            for (i in k.items) for (x in i.x until i.x + i.w) for (y in i.y until i.y + i.h) { assertTrue(cells.add(x to y), "${p.name} $s"); assertTrue(x < 6) }
            if (s == Shape.WIDE) assertEquals(k.rows * 6, cells.size, "${p.name} tem buraco")
            if (s == Shape.WIDE) assertTrue(k.rows <= 6)
        }
    }

    @Test fun splitKeepsEveryCardInOrder() {
        for (p in Defaults.pages()) for (s in Shape.entries) for (rows in 3..8) {
            val parts = GridPacker.split(p.cards, s, rows)
            assertEquals(p.cards, parts.flatten())
            parts.filter { it.size > 1 }.forEach { assertTrue(GridPacker.pack(it, s).rows <= rows) }
        }
    }

    @Test fun simCarStaysPlausible() {
        val c = SimCar(loop); var top = 0.0
        repeat(6000) { c.step(0.05); top = maxOf(top, c.speed); assertTrue(c.rpm in 700.0..7200.0); assertTrue(abs(c.gLat) < 1.0) }
        assertTrue(top > 70, "$top")
    }

    @Test fun sunAndTripCodec() {
        val sp = GeoPoint(-23.55, -46.63)
        assertTrue(Geo.sunElevation(sp, 1767106800000) > 60)  // 30/12/2025 15:00 UTC = 12h em SP
        assertTrue(Geo.sunElevation(sp, 1767150000000) < 0)   // 00h em SP
        val p = TripPoint(1000, -23.5, -46.6, 88f, 3000f, null, 40f, 90f, 11.5f, null, null)
        assertEquals(p, TripPoint.decode(p.encode())); assertNull(TripPoint.decode("lixo"))
    }

    @Test fun decodesRealVectorTile() {
        val f = File("src/test/resources/zurich.mvt"); if (!f.exists()) return
        val feats = Mvt.decode(f.readBytes())
        assertTrue(feats.any { it.kind == MapKind.WATER && it.polygon }); assertTrue(feats.any { it.name != null })
        assertTrue(feats.count { it.kind >= MapKind.MINOR } > 50)
        assertTrue(feats.all { x -> x.parts.all { p -> p.all { it in -0.5f..1.5f } } })
    }
}
