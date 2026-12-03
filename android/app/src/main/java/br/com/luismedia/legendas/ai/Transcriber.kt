package br.com.luismedia.legendas.ai

import android.content.Context
import android.net.Uri
import br.com.luismedia.legendas.core.Sync
import br.com.luismedia.legendas.core.Word
import br.com.luismedia.legendas.media.AudioDecoder
import java.io.File

/** Video -> palavras com tempo, tudo no aparelho. */
object Transcriber {

    data class Result(val words: List<Word>, val envelope: FloatArray)

    /** [onStage] recebe a etapa e o progresso total (0..1). */
    fun run(context: Context, uri: Uri, model: File, language: String, onStage: (String, Float) -> Unit): Result {
        onStage("Lendo o áudio do vídeo", 0f)
        val pcm = AudioDecoder.decode(context, uri) { onStage("Lendo o áudio do vídeo", it * 0.12f) }
        require(pcm.isNotEmpty()) { "Não encontrei áudio neste vídeo." }
        val env = Sync.envelope(pcm)

        onStage("Carregando a IA", 0.13f)
        val ctx = WhisperLib.init(model.absolutePath)
        require(ctx != 0L) { "Não consegui abrir o modelo de IA. Apague e baixe de novo." }
        try {
            onStage("Transcrevendo", 0.15f)
            val cores = Runtime.getRuntime().availableProcessors()
            val threads = (cores - 2).coerceIn(4, 8)
            val bytes = WhisperLib.transcribe(ctx, pcm, language, null, threads) { p ->
                onStage("Transcrevendo", 0.15f + 0.82f * p / 100f)
            } ?: error("A transcrição foi cancelada ou falhou.")
            onStage("Montando as legendas", 0.98f)
            return Result(Sync.snapWords(parse(String(bytes, Charsets.UTF_8)), env), env)
        } finally {
            WhisperLib.free(ctx)
        }
    }

    private val noise = Regex("^[\\[(].*[\\])]$")  // [Música], (risos)...

    fun parse(raw: String): List<Word> = raw.lineSequence().mapNotNull { line ->
        val p = line.split('\t', limit = 3)
        if (p.size < 3) return@mapNotNull null
        val text = p[2].trim()
        if (text.isEmpty() || noise.matches(text)) return@mapNotNull null
        val t0 = p[0].toLongOrNull() ?: return@mapNotNull null
        val t1 = p[1].toLongOrNull() ?: return@mapNotNull null
        Word(t0 / 100.0, maxOf(t1, t0 + 1) / 100.0, text)
    }.toList()
}
