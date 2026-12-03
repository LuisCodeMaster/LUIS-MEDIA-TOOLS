@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package br.com.luismedia.legendas.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import br.com.luismedia.legendas.core.Caption
import br.com.luismedia.legendas.core.CaptionStyle
import br.com.luismedia.legendas.core.Emoji
import br.com.luismedia.legendas.core.Project
import br.com.luismedia.legendas.core.Srt
import br.com.luismedia.legendas.core.normWord
import br.com.luismedia.legendas.render.CaptionRenderer
import com.google.common.collect.ImmutableList
import java.io.File

/** Sobreposicao da legenda em cada quadro, desenhada pelo mesmo renderizador da previa. */
class CaptionOverlay(
    private val renderer: CaptionRenderer,
    private val captions: List<Caption>,
    private val style: CaptionStyle,
    keywords: List<String>,
) : BitmapOverlay() {
    private val keys = keywords.map { normWord(it) }.toSet()
    private val plan = Emoji.plan(captions)
    private var width = 1080
    private var height = 1920
    private val bitmaps = arrayOfNulls<Bitmap>(2)
    private var cur = 0
    private var lastKey: String? = null

    override fun configure(videoSize: Size) {
        width = videoSize.width
        height = videoSize.height
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val t = presentationTimeUs / 1e6
        val key = renderer.stateKey(captions, style, t)
        val prev = bitmaps[cur]
        if (key == lastKey && prev != null) return prev
        // alterna entre dois bitmaps: um objeto novo faz o Media3 reenviar a imagem para a GPU
        cur = 1 - cur
        var bmp = bitmaps[cur]
        if (bmp == null || bmp.width != width || bmp.height != height) {
            bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmaps[cur] = bmp
        }
        bmp.eraseColor(0)
        renderer.draw(Canvas(bmp), width, height, t, captions, style, keys, plan)
        lastKey = key
        return bmp
    }
}

/** Exporta o video legendado (Media3 Transformer, aceleracao de hardware do celular). */
class Exporter(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null

    fun start(
        project: Project, renderer: CaptionRenderer, onProgress: (Float) -> Unit,
        onDone: (Uri) -> Unit, onError: (String) -> Unit,
    ) {
        val out = File(context.cacheDir, "export_${project.id}.mp4").apply { delete() }
        val (w, h) = outputSize(project)
        val presentation = if (project.vertical)
            Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        else Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)
        val overlay = CaptionOverlay(renderer, project.captions, project.style, project.keywords)
        val effects = Effects(listOf(), listOf(presentation, OverlayEffect(ImmutableList.of<TextureOverlay>(overlay))))
        val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(project.videoUri))).setEffects(effects).build()
        val composition = Composition.Builder(EditedMediaItemSequence(item))
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()

        val t = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    transformer = null
                    runCatching { saveToGallery(out, project.name) }
                        .onSuccess { onDone(it) }
                        .onFailure { onError("Não consegui salvar na galeria: ${it.message}") }
                    out.delete()
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    transformer = null
                    out.delete()
                    onError(exportException.message ?: "Falha na exportação.")
                }
            })
            .build()
        transformer = t
        t.start(composition, out.absolutePath)

        val holder = ProgressHolder()
        main.post(object : Runnable {
            override fun run() {
                val tr = transformer ?: return
                if (tr.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                main.postDelayed(this, 300)
            }
        })
    }

    fun cancel() {
        transformer?.cancel()
        transformer = null
    }

    private fun outputSize(p: Project): Pair<Int, Int> {
        if (p.vertical) return 1080 to 1920
        // mantem o formato do video, com o lado menor em ate 1080 (numeros pares)
        val short = minOf(p.width, p.height).coerceAtMost(1080).coerceAtLeast(2)
        val scale = short.toFloat() / minOf(p.width, p.height).coerceAtLeast(1)
        fun even(v: Float) = (v.toInt() / 2) * 2
        return even(p.width * scale) to even(p.height * scale)
    }

    private fun saveToGallery(file: File, name: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${safe(name)}_legendado_${System.currentTimeMillis() / 1000}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LUIS Legendas")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("sem acesso à galeria")
        resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    companion object {
        fun safe(name: String) = name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "video" }

        /** Salva o .srt em Downloads/LUIS Legendas e devolve o endereco. */
        fun saveSrt(context: Context, project: Project): Uri {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "${safe(project.name)}.srt")
                put(MediaStore.Downloads.MIME_TYPE, "application/x-subrip")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/LUIS Legendas")
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("sem acesso a Downloads")
            resolver.openOutputStream(uri)!!.use { it.write(Srt.build(project.captions).toByteArray()) }
            return uri
        }
    }
}
