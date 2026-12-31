package app.grid.core.geo

/** Rastro ao vivo, em trechos: onde o GPS pulou começa outro. A escrita vem do ciclo do app e a leitura, da tela. */
class Trail {
    private val legs = ArrayList<ArrayList<GeoPoint>>()
    private var at = 0L
    /** Pontos guardados. Serve de marca para pegar só o que veio depois. */
    @get:Synchronized var size = 0; private set

    /** Devolve se entrou. Pontos quase no mesmo lugar são ignorados. */
    @Synchronized
    fun add(p: GeoPoint, t: Long): Boolean {
        val last = legs.lastOrNull()?.last(); val dt = t - at
        if (last != null && Geo.distance(last, p) < 6) { at = t; return false }
        if (last == null || Geo.jump(last, p, dt)) {
            // Um ponto sozinho era erro do GPS, não um lugar por onde se passou.
            if (legs.lastOrNull()?.size == 1) { legs.removeAt(legs.lastIndex); size-- }
            legs += arrayListOf(p)
        } else legs.last() += p
        at = t; size++; return true
    }

    @Synchronized fun clear() { legs.clear(); size = 0; at = 0 }
    @Synchronized fun legs(): List<List<GeoPoint>> = legs.filter { it.size > 1 }.map { it.toList() }
    @Synchronized fun since(mark: Int): List<GeoPoint> = legs.flatten().drop(mark.coerceIn(0, size))
}
