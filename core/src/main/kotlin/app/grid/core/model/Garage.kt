package app.grid.core.model

import app.grid.core.telemetry.AccelResult
import kotlinx.serialization.Serializable

/** De quem é o carro. Só os próprios entram na conta P1, P2, P3. */
@Serializable enum class CarUse(val label: String, val tag: String) { OWN("Meu", "Meu"), RENTAL("Alugado", "Alugado"), FRIEND("De amigo", "De amigo"), TEST("Test drive", "Test drive"), OTHER("Outro", "Emprestado") }

/** Um carro com o que foi feito nele. As marcas de um alugado nunca se misturam com as do P1. */
@Serializable
data class GarageCar(
    val id: String, val info: CarProfile = CarProfile(), val use: CarUse = CarUse.OWN, val note: String = "",
    val topSpeed: Double = 0.0, val best: Map<String, AccelResult> = emptyMap(), val km: Double = 0.0, val litersSinceFill: Double = 0.0,
) { val mine get() = use == CarUse.OWN }

/** Os carros do piloto. Quem veio de uma versão antiga, ou mandou o cartão por ela, tem um só. */
val DriverProfile.garage: List<GarageCar> get() = cars.ifEmpty { listOf(GarageCar("p1", car, topSpeed = topSpeed, best = best, km = totalKm)) }
val DriverProfile.main: GarageCar get() = garage.firstOrNull { it.mine } ?: garage.first()
/** O carro em uso agora: o P1, a menos que a pessoa diga que está em outro. */
val AppState.car: GarageCar get() = profile.garage.firstOrNull { it.id == driving } ?: profile.main

object Garage {
    fun seat(cars: List<GarageCar>, id: String): String? = cars.filter { it.mine }.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { "P${it + 1}" }
    fun tag(cars: List<GarageCar>, c: GarageCar): String = seat(cars, c.id) ?: c.use.tag

    /** Dados de versões com um carro só: tudo que existe até aqui foi feito no P1. */
    fun migrate(s: AppState, newId: () -> String): AppState {
        if (s.profile.cars.isNotEmpty()) return settle(s)
        val one = s.profile.garage.single().copy(id = newId(), litersSinceFill = s.litersSinceFill)
        return settle(s.copy(profile = s.profile.copy(cars = listOf(one)), fuel = s.fuel.map { if (it.carId.isEmpty()) it.copy(carId = one.id) else it }))
    }

    /** Mantém o que depende da garagem no lugar: o carro que as versões antigas leem e o carro em uso. */
    fun settle(s: AppState): AppState {
        if (s.profile.cars.isEmpty()) return s
        val main = s.profile.main; val drive = s.driving?.takeIf { d -> d != main.id && s.profile.cars.any { it.id == d } }
        return if (s.profile.car == main.info && s.driving == drive) s else s.copy(profile = s.profile.copy(car = main.info), driving = drive)
    }

    fun edit(s: AppState, id: String, f: (GarageCar) -> GarageCar) = s.copy(profile = s.profile.copy(cars = s.profile.cars.map { if (it.id == id) f(it) else it }))
    fun add(s: AppState, c: GarageCar) = s.copy(profile = s.profile.copy(cars = s.profile.cars + c))
    /** O último carro próprio não sai: sem ele não há conta de consumo nem card. Os trajetos continuam com o nome do carro. */
    fun removable(s: AppState, id: String) = s.profile.cars.firstOrNull { it.id == id }?.let { c -> !c.mine || s.profile.cars.count { it.mine } > 1 } == true
    fun remove(s: AppState, id: String) = if (!removable(s, id)) s else s.copy(profile = s.profile.copy(cars = s.profile.cars.filterNot { it.id == id }), removedCars = s.removedCars + id, fuel = s.fuel.filterNot { it.carId == id })
    fun promote(s: AppState, id: String): AppState { val c = s.profile.cars.firstOrNull { it.id == id && it.mine } ?: return s; return s.copy(profile = s.profile.copy(cars = listOf(c) + (s.profile.cars - c))) }

    fun faster(a: Map<String, AccelResult>, b: Map<String, AccelResult>) = (a.keys + b.keys).associateWith { k -> listOfNotNull(a[k], b[k]).minBy { it.seconds } }

    /**
     * Junta o perfil deste aparelho com o da conta (celular e multimídia no mesmo carro). Fica o melhor tempo e a maior quilometragem:
     * somar contaria duas vezes o mesmo trajeto.
     * Nome, dados e ordem dos carros seguem quem mexeu por último: se aqui nada mudou desde [base], a última cópia que os dois tinham igual, vale o de lá.
     */
    fun merge(s: AppState, away: DriverProfile, awayRemoved: Set<String>, fresh: Boolean, base: DriverProfile? = null): AppState {
        val was = base?.cars.orEmpty().associateBy { it.id }
        val gone = s.removedCars + awayRemoved; val here = s.profile.cars.filterNot { it.id in gone }; val there = away.cars.filterNot { it.id in gone }
        // Aparelho novo com um P1 que ninguém usou: vale o carro da conta, em vez de aparecer um Civic a mais.
        val blank = fresh && there.any { it.mine } && here.size == 1 && here[0].let { it.km < 1 && it.best.isEmpty() }
        val kept = if (blank) emptyList() else here
        val follow = fresh || base != null && base.cars.map { it.id }.filterNot { it in gone } == here.map { it.id }
        val joined = (if (follow) there.map { t -> kept.firstOrNull { it.id == t.id } ?: t } + kept.filter { h -> there.none { it.id == h.id } } else kept + there.filter { t -> kept.none { it.id == t.id } })
            .map { c -> there.firstOrNull { it.id == c.id }?.let { t -> val w = was[c.id]; val same = fresh || w != null && w.info == c.info && w.use == c.use && w.note == c.note
                c.copy(info = if (same) t.info else c.info, use = if (same) t.use else c.use, note = if (same) t.note else c.note, topSpeed = maxOf(c.topSpeed, t.topSpeed), best = faster(c.best, t.best), km = maxOf(c.km, t.km)) } ?: c }
        val p = s.profile
        if (joined.none { it.mine }) return s
        val moved = if (blank) joined.first { it.mine }.id else null
        return settle(s.copy(removedCars = gone, driving = if (blank) null else s.driving, fuel = if (moved == null) s.fuel else s.fuel.map { if (it.carId == here[0].id) it.copy(carId = moved) else it },
            profile = p.copy(name = if ((fresh || base?.name == p.name) && away.name.isNotBlank()) away.name else p.name.ifBlank { away.name }, back = if (fresh || base != null && base.back == p.back) away.back else p.back, cars = joined, topSpeed = maxOf(p.topSpeed, away.topSpeed), best = faster(p.best, away.best), totalKm = maxOf(p.totalKm, away.totalKm))))
    }
}
