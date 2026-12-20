package com.voxmotion.feature.assets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.voxmotion.core.common.TimecodeFormatter
import com.voxmotion.core.data.AssetRepository
import com.voxmotion.core.design.VoxCard
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.design.VoxEmptyState
import com.voxmotion.core.design.VoxPillBadge
import com.voxmotion.core.design.VoxPrimaryButton
import com.voxmotion.core.design.VoxRadii
import com.voxmotion.core.design.VoxSecondaryButton
import com.voxmotion.core.design.VoxSpacing
import com.voxmotion.core.model.AssetKind
import com.voxmotion.core.model.MediaAsset
import com.voxmotion.core.storage.StudioStorageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

enum class AssetSortMode(val label: String) {
    RECENT("Recent"),
    NAME("Name"),
    SIZE("Size")
}

@HiltViewModel
class AssetsViewModel @Inject constructor(
    private val assetRepository: AssetRepository,
    private val storageManager: StudioStorageManager
) : ViewModel() {
    val search = MutableStateFlow("")
    val kindFilter = MutableStateFlow<AssetKind?>(null)
    val folderFilter = MutableStateFlow<String?>(null)
    val favoritesOnly = MutableStateFlow(false)
    val sortMode = MutableStateFlow(AssetSortMode.RECENT)
    val duplicateHashes = MutableStateFlow<Set<String>>(emptySet())
    val folders = MutableStateFlow<List<String>>(emptyList())

    val assets: StateFlow<List<MediaAsset>> = combine(
        assetRepository.observeAssets(),
        search,
        kindFilter,
        folderFilter,
        combine(favoritesOnly, sortMode) { f, s -> f to s }
    ) { all, q, kind, folder, (fav, sort) ->
        duplicateHashes.value = assetRepository.findDuplicateHashes(all)
        folders.value = all.map { it.folderName }.distinct().sorted()
        all.filter { a ->
            (kind == null || a.kind == kind) &&
                (folder == null || a.folderName == folder) &&
                (!fav || a.isFavorite) &&
                (q.isBlank() || a.name.contains(q, ignoreCase = true))
        }.let { filtered ->
            when (sort) {
                AssetSortMode.RECENT -> filtered.sortedByDescending { it.lastUsedAtMs }
                AssetSortMode.NAME -> filtered.sortedBy { it.name.lowercase() }
                AssetSortMode.SIZE -> filtered.sortedByDescending { it.sizeBytes }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun createCaptureFile(extension: String): File {
        val dir = File(storageManager.assetsDir, "camera").apply { mkdirs() }
        return File(dir, "capture_${System.currentTimeMillis()}.$extension")
    }

    fun importUri(uri: Uri, kind: AssetKind, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val res = assetRepository.importFromUri(uri, kind)
            onDone(res.fold({ "Imported ${it.name}" }, { "Import failed: ${it.message}" }))
        }
    }

    fun importMultiple(uris: List<Uri>, kind: AssetKind, onDone: (String) -> Unit) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var ok = 0
            uris.forEach { uri ->
                if (assetRepository.importFromUri(uri, kind).isSuccess) ok++
            }
            onDone("Imported $ok of ${uris.size} item(s)")
        }
    }

    fun registerCapturedFile(file: File, kind: AssetKind, onDone: (String) -> Unit) {
        if (!file.exists() || file.length() == 0L) return onDone("Capture cancelled.")
        viewModelScope.launch {
            val mime = if (kind == AssetKind.VIDEO) "video/mp4" else "image/jpeg"
            val asset = assetRepository.registerLocalFile(file, file.name, kind, mime, "Camera")
            onDone("Saved ${asset.name} to Camera folder")
        }
    }

    fun moveToFolder(asset: MediaAsset, folderName: String) {
        viewModelScope.launch { assetRepository.updateFolder(asset.id, folderName) }
    }

    fun replaceAsset(asset: MediaAsset, uri: Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val res = assetRepository.replaceAsset(asset, uri)
            onDone(res.fold({ "Replaced with ${it.name}" }, { "Replace failed: ${it.message}" }))
        }
    }

    fun toggleFavorite(asset: MediaAsset) {
        viewModelScope.launch { assetRepository.toggleFavorite(asset.id, asset.isFavorite) }
    }

    fun deleteAsset(asset: MediaAsset) {
        viewModelScope.launch { assetRepository.deleteAsset(asset) }
    }

    fun scanMissing(onDone: (String) -> Unit) {
        viewModelScope.launch {
            val count = assetRepository.scanMissingMedia()
            onDone(if (count == 0) "All assets verified intact." else "$count missing media file(s) detected.")
        }
    }
}

@Composable
fun AssetsScreen(
    viewModel: AssetsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val assets by viewModel.assets.collectAsStateWithLifecycle()
    val query by viewModel.search.collectAsStateWithLifecycle()
    val selectedKind by viewModel.kindFilter.collectAsStateWithLifecycle()
    val selectedFolder by viewModel.folderFilter.collectAsStateWithLifecycle()
    val folderList by viewModel.folders.collectAsStateWithLifecycle()
    val favOnly by viewModel.favoritesOnly.collectAsStateWithLifecycle()
    val sort by viewModel.sortMode.collectAsStateWithLifecycle()
    val dupHashes by viewModel.duplicateHashes.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingKind by remember { mutableStateOf(AssetKind.IMAGE) }
    var replaceTarget by remember { mutableStateOf<MediaAsset?>(null) }
    var deleteTarget by remember { mutableStateOf<MediaAsset?>(null) }
    var folderTarget by remember { mutableStateOf<MediaAsset?>(null) }
    var previewTarget by remember { mutableStateOf<MediaAsset?>(null) }
    var pendingCaptureFile by remember { mutableStateOf<File?>(null) }

    val multiImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.importMultiple(uris, pendingKind) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
    }
    val replaceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val t = replaceTarget
        if (uri != null && t != null) {
            viewModel.replaceAsset(t, uri) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
        }
        replaceTarget = null
    }
    val takePhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingCaptureFile
        if (ok && f != null) viewModel.registerCapturedFile(f, AssetKind.IMAGE) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
        pendingCaptureFile = null
    }
    val recordVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val f = pendingCaptureFile
        if (ok && f != null) viewModel.registerCapturedFile(f, AssetKind.VIDEO) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
        pendingCaptureFile = null
    }

    Box(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = VoxSpacing.Md)) {
            Spacer(Modifier.height(VoxSpacing.Md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Media Library", style = MaterialTheme.typography.headlineMedium)
                TextButton(onClick = {
                    viewModel.scanMissing { msg -> scope.launch { snackbar.showSnackbar(msg) } }
                }) { Text("Scan Missing") }
            }
            Spacer(Modifier.height(VoxSpacing.Xs))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                VoxPrimaryButton("Video", { pendingKind = AssetKind.VIDEO; multiImportLauncher.launch(arrayOf("video/*")) }, icon = Icons.Rounded.Add, modifier = Modifier.weight(1f))
                VoxSecondaryButton("Photo", { pendingKind = AssetKind.IMAGE; multiImportLauncher.launch(arrayOf("image/*")) }, icon = Icons.Rounded.Add, modifier = Modifier.weight(1f))
                VoxSecondaryButton("Audio", { pendingKind = AssetKind.AUDIO; multiImportLauncher.launch(arrayOf("audio/*")) }, icon = Icons.Rounded.Add, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                VoxSecondaryButton("Shoot Photo", {
                    val f = viewModel.createCaptureFile("jpg")
                    pendingCaptureFile = f
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                    takePhotoLauncher.launch(uri)
                }, icon = Icons.Rounded.CameraAlt, modifier = Modifier.weight(1f))
                VoxSecondaryButton("Record Video", {
                    val f = viewModel.createCaptureFile("mp4")
                    pendingCaptureFile = f
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                    recordVideoLauncher.launch(uri)
                }, icon = Icons.Rounded.Videocam, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(VoxSpacing.Sm))
            OutlinedTextField(
                value = query,
                onValueChange = { viewModel.search.value = it },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                placeholder = { Text("Search imported media...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(VoxSpacing.Xs))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = selectedKind == null && selectedFolder == null && !favOnly,
                        onClick = { viewModel.kindFilter.value = null; viewModel.folderFilter.value = null; viewModel.favoritesOnly.value = false },
                        label = { Text("All") }
                    )
                }
                item {
                    FilterChip(selected = favOnly, onClick = { viewModel.favoritesOnly.value = !favOnly }, label = { Text("Favorites") })
                }
                items(folderList) { f ->
                    FilterChip(
                        selected = selectedFolder == f,
                        onClick = { viewModel.folderFilter.value = if (selectedFolder == f) null else f },
                        leadingIcon = { Icon(Icons.Rounded.Folder, null, modifier = Modifier.size(14.dp)) },
                        label = { Text(f) }
                    )
                }
                items(listOf(AssetKind.VIDEO, AssetKind.IMAGE, AssetKind.AUDIO, AssetKind.DOCUMENT, AssetKind.GRAPHIC, AssetKind.FONT)) { k ->
                    FilterChip(
                        selected = selectedKind == k,
                        onClick = { viewModel.kindFilter.value = if (selectedKind == k) null else k },
                        label = { Text(k.label) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AssetSortMode.entries.forEach { m ->
                    FilterChip(selected = sort == m, onClick = { viewModel.sortMode.value = m }, label = { Text(m.label) })
                }
            }

            if (assets.isEmpty()) {
                VoxEmptyState(
                    icon = Icons.Rounded.PermMedia,
                    title = "No media assets yet",
                    subtitle = "Import multiple videos, photos, audio, or fonts via SAF, or capture straight from your system camera app.",
                    actionLabel = "Import Photo",
                    onAction = { pendingKind = AssetKind.IMAGE; multiImportLauncher.launch(arrayOf("image/*")) }
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(VoxSpacing.Xs)
                ) {
                    items(assets, key = { it.id }) { asset ->
                        val assetHash = asset.sha256Hash
                        val isDup = assetHash != null && assetHash in dupHashes
                        VoxCard(onClick = { previewTarget = asset }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(62.dp)
                                        .clip(RoundedCornerShape(VoxRadii.Sm))
                                        .background(VoxColors.BackgroundSecondary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val assetThumb = asset.thumbnailPath
                                    when {
                                        asset.isMissing -> Icon(Icons.Rounded.BrokenImage, null, tint = VoxColors.Danger)
                                        assetThumb != null && File(assetThumb).exists() -> AsyncImage(
                                            model = File(assetThumb),
                                            contentDescription = asset.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        asset.kind == AssetKind.AUDIO -> Icon(Icons.Rounded.AudioFile, null, tint = VoxColors.TrackVoice)
                                        asset.kind == AssetKind.VIDEO -> Icon(Icons.Rounded.VideoFile, null, tint = VoxColors.AccentPrimary)
                                        else -> Icon(Icons.Rounded.Description, null, tint = VoxColors.TextSecondary)
                                    }
                                    if (asset.kind == AssetKind.VIDEO || asset.kind == AssetKind.AUDIO) {
                                        Icon(Icons.Rounded.PlayArrow, null, tint = VoxColors.AccentPrimary, modifier = Modifier.align(Alignment.BottomEnd).size(18.dp))
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(asset.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                    Text(
                                        buildString {
                                            append(asset.kind.label).append(" • ").append(asset.folderName)
                                            append(" • ").append(TimecodeFormatter.formatBytes(asset.sizeBytes))
                                            if (asset.durationMs > 0) append(" • ${TimecodeFormatter.formatDurationShort(asset.durationMs)}")
                                        },
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    if (asset.isMissing || isDup) {
                                        Spacer(Modifier.height(4.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (asset.isMissing) VoxPillBadge("Missing", backgroundColor = VoxColors.DangerSoft, contentColor = VoxColors.Danger)
                                            if (isDup) VoxPillBadge("Duplicate", backgroundColor = VoxColors.WarningSoft, contentColor = VoxColors.Warning)
                                        }
                                    }
                                }
                                IconButton(onClick = { folderTarget = asset }) {
                                    Icon(Icons.Rounded.Folder, "Move folder", tint = VoxColors.TextSecondary)
                                }
                                IconButton(onClick = { viewModel.toggleFavorite(asset) }) {
                                    Icon(
                                        if (asset.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        "Favorite",
                                        tint = if (asset.isFavorite) VoxColors.Danger else VoxColors.TextSecondary
                                    )
                                }
                                IconButton(onClick = { replaceTarget = asset; replaceLauncher.launch(arrayOf("*/*")) }) {
                                    Icon(Icons.Rounded.FindReplace, "Replace")
                                }
                                IconButton(onClick = { deleteTarget = asset }) {
                                    Icon(Icons.Rounded.Delete, "Delete", tint = VoxColors.TextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }

    previewTarget?.let { asset ->
        AssetPreviewDialog(asset = asset, onDismiss = { previewTarget = null })
    }

    folderTarget?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.folderName) }
        AlertDialog(
            onDismissRequest = { folderTarget = null },
            title = { Text("Assign Folder") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Folder name") }, singleLine = true) },
            confirmButton = {
                Button(onClick = { viewModel.moveToFolder(target, name); folderTarget = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { folderTarget = null }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            icon = { Icon(Icons.Rounded.Warning, null, tint = VoxColors.Danger) },
            title = { Text("Delete asset?") },
            text = { Text("Delete \"${target.name}\" from the studio library?") },
            confirmButton = { Button(onClick = { viewModel.deleteAsset(target); deleteTarget = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AssetPreviewDialog(asset: MediaAsset, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val mediaUri = asset.localPath?.let { File(it).let { f -> if (f.exists()) Uri.fromFile(f) else null } }
        ?: runCatching { Uri.parse(asset.uriString) }.getOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(asset.name, maxLines = 1) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (asset.kind) {
                    AssetKind.IMAGE, AssetKind.GRAPHIC, AssetKind.LOGO, AssetKind.TEXTURE -> {
                        AsyncImage(
                            model = asset.localPath?.let(::File) ?: asset.uriString,
                            contentDescription = asset.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(VoxRadii.Sm))
                        )
                    }
                    AssetKind.VIDEO, AssetKind.AUDIO -> {
                        if (mediaUri != null) {
                            val player = remember(mediaUri) {
                                ExoPlayer.Builder(context).build().apply {
                                    setMediaItem(MediaItem.fromUri(mediaUri))
                                    prepare()
                                    playWhenReady = true
                                }
                            }
                            DisposableEffect(player) { onDispose { player.release() } }
                            AndroidView(
                                factory = { ctx -> PlayerView(ctx).apply { this.player = player } },
                                modifier = Modifier.fillMaxWidth().height(if (asset.kind == AssetKind.VIDEO) 210.dp else 96.dp).clip(RoundedCornerShape(VoxRadii.Sm))
                            )
                        }
                    }
                    else -> Text("Preview unavailable for ${asset.kind.label} files.")
                }
                Text(
                    "${asset.kind.label} • ${TimecodeFormatter.formatBytes(asset.sizeBytes)}" +
                        (if (asset.width > 0) " • ${asset.width}×${asset.height}" else "") +
                        (if (asset.durationMs > 0) " • ${TimecodeFormatter.formatDurationShort(asset.durationMs)}" else ""),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
