package app.grid.share

import android.content.res.Resources
import android.graphics.*
import android.util.LruCache
import app.grid.R
import app.grid.core.model.CardBack
import kotlin.math.*

/**
 * Desenha o fundo de um card de piloto. É o mesmo código no painel, nos amigos, na busca e na imagem do link,
 * para a pessoa ver em todo lugar o que escolheu. [LANES][CardBack.LANES] não passa por aqui: é o desenho original.
 */
class CardScene private constructor(val back: CardBack, private val hue: Int, private val pic: Bitmap?, private val tiles: List<Bitmap>) {
    private val soft = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG); private val from = Rect(); private val to = RectF()
    private val veil = Paint(); private val foot = Paint(); private val glow = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN) }; private val glow2 = Paint(glow); private var made = 0L
    private val flag by lazy { Flag() }

    /** [t] em segundos move os animados. [veiled] escurece atrás do texto. */
    fun draw(c: Canvas, w: Float, h: Float, t: Float = 0f, veiled: Boolean = true) {
        if (w < 1 || h < 1) return
        when (back) { CardBack.CHAINS -> { c.drawColor(0xFF121317.toInt()); light(c, w, h, 0.62f); chains(c, w, h, t) }; CardBack.FLAG -> flag.draw(c, w, h, t); else -> { cover(c, w, h); if (back == CardBack.CARBON) light(c, w, h, 0.5f) } }
        if (veiled) veil(c, w, h)
    }
    /** Só o escurecido do texto, para quando a cena é um vídeo por cima da imagem parada. */
    fun veil(c: Canvas, w: Float, h: Float) {
        val key = (w.toRawBits().toLong() shl 32) or (h.toRawBits().toLong() and 0xFFFFFFFFL)
        if (made != key) { made = key
            val l = look(back); val v = l.veil and 0xFFFFFF
            fun a(x: Float) = ((x * 255).toInt() shl 24) or v
            veil.shader = LinearGradient(0f, 0f, w, h * 0.18f, intArrayOf(a(l.near), a((l.near + l.far) / 2), a(l.far)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            foot.shader = if (l.deep) LinearGradient(0f, h, 0f, h * 0.18f, intArrayOf(0xE6000000.toInt() or v, 0xCC000000.toInt() or v, 0x60000000 or v, v), floatArrayOf(0f, 0.38f, 0.72f, 1f), Shader.TileMode.CLAMP)
            else LinearGradient(0f, h, 0f, h * 0.38f, 0x80000000.toInt(), 0, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w, h, veil); c.drawRect(0f, 0f, w, h, foot)
    }

    private fun cover(c: Canvas, w: Float, h: Float) {
        val b = pic ?: return; val k = max(w / b.width, h / b.height); val sw = (w / k).roundToInt().coerceAtMost(b.width); val sh = (h / k).roundToInt().coerceAtMost(b.height)
        from.set((b.width - sw) / 2, (b.height - sh) / 2, (b.width + sw) / 2, (b.height + sh) / 2); to.set(0f, 0f, w, h); c.drawBitmap(b, from, to, soft)
    }
    /** Luz na cor da pessoa, vinda de dois cantos. */
    private var lit = 0L
    private fun light(c: Canvas, w: Float, h: Float, k: Float) {
        val key = (w.toRawBits().toLong() shl 32) or (h.toRawBits().toLong() and 0xFFFFFFFFL); val r = hypot(w, h)
        if (lit != key) { lit = key; fun a(x: Float) = ((x * 255).toInt() shl 24) or (hue and 0xFFFFFF)
            glow.shader = RadialGradient(w, 0f, r * 0.8f, a(k), a(0f), Shader.TileMode.CLAMP); glow2.shader = RadialGradient(0f, h, r * 0.55f, a(k), a(0f), Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, w, h, glow); c.drawRect(0f, 0f, w, h, glow2)
    }

    private class Chain(val tile: Int, val x: Float, val y: Float, val angle: Float, val len: Float, val dir: Int, val off: Float)
    /** As medidas são da cena em 3D de onde as correntes saíram, com 6 x 4 unidades e o y para cima. */
    private val rig = listOf(Chain(4, -2.3f, 1.3f, 30f, 1.4868f, 1, 0.25f), Chain(3, -0.3f, -1.2f, 12f, 1.6284f, -1, 0.05f), Chain(2, 2.35f, -0.9f, 64f, 1.77f, 1, 0.35f), Chain(1, -1.5f, 0.5f, -52f, 2.1948f, -1, 0.15f), Chain(0, 0.9f, 0.2f, 38f, 2.832f, 1, 0f))
    private fun chains(c: Canvas, w: Float, h: Float, t: Float) {
        val k = max(w / 6f, h / 4f); val reach = hypot(w, h)
        for (n in rig) {
            val b = tiles[n.tile]; val len = n.len * k; val tall = len * b.height / b.width
            c.save(); c.translate(w / 2 + n.x * k, h / 2 - n.y * k); c.rotate(-n.angle)
            // Cada corrente anda no seu passo: a da frente mais rápido, como coisa perto passa mais rápido que coisa longe.
            val run = (((t * 0.16f * n.dir + n.off) % 1f) + 1f) % 1f * len; var x = run - (ceil(reach / len) + 1) * len
            while (x < reach) { to.set(x, -tall / 2, x + len + 0.6f, tall / 2); c.drawBitmap(b, null, to, soft); x += len }
            c.restore()
        }
    }

    /**
     * Bandeira quadriculada: um pano com ondas que correm. O xadrez vai numa malha reta e a luz em outra, com as colunas
     * deitadas ao longo das dobras: assim a sombra acompanha a dobra e sai lisa com poucos pontos.
     */
    private class Flag {
        private val cloth = FloatArray((NX + 1) * (NY + 1) * 2); private val folds = FloatArray((LX + 1) * (LY + 1) * 2); private val shade = IntArray((LX + 1) * (LY + 1)); private val shine = IntArray(shade.size)
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG); private val white = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
        private val checks = Bitmap.createBitmap(CW * CELL, CH * CELL, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b); val p = Paint(); for (y in 0 until CH) for (x in 0 until CW) { p.color = if ((x + y) % 2 == 0) 0xFFECEEF1.toInt() else 0xFF1A1B1F.toInt(); c.drawRect(x * CELL.toFloat(), y * CELL.toFloat(), (x + 1f) * CELL, (y + 1f) * CELL, p) }
        }
        private fun lean(y: Float) = (0.35f * y + 0.5f * sin(y * 0.8f)) / 1.15f
        private fun a(u: Float, t: Float) = u * 1.7825f - t * 1.9f
        private fun b(u: Float, y: Float, t: Float) = u * 3.795f + y * 0.9f + 1f - t * 3.1f
        private fun put(to: FloatArray, i: Int, x: Float, y: Float, t: Float, k: Float) { val u = x + lean(y); val a = a(u, t); val z = 0.42f * sin(a) + 0.13f * sin(b(u, y, t)); to[i * 2] = (x + 0.20f * cos(a) - z * 0.10f) * k; to[i * 2 + 1] = (y + z * 0.16f) * k }
        fun draw(c: Canvas, w: Float, h: Float, t: Float) {
            val k = max(w / 6f, h / 4f); val spanX = CW * 0.72f; val spanY = CH * 0.72f; var i = 0
            for (r in 0..NY) for (q in 0..NX) put(cloth, i++, (q / NX.toFloat() - 0.5f) * spanX, (r / NY.toFloat() - 0.5f) * spanY, t, k)
            i = 0
            for (r in 0..LY) { val y = (r / LY.toFloat() - 0.5f) * spanY; val off = lean(y); val by = (0.35f + 0.4f * cos(y * 0.8f)) / 1.15f
                for (q in 0..LX) {
                    val u = (q / LX.toFloat() - 0.5f) * (spanX + 3f); put(folds, i, u - off, y, t, k)
                    val da = 0.7487f * cos(a(u, t)); val db = 0.13f * cos(b(u, y, t)); val zx = da + 3.795f * db; val zy = (da + 3.795f * db) * by + 0.9f * db
                    val n = 1f / sqrt(zx * zx + zy * zy + 1f); val lamp = ((0.55f * zx + 0.45f * zy + 0.70f) * n).coerceIn(0f, 1f)
                    shade[i] = ((1f - (0.24f + 0.80f * lamp).coerceAtMost(1f)) * 255).toInt() shl 24
                    // Brilho de cetim, na faixa em que a onda vira para a luz.
                    shine[i++] = ((((0.30f * zx + 0.24f * zy + 0.92f) * n).coerceIn(0f, 1f).pow(26) * 0.34f * 255).toInt() shl 24) or 0xFFFFFF
                } }
            c.drawColor(0xFF0D0E11.toInt()); c.save(); c.translate(w / 2, h / 2); c.rotate(-14f)
            c.drawBitmapMesh(checks, NX, NY, cloth, 0, null, 0, paint); c.drawBitmapMesh(white, LX, LY, folds, 0, shade, 0, paint); c.drawBitmapMesh(white, LX, LY, folds, 0, shine, 0, paint); c.restore()
        }
        private companion object { const val CW = 13; const val CH = 10; const val CELL = 64; const val NX = 52; const val NY = 20; const val LX = 84; const val LY = 20 }
    }

    /** Véu atrás do texto, da esquerda para a direita, e a cor dos destaques. Sem [ink], vale a cor da pessoa. */
    class Look(val veil: Int, val near: Float, val far: Float, val ink: Int? = null, /** Cena clara embaixo: escurece mais atrás dos números. */ val deep: Boolean = false)

    companion object {
        fun look(b: CardBack) = when (b) {
            CardBack.PHOTO -> Look(0x060910, 0.62f, 0.06f); CardBack.CHAINS -> Look(0x05060A, 0.52f, 0f); CardBack.FLAG -> Look(0x05060A, 0.80f, 0.16f); CardBack.HEARTS -> Look(0x78043C, 0.70f, 0.20f, 0xFFFFC2DA.toInt())
            CardBack.CHROME -> Look(0x05060C, 0.66f, 0.24f); CardBack.CARBON -> Look(0x040509, 0.34f, 0f); CardBack.NUTS -> Look(0x08080A, 0.70f, 0.20f, 0xFFFFC56B.toInt()); CardBack.TRAILS -> Look(0x03040A, 0.45f, 0f, 0xFFFF8A6B.toInt())
            CardBack.RAIN -> Look(0x040610, 0.58f, 0.04f, 0xFFFFB070.toInt()); CardBack.RETRO -> Look(0x14022A, 0.50f, 0f, 0xFFFF8AD8.toInt()); CardBack.FLAMES -> Look(0x0A0202, 0.52f, 0f, 0xFFFFC04A.toInt()); CardBack.BALLS -> Look(0x050610, 0.56f, 0f)
            CardBack.DRIFT -> Look(0x04060F, 0.56f, 0.04f, 0xFFFFC53D.toInt(), true); CardBack.LANES -> Look(0, 0f, 0f)
        }
        private fun res(b: CardBack) = when (b) { CardBack.HEARTS -> R.drawable.card_hearts; CardBack.CHROME -> R.drawable.card_chrome; CardBack.CARBON -> R.drawable.card_carbon; CardBack.NUTS -> R.drawable.card_nuts; CardBack.TRAILS -> R.drawable.card_trails
            CardBack.RAIN -> R.drawable.card_rain; CardBack.RETRO -> R.drawable.card_retro; CardBack.FLAMES -> R.drawable.card_flames; CardBack.BALLS -> R.drawable.card_balls; CardBack.DRIFT -> R.drawable.card_drift; CardBack.LANES, CardBack.PHOTO, CardBack.CHAINS, CardBack.FLAG -> 0 }
        private val links = intArrayOf(R.drawable.card_chain_0, R.drawable.card_chain_1, R.drawable.card_chain_2, R.drawable.card_chain_3, R.drawable.card_chain_4)
        /** Fundos que são um vídeo. A imagem de [res] é o primeiro quadro: vale enquanto ele não abre, nas listas e no card enviado. */
        fun film(b: CardBack): Int? = if (b == CardBack.DRIFT) R.raw.card_drift else null
        /** Imagens já abertas, medidas em KB. */
        private val kept = object : LruCache<String, Bitmap>(20_000) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 }

        /** Abre o que o fundo precisa. Chame fora da tela. [small] é para listas e miniaturas. Devolve null quando vale o desenho padrão. */
        fun load(r: Resources, back: CardBack, hue: Int, scene: Bitmap?, small: Boolean = false): CardScene? {
            fun open(id: Int, half: Boolean, paint: Boolean = false): Bitmap {
                val key = "$id/$half/" + if (paint) hue else 0; kept[key]?.let { return it }
                val b = BitmapFactory.decodeResource(r, id, BitmapFactory.Options().apply { inScaled = false; inSampleSize = if (half) 2 else 1; inPreferredConfig = Bitmap.Config.ARGB_8888 })
                return (if (paint) dye(b, hue) else b).also { kept.put(key, it) }
            }
            return when (back) {
                CardBack.LANES -> null; CardBack.PHOTO -> scene?.let { CardScene(back, hue, it, emptyList()) }
                CardBack.CHAINS -> CardScene(back, hue, null, links.map { open(it, small) }); CardBack.FLAG -> CardScene(back, hue, null, emptyList())
                else -> CardScene(back, hue, open(res(back), small, back == CardBack.CHROME || back == CardBack.BALLS), emptyList())
            }
        }
        /** Pinta uma imagem cinza: sombra continua preta, brilho continua branco e o meio ganha a cor. */
        private fun dye(b: Bitmap, hue: Int): Bitmap {
            val hr = Color.red(hue); val hg = Color.green(hue); val hb = Color.blue(hue); val top = ((0.30f * hr + 0.59f * hg + 0.11f * hb) / 255f).coerceIn(0.05f, 1f)
            val map = IntArray(256) { i ->
                val l = i / 255f; val lift = ((l - top) / (1.0001f - top)).coerceIn(0f, 1f).pow(2.2f)
                fun f(x: Int) = (if (l <= top) x * l / top else x + (255 - x) * lift).toInt().coerceIn(0, 255)
                Color.rgb(f(hr), f(hg), f(hb))
            }
            val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); for (i in px.indices) px[i] = map[px[i] and 0xFF]
            return Bitmap.createBitmap(px, b.width, b.height, Bitmap.Config.ARGB_8888)
        }
    }
}
