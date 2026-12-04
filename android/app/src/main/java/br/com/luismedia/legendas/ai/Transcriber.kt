package br.com.luismedia.legendas.ai

import android.content.Context
import android.net.Uri
import android.util.Log
import br.com.luismedia.legendas.core.Sync
import br.com.luismedia.legendas.core.Word
import br.com.luismedia.legendas.media.AudioDecoder
import java.io.File

/** Video -> palavras com tempo, tudo no aparelho. */
object Transcriber {
    private const val TAG = "LuisTranscriber"
    private const val RATE = AudioDecoder.RATE
    private const val ENV_RATE = 50

    data class Result(val words: List<Word>, val envelope: FloatArray)

    /** Andamento da transcricao para a tela. */
    data class Status(val stage: String, val progress: Float, val detail: String = "")

    @Volatile
    var cancelled = false

    /**
     * Transcreve em trechos de ate ~30 s cortados nas pausas (onde o volume e menor):
     * o progresso anda trecho a trecho, da para cancelar a qualquer momento e trechos so de
     * silencio sao pulados (evita a IA "inventar" frases no silencio).
     */
    fun run(context: Context, uri: Uri, model: File, language: String, onStatus: (Status) -> Unit): Result {
        cancelled = false
        Trace.add("modelo ${model.name} (${model.length() / 1_000_000} MB), idioma $language")
        onStatus(Status("Lendo o áudio do vídeo", 0f))
        val pcm = AudioDecoder.decode(context, uri) { onStatus(Status("Lendo o áudio do vídeo", it * 0.1f)) }
        require(pcm.isNotEmpty()) { "Não encontrei áudio neste vídeo." }
        var peak = 0f
        var bad = 0
        for (v in pcm) {
            if (v.isNaN()) bad++ else peak = maxOf(peak, kotlin.math.abs(v))
        }
        Log.i(TAG, "audio ${"%.1f".format(pcm.size / RATE.toDouble())} s, pico ${"%.3f".format(peak)}, NaN $bad")
        require(bad == 0) { "O áudio deste vídeo veio corrompido na leitura (formato não suportado)." }
        require(peak > 0.002f) { "O áudio deste vídeo está mudo." }
        diag = "áudio ${"%.1f".format(pcm.size / RATE.toDouble())} s · pico ${"%.2f".format(peak)}"
        Trace.add("áudio lido: ${"%.1f".format(pcm.size / RATE.toDouble())} s, pico ${"%.3f".format(peak)}")
        val env = Sync.envelope(pcm)
        val chunks = plan(env, pcm.size)

        Trace.add("${chunks.size} trecho(s)")
        onStatus(Status("Carregando a IA", 0.11f))
        val ctx = WhisperLib.init(model.absolutePath)
        Trace.add(if (ctx != 0L) "IA carregada" else "IA NÃO carregou")
        require(ctx != 0L) { "Não consegui abrir o modelo de IA. Apague o app e instale de novo, ou escolha outra precisão." }
        val threads = CpuInfo.fastCores()
        val sys = runCatching { WhisperLib.systemInfo() }.getOrDefault("")
        Log.i(TAG, "threads=$threads $sys")
        Trace.add("threads $threads · núcleos ${CpuInfo.describe()}")
        Trace.add("cpu: ${sys.trim()}")
        diag += " · $threads núcleos" + (if ("DOTPROD = 1" in sys) " · DOTPROD" else "") +
            (if ("NEON = 1" in sys) " · NEON" else "")
        try {
            val words = ArrayList<Word>()
            val started = System.nanoTime()
            val total = pcm.size.toDouble()
            for ((i, c) in chunks.withIndex()) {
                if (cancelled) error("Cancelado.")
                val done = c.first / total
                val elapsed = (System.nanoTime() - started) / 1e9
                val eta = if (done > 0.02) elapsed / done * (1 - done) else -1.0
                onStatus(Status("Transcrevendo", 0.12f + 0.86f * done.toFloat(),
                    "Trecho ${i + 1} de ${chunks.size}" + if (eta > 0) " · falta ${fmtEta(eta)}" else ""))
                if (silent(env, c)) {
                    Trace.add("trecho ${i + 1}: silêncio, pulado")
                    continue
                }
                Trace.add("trecho ${i + 1}: ${"%.1f".format((c.last - c.first) / RATE.toDouble())} s → IA")
                val prompt = words.takeLast(20).joinToString(" ") { it.text.trim() }.ifBlank { null }
                val label = "Trecho ${i + 1} de ${chunks.size}"
                val base = 0.12f + 0.86f * done.toFloat()
                val bytes = transcribeChunk(ctx, pcm.copyOfRange(c.first, c.last + 1), language, prompt, threads) { live ->
                    onStatus(Status("Transcrevendo", base, "$label · $live"))
                } ?: if (cancelled) error("Cancelado.") else continue
                Trace.add("trecho ${i + 1}: pronto")
                val offset = c.first / RATE.toDouble()
                parse(String(bytes, Charsets.UTF_8)).forEach {
                    words += it.copy(start = it.start + offset, end = it.end + offset)
                }
            }
            val secs = (System.nanoTime() - started) / 1e9
            Trace.add("${words.size} palavras em ${"%.1f".format(secs)} s")
            Log.i(TAG, "audio=${"%.1f".format(total / RATE)}s em ${"%.1f".format(secs)}s, ${words.size} palavras")
            onStatus(Status("Montando as legendas", 0.99f))
            return Result(Sync.snapWords(words, env), env)
        } finally {
            WhisperLib.free(ctx)
        }
    }

    /** Texto curto com o que foi lido (aparece na tela de erro para diagnostico). */
    @Volatile
    var diag = ""

    private const val CHUNK_TIMEOUT_S = 240.0

    /**
     * Um trecho, com o andamento ao vivo: segundos passando e as palavras reconhecidas.
     * Se passar de [CHUNK_TIMEOUT_S] para um trecho de 30 s, algo esta errado: para e avisa.
     */
    private fun transcribeChunk(
        ctx: Long, pcm: FloatArray, language: String, prompt: String?, threads: Int, onLive: (String) -> Unit,
    ): ByteArray? {
        val t0 = System.nanoTime()
        var count = 0
        var last = ""
        var timedOut = false
        val ticker = Thread {
            try {
                while (true) {
                    Thread.sleep(500)
                    val secs = (System.nanoTime() - t0) / 1e9
                    onLive(if (count == 0) "IA ${runCatching { WhisperLib.status() }.getOrDefault("")} · ${secs.toInt()} s"
                        else "$count palavras · “${last.trim()}” · ${secs.toInt()} s")
                    if (secs > CHUNK_TIMEOUT_S) {
                        timedOut = true
                        runCatching { WhisperLib.cancel() }
                        return@Thread
                    }
                }
            } catch (_: InterruptedException) {
            }
        }.apply { isDaemon = true; start() }
        try {
            val out = WhisperLib.transcribe(ctx, pcm, language, prompt, threads, object : WhisperLib.ProgressListener {
                override fun onProgress(percent: Int) {}
                override fun onSegment(n: Int, text: ByteArray) {
                    last = String(text, Charsets.UTF_8)
                    count = n
                }
            })
            if (timedOut) error("A IA passou de ${CHUNK_TIMEOUT_S.toInt() / 60} minutos num trecho de 30 s e foi parada. " +
                "Tente a precisão “Rápido” e me mande esta tela. ($diag)")
            return out
        } finally {
            ticker.interrupt()
        }
    }

    fun cancel() {
        cancelled = true
        runCatching { WhisperLib.cancel() }
    }

    /** Pontos de corte: trechos de 20 a 29,5 s terminando no ponto mais silencioso. */
    fun plan(env: FloatArray, n: Int): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = 0
        val hop = RATE / ENV_RATE
        while (start < n) {
            val maxEnd = start + (29.5 * RATE).toInt()
            if (maxEnd >= n) {
                out += start until n
                break
            }
            val from = (start + 20 * RATE) / hop
            val to = (maxEnd / hop).coerceAtMost(env.size - 1)
            var best = to
            var bestV = Float.MAX_VALUE
            for (i in from..to) {
                // media de 0,2 s em volta: evita cortar no meio de uma palavra
                var s = 0f
                for (k in -5..5) s += env.getOrElse(i + k) { 0f }
                if (s < bestV) {
                    bestV = s
                    best = i
                }
            }
            val end = (best * hop).coerceIn(start + RATE, n)
            out += start until end
            start = end
        }
        return out
    }

    private fun silent(env: FloatArray, c: IntRange): Boolean {
        val hop = RATE / ENV_RATE
        val a = c.first / hop
        val b = (c.last / hop).coerceAtMost(env.size)
        if (b <= a) return true
        val vals = env.copyOfRange(a, b).sorted()
        return vals[(vals.size * 0.95).toInt().coerceAtMost(vals.size - 1)] < 0.03f
    }

    private fun fmtEta(s: Double): String = if (s < 60) "${s.toInt()} s" else "${(s / 60).toInt()} min ${(s % 60).toInt()} s"

    private val noise = Regex("^[\\[(*].*[\\])*]$")  // [Música], (risos), *aplausos*
    // frases que o Whisper "inventa" em silencio ou no fim de video em portugues
    private val hallucinations = listOf("amara.org", "legendas pela comunidade", "inscreva-se no canal",
        "obrigado por assistir")

    fun parse(raw: String): List<Word> {
        val words = raw.lineSequence().mapNotNull { line ->
            val p = line.split('\t', limit = 3)
            if (p.size < 3) return@mapNotNull null
            val text = p[2].trim()
            if (text.isEmpty() || noise.matches(text)) return@mapNotNull null
            val t0 = p[0].toLongOrNull() ?: return@mapNotNull null
            val t1 = p[1].toLongOrNull() ?: return@mapNotNull null
            Word(t0 / 100.0, maxOf(t1, t0 + 1) / 100.0, text)
        }.toList()
        val joined = words.joinToString(" ") { it.text }.lowercase()
        return if (hallucinations.any { it in joined } && words.size < 12) emptyList() else words
    }
}

/** Nucleos rapidos do processador: no ggml, usar os nucleos lentos junto deixa tudo mais lento. */
object CpuInfo {
    fun fastCores(): Int {
        val freqs = (0 until Runtime.getRuntime().availableProcessors()).mapNotNull { i ->
            runCatching {
                File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
            }.getOrNull()
        }
        if (freqs.isEmpty()) return (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val top = freqs.max()
        // no maximo 4: em celulares com nucleos de tamanhos diferentes, threads demais
        // fazem os rapidos ficarem esperando os lentos
        return freqs.count { it >= top * 0.8 }.coerceIn(2, 4)
    }

    fun describe(): String = (0 until Runtime.getRuntime().availableProcessors()).joinToString(" ") { i ->
        runCatching {
            (File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() / 1000).toString()
        }.getOrDefault("?")
    } + " MHz"
}
