package app.murmur.voice.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.murmur.voice.data.ModelPack
import app.murmur.voice.ui.KeyboardViewModel
import app.murmur.voice.ui.components.Dot
import app.murmur.voice.ui.components.EmptyState
import app.murmur.voice.ui.components.SectionLabel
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
    val filtered = packs.filter {
        it.displayName.contains(query, true) || it.id.contains(query, true)
    }
    val installedPacks = filtered.filter { it.id in installed }.sortedBy { it.displayName }
    val availablePacks = filtered.filter { it.id !in installed }.sortedBy { it.displayName }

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
            placeholder = { Text("Find a language", color = Mist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                    "${filtered.size} match${if (filtered.size == 1) "" else "es"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Lime,
                )
            }
        }
        if (filtered.isEmpty()) {
            Spacer(Modifier.height(16.dp))
            EmptyState(
                title = "No matches",
                body = "No offline language pack matches \"$query\". Try another name.",
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
            ) {
                if (installedPacks.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "header-installed") {
                        SectionLabel("Installed", Modifier.padding(top = 2.dp))
                    }
                    items(
                        items = installedPacks,
                        key = { it.id },
                        span = { GridItemSpan(if (it.displayName.length > 26) maxLineSpan else 1) },
                    ) { pack ->
                        LanguageTile(
                            pack = pack,
                            isInstalled = true,
                            progress = downloads[pack.id],
                            error = errors[pack.id],
                            fullWidth = pack.displayName.length > 26,
                            onDownload = { vm.download(pack) },
                            onDelete = { deletePack = pack },
                        )
                    }
                }
                if (availablePacks.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "header-available") {
                        SectionLabel(
                            if (installedPacks.isNotEmpty()) "Available" else "Languages",
                            Modifier.padding(top = if (installedPacks.isNotEmpty()) 8.dp else 2.dp),
                        )
                    }
                    items(
                        items = availablePacks,
                        key = { it.id },
                        span = { GridItemSpan(if (it.displayName.length > 34) maxLineSpan else 1) },
                    ) { pack ->
                        LanguageTile(
                            pack = pack,
                            isInstalled = false,
                            progress = downloads[pack.id],
                            error = errors[pack.id],
                            fullWidth = pack.displayName.length > 34,
                            onDownload = { vm.download(pack) },
                            onDelete = { deletePack = pack },
                        )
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

@Composable
private fun LanguageTile(
    pack: ModelPack,
    isInstalled: Boolean,
    progress: Float?,
    error: String?,
    fullWidth: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    val isBundled = pack.id == "en-ru-uk"
    val statusText = when {
        progress != null -> "Downloading · ${(progress * 100).toInt()}%"
        isInstalled && isBundled -> "Bundled · ${pack.sizeLabel}"
        isInstalled -> "Ready · ${pack.sizeLabel}"
        else -> pack.sizeLabel
    }

    if (fullWidth) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Surface)
                .then(if (isInstalled) Modifier.border(1.dp, Lime.copy(alpha = 0.24f), RoundedCornerShape(18.dp)) else Modifier)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        pack.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        Modifier.padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isInstalled) Dot(Lime)
                        Text(
                            statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isInstalled || progress != null) Lime else Mist,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (progress == null) {
                    PackActionButton(isInstalled, compact = true, onDownload = onDownload, onDelete = onDelete)
                }
            }
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(4.dp),
                    color = Lime,
                    trackColor = SurfaceHigh,
                    strokeCap = StrokeCap.Round,
                )
            }
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = Coral, modifier = Modifier.padding(top = 6.dp))
            }
        }
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .height(if (error != null) 158.dp else 124.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Surface)
                .then(if (isInstalled) Modifier.border(1.dp, Lime.copy(alpha = 0.24f), RoundedCornerShape(18.dp)) else Modifier)
                .then(if (progress == null && !isInstalled) Modifier.clickable(onClick = onDownload) else Modifier)
                .padding(14.dp),
        ) {
            Text(
                pack.displayName,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isInstalled) Dot(Lime)
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isInstalled || progress != null) Lime else Mist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = Lime,
                    trackColor = SurfaceHigh,
                    strokeCap = StrokeCap.Round,
                )
            } else {
                PackActionButton(isInstalled, compact = false, onDownload = onDownload, onDelete = onDelete)
            }
            error?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = Coral,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun PackActionButton(
    isInstalled: Boolean,
    compact: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    if (isInstalled) {
        TextButton(
            onClick = onDelete,
            modifier = if (compact) Modifier else Modifier.fillMaxWidth().height(34.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = Mist),
        ) {
            Icon(Icons.Outlined.DeleteOutline, null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text("Remove", style = MaterialTheme.typography.labelLarge)
        }
    } else {
        Button(
            onClick = onDownload,
            modifier = if (compact) Modifier.height(34.dp) else Modifier.fillMaxWidth().height(34.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = SurfaceHigh,
                contentColor = Paper,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
        ) {
            Icon(Icons.Outlined.Download, null, tint = Lime, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text("Get", style = MaterialTheme.typography.labelLarge)
        }
    }
}
