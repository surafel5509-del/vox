package com.voxmotion.feature.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FilterBAndW
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.NavigateBefore
import androidx.compose.material.icons.outlined.NavigateNext
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import com.voxmotion.core.common.TimecodeFormatter
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.model.AssetKind
import com.voxmotion.core.model.TimelineClip
import com.voxmotion.core.model.TimelineEngine
import com.voxmotion.core.model.TimelineTrack
import com.voxmotion.core.model.TrackType
import com.voxmotion.core.rendering.CompositionFrameRenderer
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun EditorScreen(
    projectId: String,
    onBack: () -> Unit,
    onExport: (String) -> Unit,
    onOpenStudio: (projectId: String, studioKey: String) -> Unit,
    viewModel: EditorViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val renderer = remember(context) { CompositionFrameRenderer(context) }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.saveNow(markCleanExit = false)
            renderer.release()
        }
    }

    LaunchedEffect(state.statusBanner) {
        if (state.statusBanner != null) {
            delay(2200L)
            viewModel.clearBanner()
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importMediaUri(it, AssetKind.VIDEO) }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importMediaUri(it, AssetKind.IMAGE) }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importMediaUri(it, AssetKind.AUDIO) }
    }

    val project = state.project
    if (state.isLoading || project == null) {
        Box(Modifier.fillMaxSize().background(VoxColors.BackgroundPrimary), contentAlignment = Alignment.Center) {
            if (state.error != null) Text(state.error ?: "Error", color = VoxColors.Danger)
            else CircularProgressIndicator(color = VoxColors.AccentPrimary)
        }
        return
    }

    val aspectRatio = (project.settings.aspectRatio.ratioWidth.toFloat() / project.settings.aspectRatio.ratioHeight.toFloat()).coerceIn(0.45f, 2.2f)
    val previewW = remember(aspectRatio) { if (aspectRatio >= 1f) 640 else (640f * aspectRatio).roundToInt().coerceAtLeast(240) }
    val previewH = remember(aspectRatio) { if (aspectRatio >= 1f) (640f / aspectRatio).roundToInt().coerceAtLeast(240) else 640 }
    val previewBitmap = remember(previewW, previewH) { Bitmap.createBitmap(previewW, previewH, Bitmap.Config.ARGB_8888) }
    val previewCanvas = remember(previewBitmap) { Canvas(previewBitmap) }
    DisposableEffect(previewBitmap) {
        onDispose { if (!previewBitmap.isRecycled) previewBitmap.recycle() }
    }

    // Render live composition into reusable Bitmap whenever project/playhead/guides change
    val frameImage = remember(project, state.playheadMs, state.showSafeGuides, previewBitmap) {
        if (!previewBitmap.isRecycled) {
            renderer.renderFrame(
                canvas = previewCanvas,
                project = project,
                timeMs = state.playheadMs,
                width = previewW,
                height = previewH,
                showSafeGuides = state.showSafeGuides
            )
        }
        previewBitmap.asImageBitmap()
    }

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundPrimary)) {
        // ---- Top Toolbar ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(VoxColors.BackgroundPrimary)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { viewModel.saveNow(markCleanExit = true); onBack() }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = VoxColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(project.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${project.settings.aspectRatio.label} • ${project.settings.resolution.label} • ${project.settings.fps}fps",
                    fontSize = 10.sp,
                    color = VoxColors.TextSecondary
                )
            }
            IconButton(onClick = viewModel::undo, enabled = state.canUndo) {
                Icon(Icons.AutoMirrored.Outlined.Undo, "Undo", tint = if (state.canUndo) VoxColors.TextPrimary else VoxColors.TextMuted)
            }
            IconButton(onClick = viewModel::redo, enabled = state.canRedo) {
                Icon(Icons.AutoMirrored.Outlined.Redo, "Redo", tint = if (state.canRedo) VoxColors.TextPrimary else VoxColors.TextMuted)
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = VoxColors.AccentPrimary,
                modifier = Modifier
                    .padding(end = 6.dp)
                    .clickable {
                        viewModel.saveNow(markCleanExit = false)
                        onExport(project.id)
                    }
            ) {
                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.FileDownload, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        HorizontalDivider(color = VoxColors.Divider)

        // ---- Preview Stage ----
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (state.activePanel == EditorPanelTab.NONE) 0.44f else 0.34f)
                .background(if (state.darkCanvas) VoxColors.CanvasDark else VoxColors.CanvasLight)
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(6.dp))
            ) {
                Image(
                    bitmap = frameImage,
                    contentDescription = "Live preview frame",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Status toast pill
            state.statusBanner?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xE0202124),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
                ) {
                    Text(msg, color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                }
            }

            // Compact canvas toggles (safe guides & light/dark backdrop)
            Row(
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(onClick = viewModel::toggleSafeGuides, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.GridOn, "Safe guides", tint = if (state.showSafeGuides) VoxColors.AccentPrimary else Color.White.copy(alpha = 0.72f), modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = viewModel::toggleDarkCanvas, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.FilterBAndW, "Canvas theme", tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(16.dp))
                }
            }
        }

        // ---- Transport Bar + CapCut Keyframe Diamond Control ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .background(VoxColors.BackgroundSecondary)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${TimecodeFormatter.formatTimecode(state.playheadMs, project.settings.fps)} / ${TimecodeFormatter.formatDurationShort(project.totalDurationMs)}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = VoxColors.TextPrimary
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { viewModel.stepFrames(-1) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.SkipPrevious, "Prev frame", modifier = Modifier.size(18.dp))
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(VoxColors.AccentPrimary)
                    .clickable(onClick = viewModel::togglePlayback),
                contentAlignment = Alignment.Center
            ) {
                Icon(if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, "Play/Pause", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = { viewModel.stepFrames(1) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.SkipNext, "Next frame", modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.weight(1f))

            // CapCut-style quick Keyframe diamond cluster right on transport bar!
            val selClip = state.selectedClip
            if (selClip != null) {
                val relMs = (state.playheadMs - selClip.startMs).coerceIn(0L, selClip.durationMs)
                val hasKf = TimelineEngine.hasKeyframeNear(selClip, state.activeKeyframeProp, relMs)
                IconButton(onClick = { viewModel.jumpToPrevKeyframe(state.activeKeyframeProp) }, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Outlined.NavigateBefore, "Prev KF", tint = VoxColors.TextSecondary, modifier = Modifier.size(16.dp))
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (hasKf) VoxColors.AccentPrimary else VoxColors.AccentPrimarySoft)
                        .clickable { viewModel.toggleKeyframeAtPlayhead(state.activeKeyframeProp) },
                    contentAlignment = Alignment.Center
                ) {
                    DiamondMark(
                        filled = hasKf,
                        color = if (hasKf) Color.White else VoxColors.AccentPrimary,
                        sizeDp = 11
                    )
                }
                IconButton(onClick = { viewModel.jumpToNextKeyframe(state.activeKeyframeProp) }, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Outlined.NavigateNext, "Next KF", tint = VoxColors.TextSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
        HorizontalDivider(color = VoxColors.Divider)

        // ---- Multi-Select Batch Action Bar ----
        if (state.multiSelectMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VoxColors.AccentPrimarySoft)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("${state.selectedClipIds.size} selected", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = VoxColors.AccentPrimary, modifier = Modifier.weight(1f))
                TextButton(onClick = { viewModel.nudgeSelectedClips(-200L) }) { Text("-0.2s", fontSize = 11.sp) }
                TextButton(onClick = { viewModel.nudgeSelectedClips(200L) }) { Text("+0.2s", fontSize = 11.sp) }
                IconButton(onClick = viewModel::copySelectedClips, modifier = Modifier.size(28.dp)) { Icon(Icons.Outlined.ContentCopy, "Copy", modifier = Modifier.size(16.dp)) }
                IconButton(onClick = viewModel::deleteSelectedClip, modifier = Modifier.size(28.dp)) { Icon(Icons.Outlined.Delete, "Delete", tint = VoxColors.Danger, modifier = Modifier.size(16.dp)) }
                TextButton(onClick = viewModel::clearSelection) { Text("Done", fontSize = 11.sp) }
            }
        }

        // ---- Timeline Controls Strip ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .background(VoxColors.TimelineBackground)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = viewModel::toggleSnapping, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Outlined.CenterFocusStrong, "Snap", tint = if (state.snappingEnabled) VoxColors.AccentPrimary else VoxColors.TextMuted, modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = viewModel::toggleMultiSelectMode, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Outlined.CheckBox, "Multi-select", tint = if (state.multiSelectMode) VoxColors.AccentPrimary else VoxColors.TextMuted, modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = { viewModel.addMarkerAtPlayhead("Marker") }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Outlined.BookmarkAdd, "Add marker", tint = VoxColors.Warning, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { viewModel.setZoom(state.pixelsPerSecond * 0.78f) }, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Outlined.ZoomOut, "Zoom out", modifier = Modifier.size(16.dp))
            }
            Text("${state.pixelsPerSecond.toInt()}px/s", fontSize = 10.sp, color = VoxColors.TextSecondary)
            IconButton(onClick = { viewModel.setZoom(state.pixelsPerSecond * 1.28f) }, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Outlined.ZoomIn, "Zoom in", modifier = Modifier.size(16.dp))
            }
        }

        // ---- Multi-Track Timeline (Pinch-to-Zoom + Markers + Keyframe Diamonds) ----
        val hScroll = rememberScrollState()
        val vScroll = rememberScrollState()
        val density = LocalDensity.current
        val pxPerMs = state.pixelsPerSecond / 1000f
        val timelineDurationMs = maxOf(project.totalDurationMs + 8_000L, 25_000L)
        val totalTimelineWidthDp = with(density) { (timelineDurationMs * pxPerMs).toDp() }
        val sortedTracks = remember(project.tracks) { project.tracks.sortedBy { it.zOrder } }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (state.activePanel == EditorPanelTab.NONE) 0.44f else 0.28f)
                .background(VoxColors.TimelineBackground)
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (zoom != 1f) viewModel.setZoom(state.pixelsPerSecond * zoom)
                    }
                }
        ) {
            // Track Headers
            Column(
                modifier = Modifier
                    .width(78.dp)
                    .fillMaxHeight()
                    .background(VoxColors.BackgroundSecondary)
                    .verticalScroll(vScroll)
            ) {
                Box(modifier = Modifier.height(24.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("TRACKS", fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = VoxColors.TextMuted)
                }
                sortedTracks.forEach { track ->
                    Row(
                        modifier = Modifier
                            .height(42.dp)
                            .fillMaxWidth()
                            .border(0.5.dp, VoxColors.Divider)
                            .clickable { viewModel.setPanelTab(EditorPanelTab.TRACKS) }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.name.take(9), fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${track.clips.size}", fontSize = 8.sp, color = VoxColors.TextMuted)
                        }
                        if (track.type.isAudioTrack) {
                            Icon(
                                if (track.isMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                                null,
                                tint = if (track.isMuted) VoxColors.Danger else VoxColors.TextMuted,
                                modifier = Modifier.size(13.dp).clickable { viewModel.toggleTrackMute(track.id) }
                            )
                        } else {
                            Icon(
                                if (!track.isHidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                null,
                                tint = if (track.isHidden) VoxColors.Danger else VoxColors.TextMuted,
                                modifier = Modifier.size(13.dp).clickable { viewModel.toggleTrackVisibility(track.id) }
                            )
                        }
                    }
                }
            }

            // Scrollable Tracks Canvas + Playhead
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(hScroll)
            ) {
                Box(modifier = Modifier.width(totalTimelineWidthDp).fillMaxHeight()) {
                    Column(modifier = Modifier.fillMaxWidth().verticalScroll(vScroll)) {
                        // Ruler + golden marker flags
                        Box(
                            modifier = Modifier
                                .height(24.dp)
                                .fillMaxWidth()
                                .background(VoxColors.BackgroundPrimary)
                                .pointerInput(pxPerMs) {
                                    detectHorizontalDragGestures { change, _ ->
                                        change.consume()
                                        viewModel.seekTo((change.position.x / pxPerMs).toLong())
                                    }
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val stepSec = if (state.pixelsPerSecond < 50f) 5 else if (state.pixelsPerSecond < 120f) 2 else 1
                                var sec = 0
                                while (sec * 1000L <= timelineDurationMs) {
                                    val x = sec * 1000f * pxPerMs
                                    drawLine(VoxColors.Border, Offset(x, size.height * 0.45f), Offset(x, size.height), 1.5f)
                                    sec += stepSec
                                }
                            }
                            project.markers.forEach { m ->
                                val mx = with(density) { (m.timeMs * pxPerMs).toDp() }
                                Box(
                                    modifier = Modifier
                                        .offset(x = mx - 6.dp, y = 2.dp)
                                        .size(12.dp)
                                        .rotate(45f)
                                        .background(Color(m.colorArgb))
                                        .clickable { viewModel.seekTo(m.timeMs) }
                                )
                            }
                        }

                        // Lanes
                        sortedTracks.forEach { track ->
                            TimelineLaneRow(
                                track = track,
                                pxPerMs = pxPerMs,
                                selectedClipId = state.selectedClipId,
                                selectedClipIds = state.selectedClipIds,
                                onSelectClip = viewModel::selectClip,
                                onMoveClip = { clipId, deltaMs ->
                                    val clip = track.clips.firstOrNull { it.id == clipId } ?: return@TimelineLaneRow
                                    viewModel.moveClip(clipId, track.id, (clip.startMs + deltaMs).coerceAtLeast(0L))
                                },
                                onTrimStart = { clipId, newStart -> viewModel.trimClipStart(clipId, newStart) },
                                onTrimEnd = { clipId, newEnd -> viewModel.trimClipEnd(clipId, newEnd) }
                            )
                        }
                    }

                    // Playhead line
                    val playheadOffsetPx = (state.playheadMs * pxPerMs).roundToInt()
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(playheadOffsetPx, 0) }
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(VoxColors.Danger)
                    )
                }
            }
        }

        // ---- Animated Docked Bottom Panel ----
        AnimatedContent(
            targetState = state.activePanel,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "docked_panel"
        ) { _ ->
            EditorDockedPanel(state = state, viewModel = viewModel)
        }

        HorizontalDivider(color = VoxColors.Divider)

        // ---- Bottom Tool Dock (CapCut-style compact scrollable icon bar) ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .background(VoxColors.BackgroundPrimary)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            DockActionButton("Edit", Icons.Outlined.Edit, state.activePanel == EditorPanelTab.EDIT) { viewModel.setPanelTab(EditorPanelTab.EDIT) }
            DockActionButton("Effects", Icons.Outlined.AutoAwesome, state.activePanel == EditorPanelTab.EFFECTS) { viewModel.setPanelTab(EditorPanelTab.EFFECTS) }
            DockActionButton("Transit.", Icons.Outlined.SwapHoriz, state.activePanel == EditorPanelTab.TRANSITIONS) { viewModel.setPanelTab(EditorPanelTab.TRANSITIONS) }
            DockActionButton("Animate", Icons.Outlined.Animation, state.activePanel == EditorPanelTab.ANIMATE) { viewModel.setPanelTab(EditorPanelTab.ANIMATE) }
            DockActionButton("Keyfrm", Icons.Outlined.StarOutline, state.activePanel == EditorPanelTab.KEYFRAMES) { viewModel.setPanelTab(EditorPanelTab.KEYFRAMES) }
            DockActionButton("Mask/Key", Icons.Outlined.Tune, state.activePanel == EditorPanelTab.MASK_CHROMA) { viewModel.setPanelTab(EditorPanelTab.MASK_CHROMA) }
            DockActionButton("Stickers", Icons.Outlined.EmojiEmotions, state.activePanel == EditorPanelTab.STICKERS) { viewModel.setPanelTab(EditorPanelTab.STICKERS) }
            DockActionButton("Audio", Icons.Outlined.GraphicEq, state.activePanel == EditorPanelTab.AUDIO) { viewModel.setPanelTab(EditorPanelTab.AUDIO) }
            DockActionButton("Tracks", Icons.Outlined.Layers, state.activePanel == EditorPanelTab.TRACKS) { viewModel.setPanelTab(EditorPanelTab.TRACKS) }
            DockActionButton("Markers", Icons.Outlined.BookmarkAdd, state.activePanel == EditorPanelTab.MARKERS) { viewModel.setPanelTab(EditorPanelTab.MARKERS) }
            DockActionButton("Split", Icons.Outlined.ContentCut, false) { viewModel.splitSelectedAtPlayhead() }
            DockActionButton("+Video", Icons.Outlined.VideoLibrary, false) { videoPicker.launch(arrayOf("video/*")) }
            DockActionButton("+Photo", Icons.Outlined.Image, false) { imagePicker.launch(arrayOf("image/*")) }
            DockActionButton("+Audio", Icons.Outlined.GraphicEq, false) { audioPicker.launch(arrayOf("audio/*")) }
            DockActionButton("+Text", Icons.Outlined.TextFields, false) {
                viewModel.saveNow(false); onOpenStudio(project.id, "typography")
            }
            DockActionButton("PhotoFX", Icons.Outlined.FilterBAndW, false) {
                viewModel.saveNow(false); onOpenStudio(project.id, "photos")
            }
            DockActionButton("Maps", Icons.Outlined.Map, false) {
                viewModel.saveNow(false); onOpenStudio(project.id, "maps")
            }
            DockActionButton("Evidence", Icons.Outlined.Layers, false) {
                viewModel.saveNow(false); onOpenStudio(project.id, "evidence")
            }
            DockActionButton("Timeline", Icons.Outlined.Timeline, false) {
                viewModel.saveNow(false); onOpenStudio(project.id, "chronology")
            }
            DockActionButton("AudioSt.", Icons.Outlined.GraphicEq, false) {
                viewModel.saveNow(false); onOpenStudio(project.id, "audio")
            }
            DockActionButton("Subtitles", Icons.Outlined.ClosedCaption, false) {
                viewModel.saveNow(false); onOpenStudio(project.id, "subtitles")
            }
            DockActionButton("AI Tools", Icons.Outlined.AutoAwesome, false) {
                viewModel.saveNow(false); onOpenStudio(project.id, "ai")
            }
        }
    }
}

@Composable
private fun TimelineLaneRow(
    track: TimelineTrack,
    pxPerMs: Float,
    selectedClipId: String?,
    selectedClipIds: Set<String>,
    onSelectClip: (String) -> Unit,
    onMoveClip: (String, Long) -> Unit,
    onTrimStart: (String, Long) -> Unit,
    onTrimEnd: (String, Long) -> Unit
) {
    val density = LocalDensity.current
    val laneColor = trackColor(track.type)

    Box(
        modifier = Modifier
            .height(42.dp)
            .fillMaxWidth()
            .border(0.5.dp, VoxColors.Divider)
    ) {
        track.clips.forEach { clip ->
            val isSelected = clip.id == selectedClipId || clip.id in selectedClipIds
            val startDp = with(density) { (clip.startMs * pxPerMs).toDp() }
            val widthDp = with(density) { (clip.durationMs * pxPerMs).coerceAtLeast(24f).toDp() }

            Box(
                modifier = Modifier
                    .offset(x = startDp, y = 3.dp)
                    .width(widthDp)
                    .height(36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (clip.isHidden) laneColor.copy(alpha = 0.28f)
                        else if (isSelected) laneColor
                        else laneColor.copy(alpha = 0.78f)
                    )
                    .border(if (isSelected) 2.dp else 0.5.dp, if (isSelected) Color.White else Color(0x44000000), RoundedCornerShape(6.dp))
                    .clickable { onSelectClip(clip.id) }
                    .pointerInput(clip.id, pxPerMs, clip.isLocked) {
                        if (!clip.isLocked) {
                            detectHorizontalDragGestures { change, dragAmount ->
                                change.consume()
                                onMoveClip(clip.id, (dragAmount / pxPerMs).toLong())
                            }
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (clip.isLocked) Icon(Icons.Outlined.Lock, null, tint = Color.White, modifier = Modifier.size(11.dp))
                    Text(
                        clip.label,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Render CapCut-style keyframe diamonds directly inside the clip bar!
                clip.keyframes.flatMap { it.keyframes }.forEach { kf ->
                    val kfX = with(density) { (kf.timeMs * pxPerMs).toDp() }
                    Box(
                        modifier = Modifier
                            .offset(x = kfX - 3.dp, y = 26.dp)
                            .size(6.dp)
                            .rotate(45f)
                            .background(Color(0xFFFFE066))
                    )
                }

                // Trim handles for selected clip
                if (isSelected && !clip.isLocked) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(8.dp)
                            .fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.85f))
                            .pointerInput(clip.id, pxPerMs) {
                                detectHorizontalDragGestures { change, drag ->
                                    change.consume()
                                    onTrimStart(clip.id, (clip.startMs + (drag / pxPerMs).toLong()).coerceAtLeast(0L))
                                }
                            }
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(8.dp)
                            .fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.85f))
                            .pointerInput(clip.id, pxPerMs) {
                                detectHorizontalDragGestures { change, drag ->
                                    change.consume()
                                    onTrimEnd(clip.id, (clip.endMs + (drag / pxPerMs).toLong()).coerceAtLeast(clip.startMs + 200L))
                                }
                            }
                    )
                }
            }
        }
    }
}

@Composable
private fun DockActionButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) VoxColors.AccentPrimarySoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = if (selected) VoxColors.AccentPrimary else VoxColors.TextPrimary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 9.5.sp, color = if (selected) VoxColors.AccentPrimary else VoxColors.TextSecondary, maxLines = 1)
    }
}

private fun trackColor(type: TrackType): Color = when (type) {
    TrackType.MAIN_VIDEO -> VoxColors.TrackVideo
    TrackType.SECONDARY_VIDEO -> VoxColors.TrackSecondaryVideo
    TrackType.IMAGES -> VoxColors.TrackImage
    TrackType.MAPS -> VoxColors.TrackMap
    TrackType.SHAPES -> VoxColors.TrackShape
    TrackType.STICKER -> Color(0xFFFF7043)
    TrackType.TEXT -> VoxColors.TrackText
    TrackType.SUBTITLES -> VoxColors.TrackSubtitle
    TrackType.EFFECTS -> Color(0xFFAB47BC)
    TrackType.VOICE_OVER -> VoxColors.TrackVoice
    TrackType.MUSIC -> VoxColors.TrackMusic
    TrackType.SFX -> VoxColors.TrackSfx
}
