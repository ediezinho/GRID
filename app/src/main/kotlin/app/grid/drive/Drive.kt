package app.grid.drive

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Surface
import androidx.core.content.ContextCompat
import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import app.grid.core.geo.Trail
import app.grid.core.model.LinkKind
import app.grid.core.model.TripMeta
import app.grid.core.model.TripPoint
import app.grid.core.model.car
import app.grid.core.model.main
import app.grid.core.obd.*
import app.grid.core.race.*
import app.grid.core.telemetry.*
import app.grid.alert.Alerts
import app.grid.core.model.AlertKind
import app.grid.data.Store
import app.grid.data.newId
import app.grid.link.transportFor
import app.grid.ui.Br
import app.grid.ui.delta
import app.grid.ui.lapTime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.BufferedWriter
import java.util.concurrent.ConcurrentHashMap

data class Fix(val point: GeoPoint, val speed: Double, val heading: Double, val altitude: Double, val accuracy: Double, val t: Long)
data class AccelMark(val result: AccelResult, val record: Boolean, val delta: Double?)

/** Coração do app: junta ECU, GPS e acelerômetro. Existe uma vez só e serve celular, multimídia e Android Auto ao mesmo tempo. */
class Drive(private val ctx: Context, val store: Store, private val scope: CoroutineScope, private val alerts: Alerts) {
    val telemetry = Telemetry()
    fun now() = SystemClock.elapsedRealtime()

    // Sensores na tela, com contagem: o mesmo card pode estar no celular e no carro.
    private val visible = ConcurrentHashMap<String, Int>()
    fun show(id: String) { visible.merge(id, 1, Int::plus) }
    fun hide(id: String) { visible.computeIfPresent(id) { _, n -> if (n <= 1) null else n - 1 } }

    private val tripNeeds = setOf(S.SPEED, S.RPM, S.MAP, S.THROTTLE, S.COOLANT, S.KML, S.VOLT)
    val engine = ObdEngine(telemetry, { visible.keys.toSet() }, { if (tripId != null || store.state.value.autoTrip) tripNeeds else emptySet() }, ::now)
    val obd: StateFlow<ObdState> = engine.state

    internal val derived = DerivedEngine(telemetry, { store.state.value.car.info }, { store.state.value.fuelPrice })
    val gmeter = GMeter()
    private val _fix = MutableStateFlow<Fix?>(null)
    val fix: StateFlow<Fix?> = _fix.asStateFlow()

    /** Rastro desde a partida. Quem desenha observa a versão. */
    val trail = Trail()
    val trailVersion = MutableStateFlow(0)

    internal val _accel = MutableStateFlow<Map<String, AccelMark>>(emptyMap())
    val accel: StateFlow<Map<String, AccelMark>> = _accel.asStateFlow()
    val accelElapsed = MutableStateFlow<Double?>(null)
    private val accelTimer = AccelTimer { r ->
        val best = store.state.value.car.best[r.key]?.seconds
        val rec = if (demo) best == null || r.seconds < best else store.recordAccel(r.copy(at = System.currentTimeMillis()))
        _accel.update { it + (r.key to AccelMark(r, rec, best?.let { b -> r.seconds - b })) }
        if (rec && !demo) alerts.post(AlertKind.RECORD, "Novo recorde: ${AccelTimer.label(r.key)}", "%.2f s".format(Br, r.seconds) + (best?.let { ", %.2f s mais rápido que antes".format(Br, it - r.seconds) } ?: ""))
    }

    // ---- percurso ----
    val race = MutableStateFlow<RaceStatus?>(null)
    val raceRoute = MutableStateFlow<Route?>(null)
    private var runner: RouteRunner? = null
    /** Percurso criado na hora: guarda onde começou no rastro. */
    val drafting = MutableStateFlow<Long?>(null)
    private var draftFrom = 0

    private val _tripId = MutableStateFlow<String?>(null)
    val tripFlow: StateFlow<String?> = _tripId.asStateFlow()
    private val tripId get() = _tripId.value

    @Volatile var demo = false; private set
    private var sim: ElmSimulator? = null
    private var link: Job? = null
    private var core: Job? = null
    val running get() = core?.isActive == true

    fun start() {
        if (running) { startLocation(); return }
        core = scope.launch(Dispatchers.Default) {
            startMotion()
            withContext(Dispatchers.Main) { startLocation() }
            loop()
        }
        connect()
    }

    fun stop() {
        core?.cancel(); core = null
        disconnect()
        runCatching { ctx.getSystemService(LocationManager::class.java)?.removeUpdates(gps) }
        runCatching { ctx.getSystemService(SensorManager::class.java)?.unregisterListener(motion) }
        locating = false
        endTrip()
        store.flush()
    }

    // ---- conexão ----
    fun connect() {
        val a = store.state.value.adapter ?: return
        if (link?.isActive == true) return
        link = scope.launch(Dispatchers.Default) {
            var wait = 2000L
            while (isActive) {
                val began = now()
                try {
                    demo = a.kind == LinkKind.DEMO
                    val t = if (demo) ElmSimulator(SimCar(DemoTrack.path), latencyMs = 45, now = ::now).also { sim = it } else transportFor(ctx, a)
                    engine.run(t, store.state.value.protocol) { p -> if (!demo && store.state.value.protocol != p) store.update { it.copy(protocol = p) } }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    Log.w("PITDASH", "conexão OBD", e)
                    if (now() - began > 60_000) wait = 2000
                    engine.setState(ObdState.Failed(if (e is ElmException) e.message!! else "Falha na conexão", wait))
                    delay(wait)
                    wait = (wait * 2).coerceAtMost(20_000)
                }
            }
        }
    }

    fun disconnect() {
        link?.cancel(); link = null
        if (demo) { demo = false; sim = null; _fix.value = null; endTrip(); trail.clear(); trailVersion.value++ ; telemetry.clear() }
        engine.setState(ObdState.Idle)
    }

    fun reconnect() { disconnect(); connect() }

    // ---- ciclo principal, 10 Hz ----
    private suspend fun loop() = coroutineScope {
        var lastFixT = 0L; var tick = 0
        launch {
            // Cada leitura nova da ECU alimenta o cronômetro no instante em que chega.
            telemetry.flow(S.SPEED).filterNotNull().collect { r -> accelTimer.feed(r.t, r.value) }
        }
        launch { obd.map { it is ObdState.Online }.distinctUntilChanged().collectLatest { if (it) watchFaults() } }
        while (isActive) {
            runCatching {
                val t = now()
                sim?.takeIf { demo }?.car?.let { c ->
                    if (tick % 5 == 0) onFix(Fix(c.position, c.speed, c.heading, 740.0, 3.0, t))
                    publishG(c.gLat, c.gLon, t)
                }
                derived.tick(t)
                accelElapsed.value = accelTimer.elapsed(t)
                val f = _fix.value
                if (f != null && f.t != lastFixT) {
                    lastFixT = f.t
                    if (telemetry.fresh(S.SPEED, t) == null) accelTimer.feed(f.t, f.speed)
                    addTrail(f)
                    runner?.let { r -> onRace(r.feed(f.t, f.point, telemetry.fresh(S.V, t) ?: f.speed)) }
                }
                if (tick % 5 == 0) trip(t)
                if (tick % 10 == 0) watchCar(t)
                tick++
            }.onFailure { if (it is CancellationException) throw it; Log.e("PITDASH", "ciclo", it) }
            delay(100)
        }
    }

    // ---- vigia do carro ----
    /** Lê os códigos ao conectar e de novo quando a luz ou a contagem mudam. Uma pergunta por minuto não pesa no painel. */
    private suspend fun watchFaults() {
        delay(6000)
        var known: Pair<Boolean, Int>? = null; var checks = 0
        while (true) {
            try {
                val st = engine.exclusive { Diagnostics.status(it) }
                // A cada 10 min lê tudo: falha pendente não muda a contagem.
                if (checks % 10 == 0 || st != null && st != known) engine.exclusive { Diagnostics.scan(it, engine.isCan) }.let { alerts.faults(it.codes, it.conclusive, demo) }
                known = st ?: known; checks++
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.d("PITDASH", "falhas: ${e.message}") }
            delay(60_000)
        }
    }

    private var lowVoltSince = 0L
    private fun watchCar(t: Long) {
        if (demo) return
        val hot = Sensors[S.COOLANT]!!.warnFrom!!
        telemetry.fresh(S.COOLANT, t, 15_000)?.let { c ->
            if (c >= hot) alerts.post(AlertKind.CAR, "Motor esquentando: ${c.toInt()} °C", "Pare em local seguro e desligue o motor. Não abra o reservatório quente.", "heat")
            else if (c < hot - 8) alerts.resolve("heat")
        }
        val v = telemetry.fresh(S.VOLT, t, 15_000); val rpm = telemetry.fresh(S.RPM, t, 5000)
        if (v != null && rpm != null && rpm > 1200) {
            // Muitos Honda baixam o alternador para uns 12,5 V de propósito quando nada consome: só abaixo disso é defeito.
            if (v >= 12.8) alerts.resolve("volt")
            if (v >= 12.2) lowVoltSince = 0 else if (lowVoltSince == 0L) lowVoltSince = t
            if (lowVoltSince != 0L && t - lowVoltSince > 30_000) alerts.post(AlertKind.CAR, "Bateria sem carga: ${"%.1f V".format(Br, v)}", "O motor está ligado e a bateria continua descarregando. Verifique o alternador e a correia.", "volt")
        } else lowVoltSince = 0
    }

    internal fun addTrail(f: Fix) {
        if (f.accuracy > 40) return
        if (trail.add(f.point, f.t)) trailVersion.value++
    }

    // ---- trajeto automático ----
    private var out: BufferedWriter? = null
    private var tripStart = 0L; private var tripWall = 0L; private var idleSince = 0L; private var lastWrite = 0L; private var litersMark = 0.0; private var kmMark = 0.0

    private fun trip(t: Long) {
        val rpm = telemetry.fresh(S.RPM, t, 5000); val v = telemetry.fresh(S.V, t, 5000) ?: 0.0
        val alive = (rpm != null && rpm > 300) || v > 8
        if (tripId == null) {
            if (alive && store.state.value.autoTrip) beginTrip(t)
            return
        }
        if (alive) idleSince = 0 else if (idleSince == 0L) idleSince = t
        if (idleSince != 0L && t - idleSince > 180_000) { endTrip(); return }
        if (t - lastWrite < 1000) return
        lastWrite = t
        fun g(id: String) = telemetry.fresh(id, t, 6000)?.toFloat()
        val f = _fix.value?.takeIf { t - it.t < 5000 && it.accuracy <= 60 }
        val p = TripPoint((t - tripStart).toInt(), f?.point?.lat, f?.point?.lon, g(S.V), g(S.RPM), g(S.MAP), g(S.THROTTLE), telemetry.fresh(S.COOLANT, t, 20000)?.toFloat(), g(S.KML), g(S.POWER), g(S.TORQUE))
        out?.apply { write(p.encode()); newLine(); flush() }
        if (!demo) {
            val top = derived.trip.top
            if (f == null || f.accuracy < 30) store.recordTop(top)
            val dl = derived.trip.liters - litersMark; val dk = derived.trip.km - kmMark
            if (dl > 0.05 || dk > 0.5) {
                litersMark = derived.trip.liters; kmMark = derived.trip.km
                store.drove(tripCar.id, dk, dl)
            }
        }
    }

    private var tripCar = store.state.value.car

    private fun beginTrip(t: Long) {
        tripCar = store.state.value.car
        if (!demo && tripCar.id != store.state.value.profile.main.id) alerts.post(AlertKind.CAR, "Você está no ${tripCar.info.title}", "Este trajeto e os tempos vão para ele. Voltou ao seu carro? Troque em Piloto e amigos.", "other:${tripCar.id}:${System.currentTimeMillis() / 86_400_000}")
        tripWall = System.currentTimeMillis(); tripStart = t; idleSince = 0; lastWrite = 0; litersMark = 0.0; kmMark = 0.0
        derived.trip.reset(t)
        _accel.value = emptyMap()
        trail.clear(); trailVersion.value++
        val id = (if (demo) "demo" else "") + tripWall
        out = store.tripFile(id).bufferedWriter()
        _tripId.value = id
    }

    fun endTrip() {
        val id = tripId ?: return
        _tripId.value = null
        runCatching { out?.close() }; out = null
        val d = derived.trip
        if (d.km < 0.2) { store.deleteTrip(id); return }
        val demoTrip = id.startsWith("demo")
        if (!demoTrip) { store.drove(tripCar.id, d.km - kmMark, d.liters - litersMark); kmMark = d.km; litersMark = d.liters }
        val meta = TripMeta(id, tripWall, System.currentTimeMillis(), d.km, d.liters, d.liters * store.state.value.fuelPrice, d.top, d.avg, _accel.value.values.map { it.result }, demoTrip, car = tripCar.info.title, carId = tripCar.id)
        scope.launch(Dispatchers.IO) { runCatching { store.saveTrip(meta) } }
    }

    /** Troca o carro em uso. O trajeto em andamento fecha no carro antigo e outro começa no novo. */
    fun useCar(id: String?) {
        if (id == store.state.value.car.id) return
        endTrip(); _accel.value = emptyMap()
        store.update { it.copy(driving = id) }
        raceRoute.value?.let(::arm)
    }

    // ---- competição ----
    fun arm(route: Route) {
        val p = store.state.value.profile
        val ghost = store.runs.value.filter { it.routeId == route.id }.minByOrNull { it.timeMs }
        val k = store.state.value.car
        runner = RouteRunner(route, ghost, p.name.ifBlank { "Eu" }, k.info.title, k.id, ::newId)
        raceRoute.value = route
        race.value = RaceStatus(RacePhase.APPROACH, toStartM = _fix.value?.let { Geo.distance(it.point, route.points.first()) } ?: 0.0)
    }
    fun disarm() { runner = null; raceRoute.value = null; race.value = null }

    private var savedRun: String? = null
    private fun onRace(s: RaceStatus) {
        race.value = s
        val r = s.last ?: return
        if (r.id == savedRun) return
        savedRun = r.id
        if (demo) return
        val name = raceRoute.value?.name ?: "Percurso"; val before = store.bestOf(r.routeId)
        store.saveRun(r)
        if (before == null || r.timeMs < before.timeMs) alerts.post(AlertKind.RECORD, "Melhor tempo em $name", lapTime(r.timeMs) + (before?.let { ", ${delta(r.timeMs - it.timeMs)} s em relação a ${it.driver}" } ?: ""))
    }

    fun startDraft() { draftFrom = trail.size; drafting.value = now() }
    fun cancelDraft() { drafting.value = null }
    /** Fecha o percurso criado na hora. Se a chegada cai perto da largada, vira circuito. */
    fun finishDraft(name: String): Route? {
        val pts = trail.since(draftFrom)
        drafting.value = null
        return routeFrom(name, pts)
    }
    fun routeFrom(name: String, pts: List<GeoPoint>): Route? {
        if (pts.size < 5 || (Geo.cumulative(pts).lastOrNull() ?: 0.0) < 150) return null
        val s = Geo.simplify(pts, 3.0)
        val loop = Geo.distance(s.first(), s.last()) < 40
        val p = store.state.value.profile
        return Route(newId(), name.ifBlank { "Percurso" }, p.name.ifBlank { "Eu" }, System.currentTimeMillis(), if (loop) s.dropLast(1) + s.first() else s, loop).also(store::saveRoute)
    }

    // ---- GPS ----
    private var locating = false
    private val gps = object : LocationListener {
        override fun onLocationChanged(l: Location) = use(l, if (l.hasAccuracy()) l.accuracy.toDouble() else 99.0)
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
        @Deprecated("exigido em Android antigo") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
    }

    private fun use(l: Location, accuracy: Double) {
        if (demo) return
        val prev = _fix.value
        val head = when {
            l.hasBearing() && l.speed > 1.2 -> l.bearing.toDouble()
            else -> prev?.heading ?: 0.0
        }
        onFix(Fix(GeoPoint(l.latitude, l.longitude), l.speed * 3.6, head, l.altitude, accuracy, now()))
    }

    internal fun onFix(f: Fix) {
        _fix.value = f
        telemetry.publish(S.GPS_SPEED, f.speed, f.t); telemetry.publish(S.ALTITUDE, f.altitude, f.t)
        telemetry.publish(S.HEADING, f.heading, f.t); telemetry.publish(S.GPS_ACC, f.accuracy, f.t)
    }

    @SuppressLint("MissingPermission")
    fun startLocation() {
        if (locating || ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        runCatching {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 200, 0f, gps, Looper.getMainLooper())
            locating = true
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { if (_fix.value == null) use(it, 999.0) } // Posição antiga: abre o mapa por ali, mas não entra no caminho.
        }.onFailure { Log.w("PITDASH", "GPS indisponível", it) }
    }

    // ---- força G ----
    private val motion = object : SensorEventListener {
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        override fun onSensorChanged(e: SensorEvent) {
            if (demo) return
            val (rx, ry) = when (rotation) { Surface.ROTATION_90 -> 0.0 to -1.0; Surface.ROTATION_180 -> -1.0 to 0.0; Surface.ROTATION_270 -> 0.0 to 1.0; else -> 1.0 to 0.0 }
            gmeter.feed(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble(), rx, ry)
            publishG(gmeter.lateral, gmeter.longitudinal, now())
        }
    }
    private var rotation = 0

    private fun startMotion() {
        val sm = ctx.getSystemService(SensorManager::class.java) ?: return
        val s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        val dm = ctx.getSystemService(DisplayManager::class.java)
        scope.launch(Dispatchers.Default) { while (running) { rotation = runCatching { dm.getDisplay(Display.DEFAULT_DISPLAY).rotation }.getOrDefault(0); delay(2000) } }
        sm.registerListener(motion, s, 33_000)
    }

    internal fun publishG(lat: Double, lon: Double, t: Long) {
        telemetry.publish(S.G_LAT, lat, t); telemetry.publish(S.G_LON, lon, t); telemetry.publish(S.G_TOTAL, kotlin.math.hypot(lat, lon), t)
    }
}
