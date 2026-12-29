package app.grid.core.obd

enum class DtcKind(val label: String) { STORED("Confirmada"), PENDING("Pendente"), PERMANENT("Permanente") }

data class Dtc(val code: String, val kind: DtcKind) { val description: String get() = DtcText.describe(code) }

data class Monitor(val name: String, val ready: Boolean)

data class DiagnosticReport(
    val milOn: Boolean, val codes: List<Dtc>, val monitors: List<Monitor>,
    val freezeCode: String?, val freeze: List<Pair<SensorDef, Double>>, val vin: String?,
)

object Diagnostics {
    fun decodeDtc(a: Int, b: Int): String? = if (a == 0 && b == 0) null
        else "PCBU"[a shr 6].toString() + ((a shr 4) and 3) + "%X%02X".format(a and 0xF, b)

    fun parseDtcs(raw: String, mode: Int, isCan: Boolean): List<String> =
        ObdParser.allData(raw, mode + 0x40).flatMap { m ->
            // Em CAN o primeiro byte é a quantidade; nos protocolos antigos os códigos começam direto.
            val d = if (isCan && m.isNotEmpty()) m.drop(1) else m.toList()
            d.chunked(2).filter { it.size == 2 }.mapNotNull { decodeDtc(it[0], it[1]) }
        }.distinct()

    fun parseVin(raw: String): String? {
        val parts = ObdParser.allData(raw, 0x49, 0x02)
        if (parts.isEmpty()) return null
        val vin = parts.flatMap { it.drop(1) }.filter { it in 0x30..0x5A }.map { it.toChar() }.joinToString("")
        return vin.takeIf { it.length >= 17 }?.takeLast(17)
    }

    fun parseMonitors(d: IntArray): Pair<Boolean, List<Monitor>> {
        if (d.size < 4) return false to emptyList()
        val list = ArrayList<Monitor>()
        listOf("Falha de ignição", "Sistema de combustível", "Componentes").forEachIndexed { i, n ->
            if (d[1] and (1 shl i) != 0) list += Monitor(n, d[1] and (0x10 shl i) == 0)
        }
        listOf("Catalisador", "Catalisador aquecido", "Evaporativo (EVAP)", "Ar secundário", "Ar-condicionado",
            "Sonda lambda", "Aquecedor da sonda", "EGR").forEachIndexed { i, n ->
            if (d[2] and (1 shl i) != 0) list += Monitor(n, d[3] and (1 shl i) == 0)
        }
        return (d[0] and 0x80 != 0) to list
    }

    /** codes vazio com conclusive falso quer dizer "não deu para saber", e não "sem falhas". */
    data class Scan(val milOn: Boolean, val codes: List<Dtc>, val conclusive: Boolean)

    /** Só a luz e a contagem: uma pergunta, para vigiar a ECU sem atrapalhar o painel. */
    suspend fun status(c: ElmClient): Pair<Boolean, Int>? = ObdParser.data(c.send("0101", 4000), 0x41, 0x01)?.takeIf { it.isNotEmpty() }?.let { (it[0] and 0x80 != 0) to (it[0] and 0x7F) }

    suspend fun scan(c: ElmClient, isCan: Boolean): Scan {
        val st = status(c)
        val stored = parseDtcs(c.send("03", 6000), 3, isCan).map { Dtc(it, DtcKind.STORED) }
        val pending = parseDtcs(c.send("07", 6000), 7, isCan).map { Dtc(it, DtcKind.PENDING) }
        return Scan(st?.first ?: false, (stored + pending).distinctBy { it.code }, st != null && (st.second == 0 || stored.isNotEmpty()))
    }

    suspend fun read(c: ElmClient, isCan: Boolean, supported: Set<Int>): DiagnosticReport {
        val (mil, mons) = ObdParser.data(c.send("0101", 4000), 0x41, 0x01)?.let(::parseMonitors) ?: (false to emptyList())
        val stored = parseDtcs(c.send("03", 6000), 3, isCan).map { Dtc(it, DtcKind.STORED) }
        val pending = parseDtcs(c.send("07", 6000), 7, isCan).map { Dtc(it, DtcKind.PENDING) }
        val permanent = if (isCan) parseDtcs(c.send("0A", 6000), 0x0A, true).map { Dtc(it, DtcKind.PERMANENT) } else emptyList()
        val ff = ObdParser.data(c.send("020200", 4000), 0x42, 0x02)?.let { d ->
            // Alguns carros antigos não devolvem o número do quadro: os 2 últimos bytes são sempre o código.
            if (d.size >= 2) decodeDtc(d[d.size - 2], d[d.size - 1]) else null
        }
        val frame = if (ff == null) emptyList() else
            listOf(S.RPM, S.SPEED, S.COOLANT, S.LOAD, S.MAP, S.THROTTLE, S.IAT, S.STFT1, S.LTFT1).mapNotNull { id ->
                val def = Sensors[id]!!
                if (def.pid !in supported) return@mapNotNull null
                val d = ObdParser.data(c.send("02%02X00".format(def.pid), 4000), 0x42, def.pid!!) ?: return@mapNotNull null
                runCatching { def.decode!!(d.copyOfRange(1, d.size)) }.getOrNull()?.let { def to it }
            }
        val vin = parseVin(c.send("0902", 6000))
        return DiagnosticReport(mil, (stored + pending + permanent), mons, ff, frame, vin)
    }

    /** Apaga falhas e zera os monitores. A resposta 44 confirma que a ECU aceitou. */
    suspend fun clear(c: ElmClient): Boolean = ObdParser.data(c.send("04", 8000), 0x44) != null
}
