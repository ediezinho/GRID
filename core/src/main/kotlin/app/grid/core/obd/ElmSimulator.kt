package app.grid.core.obd

import app.grid.core.geo.Geo
import app.grid.core.geo.GeoPoint
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Carro virtual: dá uma volta em um circuito respeitando curvas, marchas e aceleração plausíveis. */
class SimCar(private val path: List<GeoPoint>) {
    var speed = 0.0; private set      // km/h
    var rpm = 800.0; private set
    var throttle = 14.0; private set  // %
    var map = 32.0; private set       // kPa
    var gear = 1; private set
    var position = path.first(); private set
    var heading = 0.0; private set
    var gLat = 0.0; private set
    var gLon = 0.0; private set
    private var dist = 0.0
    private var stopped = 4.0
    private var clock = 0.0
    private val cum = Geo.cumulative(path)
    val coolant get() = 40 + 49 * (1 - exp(-(clock + 90) / 120))

    fun step(dt: Double) {
        clock += dt
        if (stopped > 0) { stopped -= dt; speed = 0.0; rpm = 760 + 25 * sin(clock * 3); throttle = 13.5; map = 31.0; gLon = 0.0; gLat = 0.0; return }
        val h0 = at(dist).second
        val ahead = 12 + speed * 0.75
        var bend = 0.0
        var k = 0.25
        while (k <= 1.0) { bend = maxOf(bend, abs(Geo.angleDiff(h0, at(dist + ahead * k).second)) / k); k += 0.25 }
        val target = (165.0 / (1 + bend / 22)).coerceIn(38.0, 165.0)
        val pull = floatArrayOf(0f, 13.5f, 9.8f, 7.0f, 4.8f, 3.2f)[gear] * (1 - speed / 215)
        val acc = when {
            speed < target - 2 -> pull
            speed > target + 3 -> -17.0
            else -> (target - speed) * 0.5
        }
        speed = (speed + acc * dt).coerceIn(0.0, 200.0)
        dist += speed / 3.6 * dt
        val (p, h) = at(dist)
        val turn = Geo.angleDiff(heading, h)
        gLat += ((turn / dt * Math.PI / 180 * speed / 3.6 / 9.81).coerceIn(-0.9, 0.9) - gLat) * (dt * 3).coerceAtMost(1.0)
        gLon += (acc / 3.6 / 9.81 - gLon) * (dt * 5).coerceAtMost(1.0)
        heading = (heading + turn * (dt * 6).coerceAtMost(1.0) + 360) % 360
        position = p
        val ratio = doubleArrayOf(0.0, 118.0, 66.0, 45.0, 34.0, 27.5)
        if (rpm > 6500 && gear < 5) gear++ else if (speed * ratio[gear] < 2300 && gear > 1) gear--
        rpm = maxOf(850.0, speed * ratio[gear]).coerceAtMost(7100.0)
        val wantThr = when { acc > 1.5 -> 82 + 6 * sin(clock); acc < -2 -> 13.5; else -> 32 + 5 * sin(clock * 0.7) }
        throttle += (wantThr - throttle) * (dt * 6).coerceAtMost(1.0)
        map = (22 + throttle * 0.88).coerceIn(20.0, 99.0)
    }

    private fun at(d: Double): Pair<GeoPoint, Double> = Geo.along(path, cum, d % cum.last())
}

/** Finge ser um ELM327 ligado a um carro ISO 9141. Usado no modo demonstração e nos testes. */
class ElmSimulator(
    val car: SimCar,
    private val latencyMs: Long = 70,
    private val dtcs: List<String> = listOf("0420"),
    /** Clone v1.5 capado: não entende o dígito de contagem de respostas. */
    private val dumbClone: Boolean = false,
    private val now: () -> Long,
) : ElmTransport {
    override val label = "simulador"
    override val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private var last = 0L
    private var cleared = false
    private var echo = true
    @Volatile var ignition = true
    private val pids = setOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x11, 0x13, 0x14, 0x15, 0x1C)

    override suspend fun open() { last = now() }
    override fun close() { incoming.close() }

    override suspend fun write(data: ByteArray) {
        val cmd = data.decodeToString().trim().uppercase()
        val body = answer(cmd)
        val e = if (echo) "$cmd\r" else ""
        if (cmd == "ATE0") echo = false
        if (!cmd.startsWith("AT")) delay(latencyMs)
        // Fragmenta a resposta como o Bluetooth real faz.
        val full = "$e$body\r\r>"
        full.chunked(7).forEach { incoming.trySend(it.encodeToByteArray()) }
    }

    private fun advance() {
        val t = now()
        var left = ((t - last) / 1000.0).coerceIn(0.0, 5.0)
        last = t
        while (left > 0) { val dt = minOf(0.05, left); car.step(dt); left -= dt }
    }

    private fun answer(c: String): String {
        advance()
        return when {
            c == "ATZ" -> "\r\rELM327 v1.5"
            c == "ATRV" -> if (ignition) "14.1V" else "12.3V"
            c == "ATDPN" -> "A3"
            c.startsWith("AT") -> "OK"
            c.isEmpty() -> ""
            !ignition -> "BUS INIT: ...ERROR"
            c == "0100" -> "BUS INIT: ...OK\r4100" + mask()
            c == "03" -> if (cleared || dtcs.isEmpty()) "43000000000000" else "43" + dtcs.joinToString("").padEnd(12, '0').take(12)
            c == "07" -> "47000000000000"
            c == "04" -> { cleared = true; "44" }
            c == "0902" -> "49020100000039\r49020233484553\r49020331363530\r490204315A3130\r49020530303031"
            c == "020200" -> if (cleared) "4202000000" else "420200" + dtcs.first()
            c.startsWith("02") -> value(c.substring(2, 4).toInt(16))?.let { "42" + c.substring(2, 4) + "00" + it } ?: "NO DATA"
            c.startsWith("01") && c.length == 5 && dumbClone -> "?"
            c.startsWith("01") -> value(c.substring(2, 4).toInt(16))?.let { "41" + c.substring(2, 4) + it } ?: "NO DATA"
            else -> "?"
        }
    }

    private fun mask(): String {
        var m = 0L
        pids.forEach { m = m or (1L shl (32 - it)) }
        return "%08X".format(m)
    }

    private fun b(v: Double) = "%02X".format(v.toInt().coerceIn(0, 255))
    private fun value(pid: Int): String? = when (pid) {
        0x01 -> (if (cleared) "00" else "%02X".format(0x80 or dtcs.size)) + "076500"
        0x04 -> b((car.map - 15) * 2.4)
        0x05 -> b(car.coolant + 40)
        0x06 -> b(128 + 3 * cos(car.rpm))
        0x07 -> b(131.0)
        0x0B -> b(car.map)
        0x0C -> "%04X".format((car.rpm * 4).toInt())
        0x0D -> b(car.speed)
        0x0E -> b((14 + car.rpm / 300 + 64) * 2)
        0x0F -> b(34.0 + 40)
        0x11 -> b(car.throttle * 2.55)
        0x14 -> b(90 + 70 * sin(car.position.lat * 1e6)) + "80"
        0x15 -> b(130.0) + "FF"
        else -> null
    }
}
