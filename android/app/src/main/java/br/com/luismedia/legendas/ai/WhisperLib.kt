package br.com.luismedia.legendas.ai

/** Ponte JNI para o whisper.cpp (ver src/main/cpp/whisper_jni.cpp). */
object WhisperLib {
    init {
        System.loadLibrary("luislegendas")
    }

    interface ProgressListener {
        fun onProgress(percent: Int)
        /** [count] palavras ja reconhecidas no trecho; [text] = as novas, em UTF-8. */
        fun onSegment(count: Int, text: ByteArray)
    }

    external fun init(modelPath: String): Long
    external fun free(ctx: Long)
    external fun cancel()
    external fun transcribe(
        ctx: Long, samples: FloatArray, language: String, prompt: String?, threads: Int,
        listener: ProgressListener?,
    ): ByteArray?

    external fun systemInfo(): String
}
