package br.com.luismedia.legendas.core

import kotlinx.serialization.Serializable

/** Palavra com tempo (segundos), como o Whisper entrega. */
@Serializable
data class Word(val start: Double, val end: Double, val text: String)

/** Uma legenda na tela. `text` pode ter "\n" (ate 2 linhas). */
@Serializable
data class Caption(val start: Double, val end: Double, val text: String, val words: List<Word> = emptyList())

/** Um video em edicao. Fica salvo em JSON na pasta do app. */
@Serializable
data class Project(
    val id: String,
    val videoUri: String,
    val name: String,
    val durationS: Double,
    val width: Int,
    val height: Int,
    val language: String = "pt",
    val pace: String = "padrao",
    val vertical: Boolean = false,
    val words: List<Word> = emptyList(),
    val captions: List<Caption> = emptyList(),
    val style: CaptionStyle = Presets.all.first().style,
    val presetName: String = Presets.all.first().name,
    val keywords: List<String> = emptyList(),
    val syncOffset: Double = 0.0,
    val createdAt: Long = 0L,
) {
    val landscape: Boolean get() = width >= height
    /** Formato do video exportado (e da previa). */
    val outputAspect: Float
        get() = if (vertical) 9f / 16f else width.toFloat() / height.coerceAtLeast(1)
}
