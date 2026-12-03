package br.com.luismedia.legendas.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import br.com.luismedia.legendas.core.Caption
import br.com.luismedia.legendas.core.CaptionStyle
import br.com.luismedia.legendas.core.normWord
import kotlin.math.min
import kotlin.math.pow

/**
 * Desenha a legenda de um instante num Canvas do tamanho do video final.
 * Usado na previa (por cima do player) e na exportacao (sobreposto a cada quadro), entao o
 * que se ve na previa e exatamente o que sai no video.
 */
class CaptionRenderer(private val assets: AssetManager) {

    private val typefaces = HashMap<String, Typeface>()
    private val emojis = HashMap<String, Bitmap?>()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun typeface(name: String): Typeface = typefaces.getOrPut(name) {
        val file = FONT_FILES[name]
        if (file != null) runCatching { Typeface.createFromAsset(assets, "fonts/$file") }.getOrDefault(Typeface.DEFAULT_BOLD)
        else Typeface.DEFAULT_BOLD
    }

    private fun emoji(code: String): Bitmap? = emojis.getOrPut(code) {
        runCatching { assets.open("emoji/$code.png").use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }

    /** Indice da legenda na tela em [t] (ou -1). */
    fun activeIndex(captions: List<Caption>, t: Double): Int {
        var lo = 0
        var hi = captions.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = captions[mid]
            when {
                t < c.start -> hi = mid - 1
                t >= c.end -> lo = mid + 1
                else -> return mid
            }
        }
        return -1
    }

    /**
     * Chave do que esta na tela: se nao mudou, a exportacao reaproveita o quadro anterior
     * (nao redesenha nem reenvia a imagem para a GPU).
     */
    fun stateKey(captions: List<Caption>, style: CaptionStyle, t: Double): String {
        val i = activeIndex(captions, t)
        if (i < 0) return "-"
        val c = captions[i]
        val dt = (t - c.start) * 1000
        val anim = if (dt < 700) (dt / 16).toInt().toString() else "s"
        return "$i|${activeWord(c, t)}|$anim"
    }

    private fun activeWord(c: Caption, t: Double): Int {
        if (c.words.isEmpty()) return -1
        var k = -1
        for ((i, w) in c.words.withIndex()) if (w.start <= t) k = i
        return k
    }

    fun draw(
        canvas: Canvas, w: Int, h: Int, t: Double, captions: List<Caption>, style: CaptionStyle,
        keywords: Set<String>, emojiPlan: Map<Int, String>,
    ) {
        val idx = activeIndex(captions, t)
        if (idx < 0) return
        val cap = captions[idx]
        val landscape = w > h
        val base = min(w, h).toFloat()
        val fontPx = style.size / 100f * base * (if (landscape) 0.62f else 1f)
        val ref = base / 1080f
        val dt = ((t - cap.start) * 1000).toFloat()
        val durMs = ((cap.end - cap.start) * 1000).toFloat().coerceAtLeast(1f)

        val shown = if (style.uppercase) cap.text.uppercase() else cap.text
        val lines = shown.split('\n').map { l -> l.split(' ').filter { it.isNotEmpty() } }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return
        val tokens = lines.flatten()
        val wordsMatch = cap.words.size == tokens.size
        val active = if (wordsMatch) activeWord(cap, t) else
            ((t - cap.start) / (cap.end - cap.start) * tokens.size).toInt().coerceIn(0, tokens.size - 1)

        text.typeface = typeface(style.font)
        text.textSize = fontPx
        val space = text.measureText(" ")
        val isKey = BooleanArray(tokens.size) { style.keywords && normWord(tokens[it]) in keywords }
        val scales = FloatArray(tokens.size) { if (isKey[it]) style.keywordScale / 100f else 1f }
        val widths = FloatArray(tokens.size) {
            text.textSize = fontPx * scales[it]
            text.measureText(tokens[it])
        }
        text.textSize = fontPx
        val lineH = fontPx * 1.18f
        val blockH = lineH * lines.size
        val cx = if (style.position == "custom") style.posX / 100f * w else w / 2f
        val cy = when (style.position) {
            "top" -> style.margin / 100f * h + blockH / 2
            "middle" -> h / 2f
            "custom" -> style.posY / 100f * h
            else -> h - style.margin / 100f * h - blockH / 2
        }

        // animacao de entrada
        var alpha = 1f
        var scale = 1f
        var dy = 0f
        var visibleChars = Int.MAX_VALUE
        when (style.animation) {
            "fade" -> alpha = clamp(dt / 150f)
            "pop" -> scale = when {
                dt < 120 -> lerp(0.6f, 1.08f, dt / 120f)
                dt < 200 -> lerp(1.08f, 1f, (dt - 120) / 80f)
                else -> 1f
            }
            "bounce" -> {
                dy = -(1 - easeOutBounce(clamp(dt / 380f))) * fontPx * 0.9f
                alpha = clamp(dt / 80f)
            }
            "slide" -> {
                dy = (1 - easeOutCubic(clamp(dt / 260f))) * fontPx * 1.1f
                alpha = clamp(dt / 180f)
            }
            "typewriter" -> {
                val total = tokens.sumOf { it.length }
                visibleChars = (total * clamp(dt / min(450f, durMs * 0.6f))).toInt()
            }
        }

        canvas.save()
        canvas.translate(0f, dy)
        canvas.scale(scale, scale, cx, cy)

        val baseColor = parse(if (style.altColors && idx % 2 == 1) style.color2 else style.color)
        val top = cy - blockH / 2
        var tokenIdx = 0
        var charsLeft = visibleChars
        for ((li, line) in lines.withIndex()) {
            var lineW = 0f
            for (k in line.indices) lineW += widths[tokenIdx + k] + if (k > 0) space else 0f
            val lineTop = top + li * lineH
            val baseline = lineTop + lineH * 0.5f - (text.descent() + text.ascent()) / 2
            var x = cx - lineW / 2

            if (style.box) {
                val pad = fontPx * 0.28f
                fill.shader = null
                fill.color = withAlpha(parse(style.boxColor), style.boxOpacity * alpha)
                rect.set(x - pad, lineTop - pad * 0.15f, x + lineW + pad, lineTop + lineH + pad * 0.15f)
                canvas.drawRoundRect(rect, fontPx * 0.22f, fontPx * 0.22f, fill)
            }

            for (k in line.indices) {
                val ti = tokenIdx + k
                if (k > 0) x += space
                var word = line[k]
                if (charsLeft <= 0) break
                if (charsLeft < word.length) word = word.substring(0, charsLeft)
                charsLeft -= line[k].length
                val hidden = style.highlight == "reveal" && active >= 0 && ti > active ||
                    style.highlight == "reveal" && active < 0
                val isActive = ti == active
                var color = baseColor
                if (isKey[ti]) color = parse(style.keywordColor)
                if (isActive && style.highlight in setOf("color", "pop")) color = parse(style.highlightColor)
                val sz = fontPx * scales[ti]
                val tokenScale = if (isActive && style.highlight == "pop") 1.12f else 1f
                val wordW = widths[ti]

                if (!hidden) {
                    canvas.save()
                    canvas.scale(tokenScale, tokenScale, x + wordW / 2, lineTop + lineH / 2)
                    if (isActive && style.highlight == "box") {
                        val pad = fontPx * 0.13f
                        fill.shader = null
                        fill.color = withAlpha(parse(style.highlightColor), alpha)
                        rect.set(x - pad, lineTop + lineH * 0.04f, x + wordW + pad, lineTop + lineH * 0.98f)
                        canvas.drawRoundRect(rect, fontPx * 0.18f, fontPx * 0.18f, fill)
                    }
                    drawWord(canvas, word, x, baseline, sz, ref, style, color, alpha, lineTop, lineH)
                    canvas.restore()
                }
                x += wordW
            }
            tokenIdx += line.size
        }
        canvas.restore()

        // emoji acima da legenda
        val code = if (style.emojis) emojiPlan[idx] else null
        val bmp = code?.let { emoji(it) }
        if (bmp != null) {
            val s = style.emojiSize / 100f * base * (if (landscape) 0.7f else 1f)
            val p = clamp(dt / 260f)
            val es = s * if (p < 1f) lerp(0.3f, 1f, easeOutBack(p)) else 1f
            val ey = top + dy - fontPx * 0.25f - es
            rect.set(cx - es / 2, ey, cx + es / 2, ey + es)
            fill.shader = null
            fill.color = Color.WHITE
            fill.alpha = (255 * clamp(dt / 120f)).toInt()
            canvas.drawBitmap(bmp, null, rect, fill)
            fill.alpha = 255
        }
    }

    private fun drawWord(
        canvas: Canvas, word: String, x: Float, baseline: Float, size: Float, ref: Float, style: CaptionStyle,
        color: Int, alpha: Float, lineTop: Float, lineH: Float,
    ) {
        val tf = typeface(style.font)
        // brilho neon: contorno desfocado
        if (style.glow > 0f) {
            stroke.typeface = tf
            stroke.textSize = size
            stroke.strokeWidth = (style.outline + style.glow) * 2f * ref
            stroke.color = withAlpha(parse(style.outlineColor), alpha)
            stroke.maskFilter = BlurMaskFilter(style.glow * 4f * ref + 1f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawText(word, x, baseline, stroke)
            stroke.maskFilter = null
        }
        if (style.shadow > 0f) {
            fill.shader = null
            fill.typeface = tf
            fill.textSize = size
            fill.color = withAlpha(Color.BLACK, 0.55f * alpha)
            val off = style.shadow * 2.2f * ref
            if (style.outline > 0f) {
                stroke.typeface = tf
                stroke.textSize = size
                stroke.strokeWidth = style.outline * 2f * ref
                stroke.color = fill.color
                canvas.drawText(word, x + off, baseline + off, stroke)
            }
            canvas.drawText(word, x + off, baseline + off, fill)
        }
        if (style.outline > 0f) {
            stroke.typeface = tf
            stroke.textSize = size
            stroke.strokeWidth = style.outline * 2f * ref
            stroke.color = withAlpha(parse(style.outlineColor), alpha)
            canvas.drawText(word, x, baseline, stroke)
        }
        text.typeface = tf
        text.textSize = size
        if (style.gradient) {
            text.shader = LinearGradient(0f, lineTop + lineH * 0.15f, 0f, lineTop + lineH * 0.9f,
                withAlpha(color, alpha), withAlpha(parse(style.gradientColor), alpha), Shader.TileMode.CLAMP)
            text.color = Color.WHITE
        } else {
            text.shader = null
            text.color = withAlpha(color, alpha)
        }
        canvas.drawText(word, x, baseline, text)
        text.shader = null
    }

    companion object {
        val FONT_FILES = mapOf(
            "Poppins" to "Poppins-Bold.ttf",
            "Poppins ExtraBold" to "Poppins-ExtraBold.ttf",
            "Poppins Black" to "Poppins-Black.ttf",
            "Anton" to "Anton-Regular.ttf",
            "Bebas Neue" to "BebasNeue-Regular.ttf",
            "Archivo Black" to "ArchivoBlack-Regular.ttf",
        )

        private val colorCache = HashMap<String, Int>()
        fun parse(hex: String): Int = colorCache.getOrPut(hex) {
            runCatching { Color.parseColor(hex) }.getOrDefault(Color.WHITE)
        }

        fun withAlpha(color: Int, a: Float): Int =
            Color.argb((Color.alpha(color) * a.coerceIn(0f, 1f)).toInt(), Color.red(color), Color.green(color),
                Color.blue(color))

        private fun clamp(v: Float) = v.coerceIn(0f, 1f)
        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * clamp(t)
        private fun easeOutCubic(t: Float) = 1 - (1 - t).pow(3)
        private fun easeOutBack(t: Float): Float {
            val c1 = 1.70158f
            val c3 = c1 + 1
            return 1 + c3 * (t - 1).pow(3) + c1 * (t - 1).pow(2)
        }

        private fun easeOutBounce(x: Float): Float {
            val n1 = 7.5625f
            val d1 = 2.75f
            return when {
                x < 1 / d1 -> n1 * x * x
                x < 2 / d1 -> { val y = x - 1.5f / d1; n1 * y * y + 0.75f }
                x < 2.5f / d1 -> { val y = x - 2.25f / d1; n1 * y * y + 0.9375f }
                else -> { val y = x - 2.625f / d1; n1 * y * y + 0.984375f }
            }
        }
    }
}
