package app.murmur.voice.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.murmur.voice.R
import app.murmur.voice.data.ModelPack
import app.murmur.voice.ui.KeyboardViewModel
import app.murmur.voice.ui.components.Dot
import app.murmur.voice.ui.components.EmptyState
import app.murmur.voice.ui.components.SectionLabel
import app.murmur.voice.ui.theme.Coral
import app.murmur.voice.ui.theme.Hairline
import app.murmur.voice.ui.theme.Ink
import app.murmur.voice.ui.theme.Lime
import app.murmur.voice.ui.theme.LimeDark
import app.murmur.voice.ui.theme.Mist
import app.murmur.voice.ui.theme.Paper
import app.murmur.voice.ui.theme.Surface
import app.murmur.voice.ui.theme.SurfaceHigh

private const val BUNDLED_PACK_ID = "en-ru-uk"

@Composable
fun ModelsScreen(vm: KeyboardViewModel) {
    val packs by vm.packs.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) } // 0 all, 1 installed, 2 available
    var deletePack by remember { mutableStateOf<ModelPack?>(null) }
    val filtered = packs.filter {
        it.displayName.contains(query, true) || it.id.contains(query, true)
    }
    val installedPacks = filtered.filter { it.id in installed }.sortedBy { it.displayName }
    val availablePacks = filtered.filter { it.id !in installed }.sortedBy { it.displayName }
    val usedBytes = packs.filter { it.id in installed }.sumOf { it.bytes }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text(
            stringResource(R.string.languages_title),
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
        )
        Text(
            stringResource(R.string.languages_subtitle),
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
                        Icon(Icons.Outlined.Close, stringResource(R.string.languages_search_clear), tint = Mist, modifier = Modifier.size(18.dp))
                    }
                }
            },
            placeholder = {
                Text(stringResource(R.string.languages_search_placeholder), color = Mist, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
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
            Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.languages_count, installed.size, packs.size),
                style = MaterialTheme.typography.labelMedium,
                color = Mist,
            )
            if (query.isNotBlank()) {
                Text(
                    if (filtered.size == 1) stringResource(R.string.languages_match_one)
                    else stringResource(R.string.languages_match_many, filtered.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = Lime,
                )
            } else {
                Text(
                    stringResource(R.string.languages_storage, "%.1f MB".format(usedBytes / 1_000_000.0)),
                    style = MaterialTheme.typography.labelMedium,
                    color = Mist,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                0 to stringResource(R.string.languages_filter_all),
                1 to stringResource(R.string.languages_filter_installed),
                2 to stringResource(R.string.languages_filter_available),
            ).forEach { (value, label) ->
                val active = filter == value
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (active) Lime else SurfaceHigh)
                        .clickable { filter = value }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) Ink else Paper,
                        maxLines = 1,
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            Spacer(Modifier.height(16.dp))
            EmptyState(
                title = stringResource(R.string.languages_empty_title),
                body = stringResource(R.string.languages_empty_body, query),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
            ) {
                if (filter != 2 && installedPacks.isNotEmpty()) {
                    item(key = "header-installed") {
                        SectionLabel(stringResource(R.string.languages_section_installed), Modifier.padding(top = 2.dp))
                    }
                    items(items = installedPacks, key = { "i-" + it.id }) { pack ->
                        PackRow(
                            pack = pack,
                            isInstalled = true,
                            progress = downloads[pack.id],
                            error = errors[pack.id],
                            onDownload = { vm.download(pack) },
                            onDelete = { if (pack.id != BUNDLED_PACK_ID) deletePack = pack },
                        )
                    }
                }
                if (filter != 1 && availablePacks.isNotEmpty()) {
                    item(key = "header-available") {
                        SectionLabel(
                            if (installedPacks.isNotEmpty() && filter == 0) stringResource(R.string.languages_section_available)
                            else stringResource(R.string.languages_section_languages),
                            Modifier.padding(top = if (installedPacks.isNotEmpty() && filter == 0) 8.dp else 2.dp),
                        )
                    }
                    items(items = availablePacks, key = { "a-" + it.id }) { pack ->
                        PackRow(
                            pack = pack,
                            isInstalled = false,
                            progress = downloads[pack.id],
                            error = errors[pack.id],
                            onDownload = { vm.download(pack) },
                            onDelete = {},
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
            title = { Text(stringResource(R.string.dialog_remove_title)) },
            text = { Text(stringResource(R.string.dialog_remove_body, pack.displayName)) },
            confirmButton = {
                TextButton(onClick = { vm.delete(pack); deletePack = null }) {
                    Text(stringResource(R.string.action_remove), color = Coral)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletePack = null }) {
                    Text(stringResource(R.string.action_cancel), color = Mist)
                }
            },
        )
    }
}

@Composable
private fun PackRow(
    pack: ModelPack,
    isInstalled: Boolean,
    progress: Float?,
    error: String?,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    val isBundled = pack.id == BUNDLED_PACK_ID
    val statusText = when {
        progress != null -> stringResource(R.string.pack_downloading, (progress * 100).toInt())
        isInstalled && isBundled -> stringResource(R.string.pack_bundled, pack.sizeLabel)
        isInstalled -> stringResource(R.string.pack_ready, pack.sizeLabel)
        else -> pack.sizeLabel
    }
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
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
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
            when {
                progress != null -> {
                    Text(
                        "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = Lime,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
                isInstalled && isBundled -> {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(LimeDark)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(stringResource(R.string.pack_included), style = MaterialTheme.typography.labelLarge, color = Lime)
                    }
                }
                isInstalled -> {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = Mist),
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_remove), style = MaterialTheme.typography.labelLarge)
                    }
                }
                else -> {
                    Button(
                        onClick = onDownload,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = SurfaceHigh, contentColor = Paper),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                    ) {
                        Icon(Icons.Outlined.Download, null, tint = Lime, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.action_get), style = MaterialTheme.typography.labelLarge)
                    }
                }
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
        if (error != null) {
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    error,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = Coral,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (progress == null) {
                    TextButton(
                        onClick = onDownload,
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = Lime),
                    ) {
                        Text(stringResource(R.string.action_retry), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
