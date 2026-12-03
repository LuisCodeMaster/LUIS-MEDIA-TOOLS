package br.com.luismedia.legendas.core

/** Regras de montagem dos blocos de legenda. */
data class Rules(
    val maxCharsLine: Int = 42,
    val maxBlockChars: Int = 70,
    val maxDuration: Double = 5.0,
    val naturalPause: Double = 0.5,
    val strongPause: Double = 0.8,
    val maxCps: Double = 17.0,
    val minDuration: Double = 0.8,
    val gap: Double = 0.08,
    val minWordsSplit: Int = 6,
    val maxWords: Int = 0,
)

object Paces {
    val labels = linkedMapOf(
        "rapido" to "Rápido",
        "padrao" to "Padrão",
        "devagar" to "Devagar",
    )
    val hints = mapOf(
        "rapido" to "troca junto com a fala, estilo redes",
        "padrao" to "o recomendado para aula",
        "devagar" to "mais tempo para ler",
    )

    fun rules(pace: String, vertical: Boolean, maxWords: Int = 0): Rules {
        val line = if (vertical) 22 else 42
        val base = when (pace) {
            "rapido" -> Rules(maxCharsLine = line, maxBlockChars = if (vertical) 24 else 40, maxDuration = 2.6,
                naturalPause = 0.3, strongPause = 0.5, maxCps = 24.0, minDuration = 0.5, minWordsSplit = 2)
            "devagar" -> Rules(maxCharsLine = line, maxBlockChars = if (vertical) 44 else 84, maxDuration = 6.5,
                naturalPause = 0.6, strongPause = 0.9, maxCps = 13.0, minDuration = 1.2)
            else -> Rules(maxCharsLine = line, maxBlockChars = if (vertical) 40 else 70)
        }
        return base.copy(maxWords = maxWords)
    }
}

object Segmenter {
    private val sentenceEnd = setOf('.', '!', '?', '…')
    private val clauseEnd = setOf(',', ';', ':')

    fun segment(words: List<Word>, r: Rules): List<Caption> {
        val ws = words.filter { it.text.isNotBlank() }.sortedBy { it.start }
        val blocks = ArrayList<List<Word>>()
        var cur = ArrayList<Word>()
        for (w in ws) {
            if (cur.isNotEmpty()) {
                val prev = cur.last()
                val gap = w.start - prev.end
                val last = prev.text.trim().lastOrNull()
                val len = cur.sumOf { it.text.trim().length + 1 } + w.text.trim().length
                val split = gap >= r.strongPause ||
                    (gap >= r.naturalPause && cur.size >= 3) ||
                    (last in sentenceEnd && cur.size >= 2) ||
                    (last in clauseEnd && cur.size >= r.minWordsSplit && len > r.maxBlockChars * 0.6) ||
                    (len > r.maxBlockChars && cur.size >= r.minWordsSplit) ||
                    (w.end - cur.first().start > r.maxDuration && cur.size >= 2) ||
                    (r.maxWords > 0 && cur.size >= r.maxWords)
                if (split) {
                    blocks += cur
                    cur = ArrayList()
                }
            }
            cur += w
        }
        if (cur.isNotEmpty()) blocks += cur

        val out = ArrayList<Caption>(blocks.size)
        for ((k, b) in blocks.withIndex()) {
            val text = wrap(b.joinToString(" ") { it.text.trim() }, r.maxCharsLine)
            val start = b.first().start
            val next = blocks.getOrNull(k + 1)?.first()?.start ?: Double.MAX_VALUE
            val reading = text.replace("\n", " ").length / r.maxCps
            var end = maxOf(b.last().end, start + maxOf(r.minDuration, reading))
            end = minOf(end, next - r.gap)
            end = maxOf(end, start + 0.2)
            out += Caption(start, end, text, b)
        }
        return out
    }

    /** Quebra em ate 2 linhas equilibradas. */
    fun wrap(text: String, maxCharsLine: Int): String {
        val t = text.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (t.length <= maxCharsLine) return t
        val words = t.split(' ')
        var best = t
        var bestScore = Int.MAX_VALUE
        for (i in 1 until words.size) {
            val a = words.subList(0, i).joinToString(" ")
            val b = words.subList(i, words.size).joinToString(" ")
            val score = maxOf(a.length, b.length) * 2 + kotlin.math.abs(a.length - b.length)
            if (score < bestScore) {
                bestScore = score
                best = "$a\n$b"
            }
        }
        return best
    }
}

object Sync {
    /** Volume (RMS 0..1) a cada 20 ms do audio 16 kHz. */
    fun envelope(samples: FloatArray, sampleRate: Int = 16000, rate: Int = 50): FloatArray {
        val hop = sampleRate / rate
        val n = samples.size / hop
        val out = FloatArray(n)
        for (i in 0 until n) {
            var acc = 0.0
            val o = i * hop
            for (j in 0 until hop) {
                val v = samples[o + j]
                acc += v * v
            }
            out[i] = (kotlin.math.sqrt(acc / hop) * 3.0).toFloat().coerceAtMost(1f)
        }
        return out
    }

    /** Empurra o inicio das palavras que comecam em silencio para onde a voz realmente sobe. */
    fun snapWords(words: List<Word>, env: FloatArray, rate: Int = 50): List<Word> {
        if (env.isEmpty() || words.isEmpty()) return words
        val vals = words.map { env[((it.start + it.end) / 2 * rate).toInt().coerceIn(0, env.size - 1)] }.sorted()
        val level = vals[vals.size / 2]
        if (level <= 0f) return words
        val thr = maxOf(0.015f, 0.3f * level)
        val out = ArrayList<Word>(words.size)
        for ((k, w) in words.withIndex()) {
            val gap = if (k == 0) 1.0 else w.start - out.last().end
            var start = w.start
            if (gap > 0.12 && w.end - w.start > 0.12 &&
                env[(w.start * rate).toInt().coerceIn(0, env.size - 1)] < thr
            ) {
                val lim = minOf(w.end - 0.05, w.start + 1.2)
                var i = (w.start * rate).toInt()
                while (i < env.size && i / rate.toDouble() <= lim) {
                    if (env[i] >= thr) {
                        start = maxOf(w.start, i / rate.toDouble() - 0.06)
                        break
                    }
                    i++
                }
            }
            out += w.copy(start = start)
        }
        return out
    }

    fun shift(captions: List<Caption>, delta: Double): List<Caption> = captions.map { c ->
        fun mv(t: Double) = maxOf(0.0, t + delta)
        c.copy(start = mv(c.start), end = maxOf(mv(c.end), mv(c.start) + 0.05),
            words = c.words.map { it.copy(start = mv(it.start), end = mv(it.end)) })
    }

    fun shiftWords(words: List<Word>, delta: Double): List<Word> =
        words.map { it.copy(start = maxOf(0.0, it.start + delta), end = maxOf(0.0, it.end + delta)) }
}

object Srt {
    private fun ts(t: Double): String {
        val ms = (t.coerceAtLeast(0.0) * 1000).toLong()
        return "%02d:%02d:%02d,%03d".format(ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000)
    }

    fun build(captions: List<Caption>): String = buildString {
        captions.forEachIndexed { i, c ->
            append(i + 1).append('\n')
            append(ts(c.start)).append(" --> ").append(ts(c.end)).append('\n')
            append(c.text).append("\n\n")
        }
    }
}
