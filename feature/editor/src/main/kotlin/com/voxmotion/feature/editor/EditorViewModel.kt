package com.voxmotion.feature.editor

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxmotion.core.data.AssetRepository
import com.voxmotion.core.data.ProjectRepository
import com.voxmotion.core.database.PreferencesManager
import com.voxmotion.core.model.AnimatableProperty
import com.voxmotion.core.model.AnimationEvaluator
import com.voxmotion.core.model.AnimationPreset
import com.voxmotion.core.model.AnimationPresetRef
import com.voxmotion.core.model.AssetKind
import com.voxmotion.core.model.AudioClipSettings
import com.voxmotion.core.model.ClipPayload
import com.voxmotion.core.model.CubicBezierParams
import com.voxmotion.core.model.CubicBezierPreset
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.EasingType
import com.voxmotion.core.model.MotionPathPoint
import com.voxmotion.core.model.PhotoAdjustments
import com.voxmotion.core.model.StickerClipData
import com.voxmotion.core.model.StickerKind
import com.voxmotion.core.model.TimelineClip
import com.voxmotion.core.model.TimelineEngine
import com.voxmotion.core.model.TrackType
import com.voxmotion.core.model.TransitionSpec
import com.voxmotion.core.model.TransitionType
import com.voxmotion.core.model.UndoRedoHistory
import com.voxmotion.core.model.VisualEffect
import com.voxmotion.core.model.VisualEffectType
import com.voxmotion.core.rendering.MultiTrackAudioPreviewPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class EditorPanelTab(val label: String) {
    NONE("Close"),
    EDIT("Edit"),
    EFFECTS("Effects"),
    TRANSITIONS("Transitions"),
    ANIMATE("Animate"),
    KEYFRAMES("Keyframes"),
    MASK_CHROMA("Mask/Key"),
    STICKERS("Stickers"),
    AUDIO("Audio"),
    TRACKS("Tracks"),
    MARKERS("Markers")
}

data class EditorUiState(
    val project: DocumentaryProject? = null,
    val isLoading: Boolean = true,
    val error: String? = null,
    val playheadMs: Long = 0L,
    val isPlaying: Boolean = false,
    val selectedClipId: String? = null,
    val selectedClipIds: Set<String> = emptySet(),
    val multiSelectMode: Boolean = false,
    val clipboardCount: Int = 0,
    val pixelsPerSecond: Float = 84f,
    val snappingEnabled: Boolean = true,
    val darkCanvas: Boolean = true,
    val showSafeGuides: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val statusBanner: String? = null,
    val activePanel: EditorPanelTab = EditorPanelTab.NONE,
    val activeKeyframeProp: AnimatableProperty = AnimatableProperty.POSITION_X
) {
    val selectedClip: TimelineClip?
        get() = project?.let { p -> selectedClipId?.let { id -> p.findClip(id)?.second } }
}

@HiltViewModel
class EditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val projectRepository: ProjectRepository,
    private val assetRepository: AssetRepository,
    private val preferencesManager: PreferencesManager,
    private val audioPreviewPlayer: MultiTrackAudioPreviewPlayer
) : ViewModel() {

    val projectId: String = savedStateHandle["projectId"] ?: ""
    private val history = UndoRedoHistory<DocumentaryProject>(maxDepth = 50)
    private var clipboard: List<TimelineClip> = emptyList()
    private var playbackJob: Job? = null
    private var autosaveJob: Job? = null

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    init {
        loadProject()
    }

    private fun loadProject() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val loaded = projectRepository.loadProject(projectId)
            if (loaded == null) {
                _uiState.update { it.copy(isLoading = false, error = "Project could not be loaded.") }
                return@launch
            }
            history.clear()
            preferencesManager.setActiveEditingProjectId(projectId)
            _uiState.update {
                it.copy(
                    project = loaded,
                    isLoading = false,
                    snappingEnabled = loaded.settings.snappingEnabled,
                    canUndo = history.canUndo,
                    canRedo = history.canRedo
                )
            }
            viewModelScope.launch {
                preferencesManager.preferences.collect { prefs ->
                    _uiState.update {
                        it.copy(
                            darkCanvas = prefs.darkEditingCanvas,
                            showSafeGuides = prefs.showSafeAreaGuides
                        )
                    }
                }
            }
        }
    }

    fun setPanelTab(tab: EditorPanelTab) {
        _uiState.update {
            val next = if (it.activePanel == tab) EditorPanelTab.NONE else tab
            it.copy(activePanel = next)
        }
    }

    fun setActiveKeyframeProperty(prop: AnimatableProperty) {
        _uiState.update { it.copy(activeKeyframeProp = prop) }
    }

    fun togglePlayback() {
        if (_uiState.value.isPlaying) pausePlayback() else startPlayback()
    }

    private fun startPlayback() {
        val project = _uiState.value.project ?: return
        val maxDur = project.totalDurationMs.coerceAtLeast(1000L)
        if (_uiState.value.playheadMs >= maxDur - 40L) {
            _uiState.update { it.copy(playheadMs = 0L) }
        }
        _uiState.update { it.copy(isPlaying = true) }
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            var lastTick = System.currentTimeMillis()
            while (isActive && _uiState.value.isPlaying) {
                delay(33L)
                val now = System.currentTimeMillis()
                val delta = (now - lastTick).coerceIn(1L, 120L)
                lastTick = now
                val current = _uiState.value.project ?: break
                val total = current.totalDurationMs.coerceAtLeast(1000L)
                val nextTime = _uiState.value.playheadMs + delta
                if (nextTime >= total) {
                    _uiState.update { it.copy(playheadMs = total, isPlaying = false) }
                    audioPreviewPlayer.pauseAll()
                    break
                } else {
                    _uiState.update { it.copy(playheadMs = nextTime) }
                    audioPreviewPlayer.syncToProject(current, nextTime, isPlaying = true)
                }
            }
        }
    }

    fun pausePlayback() {
        _uiState.update { it.copy(isPlaying = false) }
        playbackJob?.cancel()
        audioPreviewPlayer.pauseAll()
    }

    fun seekTo(timeMs: Long) {
        val project = _uiState.value.project ?: return
        val clamped = timeMs.coerceIn(0L, project.totalDurationMs.coerceAtLeast(10_000L))
        _uiState.update { it.copy(playheadMs = clamped) }
        audioPreviewPlayer.syncToProject(project, clamped, isPlaying = _uiState.value.isPlaying)
    }

    fun stepFrames(frameDelta: Int) {
        pausePlayback()
        val fps = (_uiState.value.project?.settings?.fps ?: 30).coerceIn(15, 60)
        val deltaMs = (1000.0 / fps * frameDelta).toLong()
        seekTo(_uiState.value.playheadMs + deltaMs)
    }

    fun setZoom(pixelsPerSec: Float) {
        _uiState.update { it.copy(pixelsPerSecond = pixelsPerSec.coerceIn(24f, 280f)) }
    }

    fun selectClip(clipId: String?) {
        _uiState.update { state ->
            if (state.multiSelectMode && clipId != null) {
                val updated = if (clipId in state.selectedClipIds) state.selectedClipIds - clipId else state.selectedClipIds + clipId
                state.copy(selectedClipId = updated.lastOrNull(), selectedClipIds = updated)
            } else {
                state.copy(
                    selectedClipId = clipId,
                    selectedClipIds = if (clipId != null) setOf(clipId) else emptySet()
                )
            }
        }
    }

    fun toggleMultiSelectMode() {
        _uiState.update { state ->
            val enable = !state.multiSelectMode
            state.copy(
                multiSelectMode = enable,
                selectedClipIds = if (enable && state.selectedClipId != null) setOf(state.selectedClipId)
                else if (enable) emptySet()
                else state.selectedClipId?.let(::setOf).orEmpty()
            )
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedClipId = null, selectedClipIds = emptySet(), multiSelectMode = false) }
    }

    fun toggleSnapping() {
        val next = !_uiState.value.snappingEnabled
        _uiState.update { it.copy(snappingEnabled = next) }
        _uiState.value.project?.let { p ->
            commitProjectChange(p.copy(settings = p.settings.copy(snappingEnabled = next)))
        }
    }

    fun toggleDarkCanvas() {
        val next = !_uiState.value.darkCanvas
        _uiState.update { it.copy(darkCanvas = next) }
        viewModelScope.launch { preferencesManager.setDarkEditingCanvas(next) }
    }

    fun toggleSafeGuides() {
        val next = !_uiState.value.showSafeGuides
        _uiState.update { it.copy(showSafeGuides = next) }
        viewModelScope.launch { preferencesManager.setSafeAreaGuides(next) }
    }

    fun undo() {
        val current = _uiState.value.project ?: return
        val prev = history.undo(current) ?: return
        _uiState.update { it.copy(project = prev, canUndo = history.canUndo, canRedo = history.canRedo, statusBanner = "Undid last edit") }
        scheduleAutosave(prev)
    }

    fun redo() {
        val current = _uiState.value.project ?: return
        val next = history.redo(current) ?: return
        _uiState.update { it.copy(project = next, canUndo = history.canUndo, canRedo = history.canRedo, statusBanner = "Redid edit") }
        scheduleAutosave(next)
    }

    fun commitProjectChange(newProject: DocumentaryProject, banner: String? = null) {
        val current = _uiState.value.project
        if (current != null && current !== newProject) history.push(current)
        _uiState.update {
            it.copy(project = newProject, canUndo = history.canUndo, canRedo = history.canRedo, statusBanner = banner)
        }
        scheduleAutosave(newProject)
    }

    private fun scheduleAutosave(project: DocumentaryProject) {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(1200L)
            projectRepository.saveProject(project)
        }
    }

    fun saveNow(markCleanExit: Boolean = false) {
        val proj = _uiState.value.project ?: return
        viewModelScope.launch {
            projectRepository.saveProject(proj)
            if (markCleanExit) preferencesManager.setActiveEditingProjectId(null)
            _uiState.update { it.copy(statusBanner = "Project saved") }
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    // ---- Clip Actions ----

    fun splitSelectedAtPlayhead() {
        val state = _uiState.value
        val p = state.project ?: return
        val id = state.selectedClipId ?: return
        val updated = TimelineEngine.splitClipAt(p, id, state.playheadMs)
        if (updated !== p) commitProjectChange(updated, "Split clip")
        else _uiState.update { it.copy(statusBanner = "Place playhead inside an unlocked clip to split") }
    }

    fun deleteSelectedClip() {
        val state = _uiState.value
        val p = state.project ?: return
        val ids = if (state.selectedClipIds.isNotEmpty()) state.selectedClipIds else setOfNotNull(state.selectedClipId)
        if (ids.isEmpty()) return
        val updated = TimelineEngine.deleteClips(p, ids)
        _uiState.update { it.copy(selectedClipId = null, selectedClipIds = emptySet()) }
        commitProjectChange(updated, if (ids.size > 1) "Deleted ${ids.size} clips" else "Deleted clip")
    }

    fun nudgeSelectedClips(deltaMs: Long) {
        val state = _uiState.value
        val p = state.project ?: return
        val ids = if (state.selectedClipIds.isNotEmpty()) state.selectedClipIds else setOfNotNull(state.selectedClipId)
        if (ids.isEmpty()) return
        commitProjectChange(TimelineEngine.moveClipsByDelta(p, ids, deltaMs))
    }

    fun copySelectedClips() {
        val state = _uiState.value
        val p = state.project ?: return
        val ids = if (state.selectedClipIds.isNotEmpty()) state.selectedClipIds else setOfNotNull(state.selectedClipId)
        if (ids.isEmpty()) return
        clipboard = TimelineEngine.copyClips(p, ids)
        _uiState.update { it.copy(clipboardCount = clipboard.size, statusBanner = "Copied ${clipboard.size} clip(s)") }
    }

    fun pasteAtPlayhead() {
        val state = _uiState.value
        val p = state.project ?: return
        if (clipboard.isEmpty()) return
        val updated = TimelineEngine.pasteClips(p, clipboard, state.playheadMs)
        commitProjectChange(updated, "Pasted ${clipboard.size} clip(s)")
    }

    fun duplicateSelectedClip() {
        val state = _uiState.value
        val p = state.project ?: return
        val id = state.selectedClipId ?: return
        commitProjectChange(TimelineEngine.duplicateClip(p, id), "Duplicated clip")
    }

    fun createFreezeFrameAtPlayhead() {
        val state = _uiState.value
        val p = state.project ?: return
        val id = state.selectedClipId ?: return
        val updated = TimelineEngine.createFreezeFrameAt(p, id, state.playheadMs)
        if (updated !== p) commitProjectChange(updated, "Freeze frame created (2s)")
        else _uiState.update { it.copy(statusBanner = "Select a video clip at playhead to freeze") }
    }

    fun toggleClipLock(clipId: String) {
        val p = _uiState.value.project ?: return
        commitProjectChange(TimelineEngine.toggleClipLock(p, clipId), "Toggled clip lock")
    }

    fun toggleClipHidden(clipId: String) {
        val p = _uiState.value.project ?: return
        commitProjectChange(TimelineEngine.toggleClipHidden(p, clipId), "Toggled clip visibility")
    }

    fun moveClip(clipId: String, targetTrackId: String, newStartMs: Long) {
        val state = _uiState.value
        val p = state.project ?: return
        commitProjectChange(TimelineEngine.moveClip(p, clipId, targetTrackId, newStartMs, state.playheadMs, state.snappingEnabled))
    }

    fun trimClipStart(clipId: String, newStartMs: Long) {
        val p = _uiState.value.project ?: return
        commitProjectChange(TimelineEngine.trimClipStart(p, clipId, newStartMs))
    }

    fun trimClipEnd(clipId: String, newEndMs: Long) {
        val p = _uiState.value.project ?: return
        commitProjectChange(TimelineEngine.trimClipEnd(p, clipId, newEndMs))
    }

    fun updateSelectedClip(transform: (TimelineClip) -> TimelineClip) {
        val state = _uiState.value
        val p = state.project ?: return
        val clip = state.selectedClip ?: return
        commitProjectChange(TimelineEngine.replaceClip(p, transform(clip)))
    }

    fun updateSelectedVideoPayload(transform: (ClipPayload.Video) -> ClipPayload.Video) {
        updateSelectedClip { clip ->
            val vp = clip.payload as? ClipPayload.Video ?: return@updateSelectedClip clip
            clip.copy(payload = transform(vp))
        }
    }

    fun updateSelectedAdjustments(transform: (PhotoAdjustments) -> PhotoAdjustments) {
        updateSelectedClip { clip ->
            when (val payload = clip.payload) {
                is ClipPayload.Video -> clip.copy(payload = payload.copy(adjustments = transform(payload.adjustments)))
                is ClipPayload.Image -> clip.copy(payload = payload.copy(adjustments = transform(payload.adjustments)))
                else -> clip
            }
        }
    }

    fun updateSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4.0f)
        updateSelectedClip { clip ->
            val vp = clip.payload as? ClipPayload.Video ?: return@updateSelectedClip clip
            val baseSrcDur = clip.sourceDurationMs.coerceAtLeast(200L)
            val newDur = (baseSrcDur / clamped).toLong().coerceAtLeast(200L)
            clip.copy(durationMs = newDur, payload = vp.copy(playbackSpeed = clamped))
        }
    }

    // ---- Effects & Transitions ----

    fun addOrUpdateEffect(type: VisualEffectType, intensity: Float, paramA: Float = 0.5f, paramB: Float = 0.5f) {
        val clip = _uiState.value.selectedClip ?: return
        val existing = clip.effects.firstOrNull { it.type == type }
        val updatedEffects = if (existing != null) {
            clip.effects.map { if (it.type == type) it.copy(intensity = intensity, paramA = paramA, paramB = paramB, enabled = true) else it }
        } else {
            clip.effects + VisualEffect(type = type, intensity = intensity, paramA = paramA, paramB = paramB)
        }
        updateSelectedClip { it.copy(effects = updatedEffects) }
    }

    fun removeEffect(type: VisualEffectType) {
        updateSelectedClip { clip -> clip.copy(effects = clip.effects.filterNot { it.type == type }) }
    }

    fun keyframeEffectIntensityAtPlayhead(type: VisualEffectType, intensity: Float) {
        val state = _uiState.value
        val p = state.project ?: return
        val clip = state.selectedClip ?: return
        val relMs = (state.playheadMs - clip.startMs).coerceIn(0L, clip.durationMs)
        commitProjectChange(TimelineEngine.upsertEffectKeyframe(p, clip.id, type, relMs, intensity), "Effect keyframe set")
    }

    fun addEffectOverlayClip(type: VisualEffectType) {
        val state = _uiState.value
        val p = state.project ?: return
        val track = p.tracks.firstOrNull { it.type == TrackType.EFFECTS } ?: return
        val clip = TimelineClip(
            trackId = track.id,
            label = "${type.label} FX",
            startMs = state.playheadMs,
            durationMs = 3_500L,
            payload = ClipPayload.EffectOverlay(VisualEffect(type = type, intensity = 0.65f))
        )
        _uiState.update { it.copy(selectedClipId = clip.id, selectedClipIds = setOf(clip.id)) }
        commitProjectChange(TimelineEngine.addClip(p, track.id, clip), "Added ${type.label} overlay")
    }

    fun setTransition(isIn: Boolean, type: TransitionType?, durationMs: Long = 500L) {
        val spec = type?.let { TransitionSpec(type = it, durationMs = durationMs.coerceIn(150L, 2000L)) }
        updateSelectedClip { clip -> if (isIn) clip.copy(transitionIn = spec) else clip.copy(transitionOut = spec) }
    }

    // ---- CapCut Keyframe Controls ----

    fun toggleKeyframeAtPlayhead(property: AnimatableProperty) {
        val state = _uiState.value
        val p = state.project ?: return
        val clip = state.selectedClip ?: return
        val relMs = (state.playheadMs - clip.startMs).coerceIn(0L, clip.durationMs)
        val hasNear = TimelineEngine.hasKeyframeNear(clip, property, relMs)
        val curValue = currentPropertyValue(clip, property, relMs)
        val updated = TimelineEngine.toggleKeyframeAt(p, clip.id, property, relMs, curValue, EasingType.EASE_IN_OUT)
        commitProjectChange(updated, if (hasNear) "Removed ${property.label} keyframe" else "Added ${property.label} keyframe")
    }

    fun setKeyframeValueAtPlayhead(property: AnimatableProperty, value: Float, bezier: CubicBezierParams = CubicBezierParams()) {
        val state = _uiState.value
        val p = state.project ?: return
        val clip = state.selectedClip ?: return
        val relMs = (state.playheadMs - clip.startMs).coerceIn(0L, clip.durationMs)
        commitProjectChange(TimelineEngine.upsertKeyframe(p, clip.id, property, relMs, value, EasingType.EASE_IN_OUT, bezier))
    }

    fun jumpToPrevKeyframe(property: AnimatableProperty) {
        val state = _uiState.value
        val clip = state.selectedClip ?: return
        val relMs = (state.playheadMs - clip.startMs).coerceIn(0L, clip.durationMs)
        val targetRel = TimelineEngine.findAdjacentKeyframeTimeMs(clip, property, relMs, direction = -1) ?: return
        seekTo(clip.startMs + targetRel)
    }

    fun jumpToNextKeyframe(property: AnimatableProperty) {
        val state = _uiState.value
        val clip = state.selectedClip ?: return
        val relMs = (state.playheadMs - clip.startMs).coerceIn(0L, clip.durationMs)
        val targetRel = TimelineEngine.findAdjacentKeyframeTimeMs(clip, property, relMs, direction = 1) ?: return
        seekTo(clip.startMs + targetRel)
    }

    fun applyMotionPathPreset(presetName: String) {
        val points = when (presetName) {
            "ARC" -> listOf(
                MotionPathPoint(0.2f, 0.72f, 0f),
                MotionPathPoint(0.5f, 0.25f, 0.5f),
                MotionPathPoint(0.8f, 0.72f, 1f)
            )
            "DIAGONAL" -> listOf(
                MotionPathPoint(0.18f, 0.22f, 0f),
                MotionPathPoint(0.5f, 0.5f, 0.5f),
                MotionPathPoint(0.82f, 0.78f, 1f)
            )
            "ORBIT" -> listOf(
                MotionPathPoint(0.5f, 0.28f, 0f),
                MotionPathPoint(0.75f, 0.5f, 0.25f),
                MotionPathPoint(0.5f, 0.72f, 0.5f),
                MotionPathPoint(0.25f, 0.5f, 0.75f),
                MotionPathPoint(0.5f, 0.28f, 1f)
            )
            "WAVE" -> listOf(
                MotionPathPoint(0.15f, 0.5f, 0f),
                MotionPathPoint(0.35f, 0.3f, 0.25f),
                MotionPathPoint(0.55f, 0.7f, 0.5f),
                MotionPathPoint(0.75f, 0.32f, 0.75f),
                MotionPathPoint(0.88f, 0.5f, 1f)
            )
            else -> emptyList()
        }
        updateSelectedClip { it.copy(motionPath = points) }
        _uiState.update { it.copy(statusBanner = if (points.isEmpty()) "Motion path cleared" else "Applied $presetName path") }
    }

    fun applyAnimationPreset(isIn: Boolean, preset: AnimationPreset?, easing: EasingType = EasingType.EASE_OUT) {
        val ref = preset?.let { AnimationPresetRef(preset = it, easing = easing) }
        updateSelectedClip { clip ->
            if (isIn) clip.copy(presetIn = ref) else clip.copy(presetOut = ref)
        }
    }

    fun applyBezierPreset(preset: CubicBezierPreset) {
        updateSelectedClip { clip ->
            val nextIn = clip.presetIn?.copy(easing = EasingType.CUBIC_BEZIER)
            val nextTracks = clip.keyframes.map { tr ->
                tr.copy(keyframes = tr.keyframes.map { it.copy(easing = EasingType.CUBIC_BEZIER, bezier = preset.params) })
            }
            clip.copy(presetIn = nextIn, keyframes = nextTracks)
        }
        _uiState.update { it.copy(statusBanner = "Applied ${preset.label} curve") }
    }

    private fun currentPropertyValue(clip: TimelineClip, prop: AnimatableProperty, relMs: Long): Float {
        val resolved = AnimationEvaluator.resolveClipTransform(clip, relMs)
        return when (prop) {
            AnimatableProperty.POSITION_X -> resolved.positionX
            AnimatableProperty.POSITION_Y -> resolved.positionY
            AnimatableProperty.SCALE_X -> resolved.scaleX
            AnimatableProperty.SCALE_Y -> resolved.scaleY
            AnimatableProperty.ROTATION -> resolved.rotationDeg
            AnimatableProperty.OPACITY -> resolved.opacity
            AnimatableProperty.WIDTH -> resolved.widthFraction
            AnimatableProperty.HEIGHT -> resolved.heightFraction
            AnimatableProperty.BLUR -> resolved.blurPx
            AnimatableProperty.AUDIO_VOLUME -> AnimationEvaluator.evaluateAudioVolume(clip, relMs)
            AnimatableProperty.EFFECT_INTENSITY -> clip.effects.firstOrNull()?.let { AnimationEvaluator.evaluateEffectIntensity(it, relMs) } ?: 0.5f
            else -> clip.keyframes.firstOrNull { it.property == prop }?.let { AnimationEvaluator.evaluateTrack(it, relMs) } ?: prop.defaultValue
        }
    }

    // ---- Track Management ----

    fun addTrack(type: TrackType, customName: String? = null) {
        val p = _uiState.value.project ?: return
        val (updated, _) = TimelineEngine.addTrack(p, type, customName)
        commitProjectChange(updated, "Added ${type.displayName} track")
    }

    fun removeTrack(trackId: String) {
        val p = _uiState.value.project ?: return
        commitProjectChange(TimelineEngine.removeTrack(p, trackId), "Removed track")
    }

    fun reorderTrack(trackId: String, delta: Int) {
        val p = _uiState.value.project ?: return
        commitProjectChange(TimelineEngine.moveTrackZOrder(p, trackId, delta))
    }

    fun toggleTrackMute(trackId: String) {
        val p = _uiState.value.project ?: return
        commitProjectChange(TimelineEngine.toggleTrackMuted(p, trackId))
    }

    fun toggleTrackVisibility(trackId: String) {
        val p = _uiState.value.project ?: return
        commitProjectChange(TimelineEngine.toggleTrackHidden(p, trackId))
    }

    // ---- Markers ----

    fun addMarkerAtPlayhead(label: String) {
        val state = _uiState.value
        val p = state.project ?: return
        commitProjectChange(TimelineEngine.addMarker(p, state.playheadMs, label), "Marker added")
    }

    fun deleteMarker(markerId: String) {
        val p = _uiState.value.project ?: return
        commitProjectChange(TimelineEngine.deleteMarker(p, markerId), "Marker deleted")
    }

    // ---- Importing Media & Stickers ----

    fun importMediaUri(uri: Uri, expectedKind: AssetKind) {
        val p = _uiState.value.project ?: return
        viewModelScope.launch {
            assetRepository.importFromUri(uri, expectedKind).fold(
                onSuccess = { asset ->
                    val mediaPath = asset.localPath ?: asset.uriString
                    val (trackType, payload) = when (asset.kind) {
                        AssetKind.VIDEO -> TrackType.MAIN_VIDEO to ClipPayload.Video(asset.id, mediaPath)
                        AssetKind.AUDIO -> TrackType.MUSIC to ClipPayload.Audio(asset.id, mediaPath)
                        else -> TrackType.IMAGES to ClipPayload.Image(asset.id, mediaPath)
                    }
                    val targetTrack = p.tracks.firstOrNull { it.type == trackType } ?: p.tracks.first()
                    val dur = if (asset.durationMs > 200L) asset.durationMs else 5_000L
                    val clip = TimelineClip(
                        trackId = targetTrack.id,
                        label = asset.name.take(28),
                        startMs = _uiState.value.playheadMs,
                        durationMs = dur,
                        sourceDurationMs = dur,
                        payload = payload,
                        audioSettings = AudioClipSettings(duckingEnabled = trackType == TrackType.MUSIC)
                    )
                    _uiState.update { it.copy(selectedClipId = clip.id, selectedClipIds = setOf(clip.id)) }
                    commitProjectChange(TimelineEngine.addClip(p, targetTrack.id, clip), "Imported ${asset.name}")
                },
                onFailure = { err ->
                    _uiState.update { it.copy(statusBanner = "Import failed: ${err.message}") }
                }
            )
        }
    }

    fun addStickerClip(kind: StickerKind) {
        val p = _uiState.value.project ?: return
        val track = p.tracks.firstOrNull { it.type == TrackType.STICKER } ?: return
        val clip = TimelineClip(
            trackId = track.id,
            label = kind.label,
            startMs = _uiState.value.playheadMs,
            durationMs = 3_500L,
            payload = ClipPayload.Sticker(StickerClipData(kind = kind))
        )
        _uiState.update { it.copy(selectedClipId = clip.id, selectedClipIds = setOf(clip.id)) }
        commitProjectChange(TimelineEngine.addClip(p, track.id, clip), "Added ${kind.label}")
    }

    override fun onCleared() {
        super.onCleared()
        playbackJob?.cancel()
        autosaveJob?.cancel()
        audioPreviewPlayer.release()
    }
}
