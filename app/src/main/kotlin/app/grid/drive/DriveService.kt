package app.grid.drive

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.grid.Graph
import app.grid.GridApp
import app.grid.MainActivity
import app.grid.R
import app.grid.core.obd.ObdState
import kotlinx.coroutines.*

/**
 * Mantém a leitura viva com outro app na frente ou a tela apagada, e só nesse caso.
 * O Android obriga um serviço assim a mostrar uma notificação, então ele não existe com o PITDASH aberto nem com o carro parado.
 */
class DriveService : Service() {
    private var job: Job? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val g = GridApp.graph
        if (i?.action == STOP) { g.camera.stopRecording(); g.drive.stop(); quit(); return START_NOT_STICKY }
        try { ServiceCompat.startForeground(this, 1, notification(), types(this)) }
        catch (e: Exception) { Log.w("PITDASH", "serviço sem primeiro plano", e); quit(); return START_NOT_STICKY }
        g.drive.start()
        if (job == null) job = g.scope.launch(Dispatchers.Main) {
            var idle = 0; var trip = false
            // Chamado no instante em que a tela sai: dá tempo de ela sair mesmo antes de conferir.
            delay(3000)
            while (isActive) {
                if (g.onScreen && !g.inCar) { quit(); break }
                trip = trip || g.drive.tripFlow.value != null
                idle = if (g.inCar || busy(g)) 0 else idle + 1
                if (idle > if (trip) 5 else IDLE_LIMIT) { g.drive.stop(); quit(); break }
                delay(2000)
            }
        }
        return START_STICKY
    }

    private fun quit() { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }
    override fun onDestroy() { job?.cancel(); job = null; super.onDestroy() }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.deleteNotificationChannel("drive")
            nm.createNotificationChannel(NotificationChannel("background", "Trajeto em segundo plano", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, DriveService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        // Texto fixo e nunca atualizado: se o piloto deslizar para tirar, ela não volta.
        return NotificationCompat.Builder(this, "background").setSmallIcon(R.drawable.ic_stat).setContentTitle("Trajeto em andamento").setContentText("O PITDASH segue lendo o carro")
            .setSilent(true).setPriority(NotificationCompat.PRIORITY_MIN).setVisibility(NotificationCompat.VISIBILITY_SECRET).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setContentIntent(open).setOnlyAlertOnce(true).addAction(0, "Encerrar", stop).build()
    }

    companion object {
        private const val STOP = "app.grid.STOP"
        /** 3 minutos esperando a partida, contados a cada 2 s. Depois de um trajeto fechado, 10 segundos. */
        private const val IDLE_LIMIT = 90

        private fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

        fun types(c: Context): Int {
            if (Build.VERSION.SDK_INT < 29) return 0
            var t = 0
            if (Build.VERSION.SDK_INT < 31 || has(c, Manifest.permission.BLUETOOTH_CONNECT)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (has(c, Manifest.permission.ACCESS_FINE_LOCATION)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            if (Build.VERSION.SDK_INT >= 30 && has(c, Manifest.permission.CAMERA) && GridApp.graph.camera.recording.value) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            return t
        }

        /** Há algo que se perderia se o app parasse agora? A demonstração não conta. */
        internal fun busy(g: Graph): Boolean {
            val d = g.drive
            if (d.demo) return false
            return d.tripFlow.value != null || d.obd.value is ObdState.Online || g.camera.recording.value || d.drafting.value != null || d.raceRoute.value != null
        }

        /** Já achou o leitor e espera a ECU: alguém acabou de entrar no carro e abriu o Waze. */
        internal fun arriving(g: Graph): Boolean = !g.drive.demo && g.drive.obd.value.let { it is ObdState.WaitingEcu || it is ObdState.Connecting && it.linked }

        /** Chamado quando o PITDASH sai da frente (ainda dentro da janela em que o Android permite) e pelo Android Auto. */
        fun keepAlive(c: Context) {
            val g = GridApp.graph
            if (!g.inCar && !busy(g) && !arriving(g)) return
            if (Build.VERSION.SDK_INT >= 29 && types(c) == 0) return
            runCatching { ContextCompat.startForegroundService(c, Intent(c, DriveService::class.java)) }.onFailure { Log.w("PITDASH", "serviço", it) }
        }
    }
}
