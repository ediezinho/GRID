package app.grid.core.dash

import app.grid.core.model.*
import app.grid.core.obd.S

data class Placed(val card: CardSpec, val x: Int, val y: Int, val w: Int, val h: Int)
data class Packed(val items: List<Placed>, val cols: Int, val rows: Int)

/** DUO é a meia tela do Android Auto: duas colunas iguais, sem card de destaque. */
enum class Shape { WIDE, TALL, SLIM, DUO }

/** Encaixa os cards e estica os vizinhos sobre os buracos, para a página sempre fechar um retângulo. */
object GridPacker {
    fun shapeOf(widthDp: Float, heightDp: Float): Shape = when {
        widthDp < 300 -> Shape.SLIM
        widthDp > heightDp * 1.15f -> Shape.WIDE
        else -> Shape.TALL
    }

    fun pack(cards: List<CardSpec>, shape: Shape): Packed {
        val cols = 6
        val occ = ArrayList<BooleanArray>()
        fun row(y: Int): BooleanArray { while (occ.size <= y) occ += BooleanArray(cols); return occ[y] }
        fun free(x: Int, y: Int, w: Int, h: Int) = (y until y + h).all { r -> (x until x + w).all { !row(r)[it] } }
        val placed = ArrayList<Placed>()
        for (c in cards) {
            val (w, h) = size(c, shape)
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
        return Packed(placed, cols, rows)
    }

    /** Android Auto não rola a tela: o que passa de maxRows vira outra página. */
    fun split(cards: List<CardSpec>, shape: Shape, maxRows: Int): List<List<CardSpec>> {
        val out = ArrayList<List<CardSpec>>(); var cur = emptyList<CardSpec>()
        for (c in cards) {
            if (cur.isNotEmpty() && pack(cur + c, shape).rows > maxRows) { out += cur; cur = emptyList() }
            cur = cur + c
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    private fun size(c: CardSpec, shape: Shape): Pair<Int, Int> {
        val w = c.w.coerceIn(1, 6); val h = c.h.coerceIn(1, 6)
        val flat = c.type == CardType.SHIFT || c.type == CardType.SENSOR && (c.viz == Viz.BAR || c.viz == Viz.NUMBER || c.viz == Viz.LEDS)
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
    )
}
