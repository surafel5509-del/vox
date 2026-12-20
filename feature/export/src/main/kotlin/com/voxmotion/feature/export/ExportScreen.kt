package com.voxmotion.feature.export

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.voxmotion.core.common.TimecodeFormatter
import com.voxmotion.core.data.ExportRepository
import com.voxmotion.core.data.ProjectRepository
import com.voxmotion.core.design.VoxCard
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.design.VoxLabeledSlider
import com.voxmotion.core.design.VoxPillBadge
import com.voxmotion.core.design.VoxPrimaryButton
import com.voxmotion.core.design.VoxRadii
import com.voxmotion.core.design.VoxSecondaryButton
import com.voxmotion.core.design.VoxSectionHeader
import com.voxmotion.core.design.VoxSpacing
import com.voxmotion.core.design.VoxStudioTopBar
import com.voxmotion.core.media.DeviceCapabilityInspector
import com.voxmotion.core.model.DeviceCapabilities
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.ExportConfig
import com.voxmotion.core.model.ExportJob
import com.voxmotion.core.model.ExportStatus
import com.voxmotion.core.model.ProjectAspectRatio
import com.voxmotion.core.model.VideoCodec
import com.voxmotion.core.model.VideoResolutionPreset
import com.voxmotion.core.storage.StudioStorageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ExportViewModel @Inject constructor(
    private val projectRepository: ProjectRepository,
    private val exportRepository: ExportRepository,
    private val capabilityInspector: DeviceCapabilityInspector,
    private val storageManager: StudioStorageManager
) : ViewModel() {

    val project = MutableStateFlow<DocumentaryProject?>(null)
    val capabilities = MutableStateFlow(DeviceCapabilities())
    val exports: StateFlow<List<ExportJob>> = exportRepository.observeExports()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun load(projectId: String?) {
        capabilities.value = capabilityInspector.inspect()
        if (projectId.isNullOrBlank()) return
        viewModelScope.launch {
            project.value = projectRepository.loadProject(projectId)
        }
    }

    fun startExport(config: ExportConfig, onMessage: (String) -> Unit) {
        val p = project.value ?: return onMessage("Open a project to export.")
        if (p.totalDurationMs < 200L) return onMessage("Add at least one clip to the timeline before exporting.")
        viewModelScope.launch {
            exportRepository.enqueueExport(p, config)
            onMessage("Export queued in background renderer.")
        }
    }

    fun cancel(jobId: String) {
        viewModelScope.launch { exportRepository.cancelExport(jobId) }
    }

    fun delete(job: ExportJob) {
        viewModelScope.launch { exportRepository.deleteExport(job) }
    }

    fun saveToFolder(job: ExportJob, targetUri: android.net.Uri, onMessage: (String) -> Unit) {
        val path = job.outputPath ?: return
        viewModelScope.launch {
            val res = storageManager.saveExportToFolder(File(path), targetUri)
            onMessage(res.fold({ "Saved MP4 to chosen folder." }, { "Save failed: ${it.message}" }))
        }
    }
}

@Composable
fun ExportScreen(
    projectId: String?,
    onBack: () -> Unit,
    viewModel: ExportViewModel = hiltViewModel()
) {
    LaunchedEffect(projectId) { viewModel.load(projectId) }
    val project by viewModel.project.collectAsStateWithLifecycle()
    val caps by viewModel.capabilities.collectAsStateWithLifecycle()
    val exports by viewModel.exports.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var resolution by remember { mutableStateOf(VideoResolutionPreset.FHD_1080P) }
    var aspectOverride by remember { mutableStateOf<ProjectAspectRatio?>(null) }
    var fps by remember { mutableStateOf(30) }
    var codec by remember { mutableStateOf(VideoCodec.H264) }
    var videoBitrate by remember { mutableStateOf(16f) }
    var audioBitrate by remember { mutableStateOf(192f) }
    var audioSampleRate by remember { mutableStateOf(48_000) }
    var audioChannels by remember { mutableStateOf(2) }
    var burnSubs by remember { mutableStateOf(true) }
    var saveToGallery by remember { mutableStateOf(true) }
    var fileName by remember(project?.id) {
        mutableStateOf((project?.title ?: "voxmotion_export").replace(Regex("[^a-zA-Z0-9_-]"), "_") + ".mp4")
    }
    var pendingSaveJob by remember { mutableStateOf<ExportJob?>(null) }

    val saveDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        val j = pendingSaveJob
        if (uri != null && j != null) {
            viewModel.saveToFolder(j, uri) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
        }
        pendingSaveJob = null
    }

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        VoxStudioTopBar(
            title = if (project != null) "Export • ${project!!.title}" else "Export History",
            subtitle = "Hardware-accelerated MediaCodec MP4 pipeline",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(VoxSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)
        ) {
            // Device Encoder Capabilities Card
            item {
                VoxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Memory, null, tint = VoxColors.AccentSecondary)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Device Encoder Capabilities", style = MaterialTheme.typography.titleMedium)
                            Text(caps.deviceSummary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VoxPillBadge(if (caps.supportsH264) "H.264 Ready" else "H.264 N/A", backgroundColor = if (caps.supportsH264) VoxColors.SuccessSoft else VoxColors.DangerSoft, contentColor = if (caps.supportsH264) VoxColors.Success else VoxColors.Danger)
                        VoxPillBadge(if (caps.supportsH265) "H.265 Ready" else "H.265 N/A", backgroundColor = if (caps.supportsH265) VoxColors.AccentSecondarySoft else VoxColors.BackgroundSecondary, contentColor = if (caps.supportsH265) VoxColors.AccentSecondary else VoxColors.TextSecondary)
                        VoxPillBadge("${caps.availableStorageMb} MB free", backgroundColor = VoxColors.BackgroundSecondary, contentColor = VoxColors.TextSecondary)
                    }
                }
            }

            // Export configuration when opened from a project
            if (project != null) {
                item {
                    val p = project!!
                    VoxCard {
                        Text("Output Configuration", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = fileName,
                            onValueChange = { fileName = it },
                            label = { Text("Output file name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("Resolution (device-checked)", style = MaterialTheme.typography.labelLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(VideoResolutionPreset.entries) { preset ->
                                val supported = preset in caps.supportedResolutions
                                FilterChip(
                                    selected = resolution == preset,
                                    enabled = supported,
                                    onClick = {
                                        resolution = preset
                                        videoBitrate = preset.recommendedVideoBitrateMbps.toFloat()
                                    },
                                    label = { Text(if (supported) preset.label else "${preset.label} (N/A)") }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Frame Rate", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(24, 25, 30, 50, 60).forEach { f ->
                                val ok = f in caps.supportedFps
                                FilterChip(
                                    selected = fps == f,
                                    enabled = ok,
                                    onClick = { fps = f },
                                    label = { Text("${f}fps") }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Video Codec", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = codec == VideoCodec.H264,
                                enabled = caps.supportsH264,
                                onClick = { codec = VideoCodec.H264 },
                                label = { Text("H.264 (AVC)") }
                            )
                            FilterChip(
                                selected = codec == VideoCodec.H265,
                                enabled = caps.supportsH265,
                                onClick = { codec = VideoCodec.H265 },
                                label = { Text("H.265 (HEVC)") }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Aspect Ratio", style = MaterialTheme.typography.labelLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { FilterChip(selected = aspectOverride == null, onClick = { aspectOverride = null }, label = { Text("Project (${p.settings.aspectRatio.label})") }) }
                            items(listOf(ProjectAspectRatio.LANDSCAPE_16_9, ProjectAspectRatio.VERTICAL_9_16, ProjectAspectRatio.SQUARE_1_1, ProjectAspectRatio.PORTRAIT_4_5)) { r ->
                                FilterChip(selected = aspectOverride == r, onClick = { aspectOverride = r }, label = { Text(r.label) })
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Audio Quality", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = audioSampleRate == 48_000, onClick = { audioSampleRate = 48_000 }, label = { Text("48 kHz") })
                            FilterChip(selected = audioSampleRate == 44_100, onClick = { audioSampleRate = 44_100 }, label = { Text("44.1 kHz") })
                            FilterChip(selected = audioChannels == 2, onClick = { audioChannels = 2 }, label = { Text("Stereo") })
                            FilterChip(selected = audioChannels == 1, onClick = { audioChannels = 1 }, label = { Text("Mono") })
                        }
                        VoxLabeledSlider("Video Bitrate", videoBitrate, "${videoBitrate.toInt()} Mbps", { videoBitrate = it }, valueRange = 2f..60f)
                        VoxLabeledSlider("Audio Bitrate (AAC)", audioBitrate, "${audioBitrate.toInt()} kbps", { audioBitrate = it }, valueRange = 96f..320f)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Burn subtitles into video", style = MaterialTheme.typography.bodyLarge)
                            Switch(checked = burnSubs, onCheckedChange = { burnSubs = it })
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Save copy to device Gallery", style = MaterialTheme.typography.bodyLarge)
                            Switch(checked = saveToGallery, onCheckedChange = { saveToGallery = it })
                        }
                        Spacer(Modifier.height(8.dp))
                        val estMb = ((videoBitrate * 1000f + audioBitrate) * (p.totalDurationMs / 1000f) / 8192f).toInt().coerceAtLeast(1)
                        Text(
                            "Duration: ${TimecodeFormatter.formatDurationShort(p.totalDurationMs)} • Est. size: ~$estMb MB • ${p.clipCount} clips across all tracks",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(12.dp))
                        VoxPrimaryButton(
                            text = "Start MP4 Export",
                            icon = Icons.Rounded.Download,
                            onClick = {
                                viewModel.startExport(
                                    ExportConfig(
                                        resolution = resolution,
                                        aspectRatioOverride = aspectOverride,
                                        fps = fps,
                                        videoCodec = codec,
                                        videoBitrateMbps = videoBitrate.toInt(),
                                        audioBitrateKbps = audioBitrate.toInt(),
                                        audioSampleRateHz = audioSampleRate,
                                        audioChannels = audioChannels,
                                        burnSubtitles = burnSubs,
                                        saveToGallery = saveToGallery,
                                        outputFileName = fileName
                                    )
                                ) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Export Queue & History
            item {
                VoxSectionHeader("Export Jobs & History (${exports.size})")
            }
            if (exports.isEmpty()) {
                item {
                    VoxCard {
                        Text("No exports yet. Configure your output above and tap Start MP4 Export.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else {
                items(exports, key = { it.id }) { job ->
                    VoxCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                when (job.status) {
                                    ExportStatus.COMPLETED -> Icons.Rounded.CheckCircle
                                    ExportStatus.FAILED, ExportStatus.CANCELLED -> Icons.Rounded.ErrorOutline
                                    else -> Icons.Rounded.Download
                                },
                                null,
                                tint = when (job.status) {
                                    ExportStatus.COMPLETED -> VoxColors.Success
                                    ExportStatus.FAILED, ExportStatus.CANCELLED -> VoxColors.Danger
                                    else -> VoxColors.AccentPrimary
                                }
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(job.projectTitle, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${job.config.resolution.label} • ${job.config.fps}fps • ${job.config.videoCodec.label} • ${job.status.name}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (job.status == ExportStatus.COMPLETED || job.status == ExportStatus.FAILED || job.status == ExportStatus.CANCELLED) {
                                IconButton(onClick = { viewModel.delete(job) }) {
                                    Icon(Icons.Rounded.Delete, "Delete")
                                }
                            } else {
                                IconButton(onClick = { viewModel.cancel(job.id) }) {
                                    Icon(Icons.Rounded.Cancel, "Cancel", tint = VoxColors.Danger)
                                }
                            }
                        }
                        if (job.status !in setOf(ExportStatus.COMPLETED, ExportStatus.FAILED, ExportStatus.CANCELLED)) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { job.progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(VoxRadii.Pill)),
                                color = VoxColors.AccentPrimary,
                                trackColor = VoxColors.TimelineBackground
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                buildString {
                                    append("${(job.progress * 100).toInt()}%")
                                    if (job.totalFrames > 0) append(" • Frame ${job.framesRendered}/${job.totalFrames}")
                                    job.etaSeconds?.let { append(" • ETA ${it}s") }
                                },
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        job.errorMessage?.let { err ->
                            Spacer(Modifier.height(6.dp))
                            Text(err, style = MaterialTheme.typography.bodyMedium, color = VoxColors.Danger)
                        }
                        if (job.status == ExportStatus.COMPLETED && job.outputPath != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "File: ${TimecodeFormatter.formatBytes(job.outputSizeBytes)} • ${if (job.galleryUri != null) "Saved to Gallery" else "Stored in app exports"}",
                                style = MaterialTheme.typography.labelSmall
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                VoxSecondaryButton(
                                    text = "Play",
                                    icon = Icons.Rounded.PlayArrow,
                                    onClick = { openVideoIntent(context, File(job.outputPath!!), false) },
                                    modifier = Modifier.weight(1f)
                                )
                                VoxSecondaryButton(
                                    text = "Share",
                                    icon = Icons.Rounded.Share,
                                    onClick = { openVideoIntent(context, File(job.outputPath!!), true) },
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = {
                                    pendingSaveJob = job
                                    saveDocLauncher.launch(job.config.outputFileName)
                                }) { Icon(Icons.Rounded.FolderOpen, "Save to folder", tint = VoxColors.AccentPrimary) }
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar)
    }
}

private fun openVideoIntent(context: Context, file: File, share: Boolean) {
    if (!file.exists()) return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = if (share) {
        Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    runCatching { context.startActivity(Intent.createChooser(intent, if (share) "Share Documentary" else "Play Export")) }
}
