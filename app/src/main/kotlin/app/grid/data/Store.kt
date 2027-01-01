package app.grid.data

import android.content.Context
import android.util.Log
import app.grid.alert.Alerts
import app.grid.core.dash.CardTree
import app.grid.core.dash.Defaults
import app.grid.core.model.*
import app.grid.core.obd.Sensors
import app.grid.core.race.Route
import app.grid.core.race.Run
import app.grid.core.telemetry.AccelResult
import app.grid.ui.delta
import app.grid.ui.lapTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Vermelho do ícone: a cor de quem ainda não escolheu a sua. */
const val BRAND = 0xFFE10600

val GridJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

fun newId(): String = UUID.randomUUID().toString().take(12)

/** Escrita atômica: grava em arquivo temporário e troca. Desligar a chave no meio não corrompe nada. */
fun File.writeAtomic(text: String) {
    parentFile?.mkdirs()
    val tmp = File(parentFile, "$name.tmp")
    tmp.outputStream().use { it.write(text.encodeToByteArray()); it.fd.sync() }
    if (!tmp.renameTo(this)) { delete(); tmp.renameTo(this) }
}

@OptIn(FlowPreview::class)
class Store(context: Context, private val scope: CoroutineScope) {
    private val dir = context.filesDir
    private val stateFile = File(dir, "state.json")
    private val routesDir = File(dir, "routes").apply { mkdirs() }
    private val runsDir = File(dir, "runs").apply { mkdirs() }
    val tripsDir = File(dir, "trips").apply { mkdirs() }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppState> = _state.asStateFlow()

    val routes = MutableStateFlow<List<Route>>(emptyList())
    val runs = MutableStateFlow<List<Run>>(emptyList())
    val trips = MutableStateFlow<List<TripMeta>>(emptyList())

    init {
        Sensors.setCustom(_state.value.customPids)
        scope.launch(Dispatchers.IO) {
            routes.value = readAll<Route>(routesDir).sortedByDescending { it.createdAt }
            runs.value = readAll<Run>(runsDir).sortedBy { it.timeMs }
            recoverTrips()
            trips.value = readAll<TripMeta>(tripsDir).sortedByDescending { it.startedAt }
        }
        scope.launch(Dispatchers.IO) { state.drop(1).debounce(400).collect { save(it) } }
    }

    private fun load(): AppState {
        val s = runCatching { GridJson.decodeFromString<AppState>(stateFile.readText()) }
            .onFailure { if (stateFile.exists()) { Log.e("PITDASH", "estado ilegível, guardado como .bad", it); stateFile.copyTo(File(dir, "state.bad.json"), true) } }
            .getOrNull() ?: if (stateFile.exists()) AppState() else AppState(accent = BRAND)
        // Quem já usava o app não passa pela apresentação de primeira vez.
        return Garage.migrate(s.copy(onboarded = s.onboarded || stateFile.exists(),
            profile = if (s.profile.id.isEmpty()) s.profile.copy(id = newId()) else s.profile,
            pages = s.pages.ifEmpty { Defaults.pages() },
            presets = s.presets.ifEmpty { Defaults.presets() }.let { l -> if (s.presetsRev < 1 && l.none { it.id == "f_cockpit" }) l + Defaults.cockpit() else l }, presetsRev = 1,
        ), ::newId)
    }

    private fun save(s: AppState) = runCatching { stateFile.writeAtomic(GridJson.encodeToString(s)) }.onFailure { Log.e("PITDASH", "falha ao salvar", it) }
    fun flush() { save(_state.value) }

    fun update(f: (AppState) -> AppState) {
        _state.update { Garage.settle(f(it)) }
        Sensors.setCustom(_state.value.customPids)
    }

    private inline fun <reified T> readAll(d: File): List<T> = d.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        .mapNotNull { f -> runCatching { GridJson.decodeFromString<T>(f.readText()) }.onFailure { Log.w("PITDASH", "ignorado ${f.name}", it) }.getOrNull() }

    // ---- cards ----
    fun updateCard(pageId: String, cardId: String, f: (CardSpec) -> CardSpec) = editPage(pageId) { p -> p.copy(cards = p.cards.map { if (it.id == cardId) f(it) else it }) }
    fun removeCard(pageId: String, cardId: String) = editPage(pageId) { p -> p.copy(cards = p.cards.filterNot { it.id == cardId }) }
    fun addCard(pageId: String, card: CardSpec) = editPage(pageId) { it.copy(cards = it.cards + card) }
    fun dropCard(pageId: String, card: String, target: String?, notch: Boolean) = editPage(pageId) { p -> p.copy(cards = CardTree.drop(p.cards, card, target, notch)) }
    fun moveCard(from: String, to: String, cardId: String) = update { s ->
        val c = s.pages.firstOrNull { it.id == from }?.cards?.firstOrNull { it.id == cardId } ?: return@update s
        // Um L leva junto os cards que estão dentro dele.
        val all = CardTree.family(s.pages.first { it.id == from }.cards, c); val go = all.map { if (it.id == cardId) it.copy(inside = null) else it }
        s.copy(pages = s.pages.map { p -> when (p.id) { from -> p.copy(cards = p.cards - all.toSet()); to -> p.copy(cards = p.cards + go); else -> p } })
    }
    fun editPage(id: String, f: (DashPage) -> DashPage) = update { s -> s.copy(pages = s.pages.map { if (it.id == id) f(it) else it }) }

    fun applyPreset(p: Preset) = update { it.copy(accent = p.accent, theme = p.theme, pages = p.pages) }
    fun savePreset(name: String) = update { it.copy(presets = it.presets + Preset(newId(), name, it.accent, it.theme, it.pages)) }

    // ---- recordes ----
    /** Devolve true se foi recorde. */
    fun recordAccel(r: AccelResult): Boolean {
        val old = _state.value.car.best[r.key]
        if (old != null && old.seconds <= r.seconds) return false
        val mark = mapOf(r.key to r)
        update { s -> Garage.edit(s, s.car.id) { it.copy(best = Garage.faster(it.best, mark)) }.let { it.copy(profile = it.profile.copy(best = Garage.faster(it.profile.best, mark))) } }
        return true
    }
    fun recordTop(v: Double) { if (v > _state.value.car.topSpeed + 0.5) update { s -> Garage.edit(s, s.car.id) { it.copy(topSpeed = v) }.let { it.copy(profile = it.profile.copy(topSpeed = maxOf(it.profile.topSpeed, v))) } } }
    /** Soma o que foi rodado no carro certo e no total do piloto. */
    fun drove(carId: String, km: Double, liters: Double) = update { s -> Garage.edit(s, carId) { it.copy(km = it.km + km, litersSinceFill = it.litersSinceFill + liters) }.let { it.copy(profile = it.profile.copy(totalKm = it.profile.totalKm + km)) } }

    // ---- percursos ----
    fun saveRoute(r: Route) { routes.update { l -> (listOf(r) + l.filterNot { it.id == r.id }) }; io { File(routesDir, "${safe(r.id)}.json").writeAtomic(GridJson.encodeToString(r)) } }
    fun deleteRoute(id: String) {
        routes.update { l -> l.filterNot { it.id == id } }
        val gone = runs.value.filter { it.routeId == id }
        runs.update { it - gone.toSet() }
        io { File(routesDir, "${safe(id)}.json").delete(); gone.forEach { File(runsDir, "${safe(it.id)}.json").delete() } }
    }
    fun saveRun(r: Run) { runs.update { l -> (l.filterNot { it.id == r.id } + r).sortedBy { it.timeMs } }; io { File(runsDir, "${safe(r.id)}.json").writeAtomic(GridJson.encodeToString(r)) } }

    fun bestOf(routeId: String): Run? = runs.value.filter { it.routeId == routeId }.minByOrNull { it.timeMs }

    // ---- trajetos ----
    fun tripFile(id: String) = File(tripsDir, "${safe(id)}.csv")
    fun tripPoints(id: String): List<TripPoint> = runCatching { tripFile(id).useLines { l -> l.mapNotNull(TripPoint::decode).toList() } }.getOrDefault(emptyList())
    fun saveTrip(m: TripMeta) { File(tripsDir, "${safe(m.id)}.json").writeAtomic(GridJson.encodeToString(m)); trips.update { l -> (listOf(m) + l.filterNot { it.id == m.id }).sortedByDescending { it.startedAt } } }
    fun editTrip(id: String, f: (TripMeta) -> TripMeta) {
        trips.update { l -> l.map { if (it.id == id) f(it) else it } }
        val m = trips.value.firstOrNull { it.id == id } ?: return
        io { synchronized(tripsDir) { File(tripsDir, "${safe(id)}.json").let { if (it.exists()) it.writeAtomic(GridJson.encodeToString(trips.value.firstOrNull { t -> t.id == id } ?: m)) } } }
    }
    fun deleteTrip(id: String) { trips.update { l -> l.filterNot { it.id == id } }; io { tripFile(id).delete(); File(tripsDir, "${safe(id)}.json").delete() } }

    /** Trajeto sem resumo = o aparelho desligou no meio. Reconstrói a partir das amostras. */
    private fun recoverTrips() {
        tripsDir.listFiles { f -> f.name.endsWith(".csv") }.orEmpty().forEach { f ->
            val id = f.name.removeSuffix(".csv")
            if (File(tripsDir, "$id.json").exists()) return@forEach
            val start = id.removePrefix("demo").toLongOrNull()
            val p = tripPoints(id)
            if (start == null || p.size < 20) { f.delete(); return@forEach }
            var km = 0.0; var lit = 0.0
            for (i in 1 until p.size) {
                val h = (p[i].t - p[i - 1].t).coerceIn(0, 5000) / 3_600_000.0; val v = (p[i].speed ?: 0f).toDouble()
                km += v * h
                val k = p[i].kml; if (k != null && k > 0.5f) lit += v * h / k
            }
            val h = p.last().t / 3_600_000.0
            runCatching {
                File(tripsDir, "$id.json").writeAtomic(GridJson.encodeToString(TripMeta(id, start, start + p.last().t, km, lit,
                    lit * _state.value.fuelPrice, p.maxOf { it.speed ?: 0f }.toDouble(), if (h > 0) km / h else 0.0, demo = id.startsWith("demo"), car = _state.value.car.info.title, carId = _state.value.car.id)))
            }
        }
    }

    private fun safe(id: String) = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(64).ifEmpty { "x" }
    private fun io(f: () -> Unit) { scope.launch(Dispatchers.IO) { runCatching(f).onFailure { Log.e("PITDASH", "disco", it) } } }

    // ---- compartilhar ----
    /** O que vai para outra pessoa: só os carros próprios, sem anotações. */
    private fun shareable() = _state.value.profile.let { p -> p.copy(cars = p.garage.filter { it.mine }.map { it.copy(note = "", litersSinceFill = 0.0) }) }
    fun exportRoute(r: Route) = GridJson.encodeToString(ShareFile(from = shareable(), route = r, runs = runs.value.filter { it.routeId == r.id }.take(20)))

    /** Importa um arquivo do PITDASH (.pitdash, ou .grid de versões antigas). O conteúdo vem de fora: valida tamanho e formato antes de guardar. */
    fun import(text: String, alerts: Alerts? = null): String {
        require(text.length < 8_000_000) { "Arquivo grande demais" }
        val f = runCatching { GridJson.decodeFromString<ShareFile>(text) }.getOrElse { throw IllegalArgumentException("Este arquivo não é do PITDASH") }
        val name = f.from.name.ifBlank { "Piloto" }.take(40)
        val me = _state.value.profile; val friend = f.from.id != me.id
        if (friend && me.id.isNotEmpty() && _state.value.friends.none { it.profile.id == f.from.id }) alerts?.post(AlertKind.FRIEND, "$name entrou na sua lista", "${f.from.main.info.title.take(60)}. Compare seus tempos em Piloto e amigos.")
        if (friend) update { s ->
            s.copy(friends = s.friends.filterNot { it.profile.id == f.from.id } + Friend(f.from.copy(name = name, cars = f.from.cars.take(40)), System.currentTimeMillis()))
        }
        val r = f.route ?: return "$name agora está nos seus amigos"
        require(r.points.size in 2..20_000 && r.points.all { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }) { "Percurso inválido" }
        saveRoute(r.copy(name = r.name.take(60)))
        val myName = me.name.ifBlank { "Eu" }
        val mine = runs.value.filter { it.routeId == r.id && it.driver == myName }.minByOrNull { it.timeMs }
        val valid = f.runs.filter { it.routeId == r.id && it.dist.size == it.time.size && it.dist.size == it.speed.size && it.dist.size > 1 && it.timeMs > 0 }.take(50)
        valid.forEach(::saveRun)
        val rival = valid.filter { it.driver != myName }.minByOrNull { it.timeMs }
        if (friend && mine != null && rival != null && rival.timeMs < mine.timeMs) alerts?.post(AlertKind.FRIEND, "${rival.driver.take(40)} bateu seu tempo", "${r.name.take(60)}: ${lapTime(rival.timeMs)}, ${delta(rival.timeMs - mine.timeMs)} s em relação ao seu ${lapTime(mine.timeMs)}", "beat:${rival.id}")
        return "Percurso \"${r.name.take(60)}\" de $name importado"
    }
}
