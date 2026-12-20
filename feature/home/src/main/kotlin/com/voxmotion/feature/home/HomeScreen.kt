package com.voxmotion.feature.home

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.voxmotion.core.common.TimecodeFormatter
import com.voxmotion.core.data.AssetRepository
import com.voxmotion.core.data.ExportRepository
import com.voxmotion.core.data.ProjectRepository
import com.voxmotion.core.data.ProjectSummary
import com.voxmotion.core.design.VoxCard
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.design.VoxPillBadge
import com.voxmotion.core.design.VoxPrimaryButton
import com.voxmotion.core.design.VoxRadii
import com.voxmotion.core.design.VoxSectionHeader
import com.voxmotion.core.design.VoxSpacing
import com.voxmotion.core.model.DocumentaryTemplate
import com.voxmotion.core.model.DocumentaryTemplatesCatalog
import com.voxmotion.core.model.ExportJob
import com.voxmotion.core.model.ExportStatus
import com.voxmotion.core.model.MediaAsset
import com.voxmotion.core.model.ProjectAspectRatio
import com.voxmotion.core.model.ProjectSnapshot
import com.voxmotion.core.model.VideoResolutionPreset
import com.voxmotion.core.storage.StorageStats
import com.voxmotion.core.storage.StudioStorageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar
import javax.inject.Inject

data class HomeUiState(
    val recentProjects: List<ProjectSummary> = emptyList(),
    val recentAssets: List<MediaAsset> = emptyList(),
    val recentExports: List<ExportJob> = emptyList(),
    val storageStats: StorageStats? = null,
    val crashRecovery: ProjectSnapshot? = null,
    val templates: List<DocumentaryTemplate> = DocumentaryTemplatesCatalog.allTemplates.take(6)
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val projectRepository: ProjectRepository,
    private val assetRepository: AssetRepository,
    private val exportRepository: ExportRepository,
    private val storageManager: StudioStorageManager
) : ViewModel() {

    private val storageStats = MutableStateFlow<StorageStats?>(null)
    private val recoverySnapshot = MutableStateFlow<ProjectSnapshot?>(null)

    init {
        refreshDiagnostics()
    }

    val uiState: StateFlow<HomeUiState> = combine(
        projectRepository.observeProjects(),
        assetRepository.observeAssets(),
        exportRepository.observeExports(),
        storageStats,
        recoverySnapshot
    ) { projects, assets, exports, stats, recovery ->
        HomeUiState(
            recentProjects = projects.take(8),
            recentAssets = assets.take(8),
            recentExports = exports.take(5),
            storageStats = stats,
            crashRecovery = recovery
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun refreshDiagnostics() {
        viewModelScope.launch {
            storageStats.value = storageManager.computeStorageStats()
            recoverySnapshot.value = projectRepository.findCrashRecoverySnapshot()
        }
    }

    fun createProject(
        title: String,
        ratio: ProjectAspectRatio,
        resolution: VideoResolutionPreset,
        fps: Int,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            val project = projectRepository.createProject(
                title = title,
                aspectRatio = ratio,
                resolution = resolution,
                fps = fps
            )
            onCreated(project.id)
        }
    }

    fun createFromTemplate(templateId: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val project = projectRepository.createFromTemplate(templateId)
            onCreated(project.id)
        }
    }

    fun restoreRecovery(snapshot: ProjectSnapshot, onRestored: (String) -> Unit) {
        viewModelScope.launch {
            val restored = projectRepository.restoreSnapshot(snapshot)
            recoverySnapshot.value = null
            if (restored != null) onRestored(restored.id)
        }
    }

    fun dismissRecovery(snapshot: ProjectSnapshot) {
        viewModelScope.launch {
            projectRepository.markSessionCleanlyClosed(snapshot.projectId)
            recoverySnapshot.value = null
        }
    }
}

private data class QuickToolItem(val label: String, val routeKey: String, val icon: ImageVector, val tint: Color)

private val quickTools = listOf(
    QuickToolItem("Map Studio", "maps", Icons.Rounded.Map, VoxColors.AccentSecondary),
    QuickToolItem("Typography", "typography", Icons.Rounded.TextFields, VoxColors.TrackText),
    QuickToolItem("Photo 2.5D", "photos", Icons.Rounded.PhotoFilter, VoxColors.AccentPrimary),
    QuickToolItem("Evidence", "evidence", Icons.Rounded.FactCheck, VoxColors.Warning),
    QuickToolItem("Chronology", "chronology", Icons.Rounded.Timeline, VoxColors.TrackMap),
    QuickToolItem("Voice-Over", "audio", Icons.Rounded.Mic, VoxColors.TrackVoice),
    QuickToolItem("Subtitles", "subtitles", Icons.Rounded.ClosedCaption, VoxColors.TrackSubtitle),
    QuickToolItem("AI Script", "ai", Icons.Rounded.AutoAwesome, VoxColors.AccentPrimary)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenProject: (String) -> Unit,
    onNavigateToProjects: () -> Unit,
    onNavigateToTemplates: () -> Unit,
    onNavigateToAssets: () -> Unit,
    onOpenQuickTool: (projectId: String, toolKey: String) -> Unit,
    onOpenExports: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showCreateSheet by remember { mutableStateOf(false) }

    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    state.crashRecovery?.let { snapshot ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissRecovery(snapshot) },
            icon = { Icon(Icons.Rounded.Restore, null, tint = VoxColors.AccentPrimary) },
            title = { Text("Recover interrupted session?") },
            text = { Text("An auto-recovery checkpoint was saved during your last editing session. Restore it now to avoid losing changes.") },
            confirmButton = {
                Button(onClick = { viewModel.restoreRecovery(snapshot, onOpenProject) }) {
                    Text("Recover")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissRecovery(snapshot) }) {
                    Text("Discard")
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(VoxColors.BackgroundSecondary),
        contentPadding = PaddingValues(horizontal = VoxSpacing.Md, vertical = VoxSpacing.Md),
        verticalArrangement = Arrangement.spacedBy(VoxSpacing.Lg)
    ) {
        // Brand & Greeting Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$greeting, Director",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VoxColors.TextSecondary
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(VoxColors.AccentPrimary, VoxColors.AccentSecondary)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.MovieCreation, null, tint = Color.White, modifier = Modifier.size(17.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "VoxMotion Studio",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                VoxPillBadge(text = "PRO STUDIO")
            }
        }

        // Primary Hero Card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(VoxRadii.Xl),
                color = VoxColors.AccentPrimary
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(VoxColors.AccentPrimary, Color(0xFF4D3DC8), VoxColors.AccentSecondary)
                            )
                        )
                        .padding(VoxSpacing.Lg)
                ) {
                    Column {
                        VoxPillBadge(
                            text = "MULTITRACK DOCUMENTARY ENGINE",
                            backgroundColor = Color.White.copy(alpha = 0.2f),
                            contentColor = Color.White
                        )
                        Spacer(Modifier.height(VoxSpacing.Sm))
                        Text(
                            text = "Craft cinematic stories right from your phone",
                            style = MaterialTheme.typography.titleLarge.copy(color = Color.White, fontWeight = FontWeight.Bold)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Animated maps, kinetic typography, 2.5D photos, evidence boards & real MP4 export.",
                            style = MaterialTheme.typography.bodyMedium.copy(color = Color.White.copy(alpha = 0.88f))
                        )
                        Spacer(Modifier.height(VoxSpacing.Md))
                        Button(
                            onClick = { showCreateSheet = true },
                            shape = RoundedCornerShape(VoxRadii.Md),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = VoxColors.AccentPrimary
                            )
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Create New Documentary", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Continue Editing
        state.recentProjects.firstOrNull()?.let { latest ->
            item {
                VoxSectionHeader("Continue Editing")
                Spacer(Modifier.height(VoxSpacing.Xs))
                VoxCard(onClick = { onOpenProject(latest.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(width = 88.dp, height = 56.dp)
                                .clip(RoundedCornerShape(VoxRadii.Sm))
                                .background(VoxColors.CanvasDark),
                            contentAlignment = Alignment.Center
                        ) {
                            val latestThumb = latest.thumbnailPath
                            if (latestThumb != null && File(latestThumb).exists()) {
                                AsyncImage(
                                    model = File(latestThumb),
                                    contentDescription = latest.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(26.dp))
                            }
                        }
                        Spacer(Modifier.width(VoxSpacing.Sm))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(latest.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${latest.aspectRatio} • ${latest.widthPx}×${latest.heightPx} • ${TimecodeFormatter.formatDurationShort(latest.durationMs)}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        VoxPillBadge(text = "Resume")
                    }
                }
            }
        }

        // Quick Tools
        item {
            VoxSectionHeader("Quick Studios")
            Spacer(Modifier.height(VoxSpacing.Xs))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(VoxSpacing.Sm)) {
                items(quickTools) { tool ->
                    VoxCard(
                        modifier = Modifier.width(104.dp),
                        contentPadding = PaddingValues(vertical = 14.dp, horizontal = 8.dp),
                        onClick = {
                            val targetId = state.recentProjects.firstOrNull()?.id
                            if (targetId != null) {
                                onOpenQuickTool(targetId, tool.routeKey)
                            } else {
                                viewModel.createProject("Untitled Documentary", ProjectAspectRatio.LANDSCAPE_16_9, VideoResolutionPreset.FHD_1080P, 30) { id ->
                                    onOpenQuickTool(id, tool.routeKey)
                                }
                            }
                        }
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(tool.tint.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(tool.icon, null, tint = tool.tint, modifier = Modifier.size(21.dp))
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                tool.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = VoxColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Documentary Templates
        item {
            VoxSectionHeader("Documentary Templates", actionLabel = "See All", onAction = onNavigateToTemplates)
            Spacer(Modifier.height(VoxSpacing.Xs))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(VoxSpacing.Sm)) {
                items(state.templates) { tpl ->
                    VoxCard(
                        modifier = Modifier.width(210.dp),
                        contentPadding = PaddingValues(0.dp),
                        onClick = { viewModel.createFromTemplate(tpl.id, onOpenProject) }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(86.dp)
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(tpl.previewColorStart), Color(tpl.previewColorEnd))
                                    )
                                )
                                .padding(12.dp),
                            contentAlignment = Alignment.BottomStart
                        ) {
                            VoxPillBadge(
                                text = tpl.category.displayName,
                                backgroundColor = Color.White.copy(alpha = 0.2f),
                                contentColor = Color.White
                            )
                        }
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(tpl.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(4.dp))
                            Text(tpl.subtitle, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "${tpl.sceneCount} scenes • ${TimecodeFormatter.formatDurationShort(tpl.durationMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = VoxColors.AccentPrimary
                            )
                        }
                    }
                }
            }
        }

        // Recent Projects
        item {
            VoxSectionHeader("Recent Projects", actionLabel = "All Projects", onAction = onNavigateToProjects)
            Spacer(Modifier.height(VoxSpacing.Xs))
            if (state.recentProjects.isEmpty()) {
                VoxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.HistoryEdu, null, tint = VoxColors.AccentPrimary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("No documentaries yet", style = MaterialTheme.typography.titleMedium)
                            Text("Tap Create New Documentary or choose an editable template above.", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(VoxSpacing.Xs)) {
                    state.recentProjects.take(4).forEach { project ->
                        VoxCard(onClick = { onOpenProject(project.id) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(VoxRadii.Sm))
                                        .background(VoxColors.AccentPrimarySoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.MovieCreation, null, tint = VoxColors.AccentPrimary)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(project.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${project.aspectRatio} • ${project.clipCount} clips • ${TimecodeFormatter.formatDurationShort(project.durationMs)}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                VoxPillBadge(text = "v${project.versionNumber}", backgroundColor = VoxColors.BackgroundSecondary, contentColor = VoxColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }

        // Recently Imported Media
        item {
            VoxSectionHeader("Recently Imported Media", actionLabel = "Library", onAction = onNavigateToAssets)
            Spacer(Modifier.height(VoxSpacing.Xs))
            if (state.recentAssets.isEmpty()) {
                VoxCard(onClick = onNavigateToAssets) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Image, null, tint = VoxColors.AccentSecondary)
                        Spacer(Modifier.width(12.dp))
                        Text("Import photos, archive footage, or narration from your device.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(VoxSpacing.Xs)) {
                    items(state.recentAssets) { asset ->
                        VoxCard(
                            modifier = Modifier.width(116.dp),
                            contentPadding = PaddingValues(6.dp),
                            onClick = onNavigateToAssets
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(74.dp)
                                    .clip(RoundedCornerShape(VoxRadii.Sm))
                                    .background(VoxColors.BackgroundSecondary),
                                contentAlignment = Alignment.Center
                            ) {
                                val assetThumb = asset.thumbnailPath
                                if (assetThumb != null && File(assetThumb).exists()) {
                                    AsyncImage(
                                        model = File(assetThumb),
                                        contentDescription = asset.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text(asset.kind.label, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(asset.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // Storage Summary
        state.storageStats?.let { stats ->
            item {
                VoxSectionHeader("Storage")
                Spacer(Modifier.height(VoxSpacing.Xs))
                VoxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Storage, null, tint = VoxColors.AccentSecondary)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Studio uses ${TimecodeFormatter.formatBytes(stats.totalAppBytes)}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "${TimecodeFormatter.formatBytes(stats.deviceAvailableBytes)} available on device",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val ratio = (stats.totalAppBytes.toFloat() / (stats.totalAppBytes + stats.deviceAvailableBytes).coerceAtLeast(1L)).coerceIn(0.02f, 1f)
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(VoxRadii.Pill)),
                        color = VoxColors.AccentSecondary,
                        trackColor = VoxColors.TimelineBackground
                    )
                }
            }
        }

        // Export History
        if (state.recentExports.isNotEmpty()) {
            item {
                VoxSectionHeader("Export History", actionLabel = "Manage", onAction = onOpenExports)
                Spacer(Modifier.height(VoxSpacing.Xs))
                Column(verticalArrangement = Arrangement.spacedBy(VoxSpacing.Xs)) {
                    state.recentExports.forEach { job ->
                        VoxCard(onClick = onOpenExports) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = when (job.status) {
                                        ExportStatus.COMPLETED -> Icons.Rounded.CheckCircle
                                        ExportStatus.FAILED, ExportStatus.CANCELLED -> Icons.Rounded.ErrorOutline
                                        else -> Icons.Rounded.MovieCreation
                                    },
                                    contentDescription = null,
                                    tint = when (job.status) {
                                        ExportStatus.COMPLETED -> VoxColors.Success
                                        ExportStatus.FAILED, ExportStatus.CANCELLED -> VoxColors.Danger
                                        else -> VoxColors.AccentPrimary
                                    }
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(job.projectTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${job.config.resolution.label} • ${job.config.fps}fps • ${job.status.name.lowercase().replaceFirstChar { it.uppercase() }}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                if (job.outputSizeBytes > 0L) {
                                    Text(TimecodeFormatter.formatBytes(job.outputSizeBytes), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateSheet) {
        CreateProjectSheet(
            onDismiss = { showCreateSheet = false },
            onCreate = { title, ratio, res, fps ->
                showCreateSheet = false
                viewModel.createProject(title, ratio, res, fps, onOpenProject)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateProjectSheet(
    onDismiss: () -> Unit,
    onCreate: (String, ProjectAspectRatio, VideoResolutionPreset, Int) -> Unit
) {
    var title by remember { mutableStateOf("Untitled Documentary") }
    var ratio by remember { mutableStateOf(ProjectAspectRatio.LANDSCAPE_16_9) }
    var resolution by remember { mutableStateOf(VideoResolutionPreset.FHD_1080P) }
    var fps by remember { mutableStateOf(30) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = VoxColors.BackgroundPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VoxSpacing.Lg, vertical = VoxSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)
        ) {
            Text("New Documentary Project", style = MaterialTheme.typography.headlineMedium)
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Project Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text("Aspect Ratio", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ProjectAspectRatio.entries) { item ->
                    FilterChip(
                        selected = ratio == item,
                        onClick = { ratio = item },
                        label = { Text(item.label) }
                    )
                }
            }
            Text("Target Resolution", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(VideoResolutionPreset.entries) { item ->
                    FilterChip(
                        selected = resolution == item,
                        onClick = { resolution = item },
                        label = { Text(item.label) }
                    )
                }
            }
            Text("Frame Rate", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(24, 25, 30, 50, 60).forEach { f ->
                    FilterChip(selected = fps == f, onClick = { fps = f }, label = { Text("${f}p") })
                }
            }
            VoxPrimaryButton(
                text = "Create & Open Editor",
                onClick = { onCreate(title, ratio, resolution, fps) },
                icon = Icons.Rounded.Add,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(VoxSpacing.Md))
        }
    }
}
