package app.grid.core.geo

/** Classe visual da feição, do mais discreto ao mais forte. */
enum class MapKind { WATER, GREEN, BUILDING, PATH, SERVICE, MINOR, TERTIARY, SECONDARY, PRIMARY, TRUNK, MOTORWAY, RACEWAY, RAIL }

/** Linhas ou polígonos em coordenadas 0..1 dentro do tile. */
class MapFeature(val kind: MapKind, val parts: List<FloatArray>, val name: String?, val polygon: Boolean)

/** Decodificador mínimo de Mapbox Vector Tile (esquema OpenMapTiles). Só lê as camadas que o PITDASH desenha. */
object Mvt {
    private val wanted = setOf("water", "waterway", "landcover", "landuse", "park", "building", "transportation", "transportation_name")

    fun decode(data: ByteArray): List<MapFeature> {
        val out = ArrayList<MapFeature>()
        val r = Pbf(data, 0, data.size)
        while (r.next()) if (r.field == 3) layer(r.message(), out) else r.skip()
        return out
    }

    private fun layer(p: Pbf, out: MutableList<MapFeature>) {
        var name = ""; var extent = 4096
        val keys = ArrayList<String>(); val vals = ArrayList<String?>(); val feats = ArrayList<Pbf>()
        while (p.next()) when (p.field) {
            1 -> name = p.string()
            2 -> feats += p.message()
            3 -> keys += p.string()
            4 -> vals += value(p.message())
            5 -> extent = p.varint().toInt()
            else -> p.skip()
        }
        if (name !in wanted) return
        val kc = keys.indexOf("class"); val kn = keys.indexOf("name"); val kb = keys.indexOf("brunnel")
        for (f in feats) {
            var type = 0; var tags = IntArray(0); var geom: Pbf? = null
            while (f.next()) when (f.field) {
                2 -> tags = f.packed()
                3 -> type = f.varint().toInt()
                4 -> geom = f.message()
                else -> f.skip()
            }
            fun tag(k: Int): String? { if (k < 0) return null; for (i in 0 until tags.size - 1 step 2) if (tags[i] == k) return vals.getOrNull(tags[i + 1]); return null }
            val kind = kindOf(name, tag(kc), type) ?: continue
            if (name == "waterway" && tag(kb) == "tunnel") continue
            val g = geom ?: continue
            val parts = geometry(g, extent.toFloat(), type == 3)
            if (parts.isNotEmpty()) out += MapFeature(kind, parts, if (name == "transportation_name") tag(kn) else null, type == 3)
        }
    }

    private fun kindOf(layer: String, cls: String?, type: Int): MapKind? = when (layer) {
        "water", "waterway" -> MapKind.WATER
        "park" -> if (type == 3) MapKind.GREEN else null
        "landcover" -> if (cls == "grass" || cls == "wood" || cls == "farmland") MapKind.GREEN else null
        "landuse" -> if (cls == "cemetery" || cls == "pitch" || cls == "stadium") MapKind.GREEN else null
        "building" -> MapKind.BUILDING
        else -> if (type != 2) null else when (cls) {
            "motorway" -> MapKind.MOTORWAY; "trunk" -> MapKind.TRUNK; "primary" -> MapKind.PRIMARY
            "secondary" -> MapKind.SECONDARY; "tertiary" -> MapKind.TERTIARY; "minor", "busway" -> MapKind.MINOR
            "service", "track" -> MapKind.SERVICE; "path" -> MapKind.PATH; "raceway" -> MapKind.RACEWAY
            "rail", "transit" -> MapKind.RAIL
            else -> null
        }
    }

    private fun geometry(p: Pbf, extent: Float, polygon: Boolean): List<FloatArray> {
        val parts = ArrayList<FloatArray>(); val cur = ArrayList<Float>()
        var x = 0; var y = 0
        fun flush() { if (cur.size >= 4) parts += cur.toFloatArray(); cur.clear() }
        while (p.more) {
            val c = p.varint().toInt(); val id = c and 7; val n = c ushr 3
            when (id) {
                1 -> repeat(n) { flush(); x += p.zigzag(); y += p.zigzag(); cur += x / extent; cur += y / extent }
                2 -> repeat(n) { x += p.zigzag(); y += p.zigzag(); cur += x / extent; cur += y / extent }
                7 -> if (polygon && cur.size >= 2) { cur += cur[0]; cur += cur[1] }
                else -> return parts
            }
        }
        flush()
        return parts
    }

    private fun value(p: Pbf): String? {
        var s: String? = null
        while (p.next()) if (p.field == 1) s = p.string() else p.skip()
        return s
    }

    private class Pbf(private val b: ByteArray, private var i: Int, private val end: Int) {
        var field = 0; private var wire = 0
        val more get() = i < end
        fun next(): Boolean { if (i >= end) return false; val t = varint().toInt(); field = t ushr 3; wire = t and 7; return true }
        fun varint(): Long {
            var r = 0L; var s = 0
            while (true) {
                val x = b[i++].toInt()
                r = r or ((x and 0x7F).toLong() shl s)
                if (x >= 0) return r
                s += 7
                require(s < 70)
            }
        }
        fun zigzag(): Int { val v = varint().toInt(); return (v ushr 1) xor -(v and 1) }
        fun message(): Pbf { val n = varint().toInt(); val m = Pbf(b, i, i + n); require(i + n <= end); i += n; return m }
        fun string(): String { val n = varint().toInt(); val s = b.decodeToString(i, i + n); i += n; return s }
        fun packed(): IntArray { val m = message(); val l = ArrayList<Int>(); while (m.more) l += m.varint().toInt(); return l.toIntArray() }
        fun skip() { when (wire) { 0 -> varint(); 1 -> i += 8; 2 -> { val n = varint().toInt(); i += n }; 5 -> i += 4; else -> error("wire $wire") } }
    }
}
