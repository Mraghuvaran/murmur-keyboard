package app.murmur.voice.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.murmur.voice.data.ModelPack
import app.murmur.voice.ui.KeyboardViewModel
import app.murmur.voice.ui.components.Dot
import app.murmur.voice.ui.components.EmptyState
import app.murmur.voice.ui.theme.Coral
import app.murmur.voice.ui.theme.Hairline
import app.murmur.voice.ui.theme.Lime
import app.murmur.voice.ui.theme.Mist
import app.murmur.voice.ui.theme.Paper
import app.murmur.voice.ui.theme.Surface
import app.murmur.voice.ui.theme.SurfaceHigh

@Composable
fun ModelsScreen(vm: KeyboardViewModel) {
    val packs by vm.packs.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var deletePack by remember { mutableStateOf<ModelPack?>(null) }
    val sorted = packs.filter {
        it.displayName.contains(query, true) || it.id.contains(query, true)
    }.sortedWith(compareByDescending<ModelPack> { it.id in installed }.thenBy { it.displayName })

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text("Languages", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
        Text(
            "One small download per voice. Once installed, dictation works completely offline.",
            style = MaterialTheme.typography.bodyMedium,
            color = Mist,
            modifier = Modifier.padding(bottom = 14.dp),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Mist, modifier = Modifier.size(20.dp)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Outlined.Close, "Clear search", tint = Mist, modifier = Modifier.size(18.dp))
                    }
                }
            },
            placeholder = { Text("Find a language", color = Mist) },
            shape = RoundedCornerShape(50),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Lime,
                unfocusedBorderColor = Hairline,
                focusedContainerColor = Surface,
                unfocusedContainerColor = Surface,
                cursorColor = Lime,
                focusedTextColor = Paper,
                unfocusedTextColor = Paper,
            ),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${installed.size} installed · ${packs.size} packs",
                style = MaterialTheme.typography.labelMedium,
                color = Mist,
            )
            if (query.isNotBlank()) {
                Text(
                    "${sorted.size} match${if (sorted.size == 1) "" else "es"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Lime,
                )
            }
        }
        if (sorted.isEmpty()) {
            Spacer(Modifier.height(16.dp))
            EmptyState(
                title = "No matches",
                body = "No offline language pack matches \"$query\". Try another name.",
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
            ) {
                items(sorted, key = { it.id }) { pack ->
                    val progress = downloads[pack.id]
                    val isInstalled = pack.id in installed
                    val isBundled = pack.id == "en-ru-uk"
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(Surface)
                            .border(1.dp, if (isInstalled) Lime.copy(alpha = 0.25f) else Hairline, RoundedCornerShape(20.dp))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isInstalled) {
                                        Dot(Lime)
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(
                                        pack.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val subtitle = when {
                                    progress != null -> "Downloading · ${(progress * 100).toInt()}%"
                                    isInstalled && isBundled -> "Ready · bundled · ${pack.sizeLabel}"
                                    isInstalled -> "Ready · ${pack.sizeLabel}"
                                    else -> pack.sizeLabel
                                }
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isInstalled || progress != null) Lime else Mist,
                                    modifier = Modifier.padding(top = 3.dp, start = if (isInstalled) 15.dp else 0.dp),
                                )
                            }
                            if (progress == null) {
                                if (isInstalled) {
                                    TextButton(
                                        onClick = { deletePack = pack },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        colors = ButtonDefaults.textButtonColors(contentColor = Mist),
                                    ) {
                                        Icon(Icons.Outlined.DeleteOutline, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Remove", style = MaterialTheme.typography.labelLarge)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { vm.download(pack) },
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, Hairline),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = SurfaceHigh,
                                            contentColor = Paper,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    ) {
                                        Icon(Icons.Outlined.Download, null, tint = Lime, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Get", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(4.dp),
                                color = Lime,
                                trackColor = SurfaceHigh,
                                strokeCap = StrokeCap.Round,
                            )
                        }
                        errors[pack.id]?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = Coral,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    deletePack?.let { pack ->
        AlertDialog(
            onDismissRequest = { deletePack = null },
            containerColor = SurfaceHigh,
            titleContentColor = Paper,
            textContentColor = Mist,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Remove language pack?") },
            text = { Text("${pack.displayName} will no longer be available for dictation until you download it again.") },
            confirmButton = {
                TextButton(onClick = { vm.delete(pack); deletePack = null }) {
                    Text("Remove", color = Coral)
                }
            },
            dismissButton = { TextButton(onClick = { deletePack = null }) { Text("Cancel", color = Mist) } },
        )
    }
}
