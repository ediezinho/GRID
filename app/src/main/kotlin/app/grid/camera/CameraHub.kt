package app.grid.camera

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.media.CamcorderProfile
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat
import app.grid.data.Store
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CamInfo(val id: String, val name: String, val orientation: Int, val sizes: List<Size>)

/**
 * Uma câmera por vez, vários destinos: prévia nos cards e gravação em blocos.
 * Usa Camera2 direto porque multimídias chinesas declaram câmeras sem lado (nem frontal nem traseira) e as bibliotecas prontas as recusam.
 */
@SuppressLint("MissingPermission")
class CameraHub(private val ctx: Context, private val store: Store, private val scope: CoroutineScope) {
    private val mgr = ctx.getSystemService(CameraManager::class.java)
    private val thread by lazy { HandlerThread("camera").apply { start() } }
    private val handler by lazy { Handler(thread.looper) }

    val recording = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    /** Câmera em uso agora. Só uma abre por vez: os cards de outra câmera avisam em vez de congelar. */
    val active = MutableStateFlow<String?>(null)
    val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "videos")

    // Tudo abaixo só é tocado na thread da câmera.
    private class Preview(val camera: String, val surface: Surface)
    private val previews = LinkedHashMap<Any, Preview>()
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var openId: String? = null
    private var opening = false
    internal val opened: String? get() = device?.id
    private var recorder: MediaRecorder? = null
    private var rotateJob: Job? = null

    fun allowed() = ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    fun list(): List<CamInfo> = runCatching {
        mgr.cameraIdList.map { id ->
            val c = mgr.getCameraCharacteristics(id)
            val n = when (c.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_BACK -> "Traseira"; CameraCharacteristics.LENS_FACING_FRONT -> "Frontal"; else -> "Externa"
            }
            val sizes = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
            CamInfo(id, n, c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0, sizes)
        }.let { l -> l.map { k -> val same = l.filter { it.name == k.name }; if (same.size > 1) k.copy(name = "${k.name} ${same.indexOf(k) + 1}") else k } }
    }.getOrDefault(emptyList())

    fun info(id: String?): CamInfo? = list().let { l -> l.firstOrNull { it.id == id } ?: l.firstOrNull() }
    /** 720p basta para card e gravação, e qualquer multimídia aguenta. */
    fun size(i: CamInfo): Size = i.sizes.filter { it.width <= 1280 && it.height <= 720 }.maxByOrNull { it.width * it.height } ?: i.sizes.firstOrNull() ?: Size(640, 480)

    fun attach(key: Any, camera: String, s: Surface) = post { previews[key] = Preview(camera, s); if (recorder == null) use(camera); ensure() }
    fun detach(key: Any) = post { if (previews.remove(key) != null) settle() }

    /** Troca de câmera: fecha a atual e a próxima abre no ensure(). Gravando, a câmera da gravação manda. */
    private fun use(camera: String) { if (openId != camera) { closeDevice(); openId = camera; active.value = camera } }
    /** Depois que um card some: segue com quem ficou na tela ou desliga. */
    private fun settle() {
        if (recorder == null) {
            if (previews.isEmpty()) { closeDevice(); return }
            if (previews.values.none { it.camera == openId }) use(previews.values.last().camera)
        }
        ensure()
    }

    fun startRecording(camera: String?) {
        if (!allowed()) { error.value = "Permita o acesso à câmera"; return }
        val i = info(camera) ?: run { error.value = "Nenhuma câmera disponível para apps"; return }
        post {
            if (recorder != null) return@post
            use(i.id)
            if (newRecorder(i)) { recording.value = true; ensure() }
        }
    }

    fun stopRecording() = post { finishRecorder(); recording.value = false; settle() }

    private fun newRecorder(i: CamInfo): Boolean = try {
        dir.mkdirs(); trim()
        val s = size(i)
        val f = File(dir, SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date()) + ".mp4")
        @Suppress("DEPRECATION") val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
        r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setOutputFile(f.absolutePath)
        r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        r.setVideoSize(s.width, s.height); r.setVideoFrameRate(30); r.setVideoEncodingBitRate(4_000_000)
        r.setOrientationHint(if (ctx.resources.displayMetrics.let { it.widthPixels > it.heightPixels }) (i.orientation + 270) % 360 else i.orientation)
        r.prepare()
        recorder = r
        rotateJob?.cancel()
        // Blocos de 3 min: se a energia cair, perde-se só o bloco aberto.
        rotateJob = scope.launch { delay(180_000); post { if (recorder != null) { finishRecorder(); if (newRecorder(i)) configure() else recording.value = false } } }
        true
    } catch (e: Exception) { Log.w("PITDASH", "gravador", e); error.value = "Esta câmera não aceita gravação"; recorder = null; false }

    private fun finishRecorder() { rotateJob?.cancel(); runCatching { session?.stopRepeating() }; recorder?.let { r -> runCatching { r.stop() }; runCatching { r.release() } }; recorder = null }

    /** Apaga os vídeos mais antigos quando passa do limite escolhido. */
    private fun trim() {
        val cap = store.state.value.recordCapGb * 1_000_000_000L
        val l = dir.listFiles { f -> f.name.endsWith(".mp4") }.orEmpty().sortedBy { it.lastModified() }
        var sum = l.sumOf { it.length() }
        for (f in l) { if (sum <= cap) break; sum -= f.length(); f.delete() }
    }

    private fun ensure() {
        if (!allowed()) return
        if (device != null) { configure(); return }
        if (opening) return
        val id = openId ?: return
        opening = true
        try {
            mgr.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    opening = false
                    // O card pode ter trocado de câmera enquanto esta abria.
                    if (d.id != openId) { d.close(); ensure(); return }
                    error.value = null; wait = 700; device = d; configure()
                }
                override fun onDisconnected(d: CameraDevice) { opening = false; d.close(); if (d.id != openId) { ensure(); return }; device = null; session = null; error.value = "Outro app está usando a câmera"; retry() }
                override fun onError(d: CameraDevice, e: Int) { opening = false; d.close(); if (d.id != openId) { ensure(); return }; device = null; session = null; error.value = "A câmera não abriu (código $e)"; retry() }
            }, handler)
        } catch (e: Exception) { opening = false; Log.w("PITDASH", "câmera", e); error.value = "A câmera não está disponível"; retry() }
    }

    private fun retry() { handler.postDelayed({ if (device == null && (previews.isNotEmpty() || recorder != null)) ensure() }, wait); wait = (wait * 2).coerceAtMost(5000) }
    private var wait = 700L

    private fun configure() {
        val d = device ?: return
        val rec = recorder?.surface
        val targets = (previews.values.filter { it.camera == openId && it.surface.isValid }.map { it.surface } + listOfNotNull(rec)).distinct()
        if (targets.isEmpty()) return
        try {
            @Suppress("DEPRECATION")
            d.createCaptureSession(targets, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (d !== device) return
                    session = s
                    try {
                        val q = d.createCaptureRequest(if (rec != null) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW)
                        targets.forEach(q::addTarget)
                        q.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        s.setRepeatingRequest(q.build(), null, handler)
                        if (rec != null && !started(rec)) { recorder?.start(); startedSurface = rec }
                    } catch (e: Exception) { Log.w("PITDASH", "sessão da câmera", e) }
                }
                override fun onConfigureFailed(s: CameraCaptureSession) { error.value = "A câmera recusou esta combinação" }
            }, handler)
        } catch (e: Exception) { Log.w("PITDASH", "câmera", e) }
    }

    private var startedSurface: Surface? = null
    private fun started(s: Surface) = startedSurface === s

    private fun closeDevice() { runCatching { session?.close() }; runCatching { device?.close() }; session = null; device = null; openId = null; active.value = null }
    private fun post(f: () -> Unit) { handler.post { runCatching(f).onFailure { Log.w("PITDASH", "câmera", it) } } }
}
