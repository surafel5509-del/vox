package com.voxmotion.feature.assets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoFile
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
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
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class AssetsViewModel @Inject constructor(
    private val assetRepository: AssetRepository
) : ViewModel() {
    val search = MutableStateFlow("")
    val kindFilter = MutableStateFlow<AssetKind?>(null)
    val favoritesOnly = MutableStateFlow(false)
    val duplicateHashes = MutableStateFlow<Set<String>>(emptySet())

    val assets: StateFlow<List<MediaAsset>> = combine(
        assetRepository.observeAssets(),
        search,
        kindFilter,
        favoritesOnly
    ) { all, q, kind, fav ->
        duplicateHashes.value = assetRepository.findDuplicateHashes(all)
        all.filter { a ->
            (kind == null || a.kind == kind) &&
                (!fav || a.isFavorite) &&
                (q.isBlank() || a.name.contains(q, ignoreCase = true))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun importUri(uri: Uri, kind: AssetKind, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val res = assetRepository.importFromUri(uri, kind)
            onDone(res.fold({ "Imported ${it.name}" }, { "Import failed: ${it.message}" }))
        }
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
    val assets by viewModel.assets.collectAsStateWithLifecycle()
    val query by viewModel.search.collectAsStateWithLifecycle()
    val selectedKind by viewModel.kindFilter.collectAsStateWithLifecycle()
    val favOnly by viewModel.favoritesOnly.collectAsStateWithLifecycle()
    val dupHashes by viewModel.duplicateHashes.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingKind by remember { mutableStateOf(AssetKind.IMAGE) }
    var replaceTarget by remember { mutableStateOf<MediaAsset?>(null) }
    var deleteTarget by remember { mutableStateOf<MediaAsset?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importUri(uri, pendingKind) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
    }
    val replaceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val t = replaceTarget
        if (uri != null && t != null) {
            viewModel.replaceAsset(t, uri) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
        }
        replaceTarget = null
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                VoxPrimaryButton(
                    text = "Video",
                    icon = Icons.Rounded.Add,
                    onClick = { pendingKind = AssetKind.VIDEO; importLauncher.launch(arrayOf("video/*")) },
                    modifier = Modifier.weight(1f)
                )
                VoxSecondaryButton(
                    text = "Photo",
                    icon = Icons.Rounded.Add,
                    onClick = { pendingKind = AssetKind.IMAGE; importLauncher.launch(arrayOf("image/*")) },
                    modifier = Modifier.weight(1f)
                )
                VoxSecondaryButton(
                    text = "Audio",
                    icon = Icons.Rounded.Add,
                    onClick = { pendingKind = AssetKind.AUDIO; importLauncher.launch(arrayOf("audio/*")) },
                    modifier = Modifier.weight(1f)
                )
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
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedKind == null && !favOnly,
                        onClick = { viewModel.kindFilter.value = null; viewModel.favoritesOnly.value = false },
                        label = { Text("All") }
                    )
                }
                item {
                    FilterChip(
                        selected = favOnly,
                        onClick = { viewModel.favoritesOnly.value = !favOnly },
                        label = { Text("Favorites") }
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
            Spacer(Modifier.height(VoxSpacing.Xs))

            if (assets.isEmpty()) {
                VoxEmptyState(
                    icon = Icons.Rounded.PermMedia,
                    title = "No media assets yet",
                    subtitle = "Import videos, historical photos, voice-overs, music, or documents safely using Android's file picker.",
                    actionLabel = "Import Photo",
                    onAction = { pendingKind = AssetKind.IMAGE; importLauncher.launch(arrayOf("image/*")) }
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(VoxSpacing.Xs)
                ) {
                    items(assets, key = { it.id }) { asset ->
                        val assetHash = asset.sha256Hash
                        val isDup = assetHash != null && assetHash in dupHashes
                        VoxCard {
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
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(asset.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                    Text(
                                        buildString {
                                            append(asset.kind.label)
                                            append(" • ").append(TimecodeFormatter.formatBytes(asset.sizeBytes))
                                            if (asset.width > 0) append(" • ${asset.width}×${asset.height}")
                                            if (asset.durationMs > 0) append(" • ${TimecodeFormatter.formatDurationShort(asset.durationMs)}")
                                        },
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    if (asset.isMissing || isDup) {
                                        Spacer(Modifier.height(4.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (asset.isMissing) {
                                                VoxPillBadge("Missing file", backgroundColor = VoxColors.DangerSoft, contentColor = VoxColors.Danger)
                                            }
                                            if (isDup) {
                                                VoxPillBadge("Duplicate", backgroundColor = VoxColors.WarningSoft, contentColor = VoxColors.Warning)
                                            }
                                        }
                                    }
                                }
                                IconButton(onClick = { viewModel.toggleFavorite(asset) }) {
                                    Icon(
                                        if (asset.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        "Favorite",
                                        tint = if (asset.isFavorite) VoxColors.Danger else VoxColors.TextSecondary
                                    )
                                }
                                IconButton(onClick = {
                                    replaceTarget = asset
                                    replaceLauncher.launch(arrayOf("*/*"))
                                }) { Icon(Icons.Rounded.FindReplace, "Replace") }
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

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            icon = { Icon(Icons.Rounded.Warning, null, tint = VoxColors.Danger) },
            title = { Text("Delete asset?") },
            text = { Text("Delete \"${target.name}\" from the studio library? Projects referencing it will show a missing-media indicator.") },
            confirmButton = { Button(onClick = { viewModel.deleteAsset(target); deleteTarget = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}
