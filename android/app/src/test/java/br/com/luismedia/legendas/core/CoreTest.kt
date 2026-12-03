package br.com.luismedia.legendas.core

import br.com.luismedia.legendas.ai.Transcriber
import br.com.luismedia.legendas.media.Resampler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class CoreTest {
    private fun words(spec: String): List<Word> {
        var t = 0.0
        val out = ArrayList<Word>()
        for (tok in spec.split(' ')) {
            if (tok.startsWith("|")) {
                t += tok.drop(1).toDouble()
                continue
            }
            out += Word(t, t + 0.3, tok)
            t += 0.35
        }
        return out
    }

    @Test
    fun segmentsOnPausesAndSentences() {
        val caps = Segmenter.segment(words("Olá turma. Hoje vamos |1.0 aprender funções"), Paces.rules("padrao", false))
        assertEquals(listOf("Olá turma.", "Hoje vamos", "aprender funções"), caps.map { it.text })
        caps.zipWithNext().forEach { (a, b) -> assertTrue(a.end <= b.start) }
    }

    @Test
    fun fastPaceMakesShortBlocks() {
        val ws = words((1..30).joinToString(" ") { "palavra$it" })
        val fast = Segmenter.segment(ws, Paces.rules("rapido", true))
        val normal = Segmenter.segment(ws, Paces.rules("padrao", true))
        assertTrue(fast.size > normal.size)
        assertTrue(fast.all { it.end - it.start <= 2.7 })
        assertTrue(fast.all { c -> c.text.split('\n').all { it.length <= 24 } })
    }

    @Test
    fun maxWordsPerCaption() {
        val caps = Segmenter.segment(words("um dois tres quatro cinco seis sete"), Paces.rules("padrao", true, maxWords = 3))
        assertTrue(caps.all { it.words.size <= 3 })
    }

    @Test
    fun wrapBalancesTwoLines() {
        val t = Segmenter.wrap("esta frase tem que ser quebrada em duas linhas equilibradas", 30)
        val lines = t.split('\n')
        assertEquals(2, lines.size)
        assertTrue(abs(lines[0].length - lines[1].length) <= 8)
    }

    @Test
    fun editingKeepsWordsForNewPace() {
        var p = Project("x", "content://v", "v", 10.0, 1080, 1920, words = words("Olá wisper turma"))
        p = Editing.rebuild(p)
        p = Editing.setCaptionText(p, 0, "Olá Whisper turma")
        assertEquals("Olá Whisper turma", p.captions[0].text)
        p = Editing.rebuild(p.copy(pace = "rapido"))
        assertTrue(p.words.any { it.text == "Whisper" })
        val moved = Editing.shift(p, 0.1)
        assertEquals(p.captions[0].start + 0.1, moved.captions[0].start, 1e-9)
        assertEquals(0.1, moved.syncOffset, 1e-9)
    }

    @Test
    fun srtFormat() {
        val s = Srt.build(listOf(Caption(1.5, 3.25, "Olá\nturma")))
        assertEquals("1\n00:00:01,500 --> 00:00:03,250\nOlá\nturma\n\n", s)
    }

    @Test
    fun emojiPlanRespectsGap() {
        val caps = listOf(Caption(0.0, 1.0, "muito dinheiro"), Caption(1.2, 2.0, "mais dinheiro"),
            Caption(5.0, 6.0, "tenho uma ideia"))
        assertEquals(mapOf(0 to "1f4b0", 2 to "1f4a1"), Emoji.plan(caps))
        assertEquals("funcoes", normWord("Funções!"))
    }

    @Test
    fun snapMovesEarlyWordToVoice() {
        val env = FloatArray(500)
        for (i in 125 until 200) env[i] = 0.6f   // voz de 2,5 s a 4 s
        for (i in 10 until 60) env[i] = 0.6f
        val ws = listOf(Word(0.2, 1.1, "oi"), Word(2.0, 2.9, "hoje"))
        val out = Sync.snapWords(ws, env)
        assertEquals(0.2, out[0].start, 1e-9)
        assertEquals(2.44, out[1].start, 0.03)
    }

    @Test
    fun resamplerKeepsLengthAndTone() {
        val src = 48000
        val n = src * 2
        val x = FloatArray(n) { (0.5 * sin(2 * PI * 440 * it / src)).toFloat() }
        val r = Resampler(src, 16000)
        r.push(x.copyOfRange(0, 30000), 30000)
        r.push(x.copyOfRange(30000, n), n - 30000)
        val y = r.finish()
        assertEquals(32000.0, y.size.toDouble(), 3.0)
        var acc = 0.0
        for (i in 2000 until 30000) acc += y[i] * y[i]
        val rms = kotlin.math.sqrt(acc / 28000)
        assertEquals(0.3536, rms, 0.02)   // 0,5 / raiz(2)
        val r2 = Resampler(44100, 16000)
        r2.pushSilence(4410)
        val y2 = r2.finish()
        assertEquals(1600.0, y2.size.toDouble(), 3.0)
    }

    @Test
    fun parsesWhisperOutput() {
        val w = Transcriber.parse("0\t35\t Olá\n35\t80\t turma.\n80\t90\t[Música]\n")
        assertEquals(listOf("Olá", "turma."), w.map { it.text })
        assertEquals(0.35, w[1].start, 1e-9)
        assertFalse(w.any { it.text.startsWith("[") })
    }

    @Test
    fun chunksCutAtQuietestPoint() {
        val rate = 16000
        val n = rate * 70
        val env = FloatArray(n / 320) { 0.5f }
        for (i in 1250 until 1265) env[i] = 0f   // pausa em 25 s
        val chunks = Transcriber.plan(env, n)
        assertEquals(25.0, chunks[0].last / rate.toDouble(), 0.2)
        assertEquals(n - 1, chunks.last().last)
        chunks.zipWithNext().forEach { (a, b) -> assertEquals(a.last + 1, b.first) }
        assertTrue(chunks.all { it.last - it.first <= 29.5 * rate })
    }

    @Test
    fun dropsWhisperHallucinationOnSilence() {
        assertTrue(Transcriber.parse("0\t50\t Legendas\n50\t90\t pela\n90\t100\t comunidade\n100\t150\t Amara.org\n").isEmpty())
    }
}
