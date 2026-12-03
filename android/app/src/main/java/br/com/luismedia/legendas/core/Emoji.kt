package br.com.luismedia.legendas.core

/** Emoji (Twemoji, CC-BY 4.0) que combina com a fala. Mesmo mapa do app de PC. */
object Emoji {
    private val map: Map<String, String> = buildMap {
        val src = mapOf(
            "1f525" to "fogo incrivel top demais sensacional brabo",
            "1f4a1" to "ideia ideias dica dicas insight",
            "1f4b0" to "dinheiro lucro renda grana reais investimento investir",
            "26a0" to "importante atencao cuidado aviso",
            "2705" to "certo correto sucesso aprovado pronto",
            "274c" to "erro erros errado falha proibido",
            "2764" to "amor coracao amo paixao",
            "23f0" to "tempo hora horas minutos prazo",
            "1f4c8" to "resultado resultados crescer crescimento aumentar aumento",
            "1f4c9" to "queda cair diminuir prejuizo",
            "1f4da" to "estudar estudo estudos aprender aprendizado aula aulas curso",
            "1f4d6" to "livro livros leitura ler",
            "2753" to "pergunta perguntas duvida duvidas porque",
            "1f3af" to "objetivo objetivos meta metas foco alvo",
            "26a1" to "rapido rapida energia velocidade",
            "1f92b" to "segredo segredos",
            "1f3b5" to "musica musicas cancao",
            "1f4bb" to "computador programacao codigo programar software",
            "1f4f1" to "celular telefone aplicativo app",
            "1f680" to "foguete lancamento decolar",
            "1f30d" to "mundo planeta global terra",
            "1f3e0" to "casa lar",
            "1f4bc" to "trabalho emprego empresa negocio negocios",
            "1f48a" to "remedio saude",
            "1f354" to "comida comer fome",
            "1f4a7" to "agua",
            "2600" to "sol verao calor",
            "1f634" to "dormir sono cansado",
            "1f604" to "feliz alegria alegre",
            "1f622" to "triste tristeza",
            "1f602" to "engracado rir risada",
            "1f914" to "pensar pense pensamento imagine",
            "1f4aa" to "forca forte treino",
            "1f389" to "parabens comemorar festa",
            "2b50" to "estrela estrelas destaque",
            "1f3c6" to "campeao vencedor vitoria ganhar premio",
            "1f440" to "olha veja olhem",
            "270d" to "escrever anotar anote anotacoes",
            "1f9e0" to "cerebro inteligencia mente memoria",
            "1f511" to "chave solucao",
            "1f6a8" to "alerta perigo urgente",
            "1f522" to "numero numeros matematica calculo calcular",
            "1f52c" to "ciencia quimica experimento laboratorio",
            "1f4ac" to "mensagem conversa comentario comentarios",
            "1f3ac" to "video videos filme",
            "1f3ae" to "jogo jogos game games",
            "1f4dd" to "exercicio exercicios prova resumo",
            "1f91d" to "parceria juntos equipe acordo",
        )
        for ((code, words) in src) for (w in words.split(' ')) put(w, code)
    }

    fun forWord(text: String): String? = map[normWord(text)]

    /** Qual legenda ganha qual emoji (no maximo um a cada [minGap] s, para nao poluir). */
    fun plan(captions: List<Caption>, minGap: Double = 2.5): Map<Int, String> {
        val out = HashMap<Int, String>()
        var last = -1e9
        captions.forEachIndexed { i, c ->
            if (c.start - last < minGap) return@forEachIndexed
            val tokens = if (c.words.isNotEmpty()) c.words.map { it.text } else c.text.split(' ', '\n')
            val code = tokens.firstNotNullOfOrNull { forWord(it) } ?: return@forEachIndexed
            out[i] = code
            last = c.start
        }
        return out
    }
}
