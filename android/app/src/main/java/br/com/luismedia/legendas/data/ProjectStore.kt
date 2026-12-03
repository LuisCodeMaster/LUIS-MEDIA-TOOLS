package br.com.luismedia.legendas.data

import android.content.Context
import br.com.luismedia.legendas.core.Project
import kotlinx.serialization.json.Json
import java.io.File

/** Projetos salvos em JSON na pasta do app (um arquivo por video). */
class ProjectStore(context: Context) {
    private val dir = File(context.filesDir, "projetos").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun all(): List<Project> = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { f -> runCatching { json.decodeFromString(Project.serializer(), f.readText()) }.getOrNull() }
        .sortedByDescending { it.createdAt }

    fun save(p: Project) {
        val f = File(dir, "${p.id}.json")
        val tmp = File(dir, "${p.id}.tmp")
        tmp.writeText(json.encodeToString(Project.serializer(), p))
        tmp.renameTo(f)
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
    }
}
