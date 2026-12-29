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
import app.grid.GridApp
import app.grid.MainActivity
import app.grid.R
import app.grid.core.obd.ObdState
import app.grid.core.obd.S
import kotlinx.coroutines.*

/** Mantém a leitura viva com a tela apagada ou com outro app na frente. */
class DriveService : Service() {
    private var job: Job? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == STOP) { GridApp.graph.camera.stopRecording(); GridApp.graph.drive.stop(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        try {
            ServiceCompat.startForeground(this, 1, notification("Pronto"), types(this))
        } catch (e: Exception) {
            // Sem permissão ainda, ou aberto em segundo plano: o app segue funcionando com a tela aberta.
            Log.w("GRID", "serviço sem primeiro plano", e); stopSelf(); return START_NOT_STICKY
        }
        GridApp.graph.drive.start()
        if (job == null) job = GridApp.graph.scope.launch {
            var last = ""
            while (isActive) {
                val d = GridApp.graph.drive
                val text = when (val s = d.obd.value) {
                    is ObdState.Online -> "Conectado · ${d.telemetry.latest(S.TRIP_KM)?.value?.let { "%.1f km".format(it) } ?: s.protocol}"
                    is ObdState.WaitingEcu -> "Adaptador ok, esperando a chave"
                    is ObdState.Connecting -> s.step
                    is ObdState.Failed -> "Tentando conectar"
                    ObdState.Idle -> "Só GPS"
                }
                if (text != last) { last = text; runCatching { getSystemService(NotificationManager::class.java).notify(1, notification(text)) } }
                delay(5000)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() { job?.cancel(); job = null; super.onDestroy() }

    private fun notification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("drive", "Condução", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, DriveService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, "drive").setSmallIcon(R.drawable.ic_stat).setContentTitle("GRID").setContentText(text)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).addAction(0, "Encerrar", stop).build()
    }

    companion object {
        private const val STOP = "app.grid.STOP"

        private fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

        fun types(c: Context): Int {
            if (Build.VERSION.SDK_INT < 29) return 0
            var t = 0
            if (Build.VERSION.SDK_INT < 31 || has(c, Manifest.permission.BLUETOOTH_CONNECT)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (has(c, Manifest.permission.ACCESS_FINE_LOCATION)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            if (Build.VERSION.SDK_INT >= 30 && has(c, Manifest.permission.CAMERA) && GridApp.graph.camera.recording.value) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            return t
        }

        fun start(c: Context) {
            GridApp.graph.drive.start()
            if (Build.VERSION.SDK_INT >= 29 && types(c) == 0) return
            runCatching { ContextCompat.startForegroundService(c, Intent(c, DriveService::class.java)) }.onFailure { Log.w("GRID", "serviço", it) }
        }
    }
}
