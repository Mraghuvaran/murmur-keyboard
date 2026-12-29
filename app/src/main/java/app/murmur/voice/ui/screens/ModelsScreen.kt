package app.murmur.voice.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.murmur.voice.data.ModelPack
import app.murmur.voice.ui.KeyboardViewModel
import app.murmur.voice.ui.components.Dot
import app.murmur.voice.ui.theme.Lime
import app.murmur.voice.ui.theme.Surface

@Composable
fun ModelsScreen(vm: KeyboardViewModel) {
    val packs by vm.packs.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var deletePack by remember { mutableStateOf<ModelPack?>(null) }
    val sorted = packs.filter { it.displayName.contains(query, true) || it.id.contains(query, true) }
        .sortedWith(compareByDescending<ModelPack> { it.id in installed }.thenBy { it.displayName })

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text("Languages", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 24.dp, bottom = 6.dp))
        Text("One small download per voice. Once installed, dictation works completely offline.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 16.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("Find a language") },
            shape = MaterialTheme.shapes.extraLarge,
        )
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp, bottom = 100.dp),
        ) {
            items(sorted, key = { it.id }) { pack ->
                val progress = downloads[pack.id]
                val isInstalled = pack.id in installed
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Surface).padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isInstalled) Dot()
                        Text(
                            pack.displayName,
                            Modifier.weight(1f).padding(start = if (isInstalled) 9.dp else 0.dp),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(pack.sizeLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                            color = Lime,
                        )
                        Text("Downloading · ${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, color = Lime, modifier = Modifier.padding(top = 6.dp))
                    } else {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                            if (isInstalled) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Check, null, tint = Lime)
                                    Text(
                                        if (pack.id == "en-ru-uk") "Ready · bundled" else "Ready",
                                        style = MaterialTheme.typography.labelLarge, color = Lime,
                                        modifier = Modifier.padding(start = 5.dp, end = 8.dp),
                                    )
                                }
                                TextButton(onClick = { deletePack = pack }) {
                                    Icon(Icons.Outlined.Delete, null, Modifier.padding(end = 5.dp))
                                    Text("Remove")
                                }
                            } else {
                                OutlinedButton(onClick = { vm.download(pack) }) {
                                    Icon(Icons.Outlined.Download, null, Modifier.padding(end = 5.dp))
                                    Text("Download")
                                }
                            }
                        }
                    }
                    errors[pack.id]?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }

    deletePack?.let { pack ->
        AlertDialog(
            onDismissRequest = { deletePack = null },
            title = { Text("Remove language pack?") },
            text = { Text("${pack.displayName} will no longer be available for dictation until you download it again.") },
            confirmButton = {
                TextButton(onClick = { vm.delete(pack); deletePack = null }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletePack = null }) { Text("Cancel") } },
        )
    }
}
