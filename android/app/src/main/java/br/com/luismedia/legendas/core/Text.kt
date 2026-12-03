package br.com.luismedia.legendas.core

import java.text.Normalizer

/** Minusculas, sem acento e sem pontuacao: "Funções!" -> "funcoes". */
fun normWord(text: String): String {
    val n = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
    return n.replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9]"), "")
}

fun fmtTime(sec: Double): String {
    val s = sec.coerceAtLeast(0.0)
    val m = (s / 60).toInt()
    return "%02d:%04.1f".format(m, s - m * 60).replace('.', ',')
}
