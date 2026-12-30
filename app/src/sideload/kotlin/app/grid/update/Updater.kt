package app.grid.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.grid.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Atualização do APK avulso pelas Releases do GitHub. O Android só aceita instalar por cima se a assinatura for a mesma. */
object Updater {
    val enabled = BuildConfig.UPDATE_REPO.isNotBlank()
    val state = MutableStateFlow<UpdateState>(UpdateState.None)

    fun check(ctx: Context, scope: CoroutineScope, silent: Boolean) {
        if (!enabled) { if (!silent) state.value = UpdateState.Message("Esta versão não tem um endereço de atualização"); return }
        if (state.value is UpdateState.Checking || state.value is UpdateState.Downloading) return
        state.value = UpdateState.Checking
        scope.launch(Dispatchers.IO) {
            state.value = try {
                val c = open("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
                val j = JSONObject(c.inputStream.use { it.readBytes().decodeToString() })
                val assets = j.getJSONArray("assets")
                val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }
                val v = j.getString("tag_name")
                if (apk != null && isNewer(v, BuildConfig.VERSION_NAME)) UpdateState.Available(UpdateInfo(v.trimStart('v'), j.optString("body").take(1500), apk.getString("browser_download_url")))
                else if (silent) UpdateState.None else UpdateState.Message("Você já está na versão mais nova")
            } catch (e: Exception) { if (silent) UpdateState.None else UpdateState.Message("Não foi possível verificar agora") }
        }
    }

    fun install(ctx: Context, scope: CoroutineScope, info: UpdateInfo) {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        state.value = UpdateState.Downloading(0f)
        scope.launch(Dispatchers.IO) {
            try {
                val f = File(ctx.cacheDir, "update/PITDASH-${info.version}.apk").apply { parentFile?.deleteRecursively(); parentFile?.mkdirs() }
                val c = open(info.apkUrl); val total = c.contentLength
                c.inputStream.use { i -> f.outputStream().use { o ->
                    val b = ByteArray(65536); var sum = 0L
                    while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); sum += n; if (total > 0) state.value = UpdateState.Downloading(sum.toFloat() / total) }
                } }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
                state.value = UpdateState.Available(info)
            } catch (e: Exception) { state.value = UpdateState.Message("O download falhou. Tente de novo") }
        }
    }

    private fun open(u: String) = (URL(u).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 20_000; setRequestProperty("User-Agent", "PITDASH-Android")
        if (responseCode != 200) error("HTTP $responseCode")
    }
}
