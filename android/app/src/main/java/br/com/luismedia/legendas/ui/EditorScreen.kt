@file:OptIn(ExperimentalLayoutApi::class)
@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package br.com.luismedia.legendas.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import br.com.luismedia.legendas.core.Caption
import br.com.luismedia.legendas.core.CaptionStyle
import br.com.luismedia.legendas.core.Emoji
import br.com.luismedia.legendas.core.Paces
import br.com.luismedia.legendas.core.Presets
import br.com.luismedia.legendas.core.Project
import br.com.luismedia.legendas.core.Word
import br.com.luismedia.legendas.core.fmtTime
import br.com.luismedia.legendas.core.normWord
import br.com.luismedia.legendas.render.CaptionRenderer
import kotlinx.coroutines.delay

@Composable
fun EditorScreen(vm: AppViewModel) {
    val p by vm.project.collectAsStateWithLifecycle()
    val project = p ?: return
    val export by vm.export.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    val player = remember(project.id) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(project.videoUri)))
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    var pos by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(player) {
        while (true) {
            pos = player.currentPosition
            playing = player.isPlaying
            delay(100)
        }
    }
    val durMs = (project.durationS * 1000).toLong().coerceAtLeast(1)

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.back() }) { Text("←", fontSize = 20.sp) }
            Text(project.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1)
            Button(onClick = { player.pause(); vm.startExport() }, shape = RoundedCornerShape(12.dp)) {
                Text("Exportar", fontWeight = FontWeight.Bold)
            }
        }

        // ---- previa (mesmo formato do video final)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            val maxH = (LocalConfiguration.current.screenHeightDp * 0.42f).dp
            val aspect = project.outputAspect
            val w = if (maxWidth / aspect > maxH) maxH * aspect else maxWidth
            Box(Modifier.width(w).aspectRatio(aspect).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                AndroidView(
                    factory = { c ->
                        PlayerView(c).apply {
                            useController = false
                            this.player = player
                        }
                    },
                    update = {
                        it.resizeMode = if (project.vertical && project.landscape) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else AspectRatioFrameLayout.RESIZE_MODE_FIT
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                val keys = remember(project.keywords) { project.keywords.map { normWord(it) }.toSet() }
                val plan = remember(project.captions) { Emoji.plan(project.captions) }
                AndroidView(
                    factory = { c -> CaptionOverlayView(c, vm.renderer) },
                    update = { v ->
                        v.captions = project.captions
                        v.style = project.style
                        v.keywords = keys
                        v.emojiPlan = plan
                        v.time = { player.currentPosition / 1000.0 }
                        v.onTap = { if (player.isPlaying) player.pause() else player.play() }
                        v.onMove = { x, y, done -> vm.moveCaption(x, y, done) }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
                if (playing) Text("❚❚", fontWeight = FontWeight.Bold) else Icon(Icons.Default.PlayArrow, "Tocar")
            }
            Slider(value = pos.toFloat() / durMs, onValueChange = { player.seekTo((it * durMs).toLong()); pos = player.currentPosition },
                modifier = Modifier.weight(1f))
            Text(fmtTime(pos / 1000.0), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp))
        }

        var tab by remember { mutableIntStateOf(0) }
        TabRow(selectedTabIndex = tab, containerColor = Bg) {
            listOf("Estilos", "Ajustes", "Texto").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> StylesTab(vm, project)
                1 -> AdjustTab(vm, project)
                else -> TextTab(vm, project, pos / 1000.0) { player.seekTo((it * 1000).toLong()) }
            }
        }
    }

    ExportDialogs(vm, export)
}

// ---------------------------------------------------------------------- estilos prontos
private fun presetThumb(renderer: CaptionRenderer, style: CaptionStyle): ImageBitmap {
    val w = 300
    val h = 300
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val bg = Paint().apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF1E293B.toInt(), 0xFF4338CA.toInt(), Shader.TileMode.CLAMP)
    }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
    val words = listOf(Word(0.0, 0.3, "sua"), Word(0.35, 0.8, "legenda"), Word(0.85, 1.2, "aqui"))
    val cap = Caption(0.0, 3.0, "sua legenda\naqui", words)
    renderer.draw(c, w, h, 0.6, listOf(cap), style.copy(position = "middle", emojis = false), emptySet(), emptyMap())
    return bmp.asImageBitmap()
}

@Composable
private fun StylesTab(vm: AppViewModel, project: Project) {
    val thumbs = remember { Presets.all.associate { it.name to presetThumb(vm.renderer, it.style) } }
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(Presets.all, key = { it.name }) { preset ->
            val sel = preset.name == project.presetName
            Column(
                Modifier.clip(RoundedCornerShape(12.dp))
                    .border(2.dp, if (sel) Accent else Color.Transparent, RoundedCornerShape(12.dp))
                    .clickable {
                        // mantem a posicao livre escolhida pelo usuario
                        val keep = if (project.style.position == "custom") preset.style.copy(position = "custom",
                            posX = project.style.posX, posY = project.style.posY) else preset.style
                        vm.applyStyle(keep, preset.name)
                    },
            ) {
                Image(thumbs.getValue(preset.name), preset.name, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(preset.name, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(6.dp))
            }
        }
    }
}

// ---------------------------------------------------------------------- ajustes finos
@Composable
private fun Palette(selected: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Presets.palette.forEach { hex ->
            val col = Color(android.graphics.Color.parseColor(hex))
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(col)
                    .border(if (hex.equals(selected, true)) 3.dp else 1.dp,
                        if (hex.equals(selected, true)) Accent else Color(0x55FFFFFF), CircleShape)
                    .clickable { onPick(hex) },
            )
        }
    }
}

@Composable
private fun Chips(options: Map<String, String>, selected: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (k, v) -> FilterChip(selected = selected == k, onClick = { onPick(k) }, label = { Text(v) }) }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun AdjustTab(vm: AppViewModel, project: Project) {
    val s = project.style
    fun set(n: CaptionStyle) = vm.applyStyle(n, "")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SectionTitle("Fonte")
        Chips(Presets.fonts.associateWith { it }, s.font) { set(s.copy(font = it)) }
        SectionTitle("Tamanho")
        Slider(value = s.size, onValueChange = { set(s.copy(size = it)) }, valueRange = 4f..15f)
        SectionTitle("Cor do texto")
        Palette(s.color) { set(s.copy(color = it, gradient = false)) }
        SectionTitle("Palavra falada")
        Chips(Presets.highlights, s.highlight) { set(s.copy(highlight = it)) }
        if (s.highlight in setOf("color", "pop", "box")) {
            Spacer(Modifier.height(8.dp))
            Palette(s.highlightColor) { set(s.copy(highlightColor = it)) }
        }
        SectionTitle("Animação de entrada")
        Chips(Presets.animations, s.animation) { set(s.copy(animation = it)) }
        SectionTitle("Posição")
        Chips(Presets.positions, s.position) { set(s.copy(position = it)) }
        Text("Dica: arraste a legenda na prévia para colocar onde quiser.", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        SectionTitle("Palavras por legenda: " + if (s.maxWords == 0) "automático" else "${s.maxWords}")
        Slider(value = s.maxWords.toFloat(), onValueChange = { set(s.copy(maxWords = it.toInt())) },
            valueRange = 0f..8f, steps = 7)
        SectionTitle("Contorno")
        Slider(value = s.outline, onValueChange = { set(s.copy(outline = it)) }, valueRange = 0f..10f)
        Palette(s.outlineColor) { set(s.copy(outlineColor = it)) }
        SectionTitle("Sombra")
        Slider(value = s.shadow, onValueChange = { set(s.copy(shadow = it)) }, valueRange = 0f..6f)
        SectionTitle("Mais")
        SwitchRow("MAIÚSCULAS", s.uppercase) { set(s.copy(uppercase = it)) }
        SwitchRow("Caixa de fundo", s.box) { set(s.copy(box = it)) }
        SwitchRow("Emojis automáticos", s.emojis) { set(s.copy(emojis = it)) }
        SwitchRow("Destacar palavras-chave (aba Texto)", s.keywords) { set(s.copy(keywords = it)) }
        SwitchRow("Brilho neon", s.glow > 0f) { set(s.copy(glow = if (it) 4f else 0f)) }
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------------- texto
@Composable
private fun TextTab(vm: AppViewModel, project: Project, now: Double, seek: (Double) -> Unit) {
    var editing by remember { mutableStateOf<Int?>(null) }
    var kw by remember(project.id) { mutableStateOf(project.keywords.joinToString(", ")) }
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), state = list) {
        item {
            SectionTitle("Ritmo")
            Chips(Paces.labels, project.pace) { vm.setPace(it) }
            SectionTitle("Formato")
            Chips(linkedMapOf("o" to "Original", "v" to "Vertical 9:16"), if (project.vertical) "v" else "o") {
                vm.setVertical(it == "v")
            }
            SectionTitle("Sincronia com a fala")
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { vm.shift(-0.1) }) { Text("−0,1 s") }
                Text("%+.2f s".format(project.syncOffset).replace('.', ','), Modifier.padding(horizontal = 14.dp))
                OutlinedButton(onClick = { vm.shift(0.1) }) { Text("+0,1 s") }
            }
            Text("Legenda antes da voz? Use +0,1 s. Depois da voz? Use −0,1 s.", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            SectionTitle("Palavras-chave em destaque")
            OutlinedTextField(value = kw, onValueChange = { kw = it; vm.setKeywords(it) },
                placeholder = { Text("ex.: Python, função, dinheiro") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            SectionTitle("Legendas (${project.captions.size})")
        }
        itemsIndexed(project.captions) { i, c ->
            val active = now >= c.start && now < c.end
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(if (active) AccentStrong.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable { seek(c.start) }.padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(fmtTime(c.start), fontSize = 12.sp, color = if (active) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(58.dp))
                Text(c.text.replace('\n', ' '), Modifier.weight(1f), fontSize = 14.sp)
                IconButton(onClick = { editing = i }) { Icon(Icons.Default.Edit, "Editar", Modifier.size(18.dp)) }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    editing?.let { i ->
        val cap = project.captions.getOrNull(i)
        if (cap == null) {
            editing = null
            return@let
        }
        var txt by remember(i) { mutableStateOf(cap.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Editar legenda") },
            text = {
                OutlinedTextField(value = txt, onValueChange = { txt = it }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            },
            confirmButton = { TextButton(onClick = { vm.setCaptionText(i, txt); editing = null }) { Text("Salvar") } },
            dismissButton = {
                Row {
                    IconButton(onClick = { vm.deleteCaption(i); editing = null }) { Icon(Icons.Default.Delete, "Apagar") }
                    TextButton(onClick = { editing = null }) { Text("Cancelar") }
                }
            },
        )
    }
}

// ---------------------------------------------------------------------- exportacao
@Composable
private fun ExportDialogs(vm: AppViewModel, state: ExportState) {
    val ctx = LocalContext.current
    when (state) {
        ExportState.Idle -> Unit
        is ExportState.Running -> {
            KeepScreenOn()
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Exportando o vídeo") },
                text = {
                    Column {
                        Text("${(state.progress * 100).toInt()}%", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Accent)
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        Text("Mantenha o app aberto.", fontSize = 12.sp)
                    }
                },
                confirmButton = { TextButton(onClick = { vm.cancelExport() }) { Text("Cancelar") } },
            )
        }
        is ExportState.Done -> AlertDialog(
            onDismissRequest = { vm.dismissExport() },
            title = { Text("Pronto! ✓") },
            text = { Text("Vídeo salvo na galeria, em Filmes/LUIS Legendas.") },
            confirmButton = {
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, state.uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ctx.startActivity(Intent.createChooser(send, "Compartilhar vídeo"))
                }) { Text("Compartilhar") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { Toast.makeText(ctx, vm.saveSrt(), Toast.LENGTH_LONG).show() }) { Text(".srt") }
                    TextButton(onClick = {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(state.uri, "video/mp4")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }) { Text("Abrir") }
                    TextButton(onClick = { vm.dismissExport() }) { Text("Fechar") }
                }
            },
        )
        is ExportState.Failed -> AlertDialog(
            onDismissRequest = { vm.dismissExport() },
            title = { Text("A exportação falhou") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = { vm.dismissExport() }) { Text("OK") } },
        )
    }
}
