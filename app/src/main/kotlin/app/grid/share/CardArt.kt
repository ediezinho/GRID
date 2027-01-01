package app.grid.share

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.PathParser
import app.grid.R
import app.grid.core.model.CardBack
import app.grid.core.model.DriverProfile
import app.grid.core.model.GarageCar
import app.grid.ui.LogoPath
import app.grid.ui.initials
import app.grid.ui.num
import java.io.ByteArrayOutputStream

/** O card de piloto como capa quadrada, igual às de música: é a imagem grande que o WhatsApp mostra em cima do link. */
class CardArt(ctx: Context) {
    private val res = ctx.resources
    private val type = PosterType(ctx)
    private val heavy: Typeface = ResourcesCompat.getFont(ctx, R.font.saira_display) ?: type.bold
    private val logo by lazy { LogoPath.letters.map { PathParser.createPathFromPathData(it) } }

    fun draw(p: DriverProfile, car: GarageCar, level: Int, accent: Int, photo: Bitmap?, scene: Bitmap? = null): Bitmap {
        val back = CardBack.of(p.back); val drop = CardScene.load(res, back, accent, scene)
        val w = SIZE.toFloat(); val b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888); val c = Canvas(b); val m = 64f
        val night = 0xFF0B0E10.toInt(); val soft = if (drop != null) 0xFFE6E9EC.toInt() else 0xFFC3CAD0.toInt(); val hi = (if (drop != null) CardScene.look(back).ink else null) ?: if (Color.luminance(accent) < 0.12f) Poster.blend(accent, Color.WHITE, 0.4f) else accent
        val onAccent = if (Color.luminance(accent) > 0.35f) 0xFF07090A.toInt() else Color.WHITE
        fun text(size: Float, face: Typeface, color: Int = Color.WHITE) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = face; this.color = color; fontFeatureSettings = "tnum" }
        fun fit(s: String, t: TextPaint, room: Float, min: Float): String { while (t.measureText(s) > room && t.textSize > min) t.textSize -= 2f; return TextUtils.ellipsize(s, t, room, TextUtils.TruncateAt.END).toString() }
        fun slant(x: Float, y: Float, ww: Float, h: Float) = Path().apply { val k = h * 0.21f; moveTo(x + k, y); lineTo(x + ww, y); lineTo(x + ww - k, y + h); lineTo(x, y + h); close() }

        c.drawRect(0f, 0f, w, w, Paint().apply { shader = LinearGradient(0f, 0f, w, w, intArrayOf(Poster.blend(night, accent, 0.62f), Poster.blend(night, accent, 0.2f), night), null, Shader.TileMode.CLAMP) })
        for (i in 0..2) c.drawPath(slant(w * (0.55f + i * 0.17f), -20f, 120f, w + 40f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; alpha = 46 - i * 12 })
        val badge = photo != null && drop != null
        if (drop != null) {
            drop.draw(c, w, w, 0.4f, veiled = false)
            c.drawRect(0f, 0f, w, 260f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, 260f, 0x9A000000.toInt(), 0, Shader.TileMode.CLAMP) })
            val v = CardScene.look(back).veil and 0xFFFFFF; c.drawRect(0f, 400f, w, w, Paint().apply { shader = LinearGradient(0f, 400f, 0f, w, intArrayOf(v, 0xC4000000.toInt() or v, 0xF0000000.toInt() or v), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP) })
        }
        if (badge) {
            // Com fundo próprio, a foto vai no quadro inclinado, como no app.
            val s = minOf(photo.width / 400f, photo.height / 340f); val sw = (400 * s).toInt(); val sh = (340 * s).toInt(); val x = (photo.width - sw) / 2; val y = (photo.height - sh) / 2
            c.save(); c.clipPath(slant(m, 190f, 400f, 340f)); c.drawBitmap(photo, Rect(x, y, x + sw, y + sh), RectF(m, 190f, m + 400f, 530f), Paint(Paint.FILTER_BITMAP_FLAG)); c.restore()
        } else if (photo != null) {
            val k = maxOf(w / photo.width, w / photo.height); val pw = photo.width * k; val ph = photo.height * k
            c.drawBitmap(photo, null, RectF((w - pw) / 2, (w - ph) / 2, (w + pw) / 2, (w + ph) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            c.drawRect(0f, 0f, w, 240f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, 240f, 0xB0000000.toInt(), 0, Shader.TileMode.CLAMP) })
            c.drawRect(0f, 340f, w, w, Paint().apply { shader = LinearGradient(0f, 340f, 0f, w, intArrayOf(0, 0xC80B0E10.toInt(), 0xFA0B0E10.toInt()), floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP) })
        } else {
            c.drawPath(slant(m, 190f, 400f, 340f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
            val t = text(190f, heavy, onAccent).apply { textAlign = Paint.Align.CENTER }; val s = initials(p.name); while (t.measureText(s) > 290f) t.textSize -= 4f
            c.drawText(s, m + 200f, 360f - (t.ascent() + t.descent()) / 2, t)
        }
        c.save(); c.translate(m, m); c.scale(0.5f, 0.5f); logo.forEach { c.drawPath(it, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }) }; c.restore()
        text(34f, type.semi).apply { textAlign = Paint.Align.RIGHT }.let { small ->
            val n = text(104f, heavy, hi).apply { textAlign = Paint.Align.RIGHT; if (photo != null || drop != null) setShadowLayer(14f, 0f, 2f, 0xA0000000.toInt()) }
            c.drawText("NÍVEL", w - m, m + 30f, small); c.drawText("$level", w - m, m + 126f, n)
        }

        val name = text(100f, type.bold); c.drawText(fit(p.name.ifBlank { "Piloto" }, name, w - 2 * m, 58f), m, 672f, name)
        val sub = text(42f, type.regular, soft); c.drawText(fit(listOfNotNull(car.info.title, "${car.info.powerCv} cv").joinToString("  ·  "), sub, w - 2 * m, 30f), m, 736f, sub)
        c.drawRect(m, 776f, w - m, 779f, Paint().apply { color = 0x40FFFFFF })
        val col = (w - 2 * m) / 3
        listOf(Triple("0 a 100", car.best["0-100"]?.let { num(it.seconds, 1) } ?: "--", "s"), Triple("Máxima", if (car.topSpeed > 0) num(car.topSpeed, 0) else "--", "km/h"), Triple("Rodados", num(p.totalKm, 0), "km")).forEachIndexed { i, (l, v, u) ->
            val x = m + i * col; c.drawText(l, x, 832f, text(32f, type.regular, soft)); val big = text(74f, type.bold); val un = text(34f, type.semi, soft)
            while (big.measureText(v) + un.measureText(" $u") > col - 14f && big.textSize > 40f) big.textSize -= 2f
            c.drawText(v, x, 914f, big); c.drawText(" $u", x + big.measureText(v), 914f, un)
        }
        return b
    }

    companion object {
        const val SIZE = 1000
        /** Baixa a qualidade até caber: acima de uns 300 KB o WhatsApp pode ignorar a imagem. */
        fun jpeg(b: Bitmap, max: Int): ByteArray { var q = 92; while (true) { val o = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, q, o); if (o.size() <= max || q <= 40) return o.toByteArray(); q -= 8 } }
    }
}
