package app.grid.core.model

import app.grid.core.obd.CustomPid
import app.grid.core.race.Route
import app.grid.core.race.Run
import app.grid.core.telemetry.AccelResult
import kotlinx.serialization.Serializable

/** Relação ar/combustível estequiométrica e densidade (g/L). Gasolina brasileira considera a mistura E30. */
@Serializable
enum class FuelType(val label: String, val afr: Double, val densityGl: Double) {
    GASOLINE_BR("Gasolina (BR)", 12.9, 758.0),
    ETHANOL("Etanol", 8.4, 809.0),
    GASOLINE_E10("Gasolina E10", 14.1, 748.0),
    GNV("GNV", 17.2, 717.0),
}

@Serializable
data class CarProfile(
    val brand: String = "Honda", val model: String = "Civic", val year: Int = 2001, val powerCv: Int = 115,
    val displacementL: Double = 1.668, val massKg: Int = 1155, val tankL: Double = 50.0,
    val fuel: FuelType = FuelType.GASOLINE_BR, val volumetricEfficiency: Double = 0.82, val fuelCorrection: Double = 1.0,
    val redline: Int = 6800,
) { val title get() = "$brand $model $year" }

@Serializable
data class DriverProfile(
    val id: String, val name: String = "", val car: CarProfile = CarProfile(),
    /** Somando todos os carros. As marcas de cada carro ficam em [cars]. */
    val topSpeed: Double = 0.0, val best: Map<String, AccelResult> = emptyMap(), val totalKm: Double = 0.0,
    val username: String = "", val cars: List<GarageCar> = emptyList(),
    /** Nível e cor de outra pessoa, vindos da conta dela. Zero quando não se sabe. */
    val level: Int = 0, val accent: Long = 0,
    /** Fundo do card, ver [CardBack], e o endereço da foto de fundo de outra pessoa. */
    val back: String = "", val scene: String? = null,
)

@Serializable enum class ThemeMode(val label: String) { DARK("Escuro"), LIGHT("Claro"), HEADLIGHT("Farol"), SUN("Pôr do sol") }

@Serializable enum class LinkKind(val label: String) { CLASSIC("Bluetooth"), BLE("Bluetooth LE"), WIFI("Wi-Fi"), DEMO("Demonstração") }

@Serializable data class Adapter(val kind: LinkKind, val address: String, val name: String)

@Serializable enum class CardType(val label: String) {
    SENSOR("Sensor"), CHART("Análise"), GMETER("Força G"), MAP("Minimapa"), CAMERA("Câmera"), TRIP("Trajeto"), ACCEL("Arrancada"), RACE("Percurso"), SHIFT("Troca de marcha")
}

@Serializable enum class ShiftMode(val label: String, val about: String) {
    AUTO("Automático", "Acompanha o seu pé: leve troca cedo, no fundo leva perto do corte"),
    ECO("Econômico", "Sempre troca cedo, para gastar menos"), SPORT("Esportivo", "Sempre perto do corte")
}

@Serializable enum class Viz(val label: String) {
    GAUGE("Velocímetro"), ARC("Arco"), BAR("Barra"), NUMBER("Número"), GRAPH("Gráfico"), LEDS("Shift light"), ELL("Em L")
}

/** Desenho do card de análise. Cada sensor entra na escala dele, de vazio a cheio, para rotação e temperatura caberem juntas. */
@Serializable enum class ChartKind(val label: String) { RADAR("Radar"), LINE("Linhas"), COLUMN("Colunas"), BAR("Barras") }

/** Canto vazio do instrumento em L, onde entram outros cards. */
@Serializable enum class Notch(val label: String, val left: Boolean, val top: Boolean) {
    BR("Embaixo, à direita", false, false), BL("Embaixo, à esquerda", true, false), TR("Em cima, à direita", false, true), TL("Em cima, à esquerda", true, true)
}

/** Um card. w/h são células de uma página 6x6; o empacotador adapta a outras telas. */
@Serializable
data class CardSpec(
    val id: String, val type: CardType = CardType.SENSOR, val sensor: String? = null, val viz: Viz = Viz.GAUGE,
    val w: Int = 2, val h: Int = 2, val min: Double? = null, val max: Double? = null, val warn: Double? = null,
    val color: Long? = null, val camera: String? = null, val zoom: Float = 16.2f, val headingUp: Boolean = true,
    val shift: ShiftMode = ShiftMode.AUTO,
    /** Só no instrumento em L: canto livre e espessura (0 fina, 1 média, 2 grossa). */
    val notch: Notch = Notch.BR, val thick: Int = 1,
    /** Id do instrumento em L que guarda este card. Sem ele na página, o card volta para a grade. */
    val inside: String? = null,
    /** Só no card de análise: o que entra, o desenho, o período em segundos e as marcas de pico e média desse período. */
    val sensors: List<String> = emptyList(), val chart: ChartKind = ChartKind.RADAR, val seconds: Int = 60, val peak: Boolean = true, val mean: Boolean = false,
) { val isL get() = type == CardType.SENSOR && viz == Viz.ELL }

@Serializable data class DashPage(val id: String, val name: String, val cards: List<CardSpec>)

@Serializable data class Preset(val id: String, val name: String, val accent: Long, val theme: ThemeMode, val pages: List<DashPage>)

@Serializable
data class FuelEntry(
    val id: String, val at: Long, val odometer: Double, val liters: Double, val pricePerL: Double,
    val full: Boolean = true, val station: String = "", val estimatedLiters: Double? = null, val carId: String = "",
) { val total get() = liters * pricePerL }

@Serializable data class Friend(val profile: DriverProfile, val addedAt: Long, val photo: String? = null)

/** Quem foi marcado, ou quem marcou, num carro de amigo. [open] diz se o card da pessoa está aberto. */
@Serializable data class TagPerson(val id: String = "", val username: String = "", val name: String = "", val photo: String? = null, val open: Boolean = true)
/** Um carro meu dirigido por outra pessoa, com o que ela fez nele. */
@Serializable data class Borrowed(val car: GarageCar, val by: TagPerson, val at: Long = 0) { val key get() = "${by.id}/${car.id}" }

@Serializable
data class AppState(
    val accent: Long = 0xFF00D5C0, val theme: ThemeMode = ThemeMode.HEADLIGHT,
    val profile: DriverProfile = DriverProfile(id = ""),
    val pages: List<DashPage> = emptyList(), val presets: List<Preset> = emptyList(),
    val adapter: Adapter? = null, val protocol: String? = null, val autoConnect: Boolean = true,
    val autoTrip: Boolean = true, val autoRecord: Boolean = false, val recordCamera: String? = null, val recordCapGb: Int = 8,
    val fuelPrice: Double = 6.20, val fuel: List<FuelEntry> = emptyList(), val litersSinceFill: Double = 0.0,
    val customPids: List<CustomPid> = emptyList(), val friends: List<Friend> = emptyList(),
    val keepScreenOn: Boolean = true, val onboarded: Boolean = false, val mirrorHud: Boolean = false,
    val notifyFriends: Boolean = true, val notifyCar: Boolean = true,
    val share: ShareLook = ShareLook(),
    /** Até qual leva de presets de fábrica este aparelho já recebeu. */
    val presetsRev: Int = 0,
    /** Última conta que entrou neste aparelho: diz se quem entra agora é a mesma pessoa. */
    val owner: String = "",
    /** Saiu da conta: o app abre na tela de entrada até entrar de novo ou seguir sem conta. */
    val gate: Boolean = false,
    /** Carro em uso quando não é o P1. */
    val driving: String? = null,
    /** Carros apagados aqui: sem isso eles voltariam da conta. */
    val removedCars: Set<String> = emptySet(),
    /** Dono marcado em cada carro de amigo, pelo id do carro. */
    val owners: Map<String, TagPerson> = emptyMap(),
    /** Marcações esperando internet: id do carro e @ do dono, ou vazio para desmarcar. */
    val tagQueue: Map<String, String> = emptyMap(),
    /** Meus carros que outras pessoas dirigiram. */
    val borrowed: List<Borrowed> = emptyList(),
)

@Serializable enum class ShareFormat(val label: String, val w: Int, val h: Int) { STORY("Story 9:16", 1080, 1920), POST("Post 4:5", 1080, 1350), SQUARE("Quadrado", 1080, 1080) }

@Serializable enum class ShareInfo(val label: String) {
    KM("Distância"), TIME("Tempo"), AVG("Vel. média"), TOP("Máxima"), KML("Consumo"), LITERS("Combustível"), COST("Custo"), COUNT("Trajetos"),
}

/** Preferências da imagem de trajeto, lembradas para a próxima vez. */
@Serializable
data class ShareLook(
    val format: ShareFormat = ShareFormat.STORY, val infos: List<ShareInfo> = listOf(ShareInfo.KM, ShareInfo.TIME, ShareInfo.AVG),
    val hideEnds: Boolean = true, val showCar: Boolean = true, val showDate: Boolean = true,
)

@Serializable enum class AlertKind(val label: String) { FAULT("Falhas"), CAR("Carro"), FRIEND("Amigos"), RECORD("Recordes"), APP("App") }

/** key identifica a mesma situação: enquanto ela estiver aberta (resolvedAt nulo) não gera outro alerta. */
@Serializable
data class Alert(
    val id: String, val at: Long, val kind: AlertKind, val title: String, val text: String, val key: String? = null,
    val read: Boolean = false, val resolvedAt: Long? = null, val demo: Boolean = false,
)

object AlertLog {
    const val MAX = 300
    fun add(l: List<Alert>, a: Alert): List<Alert> = if (a.key != null && l.any { it.key == a.key && it.demo == a.demo && it.resolvedAt == null }) l else (listOf(a) + l).take(MAX)

    /** Confere a leitura da ECU com o histórico. Devolve o histórico novo e só os códigos que acabaram de aparecer. */
    fun faults(l: List<Alert>, codes: List<Triple<String, String, String>>, now: Long, demo: Boolean, conclusive: Boolean, newId: () -> String): Pair<List<Alert>, List<Alert>> {
        val present = codes.map { "dtc:${it.first}" }.toSet()
        var out = if (!conclusive) l else l.map { if (it.kind == AlertKind.FAULT && it.demo == demo && it.resolvedAt == null && it.key !in present) it.copy(resolvedAt = now) else it }
        val fresh = codes.distinctBy { it.first }.filter { c -> out.none { it.key == "dtc:${c.first}" && it.demo == demo && it.resolvedAt == null } }
            .map { (code, text, kind) -> Alert(newId(), now, AlertKind.FAULT, "$code · $kind", text, "dtc:$code", demo = demo) }
        fresh.forEach { out = add(out, it) }
        return out to fresh
    }
}

/** Nível do piloto: 1 ponto por km, 25 por marca de arrancada e 10 por percurso completado. */
data class Level(val number: Int, val points: Int, val from: Int, val next: Int) {
    val progress get() = (points - from).toFloat() / (next - from)
    companion object {
        fun of(km: Double, marks: Int, runs: Int): Level {
            val p = (km + marks * 25 + runs * 10).toInt(); var n = 1
            while (25 * n * (n + 1) <= p) n++
            return Level(n, p, 25 * n * (n - 1), 25 * n * (n + 1))
        }
    }
}

/** Arquivo .pitdash trocado entre amigos: um cartão de piloto ou um percurso com seus tempos. */
@Serializable
data class ShareFile(val version: Int = 1, val from: DriverProfile, val route: Route? = null, val runs: List<Run> = emptyList())

@Serializable
data class TripMeta(
    val id: String, val startedAt: Long, val endedAt: Long, val km: Double, val liters: Double, val cost: Double,
    val topSpeed: Double, val avgSpeed: Double, val accel: List<AccelResult> = emptyList(), val demo: Boolean = false,
    val name: String = "", val favorite: Boolean = false, val car: String = "", val carId: String = "",
)

/** Uma amostra do trajeto, gravada em texto linha a linha: se o app ou a multimídia desligar, nada se perde. */
data class TripPoint(
    val t: Int, val lat: Double?, val lon: Double?, val speed: Float?, val rpm: Float?, val map: Float?,
    val throttle: Float?, val coolant: Float?, val kml: Float?, val power: Float?, val torque: Float?,
) {
    fun encode(): String = listOf(
        t.toString(), lat?.let { "%.6f".format(java.util.Locale.ROOT, it) } ?: "", lon?.let { "%.6f".format(java.util.Locale.ROOT, it) } ?: "",
        n(speed), n(rpm), n(map), n(throttle), n(coolant), n(kml), n(power), n(torque),
    ).joinToString(";")

    companion object {
        private fun n(v: Float?) = v?.let { "%.1f".format(java.util.Locale.ROOT, it) } ?: ""
        fun decode(s: String): TripPoint? {
            val f = s.split(';')
            if (f.size < 11) return null
            fun x(i: Int) = f[i].toFloatOrNull()
            return TripPoint(f[0].toIntOrNull() ?: return null, f[1].toDoubleOrNull(), f[2].toDoubleOrNull(), x(3), x(4), x(5), x(6), x(7), x(8), x(9), x(10))
        }
    }
}

data class FuelStats(val avgKml: Double?, val lastKml: Double?, val costPerKm: Double?, val avgPrice: Double?, val spent30d: Double)

object FuelLog {
    /** Consumo real só entre tanques cheios; abastecimentos parciais entram na soma de litros. */
    fun stats(entries: List<FuelEntry>, now: Long): FuelStats {
        val e = entries.sortedBy { it.odometer }
        val legs = ArrayList<Triple<Double, Double, Double>>()
        var base: FuelEntry? = null; var l = 0.0; var cost = 0.0
        for (x in e) {
            if (base != null) { l += x.liters; cost += x.total }
            if (x.full) {
                base?.let { b -> if (x.odometer > b.odometer && l > 0) legs += Triple(x.odometer - b.odometer, l, cost) }
                base = x; l = 0.0; cost = 0.0
            }
        }
        val km = legs.sumOf { it.first }; val lit = legs.sumOf { it.second }
        val allL = entries.sumOf { it.liters }
        return FuelStats(
            if (lit > 0) km / lit else null, legs.lastOrNull()?.let { it.first / it.second },
            if (km > 0) legs.sumOf { it.third } / km else null,
            if (allL > 0) entries.sumOf { it.total } / allL else null,
            entries.filter { now - it.at < 30L * 86_400_000 }.sumOf { it.total },
        )
    }

    /** Corrige o consumo calculado usando a bomba do posto: litros reais ÷ litros que o app estimou. */
    fun correction(current: Double, realLiters: Double, estimated: Double): Double? {
        if (realLiters < 8 || estimated < 5) return null
        val f = current * realLiters / estimated
        return f.takeIf { it in 0.5..2.0 }
    }
}
