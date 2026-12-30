package app.grid.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.grid.core.dash.CardTree
import app.grid.core.model.*
import app.grid.core.obd.ObdState
import app.grid.core.obd.S
import app.grid.core.obd.SensorDef
import app.grid.core.obd.Sensors
import app.grid.core.obd.Source
import app.grid.data.newId

/** Tamanho inicial que combina com cada formato. */
private fun sizeFor(t: CardType, v: Viz): Pair<Int, Int> = when {
    t == CardType.SENSOR && v in setOf(Viz.BAR, Viz.NUMBER) -> 2 to 2
    t == CardType.SENSOR && v == Viz.LEDS -> 4 to 2
    t == CardType.SENSOR && v == Viz.ELL -> 6 to 6
    t == CardType.SENSOR && v == Viz.GRAPH -> 3 to 3
    t == CardType.SHIFT -> 4 to 2
    t == CardType.TRIP || t == CardType.RACE -> 2 to 3
    else -> 2 to 4
}

@Composable
fun CardEditor(pageId: String, card: CardSpec, onClose: () -> Unit) {
    val g = LocalGraph.current; val s by g.store.state.collectAsState()
    var picking by remember { mutableStateOf(false) }; var moving by remember { mutableStateOf(false) }
    fun set(f: (CardSpec) -> CardSpec) = g.store.updateCard(pageId, card.id, f)
    if (picking) { SensorPicker({ picking = false }) { d -> set { it.copy(sensor = d.id, min = null, max = null, warn = null) }; picking = false }; return }
    Sheet(card.title(), onClose) {
        if (card.type == CardType.SENSOR) {
            val def = card.sensor?.let { Sensors[it] }
            Action("Trocar sensor", { picking = true }, Modifier.fillMaxWidth(), Ico.REFRESH, primary = false)
            Heading("Visual")
            Choice(Viz.entries, card.viz, { it.label }, { v -> val (w, h) = sizeFor(CardType.SENSOR, v); set { it.copy(viz = v, w = if (it.viz == v) it.w else w, h = if (it.viz == v) it.h else h) } })
            if (card.isL) {
                Heading("Espaço livre do L")
                Choice(Notch.entries, card.notch, { it.label }, { v -> set { it.copy(notch = v) } })
                Dim("No modo de edição, arraste outros cards para dentro desse espaço. Eles se ajustam sozinhos.")
                Heading("Espessura")
                Choice(listOf(0, 1, 2), card.thick, { listOf("Fina", "Média", "Grossa")[it] }, { v -> set { it.copy(thick = v) } })
            }
            if (def != null) {
                Heading("Escala")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumBox("Mínimo", card.min ?: def.min, def.decimals, Modifier.weight(1f)) { v -> if (v < (card.max ?: def.max)) set { it.copy(min = v) } }
                    NumBox("Máximo", card.max ?: def.max, def.decimals, Modifier.weight(1f)) { v -> if (v > (card.min ?: def.min)) set { it.copy(max = v) } }
                    NumBox("Alerta em", card.warn ?: def.warnFrom, def.decimals, Modifier.weight(1f)) { v -> set { it.copy(warn = v) } }
                }
                if (def.id == S.RPM) Dim("Sem valor aqui, o corte vem do seu carro: ${s.profile.car.redline} rpm")
            }
        }
        if (card.type == CardType.MAP) {
            Heading("Aproximação")
            var z by remember(card.id) { mutableFloatStateOf(card.zoom) }
            Slider(z, { z = it }, valueRange = 13f..18f, onValueChangeFinished = { set { it.copy(zoom = z) } })
            Toggle("Girar com o carro", "Desligado, o norte fica sempre para cima", card.headingUp) { v -> set { it.copy(headingUp = v) } }
        }
        if (card.type == CardType.SHIFT) {
            Heading("Quando avisar")
            Choice(ShiftMode.entries, card.shift, { it.label }, { v -> set { it.copy(shift = v) } })
            Dim(card.shift.about)
            if (card.shift != ShiftMode.ECO) {
                NumBox("Trocar em (rpm), com o pé no fundo", card.warn ?: (s.profile.car.redline - 250).toDouble(), 0) { v -> if (v in 1500.0..14000.0) set { it.copy(warn = v) } }
                Dim("O corte do seu carro está em ${s.profile.car.redline} rpm. Muda em Piloto e amigos.")
            }
        }
        if (card.type == CardType.CAMERA) {
            Heading("Câmera")
            val cams = remember { g.camera.list() }
            if (cams.isEmpty()) Dim("Este aparelho não oferece câmera para apps. Em várias multimídias a ré é ligada direto na tela e nenhum app a enxerga.")
            else Choice(cams, cams.firstOrNull { it.id == card.camera } ?: cams.first(), { it.name }, { v -> set { it.copy(camera = v.id) } })
        }
        Heading("Tamanho")
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Stepper("Largura", card.w, 1..6) { v -> set { it.copy(w = v) } }
        }
        Stepper("Altura", card.h, 1..6) { v -> set { it.copy(h = v) } }
        Heading(if (card.type == CardType.SHIFT) "Cor do ícone" else "Cor deste card")
        ColorPicker(card.color ?: s.accent) { v -> set { it.copy(color = if (v == s.accent) null else v) } }
        if (card.color != null) Action("Usar a cor do app", { set { it.copy(color = null) } }, primary = false)
        val page = s.pages.firstOrNull { it.id == pageId }?.cards.orEmpty()
        val holder = page.firstOrNull { it.id == card.inside && it.isL }
        if (holder != null) Action("Tirar de dentro do L", { g.store.dropCard(pageId, card.id, null, false); onClose() }, icon = Ico.MOVE, primary = false)
        else page.filter { it.isL && CardTree.drop(page, card.id, it.id, true) !== page }.forEach { l -> Action("Colocar dentro do L de ${l.title()}", { g.store.dropCard(pageId, card.id, l.id, true); onClose() }, icon = Ico.MOVE, primary = false) }
        if (moving) { Heading("Mover para"); Choice(s.pages.filter { it.id != pageId }, null, { it?.name ?: "" }, { p -> p?.let { g.store.moveCard(pageId, it.id, card.id) }; onClose() }) }
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.pages.size > 1 && !moving) Action("Mover", { moving = true }, primary = false)
            Action("Duplicar", { g.store.addCard(pageId, card.copy(id = newId())); onClose() }, primary = false)
            Action("Remover", { g.store.removeCard(pageId, card.id); onClose() }, danger = true)
        }
    }
}

@Composable
fun NumBox(label: String, value: Double?, decimals: Int, modifier: Modifier = Modifier, onSet: (Double) -> Unit) {
    var t by remember { mutableStateOf(value?.let { num(it, decimals) } ?: "") }
    Field(label, t, { t = it; parseNum(it)?.let(onSet) }, modifier, number = true, error = t.isNotBlank() && parseNum(t) == null)
}

@Composable
fun SensorPicker(onClose: () -> Unit, onPick: (SensorDef) -> Unit) {
    val g = LocalGraph.current; val c = LocalColors.current
    val obd by g.drive.obd.collectAsState()
    val sup = (obd as? ObdState.Online)?.supported
    var q by remember { mutableStateOf("") }; var all by remember { mutableStateOf(false) }
    val list = remember(q, sup, all) {
        (Sensors.customDefs + Sensors.all).filter { d -> (all || sup == null || d.pid == null || d.pid in sup) && (q.isBlank() || d.name.contains(q.trim(), true) || d.unit.contains(q.trim(), true)) }
    }
    Sheet("Escolha o sensor", onClose) {
        Field("Buscar", q, { q = it })
        if (sup != null) Toggle("Mostrar todos", "Desligado, mostra só o que a ECU do seu carro oferece", all) { all = it }
        for ((title, src) in listOf("Calculados pelo PITDASH" to setOf(Source.DERIVED), "Direto da ECU" to setOf(Source.ECU, Source.ADAPTER), "Do aparelho" to setOf(Source.GPS, Source.DEVICE))) {
            val l = list.filter { it.source in src }
            if (l.isEmpty()) continue
            Heading(title)
            Column { l.forEach { d ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(d) }.heightIn(min = 48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(d.ico(), 20.dp, c.accentText); Text(d.name, Modifier.weight(1f).padding(horizontal = 12.dp)); Dim(d.unit)
                }
            } }
        }
    }
}

@Composable
fun AddCard(onClose: () -> Unit, onAdd: (CardSpec) -> Unit) {
    var sensor by remember { mutableStateOf(false) }
    if (sensor) {
        SensorPicker(onClose) { d -> val v = if (d.source == Source.DERIVED && d.id.startsWith("trip")) Viz.NUMBER else Viz.GAUGE; val (w, h) = sizeFor(CardType.SENSOR, v); onAdd(CardSpec(newId(), sensor = d.id, viz = v, w = w, h = h)) }
        return
    }
    val c = LocalColors.current
    Sheet("Adicionar card", onClose) {
        for ((id, t) in listOf(S.RPM to "Conta-giros em L", S.V to "Velocímetro em L")) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.raised).clickable { onAdd(CardSpec(newId(), sensor = id, viz = Viz.ELL, w = 6, h = 6)) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ico.ELL, 24.dp, c.accentText); Column(Modifier.padding(start = 14.dp)) { Text(t, fontWeight = FontWeight.SemiBold); Dim("Abraça outros cards: você encaixa o que quiser dentro dele") }
        }
        val sub = mapOf(CardType.SENSOR to "Qualquer dado da ECU, do GPS ou calculado", CardType.GMETER to "Aceleração, frenagem e curva", CardType.MAP to "Ruas ao redor e o caminho feito", CardType.CAMERA to "Ré, frontal ou do aparelho, com gravação",
            CardType.TRIP to "Distância, consumo, custo e tempo", CardType.ACCEL to "0 a 100, retomadas, 201 m e 402 m", CardType.RACE to "Cronômetro e fantasma do melhor tempo", CardType.SHIFT to "Luzes do verde ao vermelho e aviso de avançar ou reduzir")
        CardType.entries.forEach { t ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.raised).clickable { if (t == CardType.SENSOR) sensor = true else { val (w, h) = sizeFor(t, Viz.GAUGE); onAdd(CardSpec(newId(), t, w = w, h = h)) } }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(CardSpec("", t).ico(), 24.dp, c.accentText); Column(Modifier.padding(start = 14.dp)) { Text(t.label, fontWeight = FontWeight.SemiBold); Dim(sub[t]!!) }
            }
        }
    }
}

@Composable
fun PageEditor(onGo: (String) -> Unit, onClose: () -> Unit) {
    val g = LocalGraph.current; val s by g.store.state.collectAsState(); val c = LocalColors.current
    var naming by remember { mutableStateOf<DashPage?>(null) }
    naming?.let { p -> Prompt("Nome da página", "Nome", p.name, "Salvar", { naming = null }) { n -> g.store.editPage(p.id) { it.copy(name = n) } }; return }
    Sheet("Páginas", onClose) {
        s.pages.forEachIndexed { i, p ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.raised).clickable { onGo(p.id); onClose() }.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) { Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Dim(if (p.cards.size == 1) "1 card" else "${p.cards.size} cards") }
                Tap(Ico.WRENCH, "Renomear ${p.name}", { naming = p }, size = 18.dp)
                if (i > 0) Tap(Ico.BACK, "Mover ${p.name} para antes", { g.store.update { st -> st.copy(pages = st.pages.toMutableList().apply { add(i - 1, removeAt(i)) }) } }, size = 20.dp)
                if (s.pages.size > 1) Tap(Ico.TRASH, "Apagar ${p.name}", { g.store.update { st -> st.copy(pages = st.pages.filterNot { it.id == p.id }) } }, size = 18.dp, tint = c.warn)
            }
        }
        Action("Nova página", { val id = newId(); g.store.update { st -> st.copy(pages = st.pages + DashPage(id, "Página ${st.pages.size + 1}", emptyList())) }; onGo(id); onClose() }, icon = Ico.PLUS)
    }
}
