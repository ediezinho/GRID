package app.grid

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.grid.account.*
import app.grid.core.model.*
import app.grid.core.telemetry.AccelResult
import app.grid.map.TileStore
import app.grid.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.net.URL
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PHONE = "w411dp-h891dp-port-xhdpi"

/** Apresentação, entrada, conta e card por link. O servidor aqui é de mentira, menos no último teste. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = PHONE)
class AccountTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    /** Um servidor de uma conta só, com o código 123456. */
    private class Fake : Wire("") {
        val tags = HashMap<String, String>(); var borrowed = ""; var id = "u1"; var opts = """{"google":"app","email":true,"phone":true}"""; var off = false; var username: String? = null; var public = false; var listed = false; var profile = "{}"; var photo: ByteArray? = null; var card: ByteArray? = null; var scene: ByteArray? = null; var at = 1000L; var cardAt = 1000L; var out = false; var isNew = true; val log = ArrayList<String>()
        private fun me() = """{"id":"$id","username":${if (username == null) "null" else "\"$username\""},"public":$public,"listed":$listed,"photo":${photo?.let { at }},"card":${card?.let { cardAt }},"scene":${scene?.let { at }},"updatedAt":1,"profile":$profile}"""
        override fun send(method: String, path: String, token: String?, body: ByteArray?, type: String): Pair<Int, ByteArray> {
            if (off) throw IOException("sem rede"); synchronized(log) { log += "$method $path" }; val b = body?.decodeToString().orEmpty()
            fun ok(s: String) = 200 to s.encodeToByteArray()
            fun tags() = ok("""{"owners":[${tags.entries.joinToString(",") { (c, u) -> """{"car":"$c","person":{"id":"r1","username":"$u","name":"Rafa Lima","open":true}}""" }}],"borrowed":[$borrowed]}""")
            fun no(c: Int, m: String) = c to """{"error":"$m"}""".encodeToByteArray()
            if (path.startsWith("/v1/me") && (token != "t" || out)) return no(401, "Entre de novo")
            if (path.startsWith("/v1/me/tags")) { val car = path.substringAfterLast('/')
                return when { method == "PUT" -> { val u = org.json.JSONObject(b).getString("username"); if (u != "rafa") no(404, "Esta pessoa não existe ou está com o card fechado") else if ("\"$car\"" !in profile) no(404, "carro") else { tags[car] = u; tags() } }
                    method == "DELETE" -> { if (path.count { it == '/' } == 5) borrowed = "" else tags.remove(car); tags() }; else -> tags() } }
            return when ("$method $path") {
                "GET /v1/auth/options" -> ok(opts); "POST /v1/auth/code" -> ok("""{"id":"c1"}""")
                "POST /v1/auth/verify" -> if ("\"123456\"" in b) ok("""{"token":"t","isNew":$isNew,"user":${me()}}""") else no(400, "Código errado. Confira e tente de novo")
                "GET /v1/names/ana.souza" -> ok("""{"username":"ana.souza","free":true}"""); "GET /v1/names/rafa" -> ok("""{"username":"rafa","free":false}""")
                "GET /v1/me" -> ok(me()); "DELETE /v1/me" -> { out = true; ok("{}") }; "POST /v1/auth/logout" -> ok("{}")
                "PUT /v1/me" -> { val j = org.json.JSONObject(b); if (j.has("username")) username = j.getString("username"); if (j.has("public")) public = j.getBoolean("public"); if (j.has("listed")) { listed = j.getBoolean("listed"); public = public || listed }; if (j.has("profile")) profile = j.getJSONObject("profile").toString(); ok(me()) }
                "GET /v1/me/photo" -> 200 to photo!!; "PUT /v1/me/photo" -> { photo = body; ok("""{"at":${++at}}""") }; "DELETE /v1/me/photo" -> { photo = null; card = null; ok("{}") }
                "GET /v1/me/scene" -> 200 to scene!!; "PUT /v1/me/scene" -> { scene = body; ok("""{"at":${++at}}""") }; "DELETE /v1/me/scene" -> { scene = null; card = null; ok("{}") }
                "PUT /v1/me/card" -> { card = body; ok("""{"at":${++cardAt * 1000}}""") }
                "GET /v1/search?q=raf" -> ok("""{"people":[{"profile":{"id":"r1","username":"rafa","name":"Rafa Lima","level":5,"accent":4281244671,"car":{"brand":"Volkswagen","model":"Gol GTI","year":1994,"powerCv":141},"cars":[{"id":"x","info":{"brand":"Volkswagen","model":"Gol GTI","year":1994,"powerCv":141},"use":"OWN","topSpeed":191,"best":{"0-100":{"key":"0-100","seconds":8.9,"at":1}},"km":320}],"topSpeed":191,"best":{},"totalKm":900},"photo":null,"updatedAt":1},{"profile":{"id":"r2","username":"rafael.gti","name":"Rafael Gonçalves de Albuquerque","level":12,"accent":4294956544,"car":{"brand":"Volkswagen","model":"Gol GTI","year":1994,"powerCv":141},"cars":[{"id":"x","info":{"brand":"Volkswagen","model":"Gol GTI","year":1994,"powerCv":141},"use":"OWN","topSpeed":191,"best":{"0-100":{"key":"0-100","seconds":8.9,"at":1}},"km":320}],"topSpeed":191,"best":{},"totalKm":900},"photo":null,"updatedAt":1},{"profile":{"id":"r3","username":"rafinha","name":"Rafinha","level":2,"accent":4294967295,"car":{"brand":"Volkswagen","model":"Gol GTI","year":1994,"powerCv":141},"cars":[{"id":"x","info":{"brand":"Volkswagen","model":"Gol GTI","year":1994,"powerCv":141},"use":"OWN","topSpeed":191,"best":{"0-100":{"key":"0-100","seconds":8.9,"at":1}},"km":320}],"topSpeed":191,"best":{},"totalKm":900},"photo":null,"updatedAt":1}]}"""); "GET /v1/search?q=zzz" -> ok("""{"people":[]}""")
                "GET /v1/p/rafa" -> ok("""{"profile":{"id":"r1","username":"rafa","name":"Rafa Lima","car":{"brand":"Volkswagen","model":"Gol GTI","year":1994,"powerCv":141},"cars":[{"id":"x","info":{"brand":"Volkswagen","model":"Gol GTI","year":1994,"powerCv":141},"use":"OWN","topSpeed":191,"best":{"0-100":{"key":"0-100","seconds":8.9,"at":1}},"km":320},{"id":"y","info":{"brand":"Fiat","model":"Uno","year":1990,"powerCv":60},"use":"OWN"}],"topSpeed":191,"best":{},"totalKm":900,"level":4},"photo":null,"updatedAt":1}""")
                else -> no(404, "Este card não existe ou está fechado")
            }
        }
        fun calls(s: String) = synchronized(log) { log.count { it == s } }
    }
    private val fake = Fake()
    private fun graph(w: Wire = fake) = Graph(ApplicationProvider.getApplicationContext(), object : TileStore(File("/nao-existe")) { override fun load(z: Int, x: Int, y: Int) = ByteArray(0) }, w)
    private val picture = Bitmap.createBitmap(700, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF7090C0.toInt()) }

    private fun snap(name: String) {
        repeat(8) { rule.mainClock.advanceTimeBy(200); Thread.sleep(40) }
        val view = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView ?: rule.activity.window.decorView; val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888); rule.runOnUiThread { view.draw(android.graphics.Canvas(b)) }
        System.getProperty("grid.shots")?.let { d -> File(d).mkdirs(); File(d, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    private fun show(g: Graph, dark: Boolean = true, accent: Long = 0xFF00D5C0, c: @Composable () -> Unit) { rule.mainClock.autoAdvance = false; rule.setContent { GridTheme(g, accent, dark) { c() } }; repeat(4) { rule.mainClock.advanceTimeBy(200); Thread.sleep(30) } }
    private fun see(t: String, exact: Boolean = false): SemanticsMatcher { val m = hasText(t, substring = !exact); repeat(80) { if (rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()) return m; rule.mainClock.advanceTimeBy(150); Thread.sleep(15) }; rule.onAllNodes(m)[0].assertExists("faltou: $t"); return m }
    /** Na troca de tela as duas existem por um instante: vale a de cima, que é a última. */
    private fun tap(t: String) {
        val m = see(t, true) and hasClickAction(); fun frames() = repeat(5) { rule.mainClock.advanceTimeBy(120); Thread.sleep(12) }
        fun last() = rule.onAllNodes(m).let { all -> all[all.fetchSemanticsNodes().size - 1] }
        frames(); runCatching { last().performScrollTo() }; frames(); last().performClick(); frames()
    }
    private fun hold(t: String) { val n = rule.onNode(see(t)); runCatching { n.performScrollTo() }; repeat(4) { rule.mainClock.advanceTimeBy(120) }; n.performTouchInput { down(center) }; rule.mainClock.advanceTimeBy(700); snap("96_sair"); rule.mainClock.advanceTimeBy(1000); /* Se a janela fechou, o toque morreu com ela. */ runCatching { rule.onAllNodes(androidx.compose.ui.test.isRoot())[0].performTouchInput { up() } }; repeat(5) { rule.mainClock.advanceTimeBy(120); Thread.sleep(12) } }
    private fun type(label: String, v: String) { see(label); rule.onAllNodes(hasText(label, substring = true) and hasSetTextAction())[0].performTextReplacement(v); repeat(4) { rule.mainClock.advanceTimeBy(150); Thread.sleep(15) } }

    /** O caminho inteiro da primeira vez, com o dedo: apresentação, conta, nome, carro, cor e painel. */
    @Test fun primeiraVezCriandoConta() {
        val g = graph(); show(g) { Root(g) }
        see("O painel do seu carro"); snap("70_intro"); tap("Entrar gratuitamente"); see("Continuar com o Google"); snap("71_criar_conta")
        type("E-mail", "ana@x.com"); tap("Inscreva-se"); see("Digite o código"); snap("72_codigo")
        type("Código", "111111"); see("Código errado"); type("Código", "123456")
        see("Escolha seu nome"); type("Nome de usuário", "rafa"); see("já é de outra pessoa"); type("Nome de usuário", "ana.souza"); see("Disponível"); snap("73_usuario"); tap("Continuar")
        see("Quem está no volante"); type("Seu nome", "Ana Souza"); snap("74_quem"); tap("Continuar")
        see("Qual é o seu carro"); snap("75_carro"); type("Marca", "Fiat"); type("Modelo", "Uno"); type("Ano", "1994"); type("Potência", "61"); tap("Continuar")
        see("Deixe com a sua cara"); snap("76_cor"); tap("Continuar"); see("Tudo pronto"); snap("77_pronto"); tap("Ir para o painel")
        repeat(60) { if (!fake.profile.contains("Uno")) { rule.mainClock.advanceTimeBy(100); Thread.sleep(25) } }
        val s = g.store.state.value; assertTrue(s.onboarded); assertEquals("Fiat Uno 1994", s.profile.car.title); assertEquals("ana.souza", s.profile.username); assertEquals("Ana Souza", s.profile.name); assertTrue("Uno" in fake.profile && "Ana Souza" in fake.profile, fake.profile)
    }

    @Test fun primeiraVezSemConta() {
        fake.off = true; val g = graph(); show(g) { Root(g) }
        tap("Fazer login"); see("Sem internet agora"); tap("Continuar sem conta"); see("Quem está no volante"); tap("Continuar"); see("Qual é o seu carro"); tap("Preencher depois"); see("Deixe com a sua cara"); tap("Continuar"); see("Tudo pronto"); tap("Ir para o painel"); assertTrue(g.store.state.value.onboarded); assertNull(g.account.session.value)
    }

    @Test fun servidorSemLoginNaoOfereceConta() { fake.opts = """{"google":null,"email":false,"phone":false}"""; val g = graph(); show(g) { Root(g) }; see("Começar"); assertTrue(rule.onAllNodes(hasText("Fazer login")).fetchSemanticsNodes().isEmpty()); tap("Começar"); see("Quem está no volante") }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi") fun apresentacaoNaMultimidia() { val g = graph(); show(g, accent = 0xFFE10600) { Welcome(setup = true, onDone = {}) }; see("O painel do seu carro"); snap("78_intro_mm") }
    @Test fun entrarNoClaro() { val g = graph(); show(g, false, 0xFFE10600) { Welcome(Step.AUTH, false, {}) }; see("Continuar com o Google"); tap("Usar telefone"); see("Celular com DDD"); snap("79_telefone_claro") }

    private val texts = listOf("O painel do seu carro", "Veja as falhas e os sensores", "Cada trajeto gravado", "Corra contra o seu melhor", "Seus carros e suas marcas")
    /** As cinco cenas, paradas no fim da animação de cada uma. */
    @Test fun cenasDaApresentacao() { val g = graph(); show(g) { Root(g) }; texts.forEachIndexed { i, t -> see(t); repeat(22) { rule.mainClock.advanceTimeBy(150); Thread.sleep(8) }; snap("90_cena_${i + 1}") } }
    private fun small(name: String) { val g = graph(); show(g) { Root(g) }; see(texts[0]); see("Continuar sem conta"); repeat(8) { rule.mainClock.advanceTimeBy(150) }; snap(name)
        val logo = rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("PITDASH"))[0].fetchSemanticsNode().boundsInRoot; assertTrue(logo.top >= 0 && logo.height > 10, "$logo"); tap("Continuar sem conta"); see("Quem está no volante") }
    @Test @Config(qualifiers = "w360dp-h640dp-port-xhdpi") fun apresentacaoEmCelularPequeno() = small("91_pequeno")
    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi") fun apresentacaoEmTablet() = small("92_tablet")
    @Test @Config(qualifiers = "w411dp-h420dp-port-xhdpi") fun apresentacaoEmJanelaDividida() = small("93_dividida")
    @Test @Config(qualifiers = "w800dp-h400dp-land-mdpi") fun apresentacaoEmMultimidiaBaixa() = small("94_mm_baixa")

    /** Instalação nova começa no vermelho do ícone. Quem já usava fica com a cor que tinha. */
    @Test fun corDeFabrica() { val g = graph(); assertEquals(0xFFE10600, g.store.state.value.accent); g.store.update { it.copy(accent = 0xFF2E9BFF) }; g.store.flush(); assertEquals(0xFF2E9BFF, graph().store.state.value.accent) }

    @Test fun sairVoltaParaAEntrada() {
        val g = graph(); runBlocking { g.account.login(); g.account.setUsername("ana.souza") }; g.store.update { it.copy(onboarded = true, accent = 0xFF2E9BFF, profile = it.profile.copy(name = "Ana Souza")) }; val car = g.store.state.value.car.id
        show(g) { val s by g.store.state.collectAsState(); if (s.gate) Root(g) else SettingsScreen({}) }
        see("@ana.souza"); assertTrue(rule.onAllNodes(hasText("apresentação", substring = true)).fetchSemanticsNodes().isEmpty()); snap("95_ajustes_conta"); see("volta para a tela de entrada"); hold("Segure para sair da conta")
        see("O painel do seu carro"); assertNull(g.account.session.value); repeat(40) { if (fake.calls("POST /v1/auth/logout") == 0) Thread.sleep(25) }; assertEquals(1, fake.calls("POST /v1/auth/logout"))
        // Fechar e abrir o app continua na entrada.
        g.store.flush(); assertTrue(graph().store.state.value.gate)
        fake.isNew = false; tap("Fazer login"); see("Continuar com o Google"); snap("97_login"); type("E-mail", "ana@x.com"); tap("Entrar"); see("Digite o código"); type("Código", "123456")
        repeat(60) { if (g.store.state.value.gate) { rule.mainClock.advanceTimeBy(100); Thread.sleep(20) } }
        val s = g.store.state.value; assertTrue(!s.gate, "entrou direto, sem configurar de novo"); assertEquals(car, s.car.id); assertEquals(0xFF2E9BFF, s.accent); assertEquals("Ana Souza", s.profile.name)
    }

    @Test fun seguirSemContaDepoisDeSair() {
        val g = graph(); runBlocking { g.account.login(); g.account.setUsername("ana.souza") }; g.store.update { it.copy(onboarded = true, profile = it.profile.copy(name = "Ana")) }; g.account.leave(); show(g) { Root(g) }
        tap("Continuar sem conta"); repeat(4) { rule.mainClock.advanceTimeBy(100) }; assertTrue(!g.store.state.value.gate && g.store.state.value.profile.name == "Ana")
    }

    /** Duas pessoas no mesmo aparelho: o que é de uma não vai para a conta da outra, e volta quando ela entra. */
    @Test fun outraPessoaNoMesmoAparelho() = runBlocking {
        val g = graph(); g.account.login(); g.account.setUsername("ana.souza"); g.store.update { s -> Garage.edit(s, s.car.id) { it.copy(info = CarProfile("Fiat", "Uno", 1994, 61), best = mapOf("0-100" to AccelResult("0-100", 9.9, 1))) }.let { it.copy(profile = it.profile.copy(name = "Ana")) } }
        g.account.setPhoto(picture); g.account.sync(); val ana = g.store.state.value.profile.cars; val hers = fake.profile; val face = fake.photo; g.account.leave()
        fake.id = "u2"; fake.profile = "{}"; fake.photo = null; fake.username = null; fake.isNew = true; g.account.login()
        val s = g.store.state.value; assertEquals("", s.profile.name); assertTrue(s.profile.best.isEmpty() && s.profile.cars.size == 1 && s.car.best.isEmpty() && "Uno" !in fake.profile, fake.profile); assertNull(g.account.photo.value); assertNull(fake.photo, "a foto da outra pessoa não sobe"); g.account.leave()
        fake.id = "u1"; fake.profile = hers; fake.photo = face; fake.username = "ana.souza"; fake.isNew = false; g.account.login(); assertEquals(ana, g.store.state.value.profile.cars); assertEquals("Ana", g.store.state.value.profile.name); assertTrue(g.account.photo.value != null)
    }

    @Test fun procurarPilotos() {
        val g = graph(); runBlocking { g.account.login(); g.account.setUsername("ana.souza") }; g.store.update { it.copy(profile = it.profile.copy(name = "Ana Souza")) }; show(g, accent = 0xFFE10600) { SearchScreen({}, {}) }
        see("Você não aparece na busca"); snap("83_busca_vazia"); tap("Aparecer na busca"); see("Você aparece na busca"); assertTrue(fake.listed && fake.public)
        type("nome de usuário", "@RAF"); see("Rafael Gonçalves"); snap("84_busca"); assertTrue(g.store.state.value.friends.isEmpty())
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Adicionar Rafinha aos amigos")).performClick(); assertEquals("rafinha", g.store.state.value.friends.single().profile.username)
        rule.onNode(hasText("Rafa Lima") and hasClickAction()).performClick(); see("Você e Rafa Lima"); snap("85_card_aberto"); assertEquals(1, g.store.state.value.friends.size, "abrir não adiciona"); tap("Adicionar aos amigos"); see("Está nos seus amigos"); assertEquals(2, g.store.state.value.friends.size)
    }
    @Test fun procurarNinguemESemConta() {
        val g = graph(); var join = false; show(g) { SearchScreen({}, { join = true }) }; see("Entre para procurar"); tap("Entrar ou criar conta"); assertTrue(join); runBlocking { g.account.login() }; see("Você não aparece na busca")
        type("nome de usuário", "zzz"); see("Ninguém encontrado"); snap("86_busca_ninguem"); fake.off = true; type("zzz", "raf"); see("Sem internet agora"); fake.off = false; tap("Tentar de novo"); see("Rafa Lima")
    }

    @Test fun enviarCardSemConta() { val g = graph(); runBlocking { g.account.loadOptions() }; var join = false; show(g) { ShareCardSheet({ join = true }) {} }; see("Criar conta para enviar"); listOf("Imagem", "Arquivo").forEach { assertTrue(rule.onAllNodes(hasText(it)).fetchSemanticsNodes().isEmpty(), it) }; snap("98_enviar_sem_conta"); tap("Criar conta para enviar o link"); assertTrue(join) }

    private suspend fun Accounts.login() = enter(askCode(false, "ana@x.com"), "123456")

    @Test fun contaGuardaCarrosFotoECard() = runBlocking {
        val g = graph(); g.store.update { it.copy(profile = it.profile.copy(name = "Ana")) }; g.account.setPhoto(picture)
        g.account.login(); assertTrue(fake.photo != null, "a foto tirada antes da conta sobe"); g.account.setUsername("ana.souza"); assertEquals("ana.souza", g.store.state.value.profile.username)
        val a = g.account.link(); assertTrue(Regex("https://pitdash.app/p/ana.souza\\?c=[0-9a-z]+").matches(a), a); assertTrue(fake.public && fake.card!!.size in 10_000..290_000)
        assertEquals(a, g.account.link()); assertEquals(1, fake.calls("PUT /v1/me/card"), "card igual não sobe de novo")
        g.store.update { s -> Garage.edit(s, s.car.id) { it.copy(best = mapOf("0-100" to AccelResult("0-100", 9.9, 1))) } }; assertTrue(a != g.account.link(), "card novo, link novo"); assertTrue("9.9" in fake.profile)

        // Outro aparelho da mesma pessoa, com o perfil de fábrica.
        File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, "state.json").delete(); File(ApplicationProvider.getApplicationContext<android.content.Context>().noBackupFilesDir, "account.json").delete(); File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, "photo.jpg").delete()
        fake.isNew = false; val h = graph(); h.account.login(); val s = h.store.state.value; assertEquals("Ana", s.profile.name); assertEquals(1, s.profile.cars.size); assertEquals(9.9, s.car.best["0-100"]!!.seconds); assertTrue(h.account.photo.value != null, "a foto desce")
        // Mudou num, chega no outro, e o aparelho parado não devolve o nome antigo.
        h.store.update { it.copy(profile = it.profile.copy(name = "Ana Souza")) }; h.account.sync(); g.account.sync(); assertEquals("Ana Souza", g.store.state.value.profile.name); h.account.sync(); assertEquals("Ana Souza", h.store.state.value.profile.name)
        h.account.clearPhoto(); assertNull(fake.photo); g.account.sync(); assertNull(g.account.photo.value, "tirar num aparelho tira no outro")
    }

    @Test fun contaEncerradaEmOutroLugarNaoPerdeNada() = runBlocking {
        val g = graph(); g.account.login(); g.store.update { it.copy(profile = it.profile.copy(name = "Ana")) }
        fake.off = true; assertEquals("Sem internet agora. Tente de novo", assertFailsWith<AccountError> { g.account.sync() }.message); assertTrue(g.account.session.value != null, "sem internet continua na conta")
        fake.off = false; fake.out = true; assertFailsWith<AccountError> { g.account.sync() }; assertNull(g.account.session.value); assertEquals("Ana", g.store.state.value.profile.name)
        fake.out = false; g.account.login(); g.account.erase(); assertNull(g.account.session.value); assertEquals("", g.store.state.value.profile.username)
    }

    @Test fun amigoPeloLink() {
        for ((u, n) in listOf("https://pitdash.app/p/rafa?c=1x" to "rafa", "pitdash://p/Rafa.Lima" to "rafa.lima", "https://mal.com/p/rafa" to null, "https://pitdash.app/p/a/b" to null, "https://pitdash.app/p/%27or" to null, "http://pitdash.app/p/rafa" to null, "content://x/p/rafa" to null)) assertEquals(n, Accounts.usernameIn(Uri.parse(u)), u)
        val g = graph(); show(g) { FriendLinkSheet("rafa") {} }; see("Gol GTI"); snap("80_amigo_link"); assertTrue(g.store.state.value.friends.isEmpty(), "abrir o link não adiciona sozinho"); tap("Adicionar aos amigos")
        val f = g.store.state.value.friends.single(); assertEquals("Rafa Lima", f.profile.name); assertEquals(2, f.profile.garage.size); runBlocking { assertNull(g.account.face("https://mal.com/v1/p/x/photo.jpg")) }
    }

    @Test fun enviarCardComConta() { val g = graph(); runBlocking { g.account.login(); g.account.setUsername("ana.souza") }; g.store.update { it.copy(profile = it.profile.copy(name = "Ana Souza")) }; show(g) { ShareCardSheet({}) {} }; see("Enviar link"); snap("81_enviar_link") }
    @Test fun perfilComConta() { val g = graph(); runBlocking { g.account.login(); g.account.setUsername("ana.souza") }; show(g, false) { ProfileSheet {} }; see("Meu card abre por link"); snap("82_perfil_conta") }

    /** O X pede confirmação antes de tirar a foto; apagar a conta só vale segurando. */
    @Test fun tirarFotoEApagarConta() {
        val g = graph(); runBlocking { g.account.login(); g.account.setUsername("ana.souza"); g.account.setPhoto(picture) }; assertTrue(fake.photo != null); show(g) { ProfileSheet {} }
        fun x() { val m = androidx.compose.ui.test.hasContentDescription("Remover foto"); rule.onNode(m).performClick(); repeat(4) { rule.runOnIdle { }; rule.mainClock.advanceTimeBy(150) } }
        x(); see("Remover a foto?"); snap("82b_tirar_foto"); tap("Cancelar"); assertTrue(fake.photo != null); x(); tap("Remover"); repeat(60) { if (fake.photo != null) { rule.runOnIdle { }; rule.mainClock.advanceTimeBy(100); Thread.sleep(20) } }; assertNull(fake.photo); see("Colocar foto")
        tap("Apagar conta"); see("somem do servidor"); snap("82c_apagar"); rule.onNode(see("Segure para apagar a conta")).performClick(); repeat(4) { rule.mainClock.advanceTimeBy(150) }; assertEquals(0, fake.calls("DELETE /v1/me"), "um toque não apaga")
        hold("Segure para apagar a conta"); repeat(60) { if (fake.calls("DELETE /v1/me") == 0) { rule.runOnIdle { }; rule.mainClock.advanceTimeBy(100); Thread.sleep(20) } }; assertEquals(1, fake.calls("DELETE /v1/me")); repeat(20) { if (g.account.session.value != null) { rule.mainClock.advanceTimeBy(100); Thread.sleep(20) } }; assertNull(g.account.session.value)
    }

    /** Contra o servidor de verdade rodando aqui: node server/test/app.mjs, e depois -Dgrid.server=http://127.0.0.1:8793. */
    /** O fundo escolhido e a foto de fundo valem sem conta, sobem com ela, chegam no outro aparelho e não se misturam com a foto do perfil. */
    @Test fun fundoDoCard() = runBlocking {
        val g = graph(); val a = g.account; a.setScene(picture); assertEquals("photo", g.store.state.value.profile.back); assertNull(fake.scene)
        a.login(); assertTrue(fake.scene != null, "a foto de fundo escolhida antes da conta sobe"); a.setPhoto(picture); a.sync(); assertTrue("\"back\":\"photo\"" in fake.profile, fake.profile)
        listOf("state.json", "photo.jpg", "scene.jpg").forEach { File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, it).delete() }; File(ApplicationProvider.getApplicationContext<android.content.Context>().noBackupFilesDir, "account.json").delete()
        fake.isNew = false; val h = graph(); assertNull(h.account.scene.value); h.account.login(); assertEquals("photo", h.store.state.value.profile.back); assertTrue(h.account.scene.value != null)
        h.account.clearPhoto(); assertNull(fake.photo); assertTrue(fake.scene != null && h.account.scene.value != null, "tirar a foto do perfil não tira o fundo")
        h.account.setBack(app.grid.core.model.CardBack.CHAINS); h.account.sync(); a.sync(); assertEquals("chains", g.store.state.value.profile.back, "a troca num aparelho chega no outro")
        h.account.clearScene(); assertNull(fake.scene); assertEquals("chains", h.store.state.value.profile.back); a.sync(); assertNull(a.scene.value)
        h.account.setScene(picture); h.account.clearScene(); assertEquals("", h.store.state.value.profile.back)
        // Quem entra depois neste aparelho não herda o fundo.
        h.account.setScene(picture); h.account.sync(); h.account.leave(); fake.id = "u2"; fake.profile = "{}"; fake.photo = null; fake.scene = null; fake.isNew = true; h.account.login(); assertEquals("", h.store.state.value.profile.back); assertNull(h.account.scene.value); assertNull(fake.scene)
    }
    private val lent get() = """{"car":{"id":"c9","info":{"brand":"Honda","model":"Civic","year":2001,"powerCv":115},"use":"FRIEND","topSpeed":151.0,"best":{"0-100":{"key":"0-100","seconds":11.9,"at":1}},"km":43.0},"by":{"id":"r1","username":"rafa","name":"Rafa Lima","open":true},"at":${System.currentTimeMillis()}}"""
    /** Digitar o @, escolher na lista e dirigir: o dono fica marcado, os dados do carro vêm do card dele. */
    @Test @Config(qualifiers = "w411dp-h1100dp-port-xhdpi") fun marcarDono() {
        val g = graph(); runBlocking { g.account.login(); g.account.setUsername("ana.souza") }; show(g) { PilotScreen({}) }
        tap("Estou em outro carro"); tap("De amigo"); see("digite o @ dela"); type("De quem é", "@raf"); see("Rafa Lima"); snap("84_marcar_busca"); tap2("Rafa Lima"); see("recebe um aviso"); see("Gol GTI"); snap("85_marcado"); tap("Dirigir este carro")
        repeat(60) { if (fake.tags.isEmpty()) { rule.mainClock.advanceTimeBy(100); Thread.sleep(25) } }
        val s = g.store.state.value; val k = s.car; assertEquals(CarUse.FRIEND, k.use); assertEquals("Volkswagen Gol GTI 1994", k.info.title); assertEquals("Rafa Lima", k.note); assertEquals("rafa", s.owners[k.id]?.username); assertEquals("rafa", fake.tags[k.id])
        see("@rafa"); snap("86_garagem_marcada"); runBlocking { g.account.sync() }; assertTrue(g.store.state.value.tagQueue.isEmpty()); assertEquals("rafa", g.store.state.value.owners[k.id]?.username)
        g.account.tag(k.id, null); runBlocking { g.account.sync() }; assertTrue(fake.tags.isEmpty() && g.store.state.value.owners.isEmpty())
    }
    /** Sem internet a marca espera; recusada, sai da fila e avisa. Sem conta, fica só o nome. */
    @Test fun marcarSemInternet() {
        val g = graph(); val a = g.account; runBlocking { a.login(); a.setUsername("ana.souza") }; g.store.update { Garage.add(it, GarageCar("am", CarProfile("Fiat", "Uno", 1994, 61), CarUse.FRIEND)) }
        fake.off = true; a.tag("am", TagPerson("r1", "rafa", "Rafa Lima")); runBlocking { assertFailsWith<AccountError> { a.sync() } }; assertEquals("rafa", g.store.state.value.tagQueue["am"]); assertEquals("rafa", g.store.state.value.owners["am"]?.username)
        fake.off = false; runBlocking { a.sync() }; assertEquals("rafa", fake.tags["am"]); assertTrue(g.store.state.value.tagQueue.isEmpty())
        a.tag("am", TagPerson("z", "fechado", "Zé")); runBlocking { a.sync() }; assertTrue(g.store.state.value.tagQueue.isEmpty()); assertEquals("rafa", g.store.state.value.owners["am"]?.username); assertTrue(g.alerts.list.value.any { "@fechado não foi marcado" in it.title })
        g.store.update { Garage.remove(it, "am") }; a.tag("am", TagPerson("r1", "rafa", "Rafa")); runBlocking { a.sync() }; assertTrue(g.store.state.value.tagQueue.isEmpty(), "carro apagado não trava a fila")
    }
    @Test fun marcarSemConta() { val g = graph(); show(g) { OtherCarSheet {} }; tap("De amigo"); see("Com uma conta no PITDASH"); type("De quem é", "rafa"); assertEquals(0, fake.calls("GET /v1/search?q=rafa")) }
    /** Do outro lado: chega um aviso só, aparece em Piloto e amigos, e dá para tirar. */
    @Test @Config(qualifiers = "w411dp-h1100dp-port-xhdpi") fun dirigiramMeuCarro() {
        val g = graph(); fake.borrowed = lent; runBlocking { g.account.login(); g.account.sync(); g.account.sync() }; assertEquals(1, g.alerts.list.value.count { it.title == "Rafa Lima marcou você" })
        show(g) { PilotScreen({}) }; see("Dirigiram seu carro"); snap("87_dirigiram"); tap2("@rafa · Honda Civic 2001 · 43 km"); see("151 km/h"); see("11,9 s"); snap("88_dirigiram_detalhe"); tap("Tirar marcação"); see("não consegue marcar"); tap("Tirar")
        repeat(60) { if (g.store.state.value.borrowed.isNotEmpty()) { rule.runOnIdle { }; rule.mainClock.advanceTimeBy(100); Thread.sleep(20) } }; assertTrue(g.store.state.value.borrowed.isEmpty() && fake.borrowed.isEmpty())
        fake.borrowed = lent; runBlocking { g.account.sync() }; g.account.leave(); assertTrue(g.store.state.value.borrowed.isEmpty(), "ao sair da conta a lista some")
    }
    private fun tap2(t: String) { rule.onNode(see(t) and hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); repeat(6) { rule.mainClock.advanceTimeBy(150); Thread.sleep(15) } }
    @Test fun editarMeuCard() {
        val g = graph(); show(g) { PilotScreen({}) }; tap("Editar meu card"); see("Animados"); see("Estáticos"); tap("Bandeirada"); assertEquals("flag", g.store.state.value.profile.back)
        // Os animados são um carrossel: o terceiro aparece arrastando.
        val reel = androidx.compose.ui.test.hasScrollToIndexAction(); rule.onNode(reel).performTouchInput { swipeLeft() }; repeat(8) { rule.mainClock.advanceTimeBy(150); Thread.sleep(12) }; tap("Drift na serra"); assertEquals("drift", g.store.state.value.profile.back); snap("83b_editar_card_drift")
        // A rolagem do teste espera um relógio que aqui anda à mão: toca direto.
        fun pick(t: String) { rule.onNode(see(t, true) and hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.runOnIdle { } }
        pick("Chamas"); assertEquals("flames", g.store.state.value.profile.back); pick("Padrão"); assertEquals("", g.store.state.value.profile.back); pick("Correntes"); snap("83_editar_card")
    }
    @Test fun servidorDeVerdade() = runBlocking {
        val base = System.getProperty("grid.server"); assumeTrue("sem -Dgrid.server", base != null)
        val who = "p" + System.nanoTime().toString(36).takeLast(9)
        fun code() = URL("http://127.0.0.1:8794/codigo").readText()
        val g = graph(Wire(base!!)); val a = g.account; assertTrue(a.loadOptions().email)
        g.store.update { s -> Garage.add(s, GarageCar("al", CarProfile("Fiat", "Mobi", 2024, 74), CarUse.RENTAL, "Localiza")).copy(profile = s.profile.copy(name = "Ana Souza", cars = s.profile.cars + GarageCar("al", CarProfile("Fiat", "Mobi", 2024, 74), CarUse.RENTAL, "Localiza"))) }; a.setPhoto(picture)
        val id = a.askCode(false, "$who@x.com"); assertFailsWith<AccountError> { a.enter(id, "000000") }; assertTrue(a.enter(id, code()))
        assertTrue(a.isFree(who)); a.setUsername(who); a.setScene(picture); val link = a.link(); assertTrue("/p/$who?c=" in link, link)
        val html = URL(link.replace(BuildConfig.SITE, base)).readText(); assertTrue("Ana Souza" in html && "Honda Civic 2001" in html && "Mobi" !in html, html.take(400))
        val card = URL(Regex("og:image\" content=\"([^\"]+)").find(html)!!.groupValues[1].replace(Regex("^https?://[^/]+"), base)).readBytes(); assertEquals(1000, android.graphics.BitmapFactory.decodeByteArray(card, 0, card.size).width)
        val f = a.find(who); assertEquals("Ana Souza", f.profile.name); assertEquals(1, f.profile.cars.size); assertTrue(f.photo!!.startsWith("http")); assertEquals("photo", f.profile.back); URL(f.profile.scene!!.replace(Regex("^https?://[^/]+"), base)).readBytes().let { b -> assertTrue(android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size) != null) }
        assertTrue(a.search(who).isEmpty(), "só com link não aparece"); a.setListed(true); val hit = a.search(who.take(6)).single { it.profile.id == f.profile.id }; assertEquals(who, hit.profile.username); assertTrue(a.session.value!!.listed && hit.profile.accent == g.store.state.value.accent && hit.profile.level > 0)
        // Marcação nos dois sentidos com uma segunda pessoa, que fala direto com o servidor.
        val w = Wire(base); val dono = "d$who".take(20); fun api(m: String, p: String, t: String?, b: String?) = w.send(m, "/v1/$p", t, b?.encodeToByteArray(), "application/json").let { (c, r) -> assertEquals(200, c, r.decodeToString()); org.json.JSONObject(r.decodeToString()) }
        val t = api("POST", "auth/verify", null, """{"id":"${api("POST", "auth/code", null, """{"kind":"email","to":"$dono@x.com"}""").getString("id")}","code":"${code()}"}""").getString("token")
        api("PUT", "me", t, """{"username":"$dono","public":true,"profile":{"name":"Dono","cars":[{"id":"e1","info":{"brand":"Honda","model":"Civic","year":2001},"use":"FRIEND","topSpeed":120,"km":9}]}}""")
        g.store.update { Garage.add(it, GarageCar("am", CarProfile("Chevrolet", "Corsa", 1996, 92), CarUse.FRIEND, "anotação")) }; a.tag("am", a.find(dono).profile.let { TagPerson(it.id, it.username, it.name) }); a.sync()
        assertEquals(dono, g.store.state.value.owners["am"]?.username); assertTrue(g.store.state.value.tagQueue.isEmpty()); api("GET", "me/tags", t, null).toString().let { assertTrue("Corsa" in it && "Ana Souza" in it && "anotação" !in it, it) }
        api("PUT", "me/tags/e1", t, """{"username":"$who"}"""); a.sync(); val b = g.store.state.value.borrowed.single(); assertEquals("Dono", b.by.name); assertEquals(120.0, b.car.topSpeed); assertTrue(g.alerts.list.value.any { it.title == "Dono marcou você" }); a.untag(b); assertTrue(g.store.state.value.borrowed.isEmpty()); api("DELETE", "me", t, null)
        a.sync(); a.setPublic(false); assertEquals(404, assertFailsWith<AccountError> { a.find(who) }.status); a.erase(); assertNull(a.session.value); Unit
    }
}
