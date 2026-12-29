package app.grid.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import app.grid.core.model.Adapter
import app.grid.core.model.LinkKind
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class Found(val adapter: Adapter, val paired: Boolean) {
    val likely = Regex("obd|elm|vlink|vgate|icar|v-?link|konnwei|carista|scan", RegexOption.IGNORE_CASE).containsMatchIn(adapter.name)
}

@SuppressLint("MissingPermission")
object Scanner {
    /** Pareados primeiro, depois o que aparecer na busca clássica e BLE. */
    fun scan(ctx: Context): Flow<List<Found>> = callbackFlow {
        val map = LinkedHashMap<String, Found>()
        fun push() { trySend(map.values.sortedWith(compareByDescending<Found> { it.likely }.thenByDescending { it.paired })) }
        fun add(d: BluetoothDevice, name: String?, kind: LinkKind, paired: Boolean) {
            val n = name ?: return
            val old = map[d.address]
            if (old == null || (paired && !old.paired)) { map[d.address] = Found(Adapter(kind, d.address, n), paired); push() }
        }
        val bt = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val d = IntentCompat.getParcelableExtra(i, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
                runCatching { add(d, d.name, if (d.type == BluetoothDevice.DEVICE_TYPE_LE) LinkKind.BLE else LinkKind.CLASSIC, d.bondState == BluetoothDevice.BOND_BONDED) }
            }
        }
        val le = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) { runCatching { if (r.device.type != BluetoothDevice.DEVICE_TYPE_DUAL) add(r.device, r.scanRecord?.deviceName ?: r.device.name, LinkKind.BLE, false) } }
        }
        runCatching {
            bt?.bondedDevices?.forEach { add(it, it.name, if (it.type == BluetoothDevice.DEVICE_TYPE_LE) LinkKind.BLE else LinkKind.CLASSIC, true) }
            ContextCompat.registerReceiver(ctx, rx, IntentFilter(BluetoothDevice.ACTION_FOUND), ContextCompat.RECEIVER_EXPORTED)
            bt?.startDiscovery()
            bt?.bluetoothLeScanner?.startScan(le)
        }
        push()
        awaitClose {
            runCatching { ctx.unregisterReceiver(rx) }
            runCatching { bt?.cancelDiscovery() }
            runCatching { bt?.bluetoothLeScanner?.stopScan(le) }
        }
    }

    val permissions: Array<String> = if (Build.VERSION.SDK_INT >= 31)
        arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.BLUETOOTH_SCAN)
    else arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
}
