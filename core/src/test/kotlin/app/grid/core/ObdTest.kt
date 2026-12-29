package app.grid.core

import app.grid.core.geo.GeoPoint
import app.grid.core.obd.*
import app.grid.core.telemetry.Telemetry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.*

val loop = listOf(GeoPoint(-23.700, -46.700), GeoPoint(-23.700, -46.690), GeoPoint(-23.694, -46.690), GeoPoint(-23.694, -46.700), GeoPoint(-23.700, -46.700))

@OptIn(ExperimentalCoroutinesApi::class)
class ObdTest {
    @Test fun parsesSpacedAndNoisyLines() {
        assertContentEquals(intArrayOf(0x1A, 0xF8), ObdParser.data("SEARCHING...\r41 0C 1A F8 \r\r", 0x41, 0x0C))
        assertContentEquals(intArrayOf(0x1A, 0xF8), ObdParser.data("BUS INIT: ...OK\r410C1AF8\r", 0x41, 0x0C))
        assertEquals(ElmError.NO_DATA, ObdParser.error("NO DATA\r"))
        assertEquals(ElmError.BUS_ERROR, ObdParser.error("BUS INIT: ...ERROR"))
        assertNull(ObdParser.error("410C1AF8"))
    }

    @Test fun reassemblesCanMultiFrame() {
        val vin = "014\r0:490201314434\r1:47503030523535\r2:42313233343536"
        assertEquals("1D4GP00R55B123456", Diagnostics.parseVin(vin))
    }

    @Test fun dtcFormats() {
        assertEquals(listOf("P0420", "P0133"), Diagnostics.parseDtcs("43 04 20 01 33 00 00", 3, false))
        assertEquals(listOf("P0420", "C0133"), Diagnostics.parseDtcs("43 02 04 20 41 33", 3, true))
        assertEquals(emptyList(), Diagnostics.parseDtcs("43 00 00 00 00 00 00", 3, false))
        assertEquals("U0100", Diagnostics.decodeDtc(0xC1, 0x00))
    }

    @Test fun supportedMask() {
        val s = ObdParser.supported(0, intArrayOf(0xBE, 0x3E, 0xB8, 0x11))
        assertTrue(0x0C in s && 0x0D in s && 0x20 in s && 0x02 !in s)
    }

    @Test fun formula() {
        assertEquals(1726.0, Formula.parse("(A*256+B)/4")!!.eval(intArrayOf(0x1A, 0xF8)))
        assertEquals(-3.5, Formula.parse("-A/2 + 1,5")!!.eval(intArrayOf(10)))
        assertNull(Formula.parse("A**2")); assertNull(Formula.parse("(A")); assertNull(Formula.parse(""))
        assertNull(Formula.parse("B")!!.eval(intArrayOf(1)))
        assertNull(Formula.parse("A/0")!!.eval(intArrayOf(1)))
    }

    @Test fun everyCatalogPidDecodesWithoutCrash() {
        Sensors.all.filter { it.decode != null }.forEach { d -> assertNotNull(d.decode!!(intArrayOf(100, 100, 100, 100)), d.id) }
        assertEquals(Sensors.all.size, Sensors.all.map { it.id }.toSet().size)
        Sensors.all.flatMap { it.needs }.forEach { assertNotNull(Sensors[it], it) }
    }

    @Test fun sessionReadsOnlyWhatIsVisible() = runTest {
        val tel = Telemetry()
        val clock = { testScheduler.currentTime + 1 }
        val e = ObdEngine(tel, { setOf(S.RPM, S.COOLANT) }, now = clock)
        var proto = ""
        val job = launch { e.run(ElmSimulator(SimCar(loop), now = clock), null) { proto = it } }
        advanceTimeBy(20_000)
        val st = assertIs<ObdState.Online>(e.state.value)
        assertEquals("ISO 9141-2", st.protocol); assertEquals("3", proto)
        assertNotNull(tel.latest(S.RPM)); assertNotNull(tel.latest(S.COOLANT)); assertNull(tel.latest(S.THROTTLE))
        val rpm = tel.history(S.RPM, 0).size; val clt = tel.history(S.COOLANT, 0).size
        assertTrue(rpm > clt * 10, "rpm=$rpm coolant=$clt")
        assertTrue(e.rate.value > 5)
        job.cancel()
    }

    @Test fun scansFaultsWithoutBrandNames() = runTest {
        val tel = Telemetry(); val clock = { testScheduler.currentTime + 1 }
        val e = ObdEngine(tel, { setOf(S.RPM) }, now = clock)
        val job = launch { e.run(ElmSimulator(SimCar(loop), dtcs = listOf("0420", "0171"), now = clock), null) {} }
        advanceTimeBy(15_000)
        assertEquals("Leitor OBD2 v1.5", assertIs<ObdState.Online>(e.state.value).adapter)
        assertEquals(true to 2, e.exclusive { Diagnostics.status(it) })
        val s = e.exclusive { Diagnostics.scan(it, e.isCan) }
        assertTrue(s.milOn && s.conclusive); assertEquals(listOf("P0420", "P0171"), s.codes.map { it.code })
        assertTrue(e.exclusive { Diagnostics.clear(it) }); val c = e.exclusive { Diagnostics.scan(it, e.isCan) }
        assertTrue(c.conclusive && c.codes.isEmpty() && !c.milOn)
        job.cancel()
    }

    @Test fun survivesDumbCloneAndIgnitionCycle() = runTest {
        val tel = Telemetry(); val clock = { testScheduler.currentTime + 1 }
        val sim = ElmSimulator(SimCar(loop), dumbClone = true, now = clock).apply { ignition = false }
        val e = ObdEngine(tel, { setOf(S.RPM) }, now = clock)
        val job = launch { e.run(sim, "3") {} }
        advanceTimeBy(5000)
        assertIs<ObdState.WaitingEcu>(e.state.value)
        assertNotNull(tel.latest(S.VOLT))
        sim.ignition = true; advanceTimeBy(8000)
        assertIs<ObdState.Online>(e.state.value); assertNotNull(tel.latest(S.RPM))
        sim.ignition = false; advanceTimeBy(8000)
        assertIsNot<ObdState.Online>(e.state.value)
        sim.ignition = true; advanceTimeBy(8000)
        assertIs<ObdState.Online>(e.state.value)
        job.cancel()
    }

    @Test fun deadAdapterFailsInsteadOfHanging() = runTest {
        val dead = object : ElmTransport {
            override val label = "x"; override val incoming = Channel<ByteArray>()
            override suspend fun open() {}; override suspend fun write(data: ByteArray) {}; override fun close() {}
        }
        assertFailsWith<ElmException> { ObdEngine(Telemetry(), { emptySet() }, now = { 0 }).run(dead, null) {} }
    }

    /** Velocidade inteira, chegando pelo protocolo com atraso de K-line, contra o tempo exato do carro simulado. */
    @Test fun launchTimedThroughTheWholeStack() = runTest {
        val straight = listOf(GeoPoint(-23.0, -46.0), GeoPoint(-23.2, -46.0))
        val ref = SimCar(straight); var t = 0.0; var t0 = 0.0; while (ref.speed < 100) { ref.step(0.05); t += 0.05; if (ref.speed == 0.0) t0 = t }
        val tel = Telemetry(); val clock = { testScheduler.currentTime + 1 }; val out = HashMap<String, Double>()
        val e = ObdEngine(tel, { setOf(S.RPM, S.SPEED, S.THROTTLE) }, now = clock)
        val timer = app.grid.core.telemetry.AccelTimer { out[it.key] = it.seconds }
        val job = launch { e.run(ElmSimulator(SimCar(straight), now = clock), "3") {} }
        val feed = launch { tel.flow(S.SPEED).collect { r -> r?.let { timer.feed(it.t, it.value) } } }
        advanceTimeBy(40_000); job.cancel(); feed.cancel()
        assertEquals(t - t0, out["0-100"]!!, 0.35)
    }

    @Test fun diagnosticsEndToEnd() = runTest {
        val tel = Telemetry(); val clock = { testScheduler.currentTime + 1 }
        val e = ObdEngine(tel, { setOf(S.RPM) }, now = clock)
        val job = launch { e.run(ElmSimulator(SimCar(loop), now = clock), null) {} }
        advanceTimeBy(5000)
        val sup = (e.state.value as ObdState.Online).supported
        val r = e.exclusive { Diagnostics.read(it, e.isCan, sup) }
        assertTrue(r.milOn); assertEquals("P0420", r.codes.single().code); assertEquals("P0420", r.freezeCode)
        assertTrue(r.freeze.isNotEmpty()); assertTrue(r.monitors.isNotEmpty()); assertEquals("93HES16501Z100001", r.vin)
        assertTrue(e.exclusive { Diagnostics.clear(it) })
        assertTrue(e.exclusive { Diagnostics.read(it, e.isCan, sup) }.codes.isEmpty())
        job.cancel()
    }
}
