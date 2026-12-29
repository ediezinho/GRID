package app.grid.drive

import app.grid.core.geo.GeoPoint

/** Traçado usado pelo modo demonstração. */
object DemoTrack {
    val path: List<GeoPoint> by lazy {
        DATA.split(' ').map { p -> p.split(',').let { GeoPoint(it[0].toDouble(), it[1].toDouble()) } }
    }
    private const val DATA = "-23.700,-46.700 -23.700,-46.690 -23.694,-46.690 -23.694,-46.700 -23.700,-46.700"
}
