package app.grid.alert

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import app.grid.MainActivity
import app.grid.R
import app.grid.core.model.Alert
import app.grid.core.model.AlertKind
import app.grid.core.model.AlertLog
import app.grid.core.obd.Dtc
import app.grid.data.GridJson
import app.grid.data.Store
import app.grid.data.newId
import app.grid.data.writeAtomic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.io.File

/**
 * Histórico de tudo que merece atenção: falhas da ECU, avisos do carro, recordes e amigos.
 * Com o app na tela vira uma faixa no painel. Fora dele, só amigos e problemas no carro viram notificação do sistema.
 */
@OptIn(FlowPreview::class)
class Alerts(private val ctx: Context, private val store: Store, private val scope: CoroutineScope, private val onScreen: () -> Boolean) {
    private val file = File(ctx.filesDir, "alerts.json")
    private val _list = MutableStateFlow<List<Alert>>(runCatching { GridJson.decodeFromString<List<Alert>>(file.readText()) }.getOrDefault(emptyList()))
    val list: StateFlow<List<Alert>> = _list.asStateFlow()

    /** O alerta que acabou de chegar, para a faixa no painel. */
    val fresh = MutableSharedFlow<Alert>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    init { scope.launch(Dispatchers.IO) { _list.drop(1).debounce(300).collect { l -> runCatching { file.writeAtomic(GridJson.encodeToString(l)) }.onFailure { Log.e("PITDASH", "alertas", it) } } } }

    fun post(kind: AlertKind, title: String, text: String, key: String? = null, demo: Boolean = false) {
        val a = Alert(newId(), System.currentTimeMillis(), kind, title, text, key, demo = demo)
        var added = false
        _list.update { l -> AlertLog.add(l, a).also { added = it !== l } }
        if (added) announce(a)
    }

    /** Encerra uma situação aberta: a próxima vez que acontecer gera alerta de novo. */
    fun resolve(key: String) { if (_list.value.any { it.key == key && it.resolvedAt == null }) _list.update { l -> l.map { if (it.key == key && it.resolvedAt == null) it.copy(resolvedAt = System.currentTimeMillis()) else it } } }

    fun faults(codes: List<Dtc>, conclusive: Boolean, demo: Boolean) {
        var news = emptyList<Alert>()
        val c = codes.map { Triple(it.code, it.description, it.kind.label.lowercase()) }
        _list.update { l -> AlertLog.faults(l, c, System.currentTimeMillis(), demo, conclusive, ::newId).also { news = it.second }.first }
        news.forEach(::announce)
    }

    fun readAll() { if (_list.value.any { !it.read }) _list.update { l -> l.map { it.copy(read = true) } } }
    /** Falhas ainda presentes ficam: apagar o histórico não conserta o carro. */
    fun clear() = _list.update { l -> l.filter { it.kind == AlertKind.FAULT && it.resolvedAt == null && !it.demo } }

    private fun announce(a: Alert) {
        fresh.tryEmit(a)
        val s = store.state.value
        val wanted = when (a.kind) { AlertKind.FRIEND -> s.notifyFriends; AlertKind.FAULT, AlertKind.CAR -> s.notifyCar; else -> false }
        if (wanted && !a.demo && !onScreen()) runCatching { notify(a) }.onFailure { Log.w("PITDASH", "notificação", it) }
    }

    private fun notify(a: Alert) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val friend = a.kind == AlertKind.FRIEND; val ch = if (friend) "friends" else "car"
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(ch, if (friend) "Amigos e desafios" else "Problemas no carro", if (friend) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, 10, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.OPEN, MainActivity.ALERTS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(a.id.hashCode(), NotificationCompat.Builder(ctx, ch).setSmallIcon(R.drawable.ic_stat).setColor(0xFFE8121D.toInt()).setContentTitle(a.title).setContentText(a.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(a.text)).setContentIntent(open).setAutoCancel(true).build())
    }
}
