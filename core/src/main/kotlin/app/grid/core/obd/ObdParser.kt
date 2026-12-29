package app.grid.core.obd

/** Erros que o ELM327 devolve em texto no lugar dos dados. */
enum class ElmError { NO_DATA, UNABLE_TO_CONNECT, BUS_ERROR, STOPPED, UNKNOWN_COMMAND, BUFFER_FULL, LOW_VOLTAGE }

/** Interpreta o texto cru do ELM327. Tolerante a clones: espaços, eco e linhas de ruído são ignorados. */
object ObdParser {
    private val noise = Regex("""^(SEARCHING\.*|BUSINIT:?\.*(OK)?)+""")
    private val hex = Regex("""^[0-9A-F]+$""")
    private val frame = Regex("""^([0-9A-F]):([0-9A-F]*)$""")

    fun lines(raw: String): List<String> = raw.uppercase()
        .split('\r', '\n')
        .map { it.replace(" ", "").replace(">", "").replace("\u0000", "").replace(noise, "") }
        .filter { it.isNotEmpty() }

    fun error(raw: String): ElmError? {
        val s = raw.uppercase().replace(" ", "")
        return when {
            "NODATA" in s -> ElmError.NO_DATA
            "UNABLETOCONNECT" in s -> ElmError.UNABLE_TO_CONNECT
            "LVRESET" in s || "LPALERT" in s -> ElmError.LOW_VOLTAGE
            "BUFFERFULL" in s -> ElmError.BUFFER_FULL
            "STOPPED" in s -> ElmError.STOPPED
            "ERROR" in s || "FBERROR" in s || "BUSBUSY" in s || "<RX" in s -> ElmError.BUS_ERROR
            s.trim('\r', '\n', '>') == "?" -> ElmError.UNKNOWN_COMMAND
            else -> null
        }
    }

    /** Mensagens completas, já remontando respostas CAN de várias linhas ("00A / 0:… / 1:…"). */
    fun messages(raw: String): List<IntArray> {
        val out = ArrayList<IntArray>()
        var expected = -1
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) {
                val b = bytes(buf.toString())
                out += if (expected in 0..b.size) b.copyOf(expected) else b
            }
            buf.clear(); expected = -1
        }
        for (l in lines(raw)) {
            val f = frame.matchEntire(l)
            when {
                f != null -> {
                    if (f.groupValues[1] == "0" && buf.isNotEmpty()) { val e = expected; flush(); expected = e }
                    buf.append(f.groupValues[2])
                }
                l.length == 3 && hex.matches(l) -> { flush(); expected = l.toInt(16) }
                hex.matches(l) && l.length % 2 == 0 -> { flush(); out += bytes(l) }
            }
        }
        flush()
        return out
    }

    /** Dados que seguem o prefixo (ex.: 41 0C). Nulo se nenhuma ECU respondeu a esse pedido. */
    fun data(raw: String, vararg prefix: Int): IntArray? = allData(raw, *prefix).firstOrNull()

    fun allData(raw: String, vararg prefix: Int): List<IntArray> = messages(raw)
        .filter { m -> m.size >= prefix.size && prefix.indices.all { m[it] == prefix[it] } }
        .map { it.copyOfRange(prefix.size, it.size) }

    /** Bitmap dos PIDs 00/20/40…: devolve os PIDs suportados. */
    fun supported(base: Int, d: IntArray): Set<Int> = buildSet {
        for (i in 0 until minOf(4, d.size)) for (b in 0..7)
            if (d[i] and (0x80 shr b) != 0) add(base + i * 8 + b + 1)
    }

    fun bytes(s: String): IntArray = IntArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16) }
}
