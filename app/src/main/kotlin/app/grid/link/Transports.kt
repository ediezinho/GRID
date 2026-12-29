package app.grid.link

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import app.grid.core.model.Adapter
import app.grid.core.model.LinkKind
import app.grid.core.obd.ElmException
import app.grid.core.obd.ElmTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import kotlin.concurrent.thread

private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

fun transportFor(ctx: Context, a: Adapter): ElmTransport = when (a.kind) {
    LinkKind.BLE -> BleTransport(ctx, a)
    LinkKind.WIFI -> WifiTransport(ctx, a)
    else -> ClassicTransport(ctx, a)
}

/** Leitura bloqueante numa thread própria: fechar o socket é a única forma confiável de interrompê-la. */
abstract class StreamTransport : ElmTransport {
    override val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    @Volatile private var out: OutputStream? = null

    protected fun attach(input: InputStream, output: OutputStream) {
        out = output
        thread(name = "elm-read", isDaemon = true) {
            val buf = ByteArray(512)
            try {
                while (true) { val n = input.read(buf); if (n < 0) break; incoming.trySend(buf.copyOf(n)) }
            } catch (_: Exception) {
            } finally { incoming.close() }
        }
    }

    override suspend fun write(data: ByteArray) = withContext(Dispatchers.IO) {
        val o = out ?: throw ElmException("Sem conexão")
        try { o.write(data); o.flush() } catch (e: Exception) { throw ElmException("Conexão com o adaptador perdida") }
    }
}

@SuppressLint("MissingPermission")
class ClassicTransport(private val ctx: Context, private val a: Adapter) : StreamTransport() {
    override val label = a.name
    @Volatile private var socket: BluetoothSocket? = null

    override suspend fun open() = withContext(Dispatchers.IO) {
        val bt = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: throw ElmException("Este aparelho não tem Bluetooth")
        if (!bt.isEnabled) throw ElmException("Ligue o Bluetooth")
        try {
            runCatching { bt.cancelDiscovery() }
            val dev = bt.getRemoteDevice(a.address)
            // Clones do ELM327 variam: uns só aceitam conexão insegura, outros só o canal 1 direto.
            val attempts = listOf<() -> BluetoothSocket>(
                { dev.createRfcommSocketToServiceRecord(SPP) },
                { dev.createInsecureRfcommSocketToServiceRecord(SPP) },
                { dev.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(dev, 1) as BluetoothSocket },
            )
            for (make in attempts) {
                val s = runCatching(make).getOrNull() ?: continue
                socket = s
                if (runCatching { s.connect() }.isSuccess) { attach(s.inputStream, s.outputStream); return@withContext }
                runCatching { s.close() }
                delay(300)
            }
        } catch (e: SecurityException) { throw ElmException("Permita o acesso ao Bluetooth") }
        throw ElmException("${a.name} não respondeu. Veja se ele está no conector e se outro app ou aparelho não está usando")
    }

    override fun close() { runCatching { socket?.close() }; incoming.close() }
}

class WifiTransport(private val ctx: Context, private val a: Adapter) : StreamTransport() {
    override val label = a.name
    @Volatile private var socket: Socket? = null

    override suspend fun open() = withContext(Dispatchers.IO) {
        val host = a.address.substringBefore(':'); val port = a.address.substringAfter(':', "35000").toIntOrNull() ?: 35000
        try {
            // O Wi-Fi do adaptador não tem internet; sem isto o Android manda a conexão pelos dados móveis.
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            @Suppress("DEPRECATION")
            val wifi = cm?.allNetworks?.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
            val s = wifi?.socketFactory?.createSocket() ?: Socket()
            socket = s
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(host, port), 6000)
            attach(s.getInputStream(), s.getOutputStream())
        } catch (e: Exception) { throw ElmException("Sem resposta em $host:$port. Conecte ao Wi-Fi do adaptador") }
    }

    override fun close() { runCatching { socket?.close() }; incoming.close() }
}

@SuppressLint("MissingPermission")
class BleTransport(private val ctx: Context, private val a: Adapter) : ElmTransport {
    override val label = a.name
    override val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private var gatt: BluetoothGatt? = null
    private var tx: BluetoothGattCharacteristic? = null
    private val ready = CompletableDeferred<Boolean>()
    private var ack = CompletableDeferred<Unit>()
    private val lock = Mutex()
    @Volatile private var mtu = 20

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
            if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) { if (!g.requestMtu(185)) g.discoverServices() }
            else if (state == BluetoothProfile.STATE_DISCONNECTED) { ready.complete(false); incoming.close() }
        }
        override fun onMtuChanged(g: BluetoothGatt, m: Int, status: Int) { if (status == BluetoothGatt.GATT_SUCCESS) mtu = (m - 3).coerceIn(20, 180); g.discoverServices() }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            // Cada marca usa UUIDs próprios. O que importa é um serviço com um canal de aviso e um de escrita.
            val pair = g.services.filter { it.uuid.toString().substring(4, 8) !in setOf("1800", "1801", "180a", "180f") }.firstNotNullOfOrNull { s ->
                val n = s.characteristics.firstOrNull { it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0 }
                val w = s.characteristics.firstOrNull { it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 }
                if (n != null && w != null) n to w else null
            }
            if (pair == null) { ready.complete(false); return }
            val (n, w) = pair
            tx = w
            g.setCharacteristicNotification(n, true)
            val d = n.getDescriptor(CCCD)
            if (d == null) { ready.complete(true); return }
            val v = if (n.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, v) else @Suppress("DEPRECATION") { d.value = v; g.writeDescriptor(d) }
        }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { ready.complete(status == BluetoothGatt.GATT_SUCCESS) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { ack.complete(Unit) }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) { incoming.trySend(value.copyOf()) }
        @Deprecated("Android 12 e anteriores")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT < 33) c.value?.let { incoming.trySend(it.copyOf()) }
        }
    }

    override suspend fun open() {
        try {
            val bt = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: throw ElmException("Este aparelho não tem Bluetooth")
            if (!bt.isEnabled) throw ElmException("Ligue o Bluetooth")
            gatt = bt.getRemoteDevice(a.address).connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) { throw ElmException("Permita o acesso ao Bluetooth") }
        if (withTimeoutOrNull(15000) { ready.await() } != true) throw ElmException("${a.name} não respondeu")
    }

    override suspend fun write(data: ByteArray) = lock.withLock {
        val g = gatt; val c = tx
        if (g == null || c == null) throw ElmException("Sem conexão")
        val noResp = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0
        val type = if (noResp) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        for (part in data.toList().chunked(mtu)) {
            ack = CompletableDeferred()
            val bytes = part.toByteArray()
            try {
                if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, bytes, type)
                else @Suppress("DEPRECATION") { c.writeType = type; c.value = bytes; g.writeCharacteristic(c) }
            } catch (e: SecurityException) { throw ElmException("Permita o acesso ao Bluetooth") }
            withTimeoutOrNull(2000) { ack.await() }
        }
    }

    override fun close() { runCatching { gatt?.disconnect(); gatt?.close() }; gatt = null; incoming.close() }
}
