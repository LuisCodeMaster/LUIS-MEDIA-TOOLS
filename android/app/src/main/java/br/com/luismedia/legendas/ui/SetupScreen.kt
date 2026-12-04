@file:OptIn(ExperimentalLayoutApi::class)

package br.com.luismedia.legendas.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.luismedia.legendas.ai.ModelManager
import br.com.luismedia.legendas.core.Paces
import br.com.luismedia.legendas.core.fmtTime

private val LANGS = linkedMapOf("pt" to "Português", "en" to "Inglês", "es" to "Espanhol", "auto" to "Detectar")

@Composable
fun SectionTitle(text: String) {
    Text(text.uppercase(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
}

@Composable
fun SetupScreen(vm: AppViewModel) {
    val p by vm.project.collectAsStateWithLifecycle()
    val proc by vm.processing.collectAsStateWithLifecycle()
    val project = p ?: return
    val ctx = LocalContext.current
    var model by rememberSaveable { mutableStateOf("preciso") }
    val ready = remember(model) { ModelManager.isReady(ctx, ModelManager.byId(model)) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        TextButton(onClick = { vm.back() }) { Text("← Voltar") }
        Text(project.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        Text("${fmtTime(project.durationS)} · ${project.width}×${project.height}",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)

        SectionTitle("Idioma da fala")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LANGS.forEach { (k, v) ->
                FilterChip(selected = project.language == k, onClick = { vm.updateDraft { it.copy(language = k) } },
                    label = { Text(v) })
            }
        }

        SectionTitle("Formato do vídeo")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !project.vertical, onClick = { vm.updateDraft { it.copy(vertical = false) } },
                label = { Text(if (project.landscape) "Original (16:9)" else "Original") })
            FilterChip(selected = project.vertical, onClick = { vm.updateDraft { it.copy(vertical = true) } },
                label = { Text("Vertical 9:16 (Reels, Shorts, TikTok)") })
        }

        SectionTitle("Ritmo da legenda")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Paces.labels.forEach { (k, v) ->
                FilterChip(selected = project.pace == k, onClick = { vm.updateDraft { it.copy(pace = k) } },
                    label = { Text(v) })
            }
        }
        Text(Paces.hints[project.pace] ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)

        SectionTitle("Precisão da IA")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ModelManager.models.forEach { m ->
                val sel = m.id == model
                val have = ModelManager.isReady(ctx, m)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (sel) AccentStrong.copy(alpha = 0.18f) else Surface1)
                        .border(1.dp, if (sel) Accent else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable { model = m.id }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(m.label, fontWeight = FontWeight.SemiBold)
                        Text(m.hint, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    }
                    Text(if (have) "baixado ✓" else "${m.sizeMb} MB", fontSize = 12.sp,
                        color = if (have) Color(0xFF4ADE80) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        proc.error?.let {
            Spacer(Modifier.height(14.dp))
            Text(it, color = Color(0xFFF87171), fontSize = 13.sp)
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = { vm.generate(model) }, modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp)) {
            Text(if (ready) "Gerar legendas" else "Baixar a IA e gerar legendas", fontSize = 16.sp,
                fontWeight = FontWeight.Bold)
        }
        Text("Tudo acontece no celular: o vídeo não sai do aparelho. Só a IA é baixada uma vez.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
fun ProcessingScreen(vm: AppViewModel) {
    val proc by vm.processing.collectAsStateWithLifecycle()
    KeepScreenOn()
    // Relogio proprio da tela: se ele anda e o resto nao, a tela esta viva e quem parou foi a IA.
    var tick by remember { mutableStateOf(0) }
    var trace by remember { mutableStateOf(emptyList<String>()) }
    var aiNow by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            trace = br.com.luismedia.legendas.ai.Trace.snapshot()
            aiNow = runCatching { br.com.luismedia.legendas.ai.WhisperLib.status() }.getOrDefault("")
            kotlinx.coroutines.delay(500)
            tick++
        }
    }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val toastCtx = androidx.compose.ui.platform.LocalContext.current
    val copyReport = {
        clipboard.setText(androidx.compose.ui.text.AnnotatedString(br.com.luismedia.legendas.ai.Trace.report()))
        android.widget.Toast.makeText(toastCtx, "Relatório copiado. Cole na conversa.", android.widget.Toast.LENGTH_LONG).show()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(40.dp))
        if (proc.error != null) {
            Text("Não deu certo", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(proc.error ?: "", color = Color(0xFFF87171))
            Spacer(Modifier.height(20.dp))
            Button(onClick = copyReport) { Text("Copiar relatório") }
            TextButton(onClick = { vm.go(Screen.Setup) }) { Text("Voltar") }
            TraceBox(trace)
            return@Column
        }
        Text("${(proc.progress * 100).toInt()}%", fontSize = 44.sp, fontWeight = FontWeight.ExtraBold, color = Accent)
        Spacer(Modifier.height(6.dp))
        Text(proc.stage, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
        if (proc.detail.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(proc.detail, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(18.dp))
        androidx.compose.material3.LinearProgressIndicator(progress = { proc.progress },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)))
        Spacer(Modifier.height(14.dp))
        Text("Mantenha o app aberto. A IA está rodando no seu celular.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { vm.cancelProcessing() }) { Text("Cancelar") }
            TextButton(onClick = copyReport) { Text("Copiar relatório") }
        }
        Spacer(Modifier.height(12.dp))
        Text("v${vm.appVersion()} · tela ${tick / 2} s · IA: $aiNow", fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TraceBox(trace)
    }
}

@Composable
private fun TraceBox(trace: List<String>) {
    if (trace.isEmpty()) return
    Spacer(Modifier.height(8.dp))
    Text(trace.takeLast(10).joinToString("\n"), fontSize = 10.sp, lineHeight = 13.sp,
        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().background(Color(0x22FFFFFF), RoundedCornerShape(8.dp)).padding(10.dp))
}

@Composable
fun KeepScreenOn() {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
