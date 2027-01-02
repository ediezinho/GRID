package app.grid

import android.app.Application
import android.content.Context
import android.os.Process
import android.util.Log
import app.grid.account.Accounts
import app.grid.account.Wire
import app.grid.alert.Alerts
import app.grid.camera.CameraHub
import app.grid.data.Store
import app.grid.drive.Drive
import app.grid.map.TileStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.util.Date
import kotlin.system.exitProcess

/** Tudo que vive enquanto o processo viver. */
class Graph(val app: Context, tiles: TileStore? = null, wire: Wire = Wire()) {
    private val guard = CoroutineExceptionHandler { _, e -> Log.e("PITDASH", "tarefa falhou", e); CrashLog.write(app, e, fatal = false) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + guard)
    val store = Store(app, scope)
    /** Tela do celular ou da multimídia com o PITDASH na frente. */
    @Volatile var onScreen = false
    /** Há uma sessão do Android Auto aberta. */
    @Volatile var inCar = false
    val alerts = Alerts(app, store, scope) { onScreen }
    val account = Accounts(app, store, scope, wire, alerts)
    val drive = Drive(app, store, scope, alerts)
    val tiles = tiles ?: TileStore(File(app.filesDir, "tiles"))
    val camera = CameraHub(app, store, scope)
}

class GridApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        graph = Graph(this)
    }
    companion object { @Volatile lateinit var graph: Graph }
}

/** Guarda a última falha em disco para o piloto poder enviar. Nada sai do aparelho sozinho. */
object CrashLog {
    fun file(c: Context) = File(c.filesDir, "crash.txt")

    fun install(c: Context) {
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            write(c, e, fatal = true)
            if (old != null) old.uncaughtException(t, e) else { Process.killProcess(Process.myPid()); exitProcess(10) }
        }
    }

    fun write(c: Context, e: Throwable, fatal: Boolean) {
        runCatching {
            val f = file(c)
            val prev = if (f.exists()) f.readText().take(20_000) else ""
            f.writeText("${Date()} v${BuildConfig.VERSION_NAME} Android ${android.os.Build.VERSION.RELEASE} ${android.os.Build.MODEL} ${if (fatal) "FATAL" else "recuperada"}\n${Log.getStackTraceString(e)}\n$prev")
        }
    }
}
