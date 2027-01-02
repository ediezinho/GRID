package app.grid.account

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import app.grid.BuildConfig
import app.grid.alert.Alerts
import app.grid.core.model.*
import app.grid.core.telemetry.AccelResult
import app.grid.data.GridJson
import app.grid.data.Store
import app.grid.data.writeAtomic
import app.grid.data.newId
import app.grid.share.CardArt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Conta neste aparelho. Fica num arquivo à parte, fora do backup: a chave não deve sair daqui. */
@Serializable data class Session(val token: String, val id: String, val username: String? = null, val public: Boolean = false, val listed: Boolean = false, /** Quando a foto daqui foi enviada; -1 é foto nova esperando envio. */ val photoAt: Long = 0, val card: String = "", val cardAt: Long = 0, /** O mesmo que [photoAt], para a foto de fundo do card. */ val sceneAt: Long = 0,
    /** Perfil na última vez em que o aparelho e a conta ficaram iguais: mostra de que lado veio cada mudança. */ val base: CloudProfile? = null)
/** Jeitos de entrar que o servidor tem ligados. */
@Serializable data class AuthOptions(val google: String? = null, val email: Boolean = false, val phone: Boolean = false) { val any get() = google != null || email || phone }
@Serializable data class CloudProfile(val name: String = "", val cars: List<GarageCar> = emptyList(), val removed: Set<String> = emptySet(), val topSpeed: Double = 0.0, val best: Map<String, AccelResult> = emptyMap(), val totalKm: Double = 0.0, val level: Int = 1, val accent: Long = 0, val back: String = "")
@Serializable data class UserView(val id: String, val username: String? = null, val public: Boolean = false, val listed: Boolean = false, val photo: Long? = null, val card: Long? = null, val scene: Long? = null, val profile: CloudProfile = CloudProfile())
@Serializable private data class LoginReply(val token: String, val isNew: Boolean, val user: UserView)
@Serializable private data class CodeReply(val id: String)
@Serializable private data class NameReply(val username: String, val free: Boolean)
@Serializable private data class FileReply(val at: Long)
@Serializable data class PublicCard(val profile: DriverProfile, val photo: String? = null)

@Serializable private data class OwnerOf(val car: String, val person: TagPerson)
@Serializable private data class Tags(val owners: List<OwnerOf> = emptyList(), val borrowed: List<Borrowed> = emptyList())
@Serializable private data class People(val people: List<PublicCard> = emptyList())

/** Mensagem pronta para mostrar à pessoa. */
class AccountError(message: String, val status: Int = 0) : Exception(message)

/** Conversa com o servidor. Nos testes, outra classe responde no lugar dele. */
open class Wire(private val base: String = BuildConfig.SITE) {
    open fun send(method: String, path: String, token: String?, body: ByteArray?, type: String): Pair<Int, ByteArray> {
        val c = URL(base + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 10_000; c.readTimeout = 20_000; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "PITDASH-Android/${BuildConfig.VERSION_NAME}"); if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", type); c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) } }
            val code = c.responseCode; val s = if (code < 400) c.inputStream else c.errorStream
            return code to (s?.use { i -> val o = ByteArrayOutputStream(); val b = ByteArray(16_384); while (o.size() < 2_000_000) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n) }; o.toByteArray() } ?: ByteArray(0))
        } finally { c.disconnect() }
    }
}

/**
 * Conta do piloto: entrar, foto, perfil na nuvem e o link do card. O app não depende de nada daqui para funcionar no carro,
 * então toda falha vira mensagem e o que é local continua valendo.
 */
class Accounts(private val ctx: Context, private val store: Store, private val scope: CoroutineScope, private val wire: Wire = Wire(), private val alerts: Alerts? = null) {
    private val file = File(ctx.noBackupFilesDir, "account.json")
    /** Imagem da pessoa que vive aqui e, com conta, também no servidor. [at] é quando a daqui foi enviada; -1 espera envio. */
    private inner class Picture(val kind: String, val at: (Session) -> Long, val mark: (Session, Long) -> Session) {
        val file = File(ctx.filesDir, "$kind.jpg"); val now = MutableStateFlow<Bitmap?>(null)
        fun load() { now.value = if (file.exists()) BitmapFactory.decodeFile(file.path) else null }
        fun save(jpeg: ByteArray) { val b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return; val t = File(file.path + ".tmp"); t.writeBytes(jpeg); if (!t.renameTo(file)) { file.delete(); t.renameTo(file) }; now.value = b }
        fun drop() { file.delete(); now.value = null }
        suspend fun send() { val b = withContext(Dispatchers.IO) { file.readBytes() }; val r = read<FileReply>(raw("PUT", "me/$kind", b, "image/jpeg")); _session.value?.let { keep(mark(it, r.at)) } }
        suspend fun set(jpeg: ByteArray) {
            withContext(Dispatchers.IO) { save(jpeg) }; _session.value?.let { keep(mark(it, -1)) }
            if (_session.value != null) runCatching { send() }.onFailure { if (it is CancellationException) throw it }
        }
        /** A imagem do card é apagada junto no servidor, porque mostra a foto. Outra sobe no próximo envio. */
        suspend fun clear() { if (_session.value != null) { raw("DELETE", "me/$kind"); _session.value?.let { keep(mark(it, 0).copy(card = "")) } }; drop() }
        suspend fun sync(away: Long) {
            val mine = at(_session.value ?: return)
            when {
                mine < 0 && file.exists() -> send()
                away > mine -> { val b = raw("GET", "me/$kind"); withContext(Dispatchers.IO) { save(b) }; _session.value?.let { keep(mark(it, away)) } }
                away == 0L && mine == 0L && file.exists() -> send()
                // Tirada em outro aparelho.
                away == 0L && mine > 0 -> { drop(); _session.value?.let { keep(mark(it, 0).copy(card = "")) } }
            }
        }
    }
    private val face = Picture("photo", { it.photoAt }) { s, t -> s.copy(photoAt = t) }
    private val back = Picture("scene", { it.sceneAt }) { s, t -> s.copy(sceneAt = t) }
    private val _session = MutableStateFlow(runCatching { GridJson.decodeFromString<Session>(file.readText()) }.getOrNull())
    val session: StateFlow<Session?> = _session.asStateFlow()
    /** Foto do piloto. Funciona sem conta. */
    val photo: StateFlow<Bitmap?> get() = face.now
    /** Foto de fundo do card. Também funciona sem conta. */
    val scene: StateFlow<Bitmap?> get() = back.now
    val options = MutableStateFlow<AuthOptions?>(null)
    private val busy = Mutex()

    // Quem entrou antes de o aparelho anotar de quem é a conta.
    init { _session.value?.let { k -> if (store.state.value.owner.isEmpty()) store.update { it.copy(owner = k.id) } } }
    init { scope.launch(Dispatchers.IO) { face.load(); back.load() } }

    private fun keep(s: Session?) { _session.value = s; runCatching { if (s == null) file.delete() else file.writeAtomic(GridJson.encodeToString(s)) }.onFailure { Log.e("PITDASH", "conta", it) } }

    // ---- rede ----
    private suspend fun raw(method: String, path: String, body: ByteArray? = null, type: String = "application/json", auth: Boolean = true): ByteArray = withContext(Dispatchers.IO) {
        val token = if (auth) _session.value?.token ?: throw AccountError("Entre na sua conta", 401) else null
        val (code, b) = try { wire.send(method, "/v1/$path", token, body, type) } catch (e: IOException) { throw AccountError("Sem internet agora. Tente de novo") }
        if (code in 200..299) return@withContext b
        // A conta saiu em outro lugar ou foi apagada: o aparelho volta a funcionar sem ela.
        if (code == 401 && auth && _session.value?.token == token) keep(null)
        throw AccountError(runCatching { (GridJson.parseToJsonElement(b.decodeToString()).jsonObject["error"] as JsonPrimitive).content }.getOrDefault("O servidor não respondeu. Tente de novo"), code)
    }
    private suspend inline fun <reified T> call(method: String, path: String, body: Map<String, String?>? = null, auth: Boolean = true): T =
        read(raw(method, path, body?.let { m -> GridJson.encodeToString(JsonObject(m.mapValues { JsonPrimitive(it.value) })).encodeToByteArray() }, auth = auth))
    private inline fun <reified T> read(b: ByteArray): T = try { GridJson.decodeFromString<T>(b.decodeToString()) } catch (e: IllegalArgumentException) { throw AccountError("O servidor respondeu algo inesperado. Atualize o app") }

    // ---- entrar ----
    suspend fun loadOptions(): AuthOptions = call<AuthOptions>("GET", "auth/options", auth = false).also { options.value = it }
    suspend fun askCode(phone: Boolean, to: String): String = call<CodeReply>("POST", "auth/code", mapOf("kind" to if (phone) "phone" else "email", "to" to to), false).id
    suspend fun enter(codeId: String, code: String) = enter(call("POST", "auth/verify", mapOf("id" to codeId, "code" to code, "device" to device), false))
    suspend fun enterGoogle(idToken: String) = enter(call("POST", "auth/google", mapOf("idToken" to idToken, "device" to device), false))
    private val device get() = "${Build.MANUFACTURER} ${Build.MODEL}".take(60)

    /** Devolve se a conta acabou de nascer. */
    private suspend fun enter(r: LoginReply): Boolean {
        seat(r.user.id); keep(Session(r.token, r.user.id))
        store.update { s -> Garage.merge(s, r.user.driver(), r.user.profile.removed, fresh = !r.isNew).let { it.copy(profile = it.profile.copy(username = r.user.username.orEmpty())) } }
        // Já entrou: se o resto falhar agora, a próxima abertura termina.
        runCatching { sync() }.onFailure { if (it is CancellationException) throw it; Log.w("PITDASH", "primeira cópia da conta", it) }
        return r.isNew
    }

    /** O que é de cada conta neste aparelho. */
    @Serializable private data class Seat(val profile: DriverProfile, val removed: Set<String> = emptySet(), val driving: String? = null, val fuel: List<FuelEntry> = emptyList(), val friends: List<Friend> = emptyList())
    /** Entrou outra pessoa: guarda os carros, marcas, amigos e a foto de quem estava e traz os dela, para um não ir parar na conta do outro. */
    private suspend fun seat(id: String) = withContext(Dispatchers.IO) {
        val s = store.state.value; if (s.owner == id) return@withContext
        if (s.owner.isNotEmpty()) {
            fun at(who: String, ext: String) = File(ctx.filesDir, "contas/" + who.filter { it.isLetterOrDigit() || it == '-' } + ".$ext").also { it.parentFile?.mkdirs() }
            at(s.owner, "json").writeAtomic(GridJson.encodeToString(Seat(s.profile, s.removedCars, s.driving, s.fuel, s.friends)))
            val pics = listOf(face to "jpg", back to "scene.jpg")
            pics.forEach { (p, ext) -> at(s.owner, ext).let { old -> old.delete(); if (p.file.exists()) p.file.copyTo(old, true) } }
            val k = runCatching { GridJson.decodeFromString<Seat>(at(id, "json").readText()) }.getOrNull() ?: Seat(DriverProfile(newId()))
            store.update { Garage.migrate(it.copy(profile = k.profile, removedCars = k.removed, driving = k.driving, fuel = k.fuel, friends = k.friends, litersSinceFill = 0.0, owners = emptyMap(), tagQueue = emptyMap(), borrowed = emptyList()), ::newId) }
            pics.forEach { (p, ext) -> p.file.delete(); at(id, ext).let { if (it.exists()) it.copyTo(p.file, true) }; p.load() }
        }
        store.update { it.copy(owner = id) }
    }

    private fun UserView.driver() = profile.driver(id)
    private fun CloudProfile.driver(id: String = "") = DriverProfile(id, name, topSpeed = topSpeed, best = best, totalKm = totalKm, cars = cars, back = back)
    private fun took(u: UserView) { val s = _session.value ?: return; keep(s.copy(username = u.username, public = u.public, listed = u.listed)); if (store.state.value.profile.username != u.username.orEmpty()) store.update { it.copy(profile = it.profile.copy(username = u.username.orEmpty())) } }

    suspend fun isFree(username: String): Boolean = call<NameReply>("GET", "names/" + java.net.URLEncoder.encode(username, "UTF-8")).free
    suspend fun setUsername(username: String) = took(call("PUT", "me", mapOf("username" to username)))
    suspend fun setPublic(on: Boolean) = took(read(raw("PUT", "me", """{"public":$on}""".encodeToByteArray())))
    /** Aparecer na busca também abre o card. */
    suspend fun setListed(on: Boolean) { took(read(raw("PUT", "me", """{"listed":$on}""".encodeToByteArray()))); syncSoon() }
    /** Sai na hora, mesmo sem internet. O servidor fica sabendo em seguida. */
    fun leave() { val t = _session.value?.token; forget(); if (t != null) scope.launch(Dispatchers.IO) { runCatching { wire.send("POST", "/v1/auth/logout", t, null, "application/json") } } }
    suspend fun erase() { raw("DELETE", "me"); forget(); store.update { it.copy(owner = "") } }
    private fun forget() { keep(null); store.update { it.copy(gate = true, borrowed = emptyList(), profile = it.profile.copy(username = "")) } }

    // ---- perfil ----
    private fun mine(s: AppState): CloudProfile = CloudProfile(s.profile.name.take(30), s.profile.cars, s.removedCars, s.profile.topSpeed, s.profile.best, s.profile.totalKm, level(s), s.accent and 0xFFFFFFFF, s.profile.back)
    fun level(s: AppState) = Level.of(s.profile.totalKm, s.profile.best.size, store.runs.value.count { it.driver == s.profile.name.ifBlank { "Eu" } }).number

    /** Junta o que está aqui com o que está na conta e devolve o resultado para ela. */
    suspend fun sync(): Unit = busy.withLock {
        val me = call<UserView>("GET", "me"); took(me)
        store.update { Garage.merge(it, me.driver(), me.profile.removed, fresh = false, base = _session.value?.base?.driver()) }
        val now = mine(store.state.value)
        if (now != me.profile) raw("PUT", "me", """{"profile":${GridJson.encodeToString(now)}}""".encodeToByteArray())
        keep(_session.value?.copy(base = now)); syncTags()
        face.sync(me.photo ?: 0); back.sync(me.scene ?: 0)
    }
    /** Ao abrir, ao sair e depois de editar. Em silêncio: sem internet, fica para a próxima. */
    fun syncSoon() { if (_session.value != null) scope.launch { runCatching { sync(); if (_session.value?.public == true) sendCard() }.onFailure { if (it is CancellationException) throw it; Log.d("PITDASH", "conta: ${it.message}") } } }

    // ---- foto ----
    suspend fun setPhoto(b: Bitmap) { face.set(withContext(Dispatchers.Default) { CardArt.jpeg(if (b.width == 512 && b.height == 512) b else Bitmap.createScaledBitmap(b, 512, 512, true), 120_000) }); syncSoon() }
    suspend fun clearPhoto() { face.clear(); syncSoon() }

    // ---- fundo do card ----
    fun setBack(b: CardBack) { store.update { it.copy(profile = it.profile.copy(back = b.key)) }; syncSoon() }
    /** Escolhe a foto e já passa a usá-la como fundo. */
    suspend fun setScene(b: Bitmap) { back.set(withContext(Dispatchers.Default) { CardArt.jpeg(b, 220_000) }); setBack(CardBack.PHOTO) }
    suspend fun clearScene() { back.clear(); if (store.state.value.profile.back == CardBack.PHOTO.key) setBack(CardBack.LANES) else syncSoon() }

    // ---- card ----
    private val art by lazy { CardArt(ctx) }
    fun drawCard(): Bitmap { val s = store.state.value; return art.draw(s.profile, s.profile.main, level(s), s.accent.toInt(), face.now.value, back.now.value) }
    /** Só manda a imagem quando ela mudou. */
    private suspend fun sendCard() {
        val s = store.state.value; val c = s.profile.main; val key = listOf(s.profile.name, s.profile.username, c.info, c.topSpeed.toInt(), c.best["0-100"]?.seconds, (c.km / 10).toInt(), level(s), s.accent, _session.value?.photoAt, face.now.value != null, s.profile.back, if (s.profile.back == CardBack.PHOTO.key) _session.value?.sceneAt else 0).hashCode().toString()
        if (_session.value?.card == key) return
        val b = withContext(Dispatchers.Default) { CardArt.jpeg(drawCard(), 250_000) }
        val r = read<FileReply>(raw("PUT", "me/card", b, "image/jpeg")); keep(_session.value?.copy(card = key, cardAt = r.at))
    }
    /** Abre o card para quem tiver o link e devolve o endereço. O fim muda junto com a imagem, para o WhatsApp não mostrar uma prévia velha. */
    suspend fun link(): String {
        sync(); sendCard(); if (_session.value?.public != true) setPublic(true)
        val s = _session.value ?: throw AccountError("Entre na sua conta", 401)
        return "${BuildConfig.SITE}/p/${s.username ?: throw AccountError("Escolha um nome de usuário primeiro")}?c=${(s.cardAt / 1000 % 1_679_616).toString(36)}"
    }

    // ---- dono marcado no carro de um amigo ----
    /** Marca ou, com null, desmarca. Vale na tela na hora; sem internet, vai no próximo envio. */
    fun tag(car: String, who: TagPerson?) { store.update { it.copy(owners = if (who == null) it.owners - car else it.owners + (car to who), tagQueue = it.tagQueue + (car to who?.username.orEmpty())) }; syncSoon() }
    /** Tira a marcação que outra pessoa fez em mim. */
    suspend fun untag(b: Borrowed) { sawTags(read<Tags>(raw("DELETE", "me/tags/${b.by.id}/${b.car.id}"))) }
    private suspend fun syncTags() {
        for ((car, user) in store.state.value.tagQueue) {
            val gone = store.state.value.profile.cars.none { it.id == car && it.use == CarUse.FRIEND }
            try { if (!gone) { if (user.isEmpty()) raw("DELETE", "me/tags/$car") else raw("PUT", "me/tags/$car", GridJson.encodeToString(mapOf("username" to user)).encodeToByteArray()) } }
            catch (e: AccountError) {
                // Sem internet ou servidor fora: tenta na próxima. Recusa de verdade: avisa e desiste.
                if (e.status !in 400..499 || e.status == 401 || e.status == 429) return
                if (user.isNotEmpty()) alerts?.post(AlertKind.FRIEND, "@$user não foi marcado", e.message.orEmpty(), "tag:$car")
            }
            store.update { s -> if (s.tagQueue[car] == user) s.copy(tagQueue = s.tagQueue - car) else s }
        }
        sawTags(try { call<Tags>("GET", "me/tags") } catch (e: AccountError) { if (e.status == 404) return else throw e })
    }
    private fun sawTags(t: Tags) {
        val had = store.state.value.borrowed.mapTo(HashSet()) { it.key }; val week = System.currentTimeMillis() - 7 * 86_400_000L
        store.update { s -> s.copy(borrowed = t.borrowed, owners = t.owners.associate { it.car to it.person }.filterKeys { it !in s.tagQueue } + s.owners.filterKeys { s.tagQueue[it]?.isNotEmpty() == true }) }
        // Num aparelho novo, o que é antigo só entra na lista.
        t.borrowed.filter { it.key !in had && it.at > week }.forEach { alerts?.post(AlertKind.FRIEND, "${it.by.name.take(40)} marcou você", "Dirigiu o seu ${it.car.info.title.take(60)}. Veja os tempos em Piloto e amigos.", "tag:${it.key}") }
    }

    // ---- amigos ----
    suspend fun find(username: String): PublicCard = call("GET", "p/" + java.net.URLEncoder.encode(username, "UTF-8"), auth = false)
    /** Quem escolheu aparecer na busca e tem o @ começando assim. */
    suspend fun search(q: String): List<PublicCard> = call<People>("GET", "search?q=" + java.net.URLEncoder.encode(q, "UTF-8")).people
    fun befriend(f: PublicCard) = store.update { s -> if (f.profile.id == _session.value?.id) s else s.copy(friends = s.friends.filterNot { it.profile.id == f.profile.id || it.profile.username.isNotEmpty() && it.profile.username == f.profile.username } + Friend(f.profile, System.currentTimeMillis(), f.photo)) }
    /** Tempos e carros novos de quem entrou pela conta. Amigos por arquivo ficam como estão. */
    fun refreshFriends() = scope.launch {
        for (f in store.state.value.friends.filter { it.profile.username.isNotEmpty() }.take(50)) {
            val n = try { find(f.profile.username) } catch (e: AccountError) { if (e.status == 404) continue else return@launch }
            store.update { s -> s.copy(friends = s.friends.map { if (it.profile.id == n.profile.id) it.copy(profile = n.profile, photo = n.photo) else it }) }
        }
    }

    private val faces = android.util.LruCache<String, Bitmap>(24)
    suspend fun face(url: String): Bitmap? {
        faces[url]?.let { return it }
        // Só o nosso servidor: o endereço pode ter vindo de um arquivo mandado por outra pessoa.
        if (!url.startsWith(BuildConfig.SITE + "/v1/p/")) return null
        return withContext(Dispatchers.IO) {
            val f = File(ctx.cacheDir, "faces/" + url.hashCode().toUInt().toString(36) + ".jpg")
            runCatching { val b = if (f.exists()) f.readBytes() else raw("GET", url.removePrefix(BuildConfig.SITE + "/v1/"), auth = false).also { f.parentFile?.mkdirs(); f.writeBytes(it) }; BitmapFactory.decodeByteArray(b, 0, b.size)?.also { faces.put(url, it) } }.getOrNull()
        }
    }

    companion object {
        /** pitdash.app/p/usuario ou pitdash://p/usuario. */
        fun usernameIn(u: android.net.Uri): String? {
            val web = u.scheme == "https" && (u.host == "pitdash.app" || u.host == "www.pitdash.app") && u.pathSegments.size == 2 && u.pathSegments[0] == "p"
            val own = u.scheme == "pitdash" && u.host == "p" && u.pathSegments.size == 1
            return (if (web || own) u.lastPathSegment else null)?.lowercase()?.takeIf { Regex("[a-z0-9._]{3,20}").matches(it) }
        }
    }
}
