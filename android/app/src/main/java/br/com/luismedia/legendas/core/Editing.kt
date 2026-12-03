package br.com.luismedia.legendas.core

/** Edicoes que mantem palavras e legendas coerentes (para poder trocar o ritmo depois). */
object Editing {

    /** Monta as legendas a partir das palavras, no ritmo, formato e palavras-por-legenda do projeto. */
    fun rebuild(p: Project): Project =
        p.copy(captions = Segmenter.segment(p.words, Paces.rules(p.pace, p.vertical, p.style.maxWords)))

    fun setCaptionText(p: Project, index: Int, newText: String): Project {
        val c = p.captions.getOrNull(index) ?: return p
        val clean = newText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) return deleteCaption(p, index)
        val tokens = clean.joinToString(" ").split(' ').filter { it.isNotBlank() }
        val words = if (tokens.size == c.words.size) {
            c.words.mapIndexed { k, w -> w.copy(text = tokens[k]) }
        } else {
            val d = (c.end - c.start) / tokens.size
            tokens.mapIndexed { k, t -> Word(c.start + k * d, c.start + (k + 1) * d - d * 0.1, t) }
        }
        val text = if (clean.size > 1) clean.take(2).joinToString("\n") else Segmenter.wrap(clean[0],
            Paces.rules(p.pace, p.vertical).maxCharsLine)
        val caps = p.captions.toMutableList()
        caps[index] = c.copy(text = text, words = words)
        val old = c.words.toSet()
        val all = (p.words.filterNot { it in old } + words).sortedBy { it.start }
        return p.copy(captions = caps, words = all)
    }

    fun deleteCaption(p: Project, index: Int): Project {
        val c = p.captions.getOrNull(index) ?: return p
        val old = c.words.toSet()
        return p.copy(captions = p.captions.filterIndexed { i, _ -> i != index },
            words = p.words.filterNot { it in old })
    }

    /** Atrasa (+) ou adianta (-) todas as legendas. */
    fun shift(p: Project, delta: Double): Project = p.copy(
        captions = Sync.shift(p.captions, delta),
        words = Sync.shiftWords(p.words, delta),
        syncOffset = Math.round((p.syncOffset + delta) * 100) / 100.0,
    )
}
