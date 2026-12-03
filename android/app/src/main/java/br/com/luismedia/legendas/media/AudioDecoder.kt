package br.com.luismedia.legendas.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Le o audio do video e devolve PCM mono 16 kHz em float (o formato do Whisper).
 *
 * Se o audio comecar depois da imagem dentro do arquivo (comum em video de celular), completa
 * o inicio com silencio: assim o tempo das legendas bate com o video. (Mesmo defeito que foi
 * corrigido na versao 1.5.1 do app de PC.)
 */
object AudioDecoder {
    const val RATE = 16000

    fun decode(context: Context, uri: Uri, onProgress: (Float) -> Unit = {}): FloatArray {
        val ex = MediaExtractor()
        ex.setDataSource(context, uri, null)
        var audio = -1
        var video = -1
        for (i in 0 until ex.trackCount) {
            val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (audio < 0 && mime.startsWith("audio/")) audio = i
            if (video < 0 && mime.startsWith("video/")) video = i
        }
        require(audio >= 0) { "Este vídeo não tem áudio." }

        var videoFirst = Long.MAX_VALUE
        if (video >= 0) {
            ex.selectTrack(video)
            videoFirst = ex.sampleTime.coerceAtLeast(0)
            ex.unselectTrack(video)
        }
        ex.selectTrack(audio)
        ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val fmt = ex.getTrackFormat(audio)
        val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()

        var srcRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false
        var resampler: Resampler? = null
        var firstPts = -1L
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var mono = FloatArray(0)
        try {
            while (true) {
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                            if (durUs > 0) onProgress((ex.sampleTime.toFloat() / durUs).coerceIn(0f, 1f))
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    srcRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (oi >= 0) {
                    val out = codec.getOutputBuffer(oi)!!.order(ByteOrder.nativeOrder())
                    if (info.size > 0) {
                        val rs = resampler ?: Resampler(srcRate, RATE).also { resampler = it }
                        if (firstPts < 0) {
                            firstPts = info.presentationTimeUs
                            val lead = firstPts - minOf(videoFirst, firstPts)
                            if (lead > 20_000) rs.pushSilence((lead / 1e6 * srcRate).toInt())
                        }
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        val frames: Int
                        if (floatPcm) {
                            val fb = out.asFloatBuffer()
                            frames = fb.remaining() / channels
                            if (mono.size < frames) mono = FloatArray(frames)
                            for (f in 0 until frames) {
                                var acc = 0f
                                for (c in 0 until channels) acc += fb.get()
                                mono[f] = acc / channels
                            }
                        } else {
                            val sb = out.asShortBuffer()
                            frames = sb.remaining() / channels
                            if (mono.size < frames) mono = FloatArray(frames)
                            for (f in 0 until frames) {
                                var acc = 0f
                                for (c in 0 until channels) acc += sb.get() / 32768f
                                mono[f] = acc / channels
                            }
                        }
                        rs.push(mono, frames)
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            codec.stop()
            codec.release()
            ex.release()
        }
        return resampler?.finish() ?: FloatArray(0)
    }
}

/** Reamostragem com filtro sinc janelado (tabela polifasica), em fluxo para nao estourar a memoria. */
class Resampler(private val srcRate: Int, private val dstRate: Int) {
    private val step = srcRate.toDouble() / dstRate
    private val cutoff = minOf(1.0, dstRate.toDouble() / srcRate) * 0.92
    private val radius = ceil(10 / cutoff).toInt()
    private val phases = 128
    private val table = Array(phases) { p ->
        val frac = p.toDouble() / phases
        FloatArray(2 * radius) { k ->
            val x = (k - radius + 1) - frac  // distancia da amostra ate o ponto
            val win = 0.5 + 0.5 * cos(PI * x / radius)
            val sinc = if (x == 0.0) 1.0 else sin(PI * cutoff * x) / (PI * cutoff * x)
            (cutoff * sinc * win).toFloat()
        }
    }
    private var buf = FloatArray(1 shl 16)
    private var len = 0
    private var bufStart = 0L          // indice absoluto de buf[0]
    private var pos = 0.0              // posicao absoluta (em amostras de origem) da proxima saida
    private var out = FloatArray(1 shl 20)
    private var outLen = 0

    fun pushSilence(n: Int) {
        if (n > 0) push(FloatArray(n), n)
    }

    fun push(data: FloatArray, n: Int) {
        if (len + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, len + n))
        System.arraycopy(data, 0, buf, len, n)
        len += n
        process(false)
    }

    private fun emit(v: Float) {
        if (outLen == out.size) out = out.copyOf(out.size * 2)
        out[outLen++] = v
    }

    private fun process(final: Boolean) {
        while (true) {
            val center = floor(pos).toLong()
            val need = center + radius
            if (!final && need >= bufStart + len) break
            if (final && center - bufStart >= len) break
            val frac = pos - center
            val coefs = table[(frac * phases).toInt().coerceIn(0, phases - 1)]
            var acc = 0f
            val first = center - radius + 1
            for (k in 0 until 2 * radius) {
                val i = (first + k - bufStart).toInt()
                if (i in 0 until len) acc += buf[i] * coefs[k]
            }
            emit(acc)
            pos += step
        }
        // descarta o que nao sera mais usado
        val keepFrom = (floor(pos).toLong() - radius - bufStart).toInt()
        if (keepFrom > 4096) {
            System.arraycopy(buf, keepFrom, buf, 0, len - keepFrom)
            len -= keepFrom
            bufStart += keepFrom
        }
    }

    fun finish(): FloatArray {
        process(true)
        return out.copyOf(outLen)
    }
}
