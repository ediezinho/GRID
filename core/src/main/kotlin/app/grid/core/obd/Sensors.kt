package app.grid.core.obd

enum class Source { ECU, ADAPTER, GPS, DEVICE, DERIVED }

enum class SensorIcon {
    GAUGE, SPEED, TURBO, PEDAL, THERMO, FUEL, BOLT, AIR, PRESSURE, CLOCK, MOUNTAIN, COMPASS,
    MONEY, ROAD, GFORCE, ENGINE, LAMBDA, SPARK, POWER, FLAG
}

/**
 * Um dado que pode virar card.
 * @param pid PID do modo 01 quando vem direto da ECU.
 * @param intervalMs intervalo desejado entre leituras; 0 = o mais rápido possível.
 * @param needs dependências dos sensores calculados. São elas que entram na fila de leitura.
 */
class SensorDef(
    val id: String,
    val name: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val decimals: Int = 0,
    val icon: SensorIcon = SensorIcon.ENGINE,
    val source: Source = Source.ECU,
    val pid: Int? = null,
    val intervalMs: Long = 1000,
    val warnFrom: Double? = null,
    val warnBelow: Double? = null,
    val needs: List<String> = emptyList(),
    val command: String? = pid?.let { "01%02X".format(it) },
    val decode: ((IntArray) -> Double?)? = null,
)

object S {
    const val RPM = "rpm"; const val SPEED = "speed"; const val COOLANT = "coolant"; const val THROTTLE = "throttle"
    const val MAP = "map"; const val IAT = "iat"; const val MAF = "maf"; const val LOAD = "load"; const val TIMING = "timing"
    const val STFT1 = "stft1"; const val LTFT1 = "ltft1"; const val BARO = "baro"; const val FUEL_LEVEL = "fuel_level"
    const val FUEL_RATE = "fuel_rate"; const val LAMBDA = "lambda"; const val VOLT = "volt"; const val OIL = "oil"
    const val BOOST = "boost"; const val LPH = "lph"; const val KML = "kml"; const val POWER = "power"; const val TORQUE = "torque"
    const val AIRFLOW = "airflow"
    const val GPS_SPEED = "gps_speed"; const val ALTITUDE = "altitude"; const val HEADING = "heading"; const val GPS_ACC = "gps_acc"
    const val G_LAT = "g_lat"; const val G_LON = "g_lon"; const val G_TOTAL = "g_total"
    const val TRIP_KM = "trip_km"; const val TRIP_KML = "trip_kml"; const val TRIP_COST = "trip_cost"; const val TRIP_TIME = "trip_time"
    const val TRIP_AVG = "trip_avg"; const val TRIP_LITERS = "trip_liters"; const val TOP_SPEED = "top_speed"; const val RANGE = "range"
    /** Melhor velocidade disponível: ECU se conectada, senão GPS. */
    const val V = "v"
}

object Sensors {
    private fun ecu(
        id: String, pid: Int, name: String, unit: String, min: Double, max: Double, decimals: Int = 0,
        icon: SensorIcon = SensorIcon.ENGINE, every: Long = 1000, warnFrom: Double? = null, warnBelow: Double? = null,
        d: (IntArray) -> Double?,
    ) = SensorDef(id, name, unit, min, max, decimals, icon, Source.ECU, pid, every, warnFrom, warnBelow, decode = d)

    private fun calc(
        id: String, name: String, unit: String, min: Double, max: Double, decimals: Int, icon: SensorIcon,
        vararg needs: String, warnFrom: Double? = null, source: Source = Source.DERIVED,
    ) = SensorDef(id, name, unit, min, max, decimals, icon, source, warnFrom = warnFrom, needs = needs.toList())

    private fun w(b: IntArray, i: Int = 0) = b[i] * 256 + b[i + 1]
    private fun pct(b: IntArray, i: Int = 0) = b[i] * 100.0 / 255
    private fun trim(b: IntArray) = b[0] * 100.0 / 128 - 100
    private fun cat(b: IntArray) = w(b) / 10.0 - 40

    private val speedDensity = arrayOf(S.RPM, S.MAP, S.IAT, S.MAF, S.STFT1, S.LTFT1, S.FUEL_RATE)

    val all: List<SensorDef> = buildList {
        add(ecu(S.RPM, 0x0C, "Rotação", "rpm", 0.0, 8000.0, icon = SensorIcon.GAUGE, every = 0, warnFrom = 6800.0) { w(it) / 4.0 })
        add(ecu(S.SPEED, 0x0D, "Velocidade (ECU)", "km/h", 0.0, 220.0, icon = SensorIcon.SPEED, every = 0) { it[0].toDouble() })
        add(ecu(S.THROTTLE, 0x11, "Borboleta", "%", 0.0, 100.0, 1, SensorIcon.PEDAL, 150) { pct(it) })
        add(ecu(S.MAP, 0x0B, "Pressão do coletor", "kPa", 0.0, 110.0, icon = SensorIcon.PRESSURE, every = 150) { it[0].toDouble() })
        add(ecu(S.COOLANT, 0x05, "Água do motor", "°C", 40.0, 130.0, icon = SensorIcon.THERMO, every = 4000, warnFrom = 105.0) { it[0] - 40.0 })
        add(ecu(S.IAT, 0x0F, "Ar da admissão", "°C", -10.0, 90.0, icon = SensorIcon.THERMO, every = 5000) { it[0] - 40.0 })
        add(ecu(S.LOAD, 0x04, "Carga do motor", "%", 0.0, 100.0, 1, SensorIcon.ENGINE, 400) { pct(it) })
        add(ecu(S.TIMING, 0x0E, "Avanço de ignição", "°", -20.0, 60.0, 1, SensorIcon.SPARK, 400) { it[0] / 2.0 - 64 })
        add(ecu(S.MAF, 0x10, "Fluxo de ar (MAF)", "g/s", 0.0, 150.0, 1, SensorIcon.AIR, 200) { w(it) / 100.0 })
        add(ecu(S.STFT1, 0x06, "Ajuste curto B1", "%", -25.0, 25.0, 1, SensorIcon.LAMBDA, 1500) { trim(it) })
        add(ecu(S.LTFT1, 0x07, "Ajuste longo B1", "%", -25.0, 25.0, 1, SensorIcon.LAMBDA, 5000) { trim(it) })
        add(ecu("stft2", 0x08, "Ajuste curto B2", "%", -25.0, 25.0, 1, SensorIcon.LAMBDA, 1500) { trim(it) })
        add(ecu("ltft2", 0x09, "Ajuste longo B2", "%", -25.0, 25.0, 1, SensorIcon.LAMBDA, 5000) { trim(it) })
        add(ecu("fuel_press", 0x0A, "Pressão do combustível", "kPa", 0.0, 765.0, icon = SensorIcon.PRESSURE) { it[0] * 3.0 })
        val o2 = listOf("B1S1", "B1S2", "B1S3", "B1S4", "B2S1", "B2S2", "B2S3", "B2S4")
        o2.forEachIndexed { i, n -> add(ecu("o2_${n.lowercase()}", 0x14 + i, "Sonda $n", "V", 0.0, 1.2, 2, SensorIcon.LAMBDA, 500) { it[0] / 200.0 }) }
        add(ecu("runtime", 0x1F, "Tempo ligado", "min", 0.0, 240.0, icon = SensorIcon.CLOCK, every = 10000) { w(it) / 60.0 })
        add(ecu("mil_dist", 0x21, "Km com luz de injeção", "km", 0.0, 1000.0, icon = SensorIcon.ROAD, every = 30000) { w(it).toDouble() })
        add(ecu("rail_rel", 0x22, "Pressão da flauta (rel.)", "kPa", 0.0, 5000.0, icon = SensorIcon.PRESSURE) { w(it) * 0.079 })
        add(ecu("rail", 0x23, "Pressão da flauta", "kPa", 0.0, 25000.0, icon = SensorIcon.PRESSURE) { w(it) * 10.0 })
        o2.forEachIndexed { i, n -> add(ecu("wb_${n.lowercase()}", 0x24 + i, "Lambda $n", "λ", 0.7, 1.3, 2, SensorIcon.LAMBDA, 400) { w(it) / 32768.0 }) }
        add(ecu("egr", 0x2C, "EGR comandado", "%", 0.0, 100.0, 1, SensorIcon.AIR) { pct(it) })
        add(ecu("egr_err", 0x2D, "Erro da EGR", "%", -100.0, 100.0, 1, SensorIcon.AIR) { trim(it) })
        add(ecu("evap", 0x2E, "Purga do cânister", "%", 0.0, 100.0, 1, SensorIcon.AIR) { pct(it) })
        add(ecu(S.FUEL_LEVEL, 0x2F, "Nível do tanque", "%", 0.0, 100.0, icon = SensorIcon.FUEL, every = 15000, warnBelow = 12.0) { pct(it) })
        add(ecu("clr_warm", 0x30, "Partidas desde limpeza", "", 0.0, 255.0, every = 60000) { it[0].toDouble() })
        add(ecu("clr_dist", 0x31, "Km desde limpeza", "km", 0.0, 65535.0, icon = SensorIcon.ROAD, every = 60000) { w(it).toDouble() })
        add(ecu(S.BARO, 0x33, "Pressão atmosférica", "kPa", 60.0, 110.0, icon = SensorIcon.MOUNTAIN, every = 30000) { it[0].toDouble() })
        listOf("B1S1", "B2S1", "B1S2", "B2S2").forEachIndexed { i, n ->
            add(ecu("cat_${n.lowercase()}", 0x3C + i, "Catalisador $n", "°C", 0.0, 1000.0, icon = SensorIcon.THERMO, every = 3000) { cat(it) })
        }
        add(ecu("ecu_volt", 0x42, "Tensão da ECU", "V", 10.0, 16.0, 1, SensorIcon.BOLT, 3000, warnBelow = 11.8) { w(it) / 1000.0 })
        add(ecu("abs_load", 0x43, "Carga absoluta", "%", 0.0, 200.0, 1, SensorIcon.ENGINE, 400) { w(it) * 100.0 / 255 })
        add(ecu(S.LAMBDA, 0x44, "Lambda comandado", "λ", 0.7, 1.3, 2, SensorIcon.LAMBDA, 400) { w(it) / 32768.0 })
        add(ecu("thr_rel", 0x45, "Borboleta relativa", "%", 0.0, 100.0, 1, SensorIcon.PEDAL, 200) { pct(it) })
        add(ecu("ambient", 0x46, "Temperatura externa", "°C", -10.0, 50.0, icon = SensorIcon.THERMO, every = 15000) { it[0] - 40.0 })
        add(ecu("thr_b", 0x47, "Borboleta B", "%", 0.0, 100.0, 1, SensorIcon.PEDAL, 200) { pct(it) })
        add(ecu("pedal_d", 0x49, "Pedal D", "%", 0.0, 100.0, 1, SensorIcon.PEDAL, 200) { pct(it) })
        add(ecu("pedal_e", 0x4A, "Pedal E", "%", 0.0, 100.0, 1, SensorIcon.PEDAL, 200) { pct(it) })
        add(ecu("thr_cmd", 0x4C, "Borboleta comandada", "%", 0.0, 100.0, 1, SensorIcon.PEDAL, 200) { pct(it) })
        add(ecu("ethanol", 0x52, "Etanol no combustível", "%", 0.0, 100.0, icon = SensorIcon.FUEL, every = 30000) { pct(it) })
        add(ecu("pedal_rel", 0x5A, "Pedal relativo", "%", 0.0, 100.0, 1, SensorIcon.PEDAL, 200) { pct(it) })
        add(ecu("hybrid", 0x5B, "Bateria híbrida", "%", 0.0, 100.0, icon = SensorIcon.BOLT, every = 10000) { pct(it) })
        add(ecu(S.OIL, 0x5C, "Óleo do motor", "°C", 40.0, 150.0, icon = SensorIcon.THERMO, every = 4000, warnFrom = 125.0) { it[0] - 40.0 })
        add(ecu("inj_timing", 0x5D, "Ponto de injeção", "°", -60.0, 60.0, 1, SensorIcon.SPARK, 400) { w(it) / 128.0 - 210 })
        add(ecu(S.FUEL_RATE, 0x5E, "Vazão de combustível", "L/h", 0.0, 60.0, 1, SensorIcon.FUEL, 400) { w(it) / 20.0 })
        add(ecu("tq_demand", 0x61, "Torque pedido", "%", -125.0, 130.0, icon = SensorIcon.POWER, every = 300) { it[0] - 125.0 })
        add(ecu("tq_actual", 0x62, "Torque real", "%", -125.0, 130.0, icon = SensorIcon.POWER, every = 300) { it[0] - 125.0 })

        add(SensorDef(S.VOLT, "Bateria", "V", 10.0, 16.0, 1, SensorIcon.BOLT, Source.ADAPTER, intervalMs = 5000, warnBelow = 11.8, command = "ATRV"))

        add(calc(S.V, "Velocidade", "km/h", 0.0, 220.0, 0, SensorIcon.SPEED, S.SPEED))
        add(calc(S.BOOST, "Boost / vácuo", "bar", -1.0, 2.0, 2, SensorIcon.TURBO, S.MAP, S.BARO, warnFrom = 1.5))
        add(calc(S.KML, "Consumo agora", "km/L", 0.0, 25.0, 1, SensorIcon.FUEL, S.SPEED, *speedDensity))
        add(calc(S.LPH, "Vazão estimada", "L/h", 0.0, 40.0, 1, SensorIcon.FUEL, *speedDensity))
        add(calc(S.POWER, "Potência estimada", "cv", 0.0, 200.0, 0, SensorIcon.POWER, *speedDensity))
        add(calc(S.TORQUE, "Torque estimado", "kgfm", 0.0, 30.0, 1, SensorIcon.POWER, *speedDensity))
        add(calc(S.AIRFLOW, "Ar admitido (calc.)", "g/s", 0.0, 120.0, 1, SensorIcon.AIR, S.RPM, S.MAP, S.IAT, S.MAF))
        add(calc(S.RANGE, "Autonomia", "km", 0.0, 700.0, 0, SensorIcon.FUEL, S.FUEL_LEVEL))

        add(calc(S.TRIP_KM, "Distância do trajeto", "km", 0.0, 100.0, 1, SensorIcon.ROAD))
        add(calc(S.TRIP_KML, "Média do trajeto", "km/L", 0.0, 25.0, 1, SensorIcon.FUEL, S.SPEED, *speedDensity))
        add(calc(S.TRIP_LITERS, "Combustível gasto", "L", 0.0, 50.0, 2, SensorIcon.FUEL, *speedDensity))
        add(calc(S.TRIP_COST, "Custo do trajeto", "R$", 0.0, 200.0, 2, SensorIcon.MONEY, S.SPEED, *speedDensity))
        add(calc(S.TRIP_TIME, "Tempo do trajeto", "min", 0.0, 180.0, 0, SensorIcon.CLOCK))
        add(calc(S.TRIP_AVG, "Velocidade média", "km/h", 0.0, 160.0, 0, SensorIcon.SPEED, S.SPEED))
        add(calc(S.TOP_SPEED, "Máxima do trajeto", "km/h", 0.0, 220.0, 0, SensorIcon.FLAG, S.SPEED))

        add(calc(S.GPS_SPEED, "Velocidade (GPS)", "km/h", 0.0, 220.0, 0, SensorIcon.SPEED, source = Source.GPS))
        add(calc(S.ALTITUDE, "Altitude", "m", 0.0, 2000.0, 0, SensorIcon.MOUNTAIN, source = Source.GPS))
        add(calc(S.HEADING, "Direção", "°", 0.0, 360.0, 0, SensorIcon.COMPASS, source = Source.GPS))
        add(calc(S.GPS_ACC, "Precisão do GPS", "m", 0.0, 50.0, 0, SensorIcon.COMPASS, source = Source.GPS))
        add(calc(S.G_TOTAL, "Força G", "G", 0.0, 1.2, 2, SensorIcon.GFORCE, source = Source.DEVICE))
        add(calc(S.G_LAT, "G lateral", "G", -1.2, 1.2, 2, SensorIcon.GFORCE, source = Source.DEVICE))
        add(calc(S.G_LON, "G longitudinal", "G", -1.2, 1.2, 2, SensorIcon.GFORCE, source = Source.DEVICE))
    }

    private val byId = all.associateBy { it.id }
    @Volatile private var custom: Map<String, SensorDef> = emptyMap()

    operator fun get(id: String): SensorDef? = byId[id] ?: custom[id]
    val customDefs: Collection<SensorDef> get() = custom.values

    fun setCustom(list: List<CustomPid>) { custom = list.mapNotNull { it.toDef() }.associateBy { it.id } }

    /**
     * Traduz o que está na tela em comandos com o intervalo de cada um. O que é visível lê no ritmo próprio;
     * dependências de cálculo e gravação de trajeto vão mais devagar, para não roubar banda do ponteiro.
     */
    fun plan(visible: Set<String>, background: Set<String> = emptySet()): Map<SensorDef, Long> {
        val out = HashMap<SensorDef, Long>()
        fun visit(id: String, floor: Long) {
            val d = get(id) ?: return
            if (d.command != null) out[d] = minOf(out[d] ?: Long.MAX_VALUE, maxOf(d.intervalMs, floor))
            val f = if (d.needs.size > 2) maxOf(floor, 350) else floor
            d.needs.forEach { visit(it, f) }
        }
        visible.forEach { visit(it, 0) }
        background.forEach { visit(it, 1000) }
        return out
    }
}

/** PID criado pelo usuário (ex.: modo 22 do fabricante). */
@kotlinx.serialization.Serializable
data class CustomPid(
    val id: String, val name: String, val unit: String, val command: String, val formula: String,
    val min: Double = 0.0, val max: Double = 100.0, val decimals: Int = 1,
) {
    fun toDef(): SensorDef? {
        val f = Formula.parse(formula) ?: return null
        val cmd = command.uppercase().filterNot { it.isWhitespace() }
        if (cmd.length < 4 || cmd.length % 2 != 0 || cmd.any { it !in "0123456789ABCDEF" }) return null
        return SensorDef(id, name, unit, min, max, decimals, SensorIcon.ENGINE, Source.ECU, intervalMs = 500, command = cmd, decode = f::eval)
    }
}
