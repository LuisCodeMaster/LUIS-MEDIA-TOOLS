package br.com.luismedia.legendas.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.luismedia.legendas.core.fmtTime
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(vm: AppViewModel) {
    val projects by vm.projects.collectAsStateWithLifecycle()
    val proc by vm.processing.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onVideoPicked(uri)
    }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("LUIS Legendas", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        Text("Legendas automáticas estilo redes sociais, feitas no seu celular, sem internet.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        Spacer(Modifier.height(22.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF4F46E5), Color(0xFF9333EA))))
                .clickable { pick.launch(arrayOf("video/*")) }
                .padding(vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Default.Add, null, tint = Color.White, modifier = Modifier.padding(4.dp))
            Text("Novo vídeo", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Escolha um vídeo da galeria", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
        }
        proc.error?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = Color(0xFFF87171), fontSize = 13.sp)
        }
        Spacer(Modifier.height(24.dp))
        if (projects.isNotEmpty()) {
            Text("Seus vídeos", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.height(8.dp))
        }
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(projects, key = { it.id }) { p ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface1)
                        .clickable { vm.openProject(p) }.padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text("${fmtTime(p.durationS)} · ${p.captions.size} legendas · ${fmt.format(Date(p.createdAt))}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    }
                    IconButton(onClick = { vm.deleteProject(p) }) {
                        Icon(Icons.Default.Delete, "Apagar", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
