package app.grid.core.telemetry

import app.grid.core.model.CarProfile
import app.grid.core.model.FuelType
import app.grid.core.obd.S
import kotlin.math.hypot
import kotlin.math.sqrt

/** Fórmulas puras. Tudo que é estimativa está aqui, para poder ser conferido por teste. */
object EngineMath {
    /** Speed-density: massa de ar (g/s) a partir de giro, MAP e temperatura. Para carros sem MAF. */
    fun airflow(rpm: Double, mapKpa: Double, iatC: Double, displacementL: Double, ve: Double): Double =
        rpm / 120 * displacementL * ve * mapKpa * 28.97 / (8.314 * (iatC + 273.15))

    fun litersPerHour(airGs: Double, fuel: FuelType, trimPct: Double, lambda: Double = 1.0): Double =
        airGs / (fuel.afr * lambda) * (1 + trimPct / 100) / fuel.densityGl * 3600

    /** Motor aspirado comum rende perto de 1,3 cv por g/s de ar. */
    fun powerCv(airGs: Double): Double = airGs * 1.3

    fun torqueKgfm(cv: Double, rpm: Double): Double = if (rpm < 500) 0.0 else cv * 716.2 / rpm

    /** Corte de injeção: em desaceleração engatada o consumo é zero. */
    fun fuelCut(rpm: Double, mapKpa: Double, speed: Double) = rpm > 1400 && mapKpa <= 28 && speed > 15
}

class TripTotals {
    var startedAt = 0L; var km = 0.0; var liters = 0.0; var movingMs = 0L; var elapsedMs = 0L; var top = 0.0
    val avg get() = if (elapsedMs > 5000) km / (elapsedMs / 3_600_000.0) else 0.0
    val kml get() = if (liters > 0.02) km / liters else 0.0
    fun reset(now: Long) { startedAt = now; km = 0.0; liters = 0.0; movingMs = 0; elapsedMs = 0; top = 0.0 }
}

/** Recalcula os sensores derivados a cada ciclo e integra distância e combustível do trajeto. */
class DerivedEngine(private val tel: Telemetry, private val car: () -> CarProfile, private val price: () -> Double) {
    val trip = TripTotals()
    private var lastTick = 0L
    private var restMap: Double? = null

    fun tick(now: Long) {
        val dtMs = if (lastTick == 0L) 0L else (now - lastTick).coerceIn(0, 2000)
        lastTick = now
        val c = car()
        val rpm = tel.fresh(S.RPM, now)
        val map = tel.fresh(S.MAP, now, 5000)
        val v = tel.fresh(S.SPEED, now, 2500) ?: tel.fresh(S.GPS_SPEED, now, 4000)
        if (v != null) tel.publish(S.V, v, now)

        // Com a chave ligada e o motor parado, o MAP mede a pressão atmosférica.
        if (map != null && rpm != null && rpm < 50) restMap = map
        val baro = tel.fresh(S.BARO, now, 120_000) ?: restMap ?: 101.3
        if (map != null) tel.publish(S.BOOST, (map - baro) / 100, now)

        val iat = tel.fresh(S.IAT, now, 30_000) ?: 35.0
        val air = tel.fresh(S.MAF, now) ?: if (rpm != null && map != null) EngineMath.airflow(rpm, map, iat, c.displacementL, c.volumetricEfficiency) else null
        var lph: Double? = tel.fresh(S.FUEL_RATE, now)
        if (air != null) {
            tel.publish(S.AIRFLOW, air, now)
            val trim = (tel.fresh(S.STFT1, now, 6000) ?: 0.0) + (tel.fresh(S.LTFT1, now, 30_000) ?: 0.0)
            if (lph == null) lph = if (rpm != null && map != null && EngineMath.fuelCut(rpm, map, v ?: 0.0)) 0.0
                else EngineMath.litersPerHour(air, c.fuel, trim) * c.fuelCorrection
            val cv = EngineMath.powerCv(air)
            tel.publish(S.POWER, cv, now)
            if (rpm != null) tel.publish(S.TORQUE, EngineMath.torqueKgfm(cv, rpm), now)
        }
        if (lph != null) {
            tel.publish(S.LPH, lph, now)
            if (v != null) tel.publish(S.KML, if (v < 3) 0.0 else if (lph < 0.05) 99.9 else (v / lph).coerceAtMost(99.9), now)
        }

        trip.elapsedMs += dtMs
        if (v != null) {
            trip.km += v * dtMs / 3_600_000
            if (v > 2) trip.movingMs += dtMs
            if (v > trip.top) trip.top = v
        }
        if (lph != null) trip.liters += lph * dtMs / 3_600_000
        tel.publish(S.TRIP_KM, trip.km, now)
        tel.publish(S.TRIP_TIME, trip.elapsedMs / 60000.0, now)
        tel.publish(S.TRIP_AVG, trip.avg, now)
        tel.publish(S.TOP_SPEED, trip.top, now)
        if (trip.liters > 0) {
            tel.publish(S.TRIP_LITERS, trip.liters, now)
            tel.publish(S.TRIP_COST, trip.liters * price(), now)
            if (trip.kml > 0) tel.publish(S.TRIP_KML, trip.kml, now)
        }
        tel.fresh(S.FUEL_LEVEL, now, 60_000)?.let { lvl ->
            if (trip.kml > 1) tel.publish(S.RANGE, lvl / 100 * c.tankL * trip.kml, now)
        }
    }
}

/**
 * Força G com o aparelho em qualquer inclinação. A gravidade média define "para cima"; o lado direito da
 * tela define a lateral. Supõe apenas que a tela está virada para o motorista.
 */
class GMeter {
    private val up = DoubleArray(3)
    private var ready = false
    private var offLat = 0.0; private var offLon = 0.0
    var lateral = 0.0; private set
    var longitudinal = 0.0; private set
    val total get() = hypot(lateral, longitudinal)

    /** x/y/z do acelerômetro (m/s²) e o vetor "direita da tela" no eixo do aparelho. */
    fun feed(x: Double, y: Double, z: Double, rightX: Double = 1.0, rightY: Double = 0.0) {
        if (!ready) { up[0] = x; up[1] = y; up[2] = z; ready = true }
        val slow = 0.002
        up[0] += (x - up[0]) * slow; up[1] += (y - up[1]) * slow; up[2] += (z - up[2]) * slow
        val n = sqrt(up[0] * up[0] + up[1] * up[1] + up[2] * up[2])
        if (n < 1) return
        val ux = up[0] / n; val uy = up[1] / n; val uz = up[2] / n
        val d = rightX * ux + rightY * uy
        var rx = rightX - d * ux; var ry = rightY - d * uy; var rz = -d * uz
        val rn = sqrt(rx * rx + ry * ry + rz * rz)
        if (rn < 0.2) return
        rx /= rn; ry /= rn; rz /= rn
        // frente = cima × direita
        val fx = uy * rz - uz * ry; val fy = uz * rx - ux * rz; val fz = ux * ry - uy * rx
        val lat = (x * rx + y * ry + z * rz) / 9.81 - offLat
        val lon = (x * fx + y * fy + z * fz) / 9.81 - offLon
        lateral += (lat - lateral) * 0.18
        longitudinal += (lon - longitudinal) * 0.18
    }

    /** Zera com o carro parado em piso plano. */
    fun calibrate() { ready = false; offLat = 0.0; offLon = 0.0; lateral = 0.0; longitudinal = 0.0 }
}
