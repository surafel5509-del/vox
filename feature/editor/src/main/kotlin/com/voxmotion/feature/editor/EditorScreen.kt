package com.voxmotion.feature.editor

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.FilterBAndW
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxmotion.core.common.TimecodeFormatter
import com.voxmotion.core.design.VoxCard
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.design.VoxLabeledSlider
import com.voxmotion.core.design.VoxPillBadge
import com.voxmotion.core.design.VoxPrimaryButton
import com.voxmotion.core.design.VoxRadii
import com.voxmotion.core.design.VoxSecondaryButton
import com.voxmotion.core.design.VoxSpacing
import com.voxmotion.core.model.AnimatableProperty
import com.voxmotion.core.model.AnimationPreset
import com.voxmotion.core.model.AnimationPresetRef
import com.voxmotion.core.model.AssetKind
import com.voxmotion.core.model.CubicBezierParams
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.EasingType
import com.voxmotion.core.model.PreviewQuality
import com.voxmotion.core.model.ProjectAspectRatio
import com.voxmotion.core.model.ShapeKind
import com.voxmotion.core.model.TimelineClip
import com.voxmotion.core.model.TimelineTrack
import com.voxmotion.core.model.TrackType
import com.voxmotion.core.model.TransitionSpec
import com.voxmotion.core.model.TransitionType
import com.voxmotion.core.model.VisualEffectType
import com.voxmotion.core.rendering.CompositionFrameRenderer
import kotlin.math.roundToInt

private enum class EditorSheet { NONE, ADD, STUDIO, INSPECTOR, ANIMATE, EFFECTS, TRANSITIONS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    projectId: String,
    onBack: () -> Unit,
    onExport: (String) -> Unit,
    onOpenStudio: (projectId: String, studioKey: String) -> Unit,
    viewModel: EditorViewModel = hiltViewModel()
) {
    LaunchedEffect(projectId) { viewModel.loadProject(projectId) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, projectId) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.reloadFromDisk(projectId)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val project by viewModel.project.collectAsStateWithLifecycle()
    val playheadMs by viewModel.playheadMs.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val selectedClipId by viewModel.selectedClipId.collectAsStateWithLifecycle()
    val saveStatus by viewModel.saveStatus.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()
    val waveforms by viewModel.waveforms.collectAsStateWithLifecycle()
    val assets by viewModel.assets.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val renderer = remember { CompositionFrameRenderer(context) }
    DisposableEffect(Unit) {
        onDispose {
            renderer.release()
            viewModel.markCleanExit()
        }
    }

    var activeSheet by remember { mutableStateOf(EditorSheet.NONE) }
    var isFullscreen by remember { mutableStateOf(false) }
    var settingsMenuOpen by remember { mutableStateOf(false) }
    var zoomPxPerSec by remember { mutableFloatStateOf(72f) }

    val proj = project ?: return Box(
        modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundPrimary),
        contentAlignment = Alignment.Center
    ) { Text("Loading documentary...", style = MaterialTheme.typography.titleMedium) }

    val selectedClip = selectedClipId?.let { proj.findClip(it)?.second }

    // Render live composition frame deterministically through the shared engine
    val previewScale = prefs.previewQuality.scaleFactor
    val renderW = (proj.settings.aspectRatio.ratioWidth * 48 * previewScale * 1.6f).toInt().coerceIn(320, 1280)
    val renderH = (proj.settings.aspectRatio.ratioHeight * 48 * previewScale * 1.6f).toInt().coerceIn(240, 1280)
    val frameBitmap = remember(proj, playheadMs, renderW, renderH, prefs.showSafeAreaGuides) {
        val bmp = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
        renderer.renderFrame(
            canvas = AndroidCanvas(bmp),
            project = proj,
            timeMs = playheadMs,
            width = renderW,
            height = renderH,
            showSafeGuides = prefs.showSafeAreaGuides,
            burnSubtitles = true,
            isExportMode = false
        )
        bmp
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VoxColors.BackgroundPrimary)
    ) {
        // Editor Top Bar
        Surface(color = VoxColors.BackgroundPrimary, shadowElevation = 1.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { viewModel.markCleanExit(); onBack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(proj.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "$saveStatus • ${proj.settings.aspectRatio.label} • ${proj.settings.fps}fps",
                        style = MaterialTheme.typography.labelSmall,
                        color = VoxColors.TextSecondary
                    )
                }
                IconButton(onClick = viewModel::undo, enabled = canUndo) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, "Undo", tint = if (canUndo) VoxColors.TextPrimary else VoxColors.TextMuted)
                }
                IconButton(onClick = viewModel::redo, enabled = canRedo) {
                    Icon(Icons.AutoMirrored.Rounded.Redo, "Redo", tint = if (canRedo) VoxColors.TextPrimary else VoxColors.TextMuted)
                }
                Box {
                    IconButton(onClick = { settingsMenuOpen = true }) {
                        Icon(Icons.Rounded.Tune, "Preview Settings")
                    }
                    DropdownMenu(expanded = settingsMenuOpen, onDismissRequest = { settingsMenuOpen = false }) {
                        ProjectAspectRatio.entries.forEach { ratio ->
                            DropdownMenuItem(
                                text = { Text("Ratio: ${ratio.label}") },
                                onClick = { viewModel.setAspectRatio(ratio); settingsMenuOpen = false }
                            )
                        }
                        PreviewQuality.entries.forEach { q ->
                            DropdownMenuItem(
                                text = { Text("Preview: ${q.label}") },
                                onClick = { viewModel.setPreviewQuality(q); settingsMenuOpen = false }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(if (prefs.darkEditingCanvas) "Light Canvas Backdrop" else "Dark Canvas Backdrop") },
                            onClick = { viewModel.toggleDarkCanvas(); settingsMenuOpen = false }
                        )
                        DropdownMenuItem(
                            text = { Text(if (prefs.showSafeAreaGuides) "Hide Safe Guides" else "Show Safe Guides") },
                            onClick = { viewModel.toggleSafeGuides(); settingsMenuOpen = false }
                        )
                        DropdownMenuItem(
                            text = { Text("Save Version Snapshot") },
                            onClick = { viewModel.saveNow("Manual checkpoint"); settingsMenuOpen = false }
                        )
                    }
                }
                Button(
                    onClick = { viewModel.saveNow("Pre-export"); onExport(proj.id) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(VoxRadii.Sm),
                    modifier = Modifier.padding(end = 6.dp).height(34.dp)
                ) {
                    Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export", fontSize = 12.sp)
                }
            }
        }

        // Real-Time Preview Stage
        val canvasBg = if (prefs.darkEditingCanvas) VoxColors.CanvasDark else VoxColors.CanvasLight
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (isFullscreen) 1f else 0.44f)
                .background(canvasBg)
                .padding(VoxSpacing.Sm),
            contentAlignment = Alignment.Center
        ) {
            val ar = proj.settings.aspectRatio.let { it.ratioWidth.toFloat() / it.ratioHeight.toFloat() }
            Box(
                modifier = Modifier
                    .aspectRatio(ar.coerceIn(0.45f, 2.2f))
                    .clip(RoundedCornerShape(6.dp))
                    .border(
                        width = if (selectedClip != null) 1.5.dp else 1.dp,
                        color = if (selectedClip != null) VoxColors.AccentPrimary.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp)
                    )
                    .pointerInput(selectedClip?.id) {
                        if (selectedClip != null) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                val dx = drag.x / size.width.toFloat()
                                val dy = drag.y / size.height.toFloat()
                                viewModel.updateSelectedTransform(recordHistory = false) { t ->
                                    t.copy(
                                        positionX = (t.positionX + dx).coerceIn(0.05f, 0.95f),
                                        positionY = (t.positionY + dy).coerceIn(0.05f, 0.95f)
                                    )
                                }
                            }
                        }
                    }
            ) {
                Image(
                    bitmap = frameBitmap.asImageBitmap(),
                    contentDescription = "Composition Preview",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            }
            IconButton(
                onClick = { isFullscreen = !isFullscreen },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    .size(34.dp)
            ) {
                Icon(
                    if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    "Toggle Fullscreen",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Transport Controls Bar
        Surface(color = VoxColors.BackgroundPrimary) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "${TimecodeFormatter.formatTimecode(playheadMs, proj.settings.fps)} / ${TimecodeFormatter.formatTimecode(proj.totalDurationMs, proj.settings.fps)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = VoxColors.TextPrimary
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { viewModel.seekTo(0L) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, "Start")
                    }
                    IconButton(onClick = { viewModel.stepFrame(-1) }, modifier = Modifier.size(32.dp)) {
                        Text("‹", fontSize = 22.sp, color = VoxColors.TextPrimary)
                    }
                    IconButton(
                        onClick = viewModel::togglePlayback,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(VoxColors.AccentPrimary)
                    ) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            "Play/Pause",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = { viewModel.stepFrame(1) }, modifier = Modifier.size(32.dp)) {
                        Text("›", fontSize = 22.sp, color = VoxColors.TextPrimary)
                    }
                    IconButton(onClick = { viewModel.seekTo(proj.totalDurationMs) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.SkipNext, "End")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { zoomPxPerSec = (zoomPxPerSec * 0.75f).coerceIn(28f, 220f) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.ZoomOut, "Zoom Out", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { zoomPxPerSec = (zoomPxPerSec * 1.3f).coerceIn(28f, 220f) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.ZoomIn, "Zoom In", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = viewModel::toggleSnap, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Rounded.GridOn,
                            "Snap",
                            tint = if (proj.settings.snappingEnabled) VoxColors.AccentPrimary else VoxColors.TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Multitrack Timeline Area
        if (!isFullscreen) {
            MultiTrackTimeline(
                project = proj,
                playheadMs = playheadMs,
                selectedClipId = selectedClipId,
                zoomPxPerSec = zoomPxPerSec,
                waveforms = waveforms,
                onSeek = viewModel::seekTo,
                onSelectClip = viewModel::selectClip,
                onMoveClip = { id, ms -> viewModel.moveClip(id, ms, recordHistory = false) },
                onTrimStart = viewModel::trimStart,
                onTrimEnd = viewModel::trimEnd,
                onToggleLock = viewModel::toggleTrackLock,
                onToggleHidden = viewModel::toggleTrackHidden,
                onToggleMuted = viewModel::toggleTrackMuted,
                modifier = Modifier.weight(0.56f)
            )
        }

        // Bottom Editing Toolbar
        Surface(color = VoxColors.BackgroundPrimary, shadowElevation = 4.dp) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item { ToolButton(Icons.Rounded.Add, "Add", VoxColors.AccentPrimary) { activeSheet = EditorSheet.ADD } }
                item { ToolButton(Icons.Rounded.AutoAwesome, "Studios", VoxColors.AccentSecondary) { activeSheet = EditorSheet.STUDIO } }
                item { ToolButton(Icons.Rounded.ContentCut, "Split", enabled = selectedClip != null) { viewModel.splitSelected() } }
                item { ToolButton(Icons.Rounded.ContentCopy, "Dup", enabled = selectedClip != null) { viewModel.duplicateSelected() } }
                item { ToolButton(Icons.Rounded.Tune, "Props", enabled = selectedClip != null) { activeSheet = EditorSheet.INSPECTOR } }
                item { ToolButton(Icons.Rounded.Animation, "Animate", enabled = selectedClip != null) { activeSheet = EditorSheet.ANIMATE } }
                item { ToolButton(Icons.Rounded.FilterBAndW, "Effects", enabled = selectedClip != null) { activeSheet = EditorSheet.EFFECTS } }
                item { ToolButton(Icons.Rounded.Timeline, "Trans", enabled = selectedClip != null) { activeSheet = EditorSheet.TRANSITIONS } }
                item { ToolButton(Icons.Rounded.Delete, "Delete", VoxColors.Danger, enabled = selectedClip != null) { viewModel.deleteSelected() } }
            }
        }
    }

    // Contextual Editing Sheets
    when (activeSheet) {
        EditorSheet.ADD -> AddMediaSheet(
            assets = assets,
            onDismiss = { activeSheet = EditorSheet.NONE },
            onAddAsset = { viewModel.addMediaAssetToTimeline(it); activeSheet = EditorSheet.NONE },
            onImportSaf = { uri, kind -> viewModel.importAndAddAsset(uri, kind); activeSheet = EditorSheet.NONE },
            onAddText = { viewModel.addQuickText(); activeSheet = EditorSheet.NONE },
            onAddShape = { viewModel.addQuickShape(it); activeSheet = EditorSheet.NONE },
            onAddMap = { viewModel.addQuickMap(); activeSheet = EditorSheet.NONE },
            onAddEvidence = { viewModel.addQuickEvidence(); activeSheet = EditorSheet.NONE },
            onAddChronology = { viewModel.addQuickChronology(); activeSheet = EditorSheet.NONE },
            onAddSubtitle = { viewModel.addQuickSubtitle(); activeSheet = EditorSheet.NONE }
        )

        EditorSheet.STUDIO -> StudiosLauncherSheet(
            onDismiss = { activeSheet = EditorSheet.NONE },
            onLaunch = { key ->
                activeSheet = EditorSheet.NONE
                viewModel.saveNow("Before studio edit")
                onOpenStudio(proj.id, key)
            }
        )

        EditorSheet.INSPECTOR -> selectedClip?.let { clip ->
            InspectorSheet(
                clip = clip,
                onDismiss = { activeSheet = EditorSheet.NONE },
                onUpdateTransform = { viewModel.updateSelectedTransform(false, it) },
                onUpdateAudio = viewModel::updateSelectedAudio
            )
        }

        EditorSheet.ANIMATE -> selectedClip?.let { clip ->
            AnimationSheet(
                clip = clip,
                playheadMs = playheadMs,
                onDismiss = { activeSheet = EditorSheet.NONE },
                onSetPresets = viewModel::setSelectedPreset,
                onAddKeyframe = viewModel::addKeyframeAtPlayhead,
                onDeleteKeyframe = viewModel::deleteKeyframe
            )
        }

        EditorSheet.EFFECTS -> selectedClip?.let { clip ->
            EffectsSheet(
                clip = clip,
                onDismiss = { activeSheet = EditorSheet.NONE },
                onApply = viewModel::toggleEffect,
                onRemove = viewModel::removeEffect
            )
        }

        EditorSheet.TRANSITIONS -> selectedClip?.let { clip ->
            TransitionsSheet(
                clip = clip,
                onDismiss = { activeSheet = EditorSheet.NONE },
                onApply = viewModel::setTransitions
            )
        }

        EditorSheet.NONE -> Unit
    }
}

@Composable
private fun MultiTrackTimeline(
    project: DocumentaryProject,
    playheadMs: Long,
    selectedClipId: String?,
    zoomPxPerSec: Float,
    waveforms: Map<String, FloatArray>,
    onSeek: (Long) -> Unit,
    onSelectClip: (String?) -> Unit,
    onMoveClip: (String, Long) -> Unit,
    onTrimStart: (String, Long) -> Unit,
    onTrimEnd: (String, Long) -> Unit,
    onToggleLock: (String) -> Unit,
    onToggleHidden: (String) -> Unit,
    onToggleMuted: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    val headerWidth = 104.dp
    val trackHeight = 46.dp
    val durationSec = ((project.totalDurationMs.coerceAtLeast(15_000L) + 10_000L) / 1000f)
    val contentWidthDp = (durationSec * zoomPxPerSec).dp
    val pxPerMs = with(density) { (zoomPxPerSec.dp.toPx()) / 1000f }
    val playheadOffsetPx = (playheadMs * pxPerMs).roundToInt()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(VoxColors.TimelineBackground)
    ) {
        // Track Headers Column
        Column(modifier = Modifier.width(headerWidth).background(VoxColors.BackgroundPrimary)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(VoxColors.BackgroundSecondary)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text("TRACKS (10)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
            Column(modifier = Modifier.verticalScroll(vScroll)) {
                project.tracks.sortedBy { it.zOrder }.forEach { track ->
                    val laneColor = trackColorFor(track.type)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(trackHeight)
                            .border(0.5.dp, VoxColors.Divider)
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.width(3.dp).height(26.dp).clip(RoundedCornerShape(2.dp)).background(laneColor))
                        Spacer(Modifier.width(5.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                track.name,
                                style = MaterialTheme.typography.labelSmall.copy(color = VoxColors.TextPrimary, fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                Icon(
                                    if (track.isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                    "Lock",
                                    tint = if (track.isLocked) VoxColors.Warning else VoxColors.TextMuted,
                                    modifier = Modifier.size(13.dp).clickable { onToggleLock(track.id) }
                                )
                                if (track.type.isAudioTrack) {
                                    Icon(
                                        if (track.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                        "Mute",
                                        tint = if (track.isMuted) VoxColors.Danger else VoxColors.TextMuted,
                                        modifier = Modifier.size(13.dp).clickable { onToggleMuted(track.id) }
                                    )
                                } else {
                                    Icon(
                                        if (track.isHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        "Hide",
                                        tint = if (track.isHidden) VoxColors.Danger else VoxColors.TextMuted,
                                        modifier = Modifier.size(13.dp).clickable { onToggleHidden(track.id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Scrollable Timeline Lanes & Ruler
        Box(modifier = Modifier.weight(1f).horizontalScroll(hScroll)) {
            Column(modifier = Modifier.width(contentWidthDp)) {
                // Scrubbable Time Ruler
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .background(VoxColors.BackgroundSecondary)
                        .pointerInput(pxPerMs) {
                            detectTapGestures { offset -> onSeek((offset.x / pxPerMs).toLong()) }
                        }
                        .pointerInput(pxPerMs) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                onSeek((change.position.x / pxPerMs).toLong())
                            }
                        }
                ) {
                    val totalSec = durationSec.toInt()
                    for (s in 0..totalSec) {
                        val x = s * 1000f * pxPerMs
                        drawLine(VoxColors.Border, Offset(x, size.height * 0.45f), Offset(x, size.height), strokeWidth = 1.5f)
                        drawLine(VoxColors.Divider, Offset(x + 500f * pxPerMs, size.height * 0.72f), Offset(x + 500f * pxPerMs, size.height), strokeWidth = 1f)
                    }
                }

                // Tracks & Clips
                Column(modifier = Modifier.verticalScroll(vScroll)) {
                    project.tracks.sortedBy { it.zOrder }.forEach { track ->
                        val laneColor = trackColorFor(track.type)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(trackHeight)
                                .border(0.5.dp, VoxColors.Divider)
                                .background(if (track.isLocked) Color(0xFFE9EBF0) else VoxColors.TimelineBackground)
                                .clickable { onSelectClip(null) }
                        ) {
                            track.clips.forEach { clip ->
                                val xPx = (clip.startMs * pxPerMs).roundToInt()
                                val wDp = with(density) { (clip.durationMs * pxPerMs).coerceAtLeast(36f).toDp() }
                                val isSelected = clip.id == selectedClipId
                                val peaks = waveforms[clip.id]

                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(xPx, 4) }
                                        .width(wDp)
                                        .height(trackHeight - 8.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(laneColor.copy(alpha = if (isSelected) 0.96f else 0.80f))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) Color.White else laneColor,
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .pointerInput(clip.id, pxPerMs) {
                                            detectTapGestures { onSelectClip(clip.id) }
                                        }
                                        .pointerInput(clip.id, pxPerMs) {
                                            detectDragGestures { change, drag ->
                                                change.consume()
                                                val deltaMs = (drag.x / pxPerMs).toLong()
                                                onMoveClip(clip.id, clip.startMs + deltaMs)
                                            }
                                        }
                                ) {
                                    // Waveform visualization behind audio/video clip label
                                    if (peaks != null && peaks.isNotEmpty()) {
                                        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp)) {
                                            val barW = size.width / peaks.size
                                            peaks.forEachIndexed { idx, amp ->
                                                val h = size.height * amp * 0.85f
                                                val top = (size.height - h) / 2f
                                                drawLine(
                                                    color = Color.White.copy(alpha = 0.35f),
                                                    start = Offset(idx * barW, top),
                                                    end = Offset(idx * barW, top + h),
                                                    strokeWidth = (barW * 0.6f).coerceAtLeast(1f)
                                                )
                                            }
                                        }
                                    }

                                    Text(
                                        text = clip.label,
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 10.dp)
                                    )

                                    // Left Trim Handle
                                    if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.CenterStart)
                                                .width(12.dp)
                                                .fillMaxHeight()
                                                .background(Color.White.copy(alpha = 0.85f))
                                                .pointerInput(clip.id, pxPerMs) {
                                                    detectDragGestures { change, drag ->
                                                        change.consume()
                                                        onTrimStart(clip.id, clip.startMs + (drag.x / pxPerMs).toLong())
                                                    }
                                                }
                                        )
                                        // Right Trim Handle
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.CenterEnd)
                                                .width(12.dp)
                                                .fillMaxHeight()
                                                .background(Color.White.copy(alpha = 0.85f))
                                                .pointerInput(clip.id, pxPerMs) {
                                                    detectDragGestures { change, drag ->
                                                        change.consume()
                                                        onTrimEnd(clip.id, clip.endMs + (drag.x / pxPerMs).toLong())
                                                    }
                                                }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Vertical Playhead Indicator
            Box(
                modifier = Modifier
                    .offset { IntOffset(playheadOffsetPx, 0) }
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(VoxColors.Danger)
            )
            Box(
                modifier = Modifier
                    .offset { IntOffset(playheadOffsetPx - 5, 0) }
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(VoxColors.Danger)
            )
        }
    }
}

private fun trackColorFor(type: TrackType): Color = when (type) {
    TrackType.MAIN_VIDEO -> VoxColors.TrackVideo
    TrackType.SECONDARY_VIDEO -> VoxColors.TrackSecondaryVideo
    TrackType.IMAGES -> VoxColors.TrackImage
    TrackType.MAPS -> VoxColors.TrackMap
    TrackType.SHAPES -> VoxColors.TrackShape
    TrackType.TEXT -> VoxColors.TrackText
    TrackType.SUBTITLES -> VoxColors.TrackSubtitle
    TrackType.VOICE_OVER -> VoxColors.TrackVoice
    TrackType.MUSIC -> VoxColors.TrackMusic
    TrackType.SFX -> VoxColors.TrackSfx
}

@Composable
private fun ToolButton(
    icon: ImageVector,
    label: String,
    tint: Color = VoxColors.TextPrimary,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val activeTint = if (enabled) tint else VoxColors.TextMuted
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(VoxRadii.Sm))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = activeTint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = activeTint)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddMediaSheet(
    assets: List<com.voxmotion.core.model.MediaAsset>,
    onDismiss: () -> Unit,
    onAddAsset: (com.voxmotion.core.model.MediaAsset) -> Unit,
    onImportSaf: (android.net.Uri, AssetKind) -> Unit,
    onAddText: () -> Unit,
    onAddShape: (ShapeKind) -> Unit,
    onAddMap: () -> Unit,
    onAddEvidence: () -> Unit,
    onAddChronology: () -> Unit,
    onAddSubtitle: () -> Unit
) {
    var pendingKind by remember { mutableStateOf(AssetKind.VIDEO) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportSaf(uri, pendingKind)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = VoxColors.BackgroundPrimary) {
        Column(modifier = Modifier.fillMaxWidth().padding(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Add to Timeline", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VoxPrimaryButton("Import Video", { pendingKind = AssetKind.VIDEO; picker.launch(arrayOf("video/*")) }, modifier = Modifier.weight(1f))
                VoxSecondaryButton("Photo", { pendingKind = AssetKind.IMAGE; picker.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f))
                VoxSecondaryButton("Audio", { pendingKind = AssetKind.AUDIO; picker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f))
            }
            Text("Documentary Elements", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = false, onClick = onAddText, label = { Text("+ Text") }) }
                item { FilterChip(selected = false, onClick = { onAddShape(ShapeKind.HIGHLIGHT_BAR) }, label = { Text("+ Bar") }) }
                item { FilterChip(selected = false, onClick = { onAddShape(ShapeKind.ARROW) }, label = { Text("+ Arrow") }) }
                item { FilterChip(selected = false, onClick = { onAddShape(ShapeKind.CIRCLE) }, label = { Text("+ Circle") }) }
                item { FilterChip(selected = false, onClick = onAddMap, label = { Text("+ Map") }) }
                item { FilterChip(selected = false, onClick = onAddEvidence, label = { Text("+ Evidence") }) }
                item { FilterChip(selected = false, onClick = onAddChronology, label = { Text("+ Chronology") }) }
                item { FilterChip(selected = false, onClick = onAddSubtitle, label = { Text("+ Subtitles") }) }
            }
            if (assets.isNotEmpty()) {
                Text("From Library (${assets.size})", style = MaterialTheme.typography.labelLarge)
                LazyColumn(modifier = Modifier.height(180.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(assets) { asset ->
                        VoxCard(onClick = { onAddAsset(asset) }, contentPadding = PaddingValues(10.dp)) {
                            Text("${asset.kind.label} • ${asset.name}", style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudiosLauncherSheet(
    onDismiss: () -> Unit,
    onLaunch: (String) -> Unit
) {
    val entries = listOf(
        Triple("maps", "Documentary Map Studio", Icons.Rounded.Map),
        Triple("typography", "Typography Studio", Icons.Rounded.TextFields),
        Triple("photos", "Historical Photo 2.5D", Icons.Rounded.PhotoFilter),
        Triple("evidence", "Evidence Board Builder", Icons.Rounded.FactCheck),
        Triple("chronology", "Chronology Timeline Builder", Icons.Rounded.Timeline),
        Triple("audio", "Audio & Voice-Over Studio", Icons.Rounded.Mic),
        Triple("subtitles", "Subtitle & Caption Studio", Icons.Rounded.ClosedCaption),
        Triple("ai", "AI Documentary Assistant", Icons.Rounded.AutoAwesome)
    )
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = VoxColors.BackgroundPrimary) {
        Column(modifier = Modifier.fillMaxWidth().padding(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Specialized Documentary Studios", style = MaterialTheme.typography.titleLarge)
            entries.forEach { (key, title, icon) ->
                VoxCard(onClick = { onLaunch(key) }, contentPadding = PaddingValues(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, tint = VoxColors.AccentPrimary)
                        Spacer(Modifier.width(12.dp))
                        Text(title, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InspectorSheet(
    clip: TimelineClip,
    onDismiss: () -> Unit,
    onUpdateTransform: ((com.voxmotion.core.model.ClipTransform) -> com.voxmotion.core.model.ClipTransform) -> Unit,
    onUpdateAudio: ((com.voxmotion.core.model.AudioClipSettings) -> com.voxmotion.core.model.AudioClipSettings) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = VoxColors.BackgroundPrimary) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Properties: ${clip.label}", style = MaterialTheme.typography.titleLarge)
            VoxLabeledSlider("Position X", clip.transform.positionX, "${(clip.transform.positionX * 100).toInt()}%", { v -> onUpdateTransform { it.copy(positionX = v) } })
            VoxLabeledSlider("Position Y", clip.transform.positionY, "${(clip.transform.positionY * 100).toInt()}%", { v -> onUpdateTransform { it.copy(positionY = v) } })
            VoxLabeledSlider("Scale", clip.transform.scaleX, "${String.format("%.2f", clip.transform.scaleX)}x", { v -> onUpdateTransform { it.copy(scaleX = v, scaleY = v) } }, valueRange = 0.2f..3f)
            VoxLabeledSlider("Rotation", clip.transform.rotationDeg, "${clip.transform.rotationDeg.toInt()}°", { v -> onUpdateTransform { it.copy(rotationDeg = v) } }, valueRange = -180f..180f)
            VoxLabeledSlider("Opacity", clip.transform.opacity, "${(clip.transform.opacity * 100).toInt()}%", { v -> onUpdateTransform { it.copy(opacity = v) } })
            VoxLabeledSlider("Volume", clip.audioSettings.volume, "${(clip.audioSettings.volume * 100).toInt()}%", { v -> onUpdateAudio { it.copy(volume = v) } }, valueRange = 0f..2f)
            VoxLabeledSlider("Gain (dB)", clip.audioSettings.gainDb, "${clip.audioSettings.gainDb.toInt()} dB", { v -> onUpdateAudio { it.copy(gainDb = v) } }, valueRange = -18f..18f)
            VoxLabeledSlider("Stereo Pan", clip.audioSettings.stereoBalance, String.format("%.2f", clip.audioSettings.stereoBalance), { v -> onUpdateAudio { it.copy(stereoBalance = v) } }, valueRange = -1f..1f)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Auto-Duck under Voice-Over")
                Switch(checked = clip.audioSettings.duckingEnabled, onCheckedChange = { d -> onUpdateAudio { it.copy(duckingEnabled = d) } })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Loop Audio Clip")
                Switch(checked = clip.audioSettings.isLooping, onCheckedChange = { l -> onUpdateAudio { it.copy(isLooping = l) } })
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnimationSheet(
    clip: TimelineClip,
    playheadMs: Long,
    onDismiss: () -> Unit,
    onSetPresets: (AnimationPresetRef?, AnimationPresetRef?) -> Unit,
    onAddKeyframe: (AnimatableProperty, Float, EasingType, CubicBezierParams) -> Unit,
    onDeleteKeyframe: (AnimatableProperty, String) -> Unit
) {
    var easing by remember { mutableStateOf(EasingType.EASE_IN_OUT) }
    var bezierX1 by remember { mutableFloatStateOf(0.25f) }
    var bezierY1 by remember { mutableFloatStateOf(0.10f) }
    var bezierX2 by remember { mutableFloatStateOf(0.25f) }
    var bezierY2 by remember { mutableFloatStateOf(1.00f) }
    var selectedProp by remember { mutableStateOf(AnimatableProperty.OPACITY) }
    var kfValue by remember { mutableFloatStateOf(1f) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = VoxColors.BackgroundPrimary) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Animation & Keyframes", style = MaterialTheme.typography.titleLarge)
            Text("In Preset (16 built-in)", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(selected = clip.presetIn == null, onClick = { onSetPresets(null, clip.presetOut) }, label = { Text("None") }) }
                items(AnimationPreset.entries) { preset ->
                    FilterChip(
                        selected = clip.presetIn?.preset == preset,
                        onClick = { onSetPresets(AnimationPresetRef(preset), clip.presetOut) },
                        label = { Text(preset.label) }
                    )
                }
            }
            Text("Out Preset", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(selected = clip.presetOut == null, onClick = { onSetPresets(clip.presetIn, null) }, label = { Text("None") }) }
                items(listOf(AnimationPreset.FADE_OUT, AnimationPreset.SLIDE_OUT, AnimationPreset.ZOOM_OUT, AnimationPreset.WIPE, AnimationPreset.MASK_REVEAL)) { preset ->
                    FilterChip(
                        selected = clip.presetOut?.preset == preset,
                        onClick = { onSetPresets(clip.presetIn, AnimationPresetRef(preset)) },
                        label = { Text(preset.label) }
                    )
                }
            }

            // Live Cubic Bézier Curve Preview
            Text("Timing Curve", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(EasingType.entries) { e -> FilterChip(selected = easing == e, onClick = { easing = e }, label = { Text(e.label) }) }
            }
            if (easing == EasingType.CUBIC_BEZIER) {
                Canvas(modifier = Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(VoxRadii.Sm)).background(VoxColors.BackgroundSecondary).padding(12.dp)) {
                    val path = Path().apply {
                        moveTo(0f, size.height)
                        cubicTo(size.width * bezierX1, size.height * (1f - bezierY1), size.width * bezierX2, size.height * (1f - bezierY2), size.width, 0f)
                    }
                    drawPath(path, VoxColors.AccentPrimary, style = Stroke(width = 5f))
                }
                VoxLabeledSlider("P1 X", bezierX1, String.format("%.2f", bezierX1), { bezierX1 = it })
                VoxLabeledSlider("P1 Y", bezierY1, String.format("%.2f", bezierY1), { bezierY1 = it })
                VoxLabeledSlider("P2 X", bezierX2, String.format("%.2f", bezierX2), { bezierX2 = it })
                VoxLabeledSlider("P2 Y", bezierY2, String.format("%.2f", bezierY2), { bezierY2 = it })
            }

            Text("Keyframe Editor @ ${TimecodeFormatter.formatTimecode((playheadMs - clip.startMs).coerceAtLeast(0L))}", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(AnimatableProperty.POSITION_X, AnimatableProperty.POSITION_Y, AnimatableProperty.SCALE_X, AnimatableProperty.ROTATION, AnimatableProperty.OPACITY, AnimatableProperty.BLUR, AnimatableProperty.CAMERA_ZOOM)) { prop ->
                    FilterChip(selected = selectedProp == prop, onClick = { selectedProp = prop; kfValue = prop.defaultValue }, label = { Text(prop.label) })
                }
            }
            val range = if (selectedProp == AnimatableProperty.ROTATION) -180f..180f else 0f..3f
            VoxLabeledSlider(selectedProp.label, kfValue, String.format("%.2f", kfValue), { kfValue = it }, valueRange = range)
            VoxPrimaryButton(
                text = "Set Keyframe at Playhead",
                onClick = { onAddKeyframe(selectedProp, kfValue, easing, CubicBezierParams(bezierX1, bezierY1, bezierX2, bezierY2)) },
                modifier = Modifier.fillMaxWidth()
            )
            clip.keyframes.forEach { track ->
                track.keyframes.forEach { kf ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${track.property.label} • ${kf.timeMs}ms → ${String.format("%.2f", kf.value)} (${kf.easing.label})", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { onDeleteKeyframe(track.property, kf.id) }) { Text("Remove", color = VoxColors.Danger) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EffectsSheet(
    clip: TimelineClip,
    onDismiss: () -> Unit,
    onApply: (VisualEffectType, Float) -> Unit,
    onRemove: (VisualEffectType) -> Unit
) {
    val supportedEffects = listOf(
        VisualEffectType.FILM_GRAIN, VisualEffectType.VIGNETTE, VisualEffectType.GAUSSIAN_BLUR,
        VisualEffectType.BRIGHTNESS, VisualEffectType.CONTRAST, VisualEffectType.SATURATION,
        VisualEffectType.SEPIA, VisualEffectType.BLACK_AND_WHITE, VisualEffectType.RGB_BALANCE
    )
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = VoxColors.BackgroundPrimary) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Visual Effects & Color Grading", style = MaterialTheme.typography.titleLarge)
            supportedEffects.forEach { fxType ->
                val active = clip.effects.firstOrNull { it.type == fxType }
                VoxCard(contentPadding = PaddingValues(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(fxType.label, style = MaterialTheme.typography.titleMedium)
                        Switch(checked = active != null, onCheckedChange = { on -> if (on) onApply(fxType, 0.5f) else onRemove(fxType) })
                    }
                    if (active != null) {
                        VoxLabeledSlider("Intensity", active.intensity, "${(active.intensity * 100).toInt()}%", { v -> onApply(fxType, v) })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransitionsSheet(
    clip: TimelineClip,
    onDismiss: () -> Unit,
    onApply: (TransitionSpec?, TransitionSpec?) -> Unit
) {
    var durMs by remember { mutableFloatStateOf((clip.transitionIn?.durationMs ?: 500L).toFloat()) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = VoxColors.BackgroundPrimary) {
        Column(modifier = Modifier.fillMaxWidth().padding(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Cinematic Transitions", style = MaterialTheme.typography.titleLarge)
            VoxLabeledSlider("Transition Duration", durMs, "${durMs.toInt()} ms", { durMs = it }, valueRange = 150f..2000f)
            Text("Transition In", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = clip.transitionIn == null, onClick = { onApply(null, clip.transitionOut) }, label = { Text("None") }) }
                items(TransitionType.entries) { t ->
                    FilterChip(selected = clip.transitionIn?.type == t, onClick = { onApply(TransitionSpec(t, durMs.toLong()), clip.transitionOut) }, label = { Text(t.label) })
                }
            }
            Text("Transition Out", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = clip.transitionOut == null, onClick = { onApply(clip.transitionIn, null) }, label = { Text("None") }) }
                items(TransitionType.entries) { t ->
                    FilterChip(selected = clip.transitionOut?.type == t, onClick = { onApply(clip.transitionIn, TransitionSpec(t, durMs.toLong())) }, label = { Text(t.label) })
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
