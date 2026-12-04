package br.com.luismedia.legendas.ui

import android.app.Application
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.luismedia.legendas.ai.ModelManager
import br.com.luismedia.legendas.ai.Transcriber
import br.com.luismedia.legendas.core.CaptionStyle
import br.com.luismedia.legendas.core.Editing
import br.com.luismedia.legendas.core.Project
import br.com.luismedia.legendas.data.ProjectStore
import br.com.luismedia.legendas.media.Exporter
import br.com.luismedia.legendas.render.CaptionRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class Screen { Home, Setup, Processing, Editor }

data class Processing(val stage: String = "", val progress: Float = 0f, val error: String? = null,
                      val detail: String = "")

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val progress: Float) : ExportState
    data class Done(val uri: Uri) : ExportState
    data class Failed(val message: String) : ExportState
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val store = ProjectStore(ctx)
    val renderer = CaptionRenderer(ctx.assets)

    private val _screen = MutableStateFlow(Screen.Home)
    val screen: StateFlow<Screen> = _screen
    private val _projects = MutableStateFlow(store.all())
    val projects: StateFlow<List<Project>> = _projects
    private val _project = MutableStateFlow<Project?>(null)
    val project: StateFlow<Project?> = _project
    private val _processing = MutableStateFlow(Processing())
    val processing: StateFlow<Processing> = _processing
    private val _export = MutableStateFlow<ExportState>(ExportState.Idle)
    val export: StateFlow<ExportState> = _export

    private var job: Job? = null
    private var cancelled = false
    private var exporter: Exporter? = null

    // ------------------------------------------------------------------ navegacao
    fun go(s: Screen) {
        _screen.value = s
    }

    fun back(): Boolean = when (_screen.value) {
        Screen.Home -> false
        Screen.Processing -> { cancelProcessing(); true }
        else -> { refreshProjects(); _screen.value = Screen.Home; true }
    }

    private fun refreshProjects() {
        _projects.value = store.all()
    }

    // ------------------------------------------------------------------ novo video
    fun onVideoPicked(uri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) w = h.also { h = w }
            _project.value = Project(
                id = UUID.randomUUID().toString(), videoUri = uri.toString(), name = displayName(uri),
                durationS = dur / 1000.0, width = w, height = h, vertical = h > w,
                createdAt = System.currentTimeMillis(),
            )
            _processing.value = Processing()
            _screen.value = Screen.Setup
        } catch (e: Exception) {
            _processing.value = Processing(error = "Não consegui abrir esse vídeo: ${e.message}")
        } finally {
            r.release()
        }
    }

    private fun displayName(uri: Uri): String {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0).substringBeforeLast('.')
        }
        return "Vídeo"
    }

    fun openProject(p: Project) {
        _project.value = p
        _export.value = ExportState.Idle
        _screen.value = Screen.Editor
    }

    fun deleteProject(p: Project) {
        store.delete(p.id)
        refreshProjects()
    }

    fun updateDraft(f: (Project) -> Project) {
        _project.value = _project.value?.let(f)
    }

    fun appVersion(): String = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")

    // ------------------------------------------------------------------ gerar legendas
    fun generate(modelId: String) {
        val draft = _project.value ?: return
        val model = ModelManager.byId(modelId)
        cancelled = false
        br.com.luismedia.legendas.ai.Trace.reset()
        br.com.luismedia.legendas.ai.Trace.add("LUIS Legendas ${appVersion()} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}" +
            " · Android ${android.os.Build.VERSION.RELEASE}" +
            (if (android.os.Build.VERSION.SDK_INT >= 31) " · ${android.os.Build.SOC_MODEL}" else ""))
        _processing.value = Processing("Preparando", 0f)
        _screen.value = Screen.Processing
        job = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (!ModelManager.isReady(ctx, model)) {
                        ModelManager.download(ctx, model, { p ->
                            _processing.value = Processing("Baixando a IA (${model.sizeMb} MB, só na primeira vez)", p)
                        }, { cancelled })
                    }
                }
                if (cancelled) return@launch
                val res = withContext(Dispatchers.Default) {
                    Transcriber.run(ctx, Uri.parse(draft.videoUri), ModelManager.file(ctx, model), draft.language) { st ->
                        _processing.value = Processing(st.stage, st.progress, detail = st.detail)
                    }
                }
                if (cancelled) return@launch
                require(res.words.isNotEmpty()) { "Não encontrei fala neste vídeo." }
                val done = Editing.rebuild(draft.copy(words = res.words))
                save(done)
                _project.value = done
                _export.value = ExportState.Idle
                _screen.value = Screen.Editor
            } catch (e: Throwable) {
                if (!cancelled) {
                    val d = Transcriber.diag
                    _processing.value = Processing(error = (e.message ?: e.javaClass.simpleName) +
                        if (d.isNotEmpty() && d !in (e.message ?: "")) "\n\nDiagnóstico: $d" else "")
                }
            }
        }
    }

    fun cancelProcessing() {
        cancelled = true
        Transcriber.cancel()
        job?.cancel()
        _screen.value = Screen.Setup
    }

    // ------------------------------------------------------------------ edicao
    private var saveJob: Job? = null

    /** Salva sem travar a tela; varias mudancas seguidas (arrastar um controle) viram uma gravacao so. */
    private fun save(p: Project) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(400)
            store.save(p)
        }
    }

    private fun edit(f: (Project) -> Project) {
        val p = _project.value ?: return
        val n = f(p)
        _project.value = n
        save(n)
    }

    fun applyStyle(style: CaptionStyle, presetName: String) = edit { p ->
        val n = p.copy(style = style, presetName = presetName)
        if (style.maxWords != p.style.maxWords) Editing.rebuild(n) else n
    }

    fun setPace(pace: String) = edit { Editing.rebuild(it.copy(pace = pace)) }
    fun setVertical(v: Boolean) = edit { Editing.rebuild(it.copy(vertical = v)) }
    fun shift(delta: Double) = edit { Editing.shift(it, delta) }
    fun setCaptionText(i: Int, text: String) = edit { Editing.setCaptionText(it, i, text) }
    fun deleteCaption(i: Int) = edit { Editing.deleteCaption(it, i) }
    fun setKeywords(raw: String) = edit { p ->
        p.copy(keywords = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(30))
    }

    fun moveCaption(x: Float, y: Float, done: Boolean) {
        val p = _project.value ?: return
        val n = p.copy(style = p.style.copy(position = "custom", posX = x, posY = y), presetName = "")
        _project.value = n
        if (done) save(n)
    }

    // ------------------------------------------------------------------ exportar
    fun startExport() {
        val p = _project.value ?: return
        val ex = Exporter(ctx).also { exporter = it }
        _export.value = ExportState.Running(0f)
        // desenhista proprio: a exportacao roda em outra thread enquanto a previa continua desenhando
        ex.start(p, CaptionRenderer(ctx.assets),
            onProgress = { _export.value = ExportState.Running(it) },
            onDone = { _export.value = ExportState.Done(it) },
            onError = { _export.value = ExportState.Failed(it) })
    }

    fun cancelExport() {
        exporter?.cancel()
        _export.value = ExportState.Idle
    }

    fun dismissExport() {
        _export.value = ExportState.Idle
    }

    fun saveSrt(): String = runCatching {
        Exporter.saveSrt(ctx, _project.value!!)
        "Legenda .srt salva em Downloads/LUIS Legendas"
    }.getOrElse { "Não consegui salvar o .srt: ${it.message}" }
}
