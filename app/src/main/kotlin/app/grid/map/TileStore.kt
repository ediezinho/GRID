package app.grid.map

import android.util.Log
import android.util.LruCache
import app.grid.core.geo.MapFeature
import app.grid.core.geo.Mvt
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/**
 * Tiles vetoriais do OpenStreetMap servidos pelo OpenFreeMap: sem chave, sem Google Play Services (muita multimídia não tem)
 * e guardados em disco, então os caminhos de sempre funcionam sem internet.
 */
open class TileStore(private val dir: File) {
    private val memory = LruCache<String, List<MapFeature>>(28)
    private val retryAt = ConcurrentHashMap<String, Long>()
    private val slots = Semaphore(4)
    @Volatile private var template: String? = null

    suspend fun tile(z: Int, x: Int, y: Int): List<MapFeature>? {
        val n = 1 shl z
        if (y !in 0 until n) return emptyList()
        val key = "$z-${Math.floorMod(x, n)}-$y"
        memory[key]?.let { return it }
        if ((retryAt[key] ?: 0) > System.currentTimeMillis()) return null
        return withContext(Dispatchers.IO) {
            slots.withPermit {
                memory[key]?.let { return@withPermit it }
                try {
                    val raw = load(z, Math.floorMod(x, n), y)
                    (if (raw.isEmpty()) emptyList() else Mvt.decode(raw)).also { memory.put(key, it) }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Log.d("PITDASH", "tile $key: ${e.message}"); retryAt[key] = System.currentTimeMillis() + 8000; null }
            }
        }
    }

    protected open fun load(z: Int, x: Int, y: Int): ByteArray {
        val f = File(dir, "$z/$x/$y.mvt")
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < 60L * 86_400_000
        if (fresh) return f.readBytes()
        return try {
            val d = get(url(z, x, y))
            runCatching { f.parentFile?.mkdirs(); File(f.path + ".tmp").apply { writeBytes(d); renameTo(f) } }
            d
        } catch (e: Exception) { if (f.exists()) f.readBytes() else throw e }
    }

    private fun url(z: Int, x: Int, y: Int): String {
        val saved = File(dir, "template.txt")
        val t = template ?: runCatching { JSONObject(get(SOURCE).decodeToString()).getJSONArray("tiles").getString(0) }
            .onSuccess { v -> runCatching { dir.mkdirs(); saved.writeText(v) } }
            .getOrElse { if (saved.exists()) saved.readText() else throw it }.also { template = it }
        return t.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")
    }

    private fun get(u: String): ByteArray {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 12000
        c.setRequestProperty("User-Agent", "PITDASH-Android")
        c.setRequestProperty("Accept-Encoding", "gzip")
        try {
            if (c.responseCode == 404 || c.responseCode == 204) return ByteArray(0)
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val out = ByteArrayOutputStream()
            c.inputStream.use { it.copyTo(out) }
            val b = out.toByteArray()
            return if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) GZIPInputStream(b.inputStream()).readBytes() else b
        } finally { c.disconnect() }
    }

    fun diskBytes() = runCatching { dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0)
    fun clearDisk() { runCatching { dir.deleteRecursively() }; memory.evictAll() }

    /** Mantém o mapa salvo em até 250 MB, jogando fora o que não é usado há mais tempo. */
    fun trim(cap: Long = 250_000_000) = runCatching {
        val l = dir.walkBottomUp().filter { it.isFile && it.extension == "mvt" }.sortedBy { it.lastModified() }.toList()
        var s = l.sumOf { it.length() }
        for (f in l) { if (s <= cap) break; s -= f.length(); f.delete() }
    }

    companion object { const val SOURCE = "https://tiles.openfreemap.org/planet" }
}
