package app.grid.core.dash

import app.grid.core.model.*
import app.grid.core.obd.S
import kotlin.math.min

data class Placed(val card: CardSpec, val x: Int, val y: Int, val w: Int, val h: Int)
/** Lugar de um card na tela, na mesma unidade das células. arm é a largura dos braços e full diz se há cards no canto do L. */
data class Slot(val card: CardSpec, val x: Float, val y: Float, val w: Float, val h: Float, val arm: Float, val full: Boolean, val depth: Int, val cellW: Float, val cellH: Float) {
    fun has(px: Float, py: Float) = px in x..x + w && py in y..y + h
    /** Dentro do retângulo, mas no canto livre do L. */
    fun inNotch(px: Float, py: Float) = card.isL && has(px, py) && (if (card.notch.left) px < x + w - arm else px > x + arm) && (if (card.notch.top) py < y + h - arm else py > y + arm)
}
data class Packed(val items: List<Placed>, val cols: Int, val rows: Int)

/** DUO é a meia tela do Android Auto: duas colunas iguais, sem card de destaque. */
enum class Shape { WIDE, TALL, SLIM, DUO }

/** Quem está dentro de quem. Um L pode guardar outro L, e só. */
object CardTree {
    const val DEPTH = 2
    private fun holder(cards: List<CardSpec>, c: CardSpec) = c.inside?.let { id -> cards.firstOrNull { it.id == id && it.isL && it.id != c.id } }
    private fun chain(cards: List<CardSpec>, c: CardSpec): List<CardSpec> { val l = ArrayList<CardSpec>(); var h = holder(cards, c); while (h != null && h !in l) { l += h; h = holder(cards, h) }; return l }
    /** Fora da grade só fica quem está mesmo guardado: um ciclo ou um nível a mais volta para a página, nunca some. */
    fun roots(cards: List<CardSpec>) = cards.filter { c -> val up = chain(cards, c); up.isEmpty() || c in up || up.size > DEPTH || up.any { it in chain(cards, it) } }
    fun children(cards: List<CardSpec>, id: String): List<CardSpec> { val r = roots(cards).map { it.id }.toSet(); return cards.filter { it.inside == id && it.id !in r } }
    fun family(cards: List<CardSpec>, c: CardSpec): List<CardSpec> = if (!c.isL) listOf(c) else listOf(c) + children(cards, c.id).flatMap { family(cards, it) }

    /** Solta um card: no canto livre de um L ele entra; sobre outro card os dois trocam de lugar; sem alvo ele volta para a grade. */
    fun drop(cards: List<CardSpec>, moved: String, target: String?, notch: Boolean): List<CardSpec> {
        val m = cards.firstOrNull { it.id == moved } ?: return cards
        if (target == null) return if (m.inside == null) cards else cards.map { if (it.id == moved) it.copy(inside = null) else it }
        val t = cards.firstOrNull { it.id == target } ?: return cards
        val related = m.id == t.id || m in chain(cards, t) || (!notch && t in chain(cards, m))
        if (related) return cards
        val next = if (notch) cards.filterNot { it.id == moved } + m.copy(inside = target)
        else cards.map { when (it.id) { moved -> t.copy(inside = m.inside); target -> m.copy(inside = t.inside); else -> it } }
        // Passaria do limite de níveis: fica como estava.
        return if (roots(next).count { it.inside != null } > roots(cards).count { it.inside != null }) cards else next
    }
}

/** Encaixa os cards e estica os vizinhos sobre os buracos, para a página sempre fechar um retângulo. */
object GridPacker {
    fun shapeOf(widthDp: Float, heightDp: Float): Shape = when {
        widthDp < 300 -> Shape.SLIM
        widthDp > heightDp * 1.15f -> Shape.WIDE
        else -> Shape.TALL
    }

    /** Só a grade de fora. Os cards guardados dentro de um L entram em [slots]. */
    fun pack(cards: List<CardSpec>, shape: Shape): Packed {
        val (cells, rows) = fill(CardTree.roots(cards).map { it to size(it, shape) }, 6)
        return Packed(cells, 6, rows)
    }

    private fun fill(cards: List<Pair<CardSpec, Pair<Int, Int>>>, cols: Int): Pair<List<Placed>, Int> {
        val occ = ArrayList<BooleanArray>()
        fun row(y: Int): BooleanArray { while (occ.size <= y) occ += BooleanArray(cols); return occ[y] }
        fun free(x: Int, y: Int, w: Int, h: Int) = (y until y + h).all { r -> (x until x + w).all { !row(r)[it] } }
        val placed = ArrayList<Placed>()
        for ((c, s) in cards) {
            val (w, h) = s
            var y = 0
            search@ while (true) {
                for (x in 0..cols - w) if (free(x, y, w, h)) {
                    for (r in y until y + h) for (k in x until x + w) row(r)[k] = true
                    placed += Placed(c, x, y, w, h)
                    break@search
                }
                y++
            }
        }
        val rows = placed.maxOfOrNull { it.y + it.h } ?: 0
        for (i in placed.indices) {
            var p = placed[i]
            while (p.y + p.h < rows && free(p.x, p.y + p.h, p.w, 1)) { for (k in p.x until p.x + p.w) row(p.y + p.h)[k] = true; p = p.copy(h = p.h + 1) }
            while (p.x + p.w < cols && free(p.x + p.w, p.y, 1, p.h)) { for (r in p.y until p.y + p.h) row(r)[p.x + p.w] = true; p = p.copy(w = p.w + 1) }
            while (p.x > 0 && free(p.x - 1, p.y, 1, p.h)) { for (r in p.y until p.y + p.h) row(r)[p.x - 1] = true; p = p.copy(x = p.x - 1, w = p.w + 1) }
            placed[i] = p
        }
        return placed to rows
    }

    /** Largura dos braços de um L, igual na vertical e na horizontal. */
    fun arm(c: CardSpec, w: Float, h: Float): Float { val m = min(w, h); return (m * 0.22f * floatArrayOf(0.78f, 1f, 1.3f)[c.thick.coerceIn(0, 2)]).coerceIn(58f, 190f).coerceAtMost(m * 0.4f) }

    /**
     * Posição final de cada card, com a grade de fora em células de [cw] x [rh]. Dentro de cada L os cards dele
     * dividem o canto livre por inteiro, então o encaixe fecha em qualquer tela. O L vem sempre antes dos seus.
     */
    fun slots(cards: List<CardSpec>, packed: Packed, cw: Float, rh: Float): List<Slot> {
        val out = ArrayList<Slot>()
        fun add(c: CardSpec, x: Float, y: Float, w: Float, h: Float, depth: Int, cellW: Float, cellH: Float) {
            val kids = if (c.isL && depth < CardTree.DEPTH) CardTree.children(cards, c.id) else emptyList()
            val a = if (c.isL) arm(c, w, h) else 0f
            out += Slot(c, x, y, w, h, a, kids.isNotEmpty(), depth, cellW, cellH)
            if (kids.isEmpty()) return
            val nx = if (c.notch.left) x else x + a; val ny = if (c.notch.top) y else y + a; val nw = w - a; val nh = h - a
            val cols = if (nw >= 620) 6 else if (nw >= 230) 4 else 2
            val (cells, rows) = fill(kids.map { k -> k to ((if (cols == 6) k.w.coerceIn(1, 6) else if (cols == 4 && k.w <= 2) 2 else cols) to k.h.coerceIn(1, 6)) }, cols)
            val kw = nw / cols; val kh = nh / rows
            for (p in cells) add(p.card, nx + p.x * kw, ny + p.y * kh, p.w * kw, p.h * kh, depth + 1, kw, kh)
        }
        for (p in packed.items) add(p.card, p.x * cw, p.y * rh, p.w * cw, p.h * rh, 0, cw, rh)
        return out
    }

    /** Android Auto não rola a tela: o que passa de maxRows vira outra página. */
    fun split(cards: List<CardSpec>, shape: Shape, maxRows: Int): List<List<CardSpec>> {
        val out = ArrayList<List<CardSpec>>(); var cur = emptyList<CardSpec>()
        for (r in CardTree.roots(cards)) {
            val c = CardTree.family(cards, r)
            if (cur.isNotEmpty() && pack(cur + c, shape).rows > maxRows) { out += cur; cur = emptyList() }
            cur = cur + c
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    private fun size(c: CardSpec, shape: Shape): Pair<Int, Int> {
        val w = c.w.coerceIn(1, 6); val h = c.h.coerceIn(1, 6)
        val flat = c.type == CardType.SHIFT || c.type == CardType.SENSOR && (c.viz == Viz.BAR || c.viz == Viz.NUMBER || c.viz == Viz.LEDS)
        if (c.isL) return when (shape) {
            Shape.WIDE -> w.coerceAtLeast(3) to h.coerceAtLeast(4)
            Shape.TALL -> 6 to (h + 2).coerceIn(5, 9)
            Shape.DUO -> 6 to 6
            Shape.SLIM -> 6 to 7
        }
        return when (shape) {
            Shape.WIDE -> w to h
            Shape.TALL -> when {
                flat -> (if (w <= 3) 3 else 6) to h.coerceAtMost(2)
                // Card mais alto da página vira o destaque; listas precisam da largura toda para caber o texto.
                w > 3 || h >= 6 && c.type == CardType.SENSOR -> 6 to 5
                c.type == CardType.ACCEL || c.type == CardType.TRIP -> 6 to 4
                else -> 3 to 3
            }
            Shape.DUO -> (if (w <= 3 || !flat) 3 else 6) to (if (flat) 2 else 3)
            Shape.SLIM -> 6 to (if (flat) 2 else 5)
        }
    }
}

object Defaults {
    private var n = 0
    private fun id() = "d${n++}"
    private fun s(sensor: String, viz: Viz, w: Int, h: Int, max: Double? = null) = CardSpec(id(), CardType.SENSOR, sensor, viz, w, h, max = max)
    private fun c(type: CardType, w: Int, h: Int) = CardSpec(id(), type, w = w, h = h)

    fun pages(): List<DashPage> = listOf(
        DashPage("p1", "Painel", listOf(
            s(S.RPM, Viz.GAUGE, 2, 6), s(S.V, Viz.GAUGE, 2, 4), c(CardType.MAP, 2, 4),
            s(S.THROTTLE, Viz.BAR, 2, 2), s(S.COOLANT, Viz.NUMBER, 2, 2))),
        DashPage("p2", "Performance", listOf(
            c(CardType.GMETER, 2, 4), s(S.POWER, Viz.ARC, 2, 4), c(CardType.ACCEL, 2, 6), c(CardType.SHIFT, 4, 2))),
        DashPage("p3", "Mapa", listOf(
            c(CardType.MAP, 4, 6), s(S.V, Viz.NUMBER, 2, 2), c(CardType.RACE, 2, 2), s(S.RPM, Viz.BAR, 2, 2))),
        DashPage("p4", "Consumo", listOf(
            s(S.KML, Viz.GRAPH, 4, 4), s(S.TRIP_KML, Viz.NUMBER, 2, 2), s(S.TRIP_COST, Viz.NUMBER, 2, 2),
            s(S.LPH, Viz.BAR, 2, 2), s(S.LOAD, Viz.BAR, 2, 2), s(S.TRIP_KM, Viz.NUMBER, 2, 2))),
        DashPage("p5", "Câmera", listOf(
            c(CardType.CAMERA, 4, 6), s(S.V, Viz.NUMBER, 2, 2), s(S.VOLT, Viz.NUMBER, 2, 2), s(S.COOLANT, Viz.BAR, 2, 2))),
    )

    /** Painel de moto: o conta-giros em L abraça os outros cards. */
    fun cockpit(): Preset {
        val l = CardSpec("k_rpm", sensor = S.RPM, viz = Viz.ELL, w = 6, h = 6); val v = CardSpec("k_v", sensor = S.V, viz = Viz.ELL, w = 6, h = 6)
        fun k(id: String, sensor: String, viz: Viz, w: Int, h: Int, l: String) = CardSpec(id, sensor = sensor, viz = viz, w = w, h = h, inside = l)
        return Preset("f_cockpit", "Cockpit", 0xFF2E9BFF, ThemeMode.DARK, listOf(
            DashPage("c1", "Cockpit", listOf(l, k("k_n", S.V, Viz.NUMBER, 6, 3, l.id), k("k_km", S.TRIP_KM, Viz.NUMBER, 2, 2, l.id), k("k_t", S.COOLANT, Viz.NUMBER, 2, 2, l.id), k("k_f", S.TRIP_KML, Viz.NUMBER, 2, 2, l.id))),
            DashPage("c2", "Rota", listOf(v, CardSpec("k_m", CardType.MAP, w = 6, h = 4, inside = v.id), k("k_r", S.RPM, Viz.BAR, 6, 2, v.id)))))
    }

    fun presets(): List<Preset> = listOf(
        Preset("f_street", "Rua", 0xFF00D5C0, ThemeMode.HEADLIGHT, pages()),
        Preset("f_night", "Noite", 0xFFFFD600, ThemeMode.DARK, listOf(
            DashPage("n1", "Painel", listOf(s(S.RPM, Viz.GAUGE, 2, 6), s(S.BOOST, Viz.GAUGE, 2, 4), c(CardType.GMETER, 2, 4),
                s(S.THROTTLE, Viz.BAR, 2, 2), s(S.COOLANT, Viz.NUMBER, 2, 2))),
            DashPage("n2", "Mapa", listOf(c(CardType.MAP, 6, 6))))),
        Preset("f_track", "Pista", 0xFFE10600, ThemeMode.LIGHT, listOf(
            DashPage("t1", "Volta", listOf(c(CardType.SHIFT, 6, 2), c(CardType.RACE, 2, 4), c(CardType.MAP, 2, 4), s(S.V, Viz.GAUGE, 2, 4))),
            DashPage("t2", "Motor", listOf(s(S.POWER, Viz.GAUGE, 2, 4), s(S.TORQUE, Viz.GAUGE, 2, 4), c(CardType.GMETER, 2, 4),
                s(S.COOLANT, Viz.BAR, 2, 2), s(S.IAT, Viz.BAR, 2, 2), s(S.TIMING, Viz.BAR, 2, 2))))),
        cockpit(),
    )
}
