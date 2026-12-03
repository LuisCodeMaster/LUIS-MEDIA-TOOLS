package br.com.luismedia.legendas.ai

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/** Modelos do Whisper (formato ggml do whisper.cpp), baixados uma vez e guardados no app. */
data class WhisperModel(val id: String, val label: String, val hint: String, val file: String, val sizeMb: Int)

object ModelManager {
    val models = listOf(
        WhisperModel("rapido", "Rápido", "bom para falas claras", "ggml-base-q5_1.bin", 57),
        WhisperModel("preciso", "Preciso", "recomendado", "ggml-small-q5_1.bin", 181),
        WhisperModel("maximo", "Máximo", "o mais preciso, mais lento", "ggml-large-v3-turbo-q5_0.bin", 547),
    )
    private const val BASE = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/"

    fun byId(id: String) = models.firstOrNull { it.id == id } ?: models[1]

    fun dir(context: Context) = File(context.filesDir, "modelos").apply { mkdirs() }

    fun file(context: Context, m: WhisperModel) = File(dir(context), m.file)

    fun isReady(context: Context, m: WhisperModel) = file(context, m).let { it.exists() && it.length() > 1_000_000 }

    /** Baixa com retomada (se a internet cair, continua de onde parou). */
    fun download(context: Context, m: WhisperModel, onProgress: (Float) -> Unit, isCancelled: () -> Boolean) {
        val dst = file(context, m)
        val part = File(dst.path + ".part")
        var url = URL(BASE + m.file)
        var redirects = 0
        while (true) {
            val have = if (part.exists()) part.length() else 0L
            val conn = url.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000
            conn.readTimeout = 30_000
            if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
            val code = conn.responseCode
            if (code in 300..399 && redirects < 8) {
                url = URL(url, conn.getHeaderField("Location"))
                redirects++
                conn.disconnect()
                continue
            }
            if (code != 200 && code != 206) {
                conn.disconnect()
                error("Falha ao baixar o modelo (HTTP $code). Verifique a internet.")
            }
            val resume = code == 206
            val total = (if (resume) have else 0L) + conn.contentLengthLong.coerceAtLeast(0)
            RandomAccessFile(part, "rw").use { raf ->
                if (!resume) raf.setLength(0)
                raf.seek(if (resume) have else 0L)
                var done = if (resume) have else 0L
                conn.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        if (isCancelled()) {
                            conn.disconnect()
                            return
                        }
                        val n = input.read(buf)
                        if (n < 0) break
                        raf.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
            conn.disconnect()
            break
        }
        if (!part.renameTo(dst)) error("Não consegui salvar o modelo.")
    }
}
