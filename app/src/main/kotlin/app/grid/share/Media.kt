package app.grid.share

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

/** Foto ou vídeo escolhido para o fundo. frame é a própria foto ou o quadro mostrado na prévia. */
class Media(val uri: Uri, val frame: Bitmap, val videoMs: Long = 0) { val video get() = videoMs > 0 }

object MediaBox {
    /** Abre a foto já reduzida e na posição certa. Imagens enormes derrubariam aparelhos com pouca memória. */
    suspend fun photo(ctx: Context, uri: Uri): Media = withContext(Dispatchers.IO) {
        fun open() = ctx.contentResolver.openInputStream(uri) ?: error("sem acesso")
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; open().use { BitmapFactory.decodeStream(it, null, o) }
        require(o.outWidth > 0) { "Formato de imagem não suportado" }
        o.inJustDecodeBounds = false; o.inSampleSize = 1; while (max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= 1920) o.inSampleSize *= 2
        val b = open().use { BitmapFactory.decodeStream(it, null, o) } ?: error("Formato de imagem não suportado")
        val turn = runCatching { open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)
        val k = (2400f / max(b.width, b.height)).coerceAtMost(1f)
        val m = Matrix().apply { postScale(k, k); when (turn) { 2 -> postScale(-1f, 1f); 3 -> postRotate(180f); 4 -> postScale(1f, -1f); 5 -> { postRotate(90f); postScale(-1f, 1f) }; 6 -> postRotate(90f); 7 -> { postRotate(270f); postScale(-1f, 1f) }; 8 -> postRotate(270f) } }
        Media(uri, if (m.isIdentity) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true))
    }

    suspend fun video(ctx: Context, uri: Uri, atMs: Long = 0): Media = withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            val f = r.getFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST) ?: r.getFrameAtTime(0) ?: error("Este vídeo não abre neste aparelho")
            val k = (1920f / max(f.width, f.height)).coerceAtMost(1f)
            Media(uri, if (k < 1f) Bitmap.createScaledBitmap(f, (f.width * k).toInt(), (f.height * k).toInt(), true) else f, ms.coerceAtLeast(1))
        } finally { runCatching { r.release() } }
    }

    private fun folder(ctx: Context) = File(ctx.cacheDir, "share").apply { mkdirs() }
    /** Arquivo novo na pasta temporária. Os de antes saem depois de um dia, tempo de sobra para o envio terminar. */
    fun file(ctx: Context, name: String): File { val d = folder(ctx); d.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }; return File(d, name) }

    fun write(ctx: Context, b: Bitmap, clear: Boolean): File = file(ctx, "PITDASH-${System.currentTimeMillis()}.${if (clear) "png" else "jpg"}").also { f -> f.outputStream().use { b.compress(if (clear) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it) } }

    /** Só do Android 10 em diante, onde salvar na galeria não exige permissão. */
    val canSave get() = Build.VERSION.SDK_INT >= 29
    suspend fun save(ctx: Context, f: File): Boolean = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 29) return@withContext false
        val video = f.extension == "mp4"
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, f.name); put(MediaStore.MediaColumns.MIME_TYPE, mime(f)); put(MediaStore.MediaColumns.RELATIVE_PATH, (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/PITDASH"); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val u = ctx.contentResolver.insert(if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return@withContext false
        runCatching {
            ctx.contentResolver.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
            ctx.contentResolver.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null); true
        }.getOrElse { ctx.contentResolver.delete(u, null, null); false }
    }
    fun mime(f: File) = when (f.extension) { "mp4" -> "video/mp4"; "png" -> "image/png"; else -> "image/jpeg" }
}

/** Corta o vídeo, enquadra como na prévia e aplica a arte por cima. Tudo no próprio aparelho. */
@OptIn(UnstableApi::class)
object VideoMaker {
    suspend fun make(ctx: Context, uri: Uri, startMs: Long, lengthMs: Long, sound: Boolean, art: Bitmap, bg: Move, onProgress: (Int) -> Unit): File = withContext(Dispatchers.Main) {
        val out = MediaBox.file(ctx, "PITDASH-${System.currentTimeMillis()}.mp4"); val w = art.width; val h = art.height
        val frame = object : MatrixTransformation {
            private var sx = 1f; private var sy = 1f
            override fun configure(inputWidth: Int, inputHeight: Int): Size { val k = max(w / inputWidth.toFloat(), h / inputHeight.toFloat()) * bg.scale; sx = inputWidth * k / w; sy = inputHeight * k / h; return Size(w, h) }
            override fun getMatrix(presentationTimeUs: Long) = Matrix().apply { postScale(sx, sy); postTranslate(2 * bg.dx / w, -2 * bg.dy / h) }
        }
        val clip = MediaItem.Builder().setUri(uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(startMs + lengthMs).build()).build()
        val item = EditedMediaItem.Builder(clip).setRemoveAudio(!sound).setEffects(Effects(emptyList(), listOf<Effect>(frame, OverlayEffect(listOf(BitmapOverlay.createStaticBitmapOverlay(art)))))).build()
        val comp = Composition.Builder(if (sound) EditedMediaItemSequence.withAudioAndVideoFrom(listOf(item)) else EditedMediaItemSequence.withVideoFrom(listOf(item))).setHdrMode(if (Build.VERSION.SDK_INT >= 29) Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL else Composition.HDR_MODE_KEEP_HDR).build()
        try {
            suspendCancellableCoroutine<Unit> { k ->
                val hand = Handler(Looper.getMainLooper()); val holder = ProgressHolder(); lateinit var tick: Runnable
                val t = Transformer.Builder(ctx).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { hand.removeCallbacks(tick); if (k.isActive) k.resume(Unit) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { hand.removeCallbacks(tick); if (k.isActive) k.resumeWithException(exportException) }
                }).build()
                tick = Runnable { if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress); hand.postDelayed(tick, 200) }
                k.invokeOnCancellation { hand.post { hand.removeCallbacks(tick); t.cancel() } }
                t.start(comp, out.absolutePath); hand.post(tick)
            }
        } catch (e: Throwable) { out.delete(); throw e }
        out
    }
}
