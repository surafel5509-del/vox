package com.voxmotion.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.NavigateBefore
import androidx.compose.material.icons.outlined.NavigateNext
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.ui.draw.rotate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxmotion.core.common.TimecodeFormatter
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.model.AnimatableProperty
import com.voxmotion.core.model.AnimationEvaluator
import com.voxmotion.core.model.AnimationPreset
import com.voxmotion.core.model.ClipPayload
import com.voxmotion.core.model.CubicBezierPreset
import com.voxmotion.core.model.EasingType
import com.voxmotion.core.model.EffectCategory
import com.voxmotion.core.model.MaskKind
import com.voxmotion.core.model.PhotoAdjustments
import com.voxmotion.core.model.StickerKind
import com.voxmotion.core.model.TimelineEngine
import com.voxmotion.core.model.TrackType
import com.voxmotion.core.model.TransitionType
import com.voxmotion.core.model.VisualEffectType

@Composable
fun EditorDockedPanel(
    state: EditorUiState,
    viewModel: EditorViewModel
) {
    if (state.activePanel == EditorPanelTab.NONE) return
    val clip = state.selectedClip
    val project = state.project ?: return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(238.dp)
            .background(VoxColors.BackgroundPrimary)
            .border(1.dp, VoxColors.Border)
    ) {
        // Header strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(VoxColors.BackgroundSecondary)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.activePanel.label + (clip?.let { " • ${it.label.take(22)}" } ?: ""),
                style = MaterialTheme.typography.labelLarge,
                color = VoxColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { viewModel.setPanelTab(EditorPanelTab.NONE) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Outlined.Close, "Close panel", tint = VoxColors.TextSecondary, modifier = Modifier.size(18.dp))
            }
        }
        HorizontalDivider(color = VoxColors.Divider)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (state.activePanel) {
                EditorPanelTab.EDIT -> EditPanelContent(state, viewModel)
                EditorPanelTab.EFFECTS -> EffectsPanelContent(state, viewModel)
                EditorPanelTab.TRANSITIONS -> TransitionsPanelContent(state, viewModel)
                EditorPanelTab.ANIMATE -> AnimatePanelContent(state, viewModel)
                EditorPanelTab.KEYFRAMES -> KeyframesPanelContent(state, viewModel)
                EditorPanelTab.MASK_CHROMA -> MaskChromaPanelContent(state, viewModel)
                EditorPanelTab.STICKERS -> StickersPanelContent(viewModel)
                EditorPanelTab.AUDIO -> AudioPanelContent(state, viewModel)
                EditorPanelTab.TRACKS -> TracksPanelContent(project, viewModel)
                EditorPanelTab.MARKERS -> MarkersPanelContent(state, project, viewModel)
                EditorPanelTab.NONE -> Unit
            }
        }
    }
}

@Composable
private fun EditPanelContent(state: EditorUiState, vm: EditorViewModel) {
    val clip = state.selectedClip
    if (clip == null) {
        Text("Select a clip on the timeline to edit, split, reverse, freeze, flip, crop or adjust speed.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AssistChip(onClick = { vm.splitSelectedAtPlayhead() }, label = { Text("Split") }, leadingIcon = { Icon(Icons.Outlined.ContentCut, null, modifier = Modifier.size(16.dp)) })
        AssistChip(onClick = { vm.createFreezeFrameAtPlayhead() }, label = { Text("Freeze") }, leadingIcon = { Icon(Icons.Outlined.Pause, null, modifier = Modifier.size(16.dp)) })
        AssistChip(onClick = { vm.copySelectedClips() }, label = { Text("Copy") }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(16.dp)) })
        if (state.clipboardCount > 0) {
            AssistChip(onClick = { vm.pasteAtPlayhead() }, label = { Text("Paste") }, leadingIcon = { Icon(Icons.Outlined.ContentPaste, null, modifier = Modifier.size(16.dp)) })
        }
        AssistChip(onClick = { vm.duplicateSelectedClip() }, label = { Text("Duplicate") })
        AssistChip(
            onClick = { vm.toggleClipLock(clip.id) },
            label = { Text(if (clip.isLocked) "Unlock" else "Lock") },
            leadingIcon = { Icon(if (clip.isLocked) Icons.Outlined.LockOpen else Icons.Outlined.Lock, null, modifier = Modifier.size(16.dp)) }
        )
        AssistChip(
            onClick = { vm.toggleClipHidden(clip.id) },
            label = { Text(if (clip.isHidden) "Show" else "Hide") },
            leadingIcon = { Icon(if (clip.isHidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, null, modifier = Modifier.size(16.dp)) }
        )
        AssistChip(onClick = { vm.deleteSelectedClip() }, label = { Text("Delete") }, leadingIcon = { Icon(Icons.Outlined.Delete, null, modifier = Modifier.size(16.dp)) })
    }

    val vp = clip.payload as? ClipPayload.Video
    if (vp != null) {
        LabeledSlider("Speed", vp.playbackSpeed, 0.25f..4.0f, "${"%.2f".format(vp.playbackSpeed)}×") { vm.updateSpeed(it) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = vp.isReversed,
                onClick = { vm.updateSelectedVideoPayload { it.copy(isReversed = !it.isReversed) } },
                label = { Text("Reverse") },
                leadingIcon = { Icon(Icons.Outlined.SwapHoriz, null, modifier = Modifier.size(16.dp)) }
            )
            FilterChip(
                selected = clip.transform.flipHorizontal,
                onClick = { vm.updateSelectedClip { it.copy(transform = it.transform.copy(flipHorizontal = !it.transform.flipHorizontal)) } },
                label = { Text("Flip H") },
                leadingIcon = { Icon(Icons.Outlined.Flip, null, modifier = Modifier.size(16.dp)) }
            )
            FilterChip(
                selected = clip.transform.flipVertical,
                onClick = { vm.updateSelectedClip { it.copy(transform = it.transform.copy(flipVertical = !it.transform.flipVertical)) } },
                label = { Text("Flip V") }
            )
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = clip.transform.flipHorizontal,
                onClick = { vm.updateSelectedClip { it.copy(transform = it.transform.copy(flipHorizontal = !it.transform.flipHorizontal)) } },
                label = { Text("Flip H") }
            )
            FilterChip(
                selected = clip.transform.flipVertical,
                onClick = { vm.updateSelectedClip { it.copy(transform = it.transform.copy(flipVertical = !it.transform.flipVertical)) } },
                label = { Text("Flip V") }
            )
        }
    }

    val t = clip.transform
    LabeledSlider("Scale", t.scaleX, 0.1f..3.5f, "${"%.2f".format(t.scaleX)}×") { s ->
        vm.updateSelectedClip { it.copy(transform = it.transform.copy(scaleX = s, scaleY = s)) }
    }
    LabeledSlider("Opacity", t.opacity, 0f..1f, "${(t.opacity * 100).toInt()}%") { o ->
        vm.updateSelectedClip { it.copy(transform = it.transform.copy(opacity = o)) }
    }
    LabeledSlider("Rotate", t.rotationDeg, -180f..180f, "${t.rotationDeg.toInt()}°") { r ->
        vm.updateSelectedClip { it.copy(transform = it.transform.copy(rotationDeg = r)) }
    }
    LabeledSlider("Anchor X", t.anchorX, 0f..1f, "${(t.anchorX * 100).toInt()}%") { ax ->
        vm.updateSelectedClip { it.copy(transform = it.transform.copy(anchorX = ax)) }
    }
    LabeledSlider("Anchor Y", t.anchorY, 0f..1f, "${(t.anchorY * 100).toInt()}%") { ay ->
        vm.updateSelectedClip { it.copy(transform = it.transform.copy(anchorY = ay)) }
    }
    val adj = (clip.payload as? ClipPayload.Video)?.adjustments ?: (clip.payload as? ClipPayload.Image)?.adjustments
    if (adj != null) {
        Text("Crop", style = MaterialTheme.typography.labelMedium, color = VoxColors.TextSecondary)
        LabeledSlider("Left", adj.cropLeft, 0f..0.45f, "${(adj.cropLeft * 100).toInt()}%") { v -> vm.updateSelectedAdjustments { it.copy(cropLeft = v) } }
        LabeledSlider("Right", adj.cropRight, 0.55f..1f, "${(adj.cropRight * 100).toInt()}%") { v -> vm.updateSelectedAdjustments { it.copy(cropRight = v) } }
        LabeledSlider("Top", adj.cropTop, 0f..0.45f, "${(adj.cropTop * 100).toInt()}%") { v -> vm.updateSelectedAdjustments { it.copy(cropTop = v) } }
        LabeledSlider("Bottom", adj.cropBottom, 0.55f..1f, "${(adj.cropBottom * 100).toInt()}%") { v -> vm.updateSelectedAdjustments { it.copy(cropBottom = v) } }
    }
}

@Composable
private fun EffectsPanelContent(state: EditorUiState, vm: EditorViewModel) {
    val clip = state.selectedClip
    var category by remember { mutableStateOf(EffectCategory.ALL) }

    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        EffectCategory.entries.forEach { cat ->
            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.label) })
        }
    }

    val filtered = VisualEffectType.entries.filter { category == EffectCategory.ALL || it.category == category }
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        filtered.forEach { type ->
            val activeFx = clip?.effects?.firstOrNull { it.type == type }
            AnimatedEffectPreviewCard(
                effectType = type,
                isActive = activeFx != null,
                onClick = {
                    if (clip == null || clip.payload is ClipPayload.EffectOverlay) {
                        vm.addEffectOverlayClip(type)
                    } else if (activeFx != null) {
                        vm.removeEffect(type)
                    } else {
                        vm.addOrUpdateEffect(type, 0.65f)
                    }
                }
            )
        }
    }

    if (clip != null && clip.effects.isNotEmpty()) {
        clip.effects.forEach { fx ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(fx.type.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(86.dp))
                Slider(
                    value = fx.intensity,
                    onValueChange = { vm.addOrUpdateEffect(fx.type, it, fx.paramA, fx.paramB) },
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { vm.keyframeEffectIntensityAtPlayhead(fx.type, fx.intensity) }, modifier = Modifier.size(30.dp)) {
                    DiamondMark(
                        filled = fx.keyframes.isNotEmpty(),
                        color = if (fx.keyframes.isNotEmpty()) VoxColors.AccentPrimary else VoxColors.TextSecondary,
                        sizeDp = 10
                    )
                }
                IconButton(onClick = { vm.removeEffect(fx.type) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Close, "Remove", modifier = Modifier.size(16.dp))
                }
            }
        }
    } else if (clip == null) {
        Text("Tap any animated effect card to drop it onto the Effects track, or select a clip first.", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun TransitionsPanelContent(state: EditorUiState, vm: EditorViewModel) {
    val clip = state.selectedClip
    if (clip == null) {
        Text("Select a clip on the timeline to apply animated In / Out transitions.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    var isIn by remember { mutableStateOf(true) }
    val active = if (isIn) clip.transitionIn else clip.transitionOut
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = isIn, onClick = { isIn = true }, label = { Text("Transition In") })
        FilterChip(selected = !isIn, onClick = { isIn = false }, label = { Text("Transition Out") })
        if (active != null) {
            TextButton(onClick = { vm.setTransition(isIn, null) }) { Text("Clear") }
        }
    }
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TransitionType.entries.forEach { t ->
            AnimatedTransitionPreviewCard(
                type = t,
                isActive = active?.type == t,
                onClick = { vm.setTransition(isIn, t, active?.durationMs ?: 550L) }
            )
        }
    }
    if (active != null) {
        LabeledSlider("Duration", active.durationMs.toFloat(), 150f..2000f, "${active.durationMs}ms") {
            vm.setTransition(isIn, active.type, it.toLong())
        }
    }
}

@Composable
private fun AnimatePanelContent(state: EditorUiState, vm: EditorViewModel) {
    val clip = state.selectedClip
    if (clip == null) {
        Text("Select a clip to apply In/Out animation presets and custom Bézier easing curves.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    var isIn by remember { mutableStateOf(true) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = isIn, onClick = { isIn = true }, label = { Text("Animate In") })
        FilterChip(selected = !isIn, onClick = { isIn = false }, label = { Text("Animate Out") })
    }
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimationPreset.entries.forEach { preset ->
            val active = if (isIn) clip.presetIn?.preset == preset else clip.presetOut?.preset == preset
            AnimatedMotionPresetCard(
                preset = preset,
                isActive = active,
                onClick = { vm.applyAnimationPreset(isIn, if (active) null else preset, (if (isIn) clip.presetIn?.easing else clip.presetOut?.easing) ?: EasingType.EASE_OUT) }
            )
        }
    }
    Text("Easing & Custom Bézier Curves", style = MaterialTheme.typography.labelMedium, color = VoxColors.TextSecondary)
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        CubicBezierPreset.presets.forEach { bz ->
            FilterChip(
                selected = clip.presetIn?.easing == EasingType.CUBIC_BEZIER && clip.keyframes.any { t -> t.keyframes.any { it.bezier == bz.params } },
                onClick = { vm.applyBezierPreset(bz) },
                label = { Text(bz.label) }
            )
        }
    }
}

@Composable
private fun KeyframesPanelContent(state: EditorUiState, vm: EditorViewModel) {
    val clip = state.selectedClip
    if (clip == null) {
        Text("Select a clip to add CapCut-style keyframes, jump between diamonds, and assign motion paths.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val prop = state.activeKeyframeProp
    val relMs = (state.playheadMs - clip.startMs).coerceIn(0L, clip.durationMs)
    val hasKf = TimelineEngine.hasKeyframeNear(clip, prop, relMs)
    val kfCount = clip.keyframes.firstOrNull { it.property == prop }?.keyframes?.size ?: 0

    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            AnimatableProperty.POSITION_X, AnimatableProperty.POSITION_Y,
            AnimatableProperty.SCALE_X, AnimatableProperty.ROTATION,
            AnimatableProperty.OPACITY, AnimatableProperty.BLUR,
            AnimatableProperty.AUDIO_VOLUME
        ).forEach { p ->
            FilterChip(selected = p == prop, onClick = { vm.setActiveKeyframeProperty(p) }, label = { Text(p.label) })
        }
    }

    // CapCut-style professional keyframe navigation cluster
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(VoxColors.BackgroundSecondary)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        OutlinedButton(onClick = { vm.jumpToPrevKeyframe(prop) }) {
            Icon(Icons.Outlined.NavigateBefore, null, modifier = Modifier.size(16.dp))
            Text("Prev ◆", fontSize = 12.sp)
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(if (hasKf) VoxColors.AccentPrimary else VoxColors.AccentPrimarySoft)
                .clickable { vm.toggleKeyframeAtPlayhead(prop) }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DiamondMark(filled = hasKf, color = if (hasKf) Color.White else VoxColors.AccentPrimary, sizeDp = 10)
            Spacer(Modifier.width(6.dp))
            Text(
                if (hasKf) "Remove ◆" else "Add ◆",
                color = if (hasKf) Color.White else VoxColors.AccentPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
        }
        OutlinedButton(onClick = { vm.jumpToNextKeyframe(prop) }) {
            Text("Next ◆", fontSize = 12.sp)
            Icon(Icons.Outlined.NavigateNext, null, modifier = Modifier.size(16.dp))
        }
    }

    val range = when (prop) {
        AnimatableProperty.ROTATION -> -180f..180f
        AnimatableProperty.SCALE_X, AnimatableProperty.SCALE_Y -> 0.1f..3.5f
        AnimatableProperty.BLUR -> 0f..24f
        else -> 0f..1f
    }
    val resolved = AnimationEvaluator.resolveClipTransform(clip, relMs)
    val curVal = when (prop) {
        AnimatableProperty.POSITION_X -> resolved.positionX
        AnimatableProperty.POSITION_Y -> resolved.positionY
        AnimatableProperty.SCALE_X -> resolved.scaleX
        AnimatableProperty.ROTATION -> resolved.rotationDeg
        AnimatableProperty.OPACITY -> resolved.opacity
        AnimatableProperty.BLUR -> resolved.blurPx
        AnimatableProperty.AUDIO_VOLUME -> AnimationEvaluator.evaluateAudioVolume(clip, relMs)
        else -> 0.5f
    }
    LabeledSlider("${prop.label} ($kfCount ◆)", curVal, range, "${"%.2f".format(curVal)}") {
        vm.setKeyframeValueAtPlayhead(prop, it)
    }

    Text("Motion Path Presets", style = MaterialTheme.typography.labelMedium, color = VoxColors.TextSecondary)
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("NONE", "ARC", "DIAGONAL", "ORBIT", "WAVE").forEach { pathName ->
            AssistChip(onClick = { vm.applyMotionPathPreset(pathName) }, label = { Text(pathName) })
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Auto-orient along motion path", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = clip.autoOrientToPath, onCheckedChange = { en -> vm.updateSelectedClip { it.copy(autoOrientToPath = en) } })
    }
}

@Composable
private fun MaskChromaPanelContent(state: EditorUiState, vm: EditorViewModel) {
    val clip = state.selectedClip
    val adj: PhotoAdjustments? = (clip?.payload as? ClipPayload.Video)?.adjustments ?: (clip?.payload as? ClipPayload.Image)?.adjustments
    if (clip == null || adj == null) {
        Text("Select a video or image clip to apply Masks or Chroma Key (Green Screen).", style = MaterialTheme.typography.bodyMedium)
        return
    }
    Text("Mask Shape", style = MaterialTheme.typography.labelMedium, color = VoxColors.TextSecondary)
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MaskKind.entries.forEach { mk ->
            FilterChip(
                selected = adj.maskKind == mk,
                onClick = { vm.updateSelectedAdjustments { it.copy(maskKind = mk) } },
                label = { Text(mk.name.replace('_', ' ')) }
            )
        }
    }
    if (adj.maskKind != MaskKind.NONE) {
        LabeledSlider("Mask Scale", adj.maskScale, 0.2f..1.4f, "${(adj.maskScale * 100).toInt()}%") { v -> vm.updateSelectedAdjustments { it.copy(maskScale = v) } }
        LabeledSlider("Feather", adj.maskFeatherPx, 0f..24f, "${adj.maskFeatherPx.toInt()}px") { v -> vm.updateSelectedAdjustments { it.copy(maskFeatherPx = v) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Invert Mask", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = adj.maskInvert, onCheckedChange = { inv -> vm.updateSelectedAdjustments { it.copy(maskInvert = inv) } })
        }
    }
    HorizontalDivider(color = VoxColors.Divider)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Chroma Key / Green Screen", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Switch(checked = adj.chromaKeyEnabled, onCheckedChange = { en -> vm.updateSelectedAdjustments { it.copy(chromaKeyEnabled = en) } })
    }
    if (adj.chromaKeyEnabled) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Key Color:", style = MaterialTheme.typography.labelMedium)
            listOf(0xFF00C853L to "Green", 0xFF1E88E5L to "Blue", 0xFF111111L to "Black").forEach { (col, name) ->
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(col))
                        .border(if (adj.chromaKeyColorArgb == col) 2.5.dp else 1.dp, if (adj.chromaKeyColorArgb == col) VoxColors.AccentPrimary else VoxColors.Border, CircleShape)
                        .clickable { vm.updateSelectedAdjustments { it.copy(chromaKeyColorArgb = col) } }
                )
                Text(name, fontSize = 11.sp, color = VoxColors.TextSecondary)
            }
        }
        LabeledSlider("Similarity", adj.chromaKeySimilarity, 0.05f..0.75f, "${(adj.chromaKeySimilarity * 100).toInt()}%") { v -> vm.updateSelectedAdjustments { it.copy(chromaKeySimilarity = v) } }
        LabeledSlider("Smoothness", adj.chromaKeySmoothness, 0.02f..0.4f, "${(adj.chromaKeySmoothness * 100).toInt()}%") { v -> vm.updateSelectedAdjustments { it.copy(chromaKeySmoothness = v) } }
        LabeledSlider("Spill Cut", adj.chromaKeySpillSuppression, 0f..1f, "${(adj.chromaKeySpillSuppression * 100).toInt()}%") { v -> vm.updateSelectedAdjustments { it.copy(chromaKeySpillSuppression = v) } }
    }
}

@Composable
private fun StickersPanelContent(vm: EditorViewModel) {
    Text("Tap any animated graphic sticker to add it onto the Sticker track.", style = MaterialTheme.typography.bodyMedium)
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StickerKind.entries.forEach { kind ->
            StickerPreviewCard(kind = kind, onClick = { vm.addStickerClip(kind) })
        }
    }
}

@Composable
private fun AudioPanelContent(state: EditorUiState, vm: EditorViewModel) {
    val clip = state.selectedClip
    if (clip == null) {
        Text("Select an audio or video clip to adjust gain, fades, volume keyframes, ducking, noise reduction & 3-band EQ.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val a = clip.audioSettings
    val relMs = (state.playheadMs - clip.startMs).coerceIn(0L, clip.durationMs)
    val vol = AnimationEvaluator.evaluateAudioVolume(clip, relMs)

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = a.isMuted, onClick = { vm.updateSelectedClip { it.copy(audioSettings = a.copy(isMuted = !a.isMuted)) } }, label = { Text("Mute") })
        FilterChip(selected = a.duckingEnabled, onClick = { vm.updateSelectedClip { it.copy(audioSettings = a.copy(duckingEnabled = !a.duckingEnabled)) } }, label = { Text("Auto-Duck") })
        FilterChip(selected = a.noiseReductionEnabled, onClick = { vm.updateSelectedClip { it.copy(audioSettings = a.copy(noiseReductionEnabled = !a.noiseReductionEnabled)) } }, label = { Text("Noise Gate") })
        AssistChip(
            onClick = { vm.toggleKeyframeAtPlayhead(AnimatableProperty.AUDIO_VOLUME) },
            label = { Text("Vol ◆") },
            leadingIcon = { DiamondMark(filled = false, color = VoxColors.AccentPrimary, sizeDp = 8) }
        )
    }
    LabeledSlider("Gain", a.gainDb, -24f..12f, "${"%.1f".format(a.gainDb)} dB") { v -> vm.updateSelectedClip { it.copy(audioSettings = a.copy(gainDb = v)) } }
    LabeledSlider("Volume (KF)", vol, 0f..1.5f, "${(vol * 100).toInt()}%") { v -> vm.setKeyframeValueAtPlayhead(AnimatableProperty.AUDIO_VOLUME, v) }
    LabeledSlider("Fade In", a.fadeInMs.toFloat(), 0f..4000f, "${a.fadeInMs}ms") { v -> vm.updateSelectedClip { it.copy(audioSettings = a.copy(fadeInMs = v.toLong())) } }
    LabeledSlider("Fade Out", a.fadeOutMs.toFloat(), 0f..4000f, "${a.fadeOutMs}ms") { v -> vm.updateSelectedClip { it.copy(audioSettings = a.copy(fadeOutMs = v.toLong())) } }
    LabeledSlider("EQ Low", a.eqLowDb, -12f..12f, "${"%.1f".format(a.eqLowDb)}dB") { v -> vm.updateSelectedClip { it.copy(audioSettings = a.copy(eqLowDb = v)) } }
    LabeledSlider("EQ Mid", a.eqMidDb, -12f..12f, "${"%.1f".format(a.eqMidDb)}dB") { v -> vm.updateSelectedClip { it.copy(audioSettings = a.copy(eqMidDb = v)) } }
    LabeledSlider("EQ High", a.eqHighDb, -12f..12f, "${"%.1f".format(a.eqHighDb)}dB") { v -> vm.updateSelectedClip { it.copy(audioSettings = a.copy(eqHighDb = v)) } }
}

@Composable
private fun TracksPanelContent(project: com.voxmotion.core.model.DocumentaryProject, vm: EditorViewModel) {
    Text("Add Overlay Tracks", style = MaterialTheme.typography.labelMedium, color = VoxColors.TextSecondary)
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(TrackType.SECONDARY_VIDEO, TrackType.IMAGES, TrackType.TEXT, TrackType.SHAPES, TrackType.STICKER, TrackType.EFFECTS, TrackType.MUSIC, TrackType.SFX).forEach { tt ->
            AssistChip(onClick = { vm.addTrack(tt) }, label = { Text("+ ${tt.displayName}") })
        }
    }
    project.tracks.sortedBy { it.zOrder }.forEach { track ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(VoxColors.BackgroundSecondary)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${track.name} (${track.clips.size})", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.reorderTrack(track.id, -1) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Outlined.ArrowUpward, "Move up", modifier = Modifier.size(16.dp)) }
            IconButton(onClick = { vm.reorderTrack(track.id, 1) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Outlined.ArrowDownward, "Move down", modifier = Modifier.size(16.dp)) }
            IconButton(onClick = { vm.toggleTrackVisibility(track.id) }, modifier = Modifier.size(28.dp)) {
                Icon(if (!track.isHidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, "Visibility", modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = { vm.toggleTrackMute(track.id) }, modifier = Modifier.size(28.dp)) {
                Icon(if (track.isMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp, "Mute", modifier = Modifier.size(16.dp))
            }
            if (track.type != TrackType.MAIN_VIDEO) {
                IconButton(onClick = { vm.removeTrack(track.id) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Delete, "Delete track", tint = VoxColors.Danger, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun MarkersPanelContent(state: EditorUiState, project: com.voxmotion.core.model.DocumentaryProject, vm: EditorViewModel) {
    var markerLabel by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = markerLabel,
            onValueChange = { markerLabel = it },
            placeholder = { Text("Beat / chapter note at ${TimecodeFormatter.formatDurationShort(state.playheadMs)}") },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        AssistChip(
            onClick = {
                vm.addMarkerAtPlayhead(markerLabel.ifBlank { "Marker" })
                markerLabel = ""
            },
            label = { Text("Add") },
            leadingIcon = { Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp)) }
        )
    }
    if (project.markers.isEmpty()) {
        Text("No timeline markers yet. Markers snap clips magnetically.", style = MaterialTheme.typography.bodyMedium)
    } else {
        project.markers.forEach { m ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(VoxColors.BackgroundSecondary)
                    .clickable { vm.seekTo(m.timeMs) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(m.colorArgb)))
                Spacer(Modifier.width(8.dp))
                Text("${TimecodeFormatter.formatDurationShort(m.timeMs)} • ${m.label}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.deleteMarker(m.id) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Delete, "Delete marker", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
internal fun DiamondMark(filled: Boolean, color: Color, sizeDp: Int = 10) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .rotate(45f)
            .then(
                if (filled) Modifier.background(color)
                else Modifier.border(1.5.dp, color)
            )
    )
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    formatted: String,
    onChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(80.dp))
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
        Text(formatted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(52.dp))
    }
}
