package app.grid.core.obd

import app.grid.core.telemetry.Telemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Canal de bytes com o adaptador. Bluetooth clássico, BLE, Wi-Fi e simulador implementam isto. */
interface ElmTransport {
    val label: String
    val incoming: ReceiveChannel<ByteArray>
    suspend fun open()
    suspend fun write(data: ByteArray)
    fun close()
}

class ElmException(message: String) : Exception(message)

/** Um comando por vez: o ELM327 não aceita pipeline e aborta a leitura se receber algo no meio. */
class ElmClient(private val transport: ElmTransport) {
    private val mutex = Mutex()

    suspend fun send(cmd: String, timeoutMs: Long = 3000): String = mutex.withLock {
        drain()
        transport.write((cmd + "\r").encodeToByteArray())
        readPrompt(timeoutMs) ?: run {
            // Qualquer byte interrompe o comando pendente; o prompt de volta prova que o adaptador está vivo.
            transport.write("\r".encodeToByteArray())
            readPrompt(1500) ?: throw ElmException("O leitor parou de responder")
            "NO DATA"
        }
    }

    private suspend fun readPrompt(timeoutMs: Long): String? = withTimeoutOrNull(timeoutMs) {
        val sb = StringBuilder()
        while (true) {
            val chunk = transport.incoming.receiveCatching().getOrNull() ?: throw ElmException("Conexão com o leitor perdida")
            val s = chunk.decodeToString()
            val end = s.indexOf('>')
            if (end >= 0) { sb.append(s, 0, end); return@withTimeoutOrNull sb.toString() }
            sb.append(s)
        }
        @Suppress("UNREACHABLE_CODE") ""
    }

    private fun drain() { while (transport.incoming.tryReceive().isSuccess) Unit }
}

sealed interface ObdState {
    data object Idle : ObdState
    /** linked: o leitor já respondeu, falta só a ECU. */
    data class Connecting(val step: String, val linked: Boolean = false) : ObdState
    /** O adaptador responde, mas a ECU não: normalmente a chave está desligada. */
    data class WaitingEcu(val adapter: String) : ObdState
    data class Online(val adapter: String, val protocol: String, val supported: Set<Int>) : ObdState
    data class Failed(val message: String, val retryInMs: Long) : ObdState
}

/** Escolhe o próximo comando: o mais atrasado em relação ao intervalo desejado. */
class PollScheduler(private val fastMs: Long = 60) {
    private val last = HashMap<String, Long>()

    fun next(wanted: Map<SensorDef, Long>, now: Long): SensorDef? = wanted
        .map { (d, interval) ->
            val every = maxOf(interval, fastMs)
            d to (now - (last[d.id] ?: (now - every * 50))).toDouble() / every
        }
        .filter { (_, overdue) -> overdue >= 1.0 }
        .maxByOrNull { it.second }?.first

    fun done(d: SensorDef, now: Long) { last[d.id] = now }
    fun reset() = last.clear()
}

/**
 * Sessão completa com o carro: inicializa o adaptador, descobre o protocolo e os PIDs e fica lendo
 * só o que está visível. Em carros K-line (ISO 9141, caso do Civic 2001) cabem poucas leituras por
 * segundo, então ler tudo o tempo todo deixaria o ponteiro do RPM travado.
 */
class ObdEngine(
    private val telemetry: Telemetry,
    private val wanted: () -> Set<String>,
    private val background: () -> Set<String> = { emptySet() },
    private val now: () -> Long,
) {
    private val _state = MutableStateFlow<ObdState>(ObdState.Idle)
    val state: StateFlow<ObdState> = _state.asStateFlow()

    /** Leituras por segundo, para a tela de diagnóstico. */
    val rate = MutableStateFlow(0.0)

    private var client: ElmClient? = null
    private val session = Mutex()
    private val scheduler = PollScheduler()
    private var expectCount = true
    private val misses = HashMap<String, Int>()

    var isCan = false; private set

    fun setState(s: ObdState) { _state.value = s }

    /** Executa vários comandos sem o painel se intrometer no meio (códigos de falha, VIN...). */
    suspend fun <T> exclusive(block: suspend (ElmClient) -> T): T {
        val c = client ?: throw ElmException("Conecte ao carro primeiro")
        return session.withLock { block(c) }
    }

    /** Roda até a conexão cair (lança ElmException) ou ser cancelado. */
    suspend fun run(transport: ElmTransport, savedProtocol: String?, onProtocol: (String) -> Unit) {
        try {
            _state.value = ObdState.Connecting("Conectando a ${transport.label}")
            transport.open()
            val c = ElmClient(transport)
            _state.value = ObdState.Connecting("Iniciando o leitor", true)
            val version = init(c)
            var proto = savedProtocol
            while (true) {
                val found = findEcu(c, proto)
                if (found == null) {
                    _state.value = ObdState.WaitingEcu(version)
                    client = null
                    readVoltage(c)
                    delay(3000)
                    proto = null
                    continue
                }
                proto = found.first
                onProtocol(found.first)
                isCan = found.first.last() in "6789ABC"
                client = c
                _state.value = ObdState.Online(version, protocolName(found.first), found.second)
                poll(c, found.second)
            }
        } catch (e: CancellationException) {
            _state.value = ObdState.Idle
            throw e
        } finally {
            client = null
            rate.value = 0.0
            transport.close()
        }
    }

    private suspend fun init(c: ElmClient): String {
        val hello = c.send("ATZ", 6000)
        for (cmd in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAT1")) c.send(cmd, 2000)
        expectCount = true
        misses.clear()
        scheduler.reset()
        val v = Regex("""ELM\s?327\s*v?[\d.]*\w?""", RegexOption.IGNORE_CASE).find(hello)?.value
        // Na tela, só o que ele é: o nome do chip é marca registrada.
        return "Leitor OBD2" + (v?.let { Regex("""v?\d\.[\w.]*""").find(it.substringAfter("327")) }?.let { " " + it.value } ?: "")
    }

    private suspend fun findEcu(c: ElmClient, saved: String?): Pair<String, Set<Int>>? {
        // O protocolo salvo evita a busca automática, que em ISO 9141 leva vários segundos.
        for (p in listOfNotNull(saved?.lastOrNull()?.toString(), "0").distinct()) {
            _state.value = ObdState.Connecting(if (p == "0") "Procurando o protocolo do carro" else "Falando com a ECU", true)
            c.send("ATSP$p", 2000)
            val r = c.send("0100", if (p == "0") 25000 else 12000)
            val first = ObdParser.allData(r, 0x41, 0x00)
            if (first.isEmpty()) continue
            val pids = first.flatMap { ObdParser.supported(0, it) }.toMutableSet()
            var base = 0x20
            while (base in pids && base <= 0xC0) {
                val more = ObdParser.allData(c.send("01%02X".format(base), 4000), 0x41, base)
                if (more.isEmpty()) break
                more.forEach { pids += ObdParser.supported(base, it) }
                base += 0x20
            }
            val active = c.send("ATDPN", 2000).filter { it.isLetterOrDigit() }.uppercase()
            return (active.lastOrNull()?.toString() ?: p) to pids
        }
        return null
    }

    private suspend fun poll(c: ElmClient, supported: Set<Int>) {
        var failures = 0
        var count = 0
        var windowStart = now()
        while (true) {
            val list = Sensors.plan(wanted(), background()).filterKeys { d ->
                (d.pid == null || d.pid in supported) && (misses[d.id] ?: 0) < 4
            }
            val t = now()
            val d = scheduler.next(list, t)
            if (d == null) { delay(25); continue }
            val ok = session.withLock { readOne(c, d) }
            scheduler.done(d, now())
            if (ok) { failures = 0; misses.remove(d.id); count++ }
            else if (d.source == Source.ECU) {
                failures++
                // PID anunciado mas que nunca responde sai da fila; já uma queda geral reinicia a busca.
                if (telemetry.latest(d.id) == null) misses[d.id] = (misses[d.id] ?: 0) + 1
                if (failures >= 8) { misses.clear(); return }
            }
            val span = now() - windowStart
            if (span >= 2000) { rate.value = count * 1000.0 / span; count = 0; windowStart = now() }
        }
    }

    private suspend fun readOne(c: ElmClient, d: SensorDef): Boolean {
        if (d.command == "ATRV") return readVoltage(c)
        val cmd = d.command ?: return false
        // "1" no final: devolve assim que a primeira ECU responder, sem esperar o timeout. Dobra a taxa em K-line.
        val counted = expectCount && !isCan
        var r = c.send(if (counted) cmd + "1" else cmd, 2500)
        if (counted && ObdParser.error(r) == ElmError.UNKNOWN_COMMAND) {
            expectCount = false
            r = c.send(cmd, 2500)
        }
        val req = ObdParser.bytes(cmd)
        req[0] = req[0] + 0x40
        val data = ObdParser.data(r, *req) ?: return false
        val v = runCatching { d.decode?.invoke(data) }.getOrNull() ?: return false
        telemetry.publish(d.id, v, now())
        return true
    }

    private suspend fun readVoltage(c: ElmClient): Boolean {
        val v = Regex("""\d+\.\d+""").find(c.send("ATRV", 1500))?.value?.toDoubleOrNull() ?: return false
        telemetry.publish(S.VOLT, v, now())
        return true
    }

    companion object {
        fun protocolName(p: String): String = when (p.lastOrNull()) {
            '1' -> "SAE J1850 PWM"; '2' -> "SAE J1850 VPW"; '3' -> "ISO 9141-2"; '4' -> "KWP2000 (5 baud)"; '5' -> "KWP2000"
            '6' -> "CAN 11/500"; '7' -> "CAN 29/500"; '8' -> "CAN 11/250"; '9' -> "CAN 29/250"; 'A' -> "SAE J1939"
            else -> "Protocolo $p"
        }
    }
}
