package app.grid.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import androidx.annotation.RawRes
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.max

/**
 * Vídeo curto do próprio app, sem som e sem fim, cobrindo o espaço. Fica transparente até o primeiro quadro e se o aparelho
 * não conseguir abrir: quem chama desenha a imagem parada atrás.
 */
@Composable
internal fun LoopVideo(@RawRes id: Int, modifier: Modifier = Modifier) {
    val owner = LocalLifecycleOwner.current; var on by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, _ -> on = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    AndroidView({ LoopView(it, id) }, modifier, onRelease = { it.play(false) }) { it.play(on) }
}

private class LoopView(ctx: Context, private val id: Int) : TextureView(ctx), TextureView.SurfaceTextureListener {
    private var on = false; private var film: Film? = null
    init { isOpaque = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; surfaceTextureListener = this }

    fun play(yes: Boolean) { on = yes; if (yes) start() else stop() }
    private fun start() { val t = surfaceTexture; if (on && film == null && isAvailable && t != null) film = Film(context.applicationContext, id, Surface(t)) { w, h -> post { fit(w, h) } }.also { it.start() } }
    private fun stop() { film?.end(); film = null }

    private var vw = 0; private var vh = 0
    /** Cobre sem esticar: o que sobra fica para fora. */
    private fun fit(w: Int = vw, h: Int = vh) { vw = w; vh = h; if (w == 0 || width == 0 || height == 0) return
        val k = max(width / w.toFloat(), height / h.toFloat()); setTransform(Matrix().apply { setScale(w * k / width, h * k / height, width / 2f, height / 2f) }); invalidate()
    }
    override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) = start()
    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) = fit()
    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { stop(); return true }
    override fun onSurfaceTextureUpdated(t: SurfaceTexture) = Unit
}

/** Decodifica emendando o fim no começo, sem parar: o tocador do sistema engasga a cada volta em alguns aparelhos. */
private class Film(private val ctx: Context, private val id: Int, private val out: Surface, private val onSize: (Int, Int) -> Unit) : Thread("fundo-video") {
    @Volatile private var live = true
    /** Espera soltar a tela: desenhar numa superfície que já foi embora derruba o decodificador. */
    fun end() { live = false; interrupt(); runCatching { join(400) } }

    override fun run() {
        val x = MediaExtractor(); var codec: MediaCodec? = null
        try {
            ctx.resources.openRawResourceFd(id).use { x.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            val f = x.getTrackFormat(0); x.selectTrack(0); val whole = f.getLong(MediaFormat.KEY_DURATION)
            onSize(f.getInteger(MediaFormat.KEY_WIDTH), f.getInteger(MediaFormat.KEY_HEIGHT))
            val k = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!); codec = k; k.configure(f, out, null, 0); k.start()
            val info = MediaCodec.BufferInfo(); var base = 0L; var zero = -1L
            while (live) {
                val i = k.dequeueInputBuffer(4_000)
                if (i >= 0) {
                    var n = x.readSampleData(k.getInputBuffer(i)!!, 0)
                    if (n < 0) { base += whole; x.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC); n = x.readSampleData(k.getInputBuffer(i)!!, 0) }
                    if (n < 0) return
                    k.queueInputBuffer(i, 0, n, base + x.sampleTime, 0); x.advance()
                }
                val o = k.dequeueOutputBuffer(info, 4_000)
                if (o >= 0) {
                    val now = SystemClock.elapsedRealtimeNanos() / 1000
                    // Atrasou muito, com o aparelho ocupado: segue de onde está, sem correr atrás.
                    if (zero < 0 || now - zero - info.presentationTimeUs > 200_000) zero = now - info.presentationTimeUs
                    val wait = (info.presentationTimeUs + zero - now) / 1000; if (wait > 0) sleep(wait)
                    k.releaseOutputBuffer(o, live)
                }
            }
        } catch (_: InterruptedException) { } catch (e: Exception) { if (live) Log.w("PITDASH", "fundo em vídeo", e) }
        finally { runCatching { codec?.stop() }; runCatching { codec?.release() }; x.release(); out.release() }
    }
}
