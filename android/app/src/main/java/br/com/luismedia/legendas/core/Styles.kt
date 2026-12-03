package br.com.luismedia.legendas.core

import kotlinx.serialization.Serializable

/** Estilo da legenda. Mesmos campos e significados do app de PC (core/style.py). */
@Serializable
data class CaptionStyle(
    val font: String = "Poppins Black",
    val size: Float = 8.5f,              // % do lado menor do video
    val uppercase: Boolean = true,
    val color: String = "#FFFFFF",
    val altColors: Boolean = false,      // alterna entre color e color2 a cada legenda
    val color2: String = "#FFE600",
    val gradient: Boolean = false,       // degrade vertical color -> gradientColor
    val gradientColor: String = "#FF7A00",
    val outlineColor: String = "#000000",
    val outline: Float = 4f,             // px na referencia de 1080
    val shadow: Float = 1.5f,
    val glow: Float = 0f,                // brilho neon
    val box: Boolean = false,
    val boxColor: String = "#000000",
    val boxOpacity: Float = 0.6f,
    val position: String = "bottom",     // bottom | middle | top | custom
    val margin: Float = 22f,             // % da altura a partir da borda
    val posX: Float = 50f,
    val posY: Float = 75f,
    val animation: String = "pop",       // none | fade | pop | bounce | slide | typewriter
    val highlight: String = "pop",       // none | color | pop | box | reveal
    val highlightColor: String = "#FFE600",
    val maxWords: Int = 3,               // palavras por legenda (0 = automatico)
    val keywords: Boolean = false,
    val keywordColor: String = "#22D3EE",
    val keywordScale: Float = 120f,
    val emojis: Boolean = false,
    val emojiSize: Float = 11f,
)

data class Preset(val name: String, val style: CaptionStyle)

object Presets {
    val all = listOf(
        Preset("CapCut amarelo", CaptionStyle()),
        Preset("Marca-texto", CaptionStyle(outline = 3f, shadow = 0f, margin = 24f, animation = "bounce",
            highlight = "box", highlightColor = "#7C3AED", emojis = true)),
        Preset("Gradiente fogo", CaptionStyle(font = "Anton", size = 10.5f, color = "#FFE600", gradient = true,
            gradientColor = "#FF3D00", outline = 4.5f, shadow = 1f, position = "middle", animation = "slide",
            highlight = "none", keywords = true, keywordColor = "#FFFFFF", keywordScale = 125f, emojis = true)),
        Preset("Duas cores", CaptionStyle(font = "Archivo Black", size = 8f, altColors = true, color2 = "#4ADE80",
            outline = 3.5f, shadow = 1f, animation = "bounce", highlight = "none", maxWords = 2)),
        Preset("Destaque verde", CaptionStyle(font = "Anton", size = 10f, outline = 4.5f, shadow = 0f,
            position = "middle", animation = "pop", highlight = "color", highlightColor = "#39FF14", maxWords = 2)),
        Preset("Karaokê", CaptionStyle(font = "Bebas Neue", size = 10.5f, outline = 3f, shadow = 2f,
            animation = "none", highlight = "reveal", maxWords = 4)),
        Preset("Máquina de escrever", CaptionStyle(font = "Poppins ExtraBold", size = 7.5f, uppercase = false,
            outline = 0f, shadow = 0f, box = true, boxColor = "#111827", boxOpacity = 0.85f,
            animation = "typewriter", highlight = "none", maxWords = 5)),
        Preset("Caixa minimal", CaptionStyle(font = "Poppins", size = 6.5f, uppercase = false, outline = 0f,
            shadow = 0f, box = true, boxOpacity = 0.75f, animation = "fade", highlight = "none", maxWords = 5)),
        Preset("Neon", CaptionStyle(font = "Archivo Black", size = 8f, outlineColor = "#E11DFF", outline = 3.5f,
            glow = 4f, shadow = 0f, position = "middle", animation = "pop", highlight = "color",
            highlightColor = "#22D3EE")),
    )

    val fonts = listOf("Poppins", "Poppins ExtraBold", "Poppins Black", "Anton", "Bebas Neue", "Archivo Black")
    val palette = listOf("#FFFFFF", "#FFE600", "#FF3D00", "#39FF14", "#22D3EE", "#7C3AED", "#E11DFF",
        "#FF4D8D", "#4ADE80", "#111827", "#000000")
    val animations = linkedMapOf("none" to "Nenhuma", "fade" to "Surgir", "pop" to "Pop", "bounce" to "Quicar",
        "slide" to "Deslizar", "typewriter" to "Digitar")
    val highlights = linkedMapOf("none" to "Nenhum", "color" to "Cor", "pop" to "Cor + pop",
        "box" to "Marca-texto", "reveal" to "Karaokê")
    val positions = linkedMapOf("bottom" to "Embaixo", "middle" to "Meio", "top" to "Em cima",
        "custom" to "Livre")
}
