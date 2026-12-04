package br.com.luismedia.legendas.ai

import android.util.Log

/**
 * Passo a passo da geracao com horario, mostrado na tela de processamento e copiavel
 * ("Copiar relatorio"), para descobrir onde o celular para.
 */
object Trace {
    private val lines = ArrayList<String>()
    private var t0 = System.nanoTime()

    @Synchronized
    fun reset() {
        lines.clear()
        t0 = System.nanoTime()
    }

    @Synchronized
    fun add(msg: String) {
        val s = (System.nanoTime() - t0) / 1e9
        lines += "[${"%6.1f".format(s)} s] $msg"
        if (lines.size > 200) lines.removeAt(0)
        Log.i("LuisTrace", msg)
    }

    @Synchronized
    fun snapshot(): List<String> = ArrayList(lines)

    /** Relatorio completo: passos + estado da IA + log interno. */
    fun report(): String = buildString {
        snapshot().forEach { appendLine(it) }
        appendLine("--- IA agora: " + runCatching { WhisperLib.status() }.getOrDefault("?"))
        appendLine("--- log interno:")
        append(runCatching { WhisperLib.log() }.getOrDefault(""))
    }
}
