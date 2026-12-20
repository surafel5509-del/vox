package com.voxmotion.feature.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxmotion.core.data.AssetRepository
import com.voxmotion.core.data.ProjectRepository
import com.voxmotion.core.database.PreferencesManager
import com.voxmotion.core.database.StudioPreferences
import com.voxmotion.core.media.AudioWaveformExtractor
import com.voxmotion.core.model.AnimatableProperty
import com.voxmotion.core.model.AnimationPresetRef
import com.voxmotion.core.model.AssetKind
import com.voxmotion.core.model.AudioClipSettings
import com.voxmotion.core.model.ChronologyData
import com.voxmotion.core.model.ChronologyEvent
import com.voxmotion.core.model.ClipPayload
import com.voxmotion.core.model.ClipTransform
import com.voxmotion.core.model.CubicBezierParams
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.EasingType
import com.voxmotion.core.model.EvidenceBoardData
import com.voxmotion.core.model.EvidenceItem
import com.voxmotion.core.model.EvidenceItemKind
import com.voxmotion.core.model.GeoPoint
import com.voxmotion.core.model.MapCameraKeyframe
import com.voxmotion.core.model.MapPin
import com.voxmotion.core.model.MapSceneData
import com.voxmotion.core.model.MediaAsset
import com.voxmotion.core.model.PreviewQuality
import com.voxmotion.core.model.ProjectAspectRatio
import com.voxmotion.core.model.ShapeClipData
import com.voxmotion.core.model.ShapeKind
import com.voxmotion.core.model.SubtitleCue
import com.voxmotion.core.model.SubtitleTrackData
import com.voxmotion.core.model.TextClipData
import com.voxmotion.core.model.TimelineClip
import com.voxmotion.core.model.TimelineEngine
import com.voxmotion.core.model.TrackType
import com.voxmotion.core.model.TransitionSpec
import com.voxmotion.core.model.UndoRedoHistory
import com.voxmotion.core.model.VisualEffect
import com.voxmotion.core.model.VisualEffectType
import com.voxmotion.core.rendering.MultiTrackAudioPreviewPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class EditorViewModel @Inject constructor(
    private val projectRepository: ProjectRepository,
    private val assetRepository: AssetRepository,
    private val preferencesManager: PreferencesManager,
    private val waveformExtractor: AudioWaveformExtractor,
    val audioPreviewPlayer: MultiTrackAudioPreviewPlayer
) : ViewModel() {

    private val history = UndoRedoHistory<DocumentaryProject>(60)
    private var playbackJob: Job? = null
    private var autoSaveJob: Job? = null

    private val _project = MutableStateFlow<DocumentaryProject?>(null)
    val project: StateFlow<DocumentaryProject?> = _project.asStateFlow()

    private val _playheadMs = MutableStateFlow(0L)
    val playheadMs: StateFlow<Long> = _playheadMs.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

    private val _saveStatus = MutableStateFlow("Saved")
    val saveStatus: StateFlow<String> = _saveStatus.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _waveforms = MutableStateFlow<Map<String, FloatArray>>(emptyMap())
    val waveforms: StateFlow<Map<String, FloatArray>> = _waveforms.asStateFlow()

    val assets: StateFlow<List<MediaAsset>> = assetRepository.observeAssets()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val prefs: StateFlow<StudioPreferences> = preferencesManager.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StudioPreferences())

    fun loadProject(projectId: String) {
        if (_project.value?.id == projectId) return
        viewModelScope.launch {
            val loaded = projectRepository.loadProject(projectId) ?: return@launch
            history.clear()
            _project.value = loaded
            _playheadMs.value = 0L
            _canUndo.value = false
            _canRedo.value = false
            projectRepository.setActiveEditingSession(loaded.id)
            preloadWaveforms(loaded)
        }
    }

    fun reloadFromDisk(projectId: String) {
        viewModelScope.launch {
            val loaded = projectRepository.loadProject(projectId) ?: return@launch
            _project.value = loaded
            preloadWaveforms(loaded)
        }
    }

    private fun preloadWaveforms(proj: DocumentaryProject) {
        viewModelScope.launch {
            val currentMap = _waveforms.value.toMutableMap()
            proj.tracks.flatMap { it.clips }.forEach { clip ->
                val uri = when (val p = clip.payload) {
                    is ClipPayload.Audio -> p.mediaUri
                    is ClipPayload.Video -> p.mediaUri
                    else -> null
                } ?: return@forEach
                if (!currentMap.containsKey(clip.id)) {
                    val peaks = waveformExtractor.extractOrLoad(clip.id, uri, 96)
                    currentMap[clip.id] = peaks
                }
            }
            _waveforms.value = currentMap
        }
    }

    private fun commit(recordHistory: Boolean = true, transform: (DocumentaryProject) -> DocumentaryProject) {
        val current = _project.value ?: return
        val next = transform(current)
        if (next === current || next == current) return
        if (recordHistory) {
            history.push(current)
            _canUndo.value = history.canUndo
            _canRedo.value = history.canRedo
        }
        _project.value = next
        _saveStatus.value = "Saving..."
        scheduleAutoSave(next)
    }

    private fun scheduleAutoSave(snapshot: DocumentaryProject) {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(500L)
            projectRepository.saveProject(snapshot, markCrashRecovery = true)
            _saveStatus.value = "Saved"
        }
    }

    fun saveNow(snapshotLabel: String = "Manual save") {
        val current = _project.value ?: return
        viewModelScope.launch {
            _saveStatus.value = "Saving..."
            projectRepository.saveProject(current, createVersionSnapshot = true, snapshotLabel = snapshotLabel)
            _saveStatus.value = "Saved v${current.versionNumber + 1}"
        }
    }

    fun markCleanExit() {
        val id = _project.value?.id ?: return
        pausePlayback()
        viewModelScope.launch {
            _project.value?.let { projectRepository.saveProject(it) }
            projectRepository.markSessionCleanlyClosed(id)
        }
    }

    fun undo() {
        val current = _project.value ?: return
        val prev = history.undo(current) ?: return
        _project.value = prev
        _canUndo.value = history.canUndo
        _canRedo.value = history.canRedo
        scheduleAutoSave(prev)
    }

    fun redo() {
        val current = _project.value ?: return
        val next = history.redo(current) ?: return
        _project.value = next
        _canUndo.value = history.canUndo
        _canRedo.value = history.canRedo
        scheduleAutoSave(next)
    }

    fun togglePlayback() {
        if (_isPlaying.value) pausePlayback() else startPlayback()
    }

    fun startPlayback() {
        val p = _project.value ?: return
        if (p.totalDurationMs <= 0L) return
        if (_playheadMs.value >= p.totalDurationMs) _playheadMs.value = 0L
        _isPlaying.value = true
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            var lastWall = System.currentTimeMillis()
            while (_isPlaying.value) {
                delay(33L)
                val now = System.currentTimeMillis()
                val delta = (now - lastWall).coerceAtLeast(16L)
                lastWall = now
                val proj = _project.value ?: break
                val nextMs = _playheadMs.value + delta
                if (nextMs >= proj.totalDurationMs) {
                    _playheadMs.value = proj.totalDurationMs
                    audioPreviewPlayer.pauseAll()
                    _isPlaying.value = false
                    break
                } else {
                    _playheadMs.value = nextMs
                    audioPreviewPlayer.syncToProject(proj, nextMs, isPlaying = true)
                }
            }
        }
    }

    fun pausePlayback() {
        _isPlaying.value = false
        playbackJob?.cancel()
        audioPreviewPlayer.pauseAll()
    }

    fun seekTo(ms: Long) {
        val p = _project.value ?: return
        val clamped = ms.coerceIn(0L, p.totalDurationMs.coerceAtLeast(1000L))
        _playheadMs.value = clamped
        audioPreviewPlayer.syncToProject(p, clamped, _isPlaying.value)
    }

    fun stepFrame(direction: Int) {
        val fps = _project.value?.settings?.fps ?: 30
        val step = (1000.0 / fps).toLong().coerceAtLeast(16L)
        seekTo(_playheadMs.value + direction * step)
    }

    fun selectClip(clipId: String?) { _selectedClipId.value = clipId }
    fun renameProject(title: String) = commit { it.copy(title = title.trim().ifEmpty { it.title }) }
    fun setAspectRatio(ratio: ProjectAspectRatio) = commit { it.copy(settings = it.settings.copy(aspectRatio = ratio)) }
    fun toggleSnap() = commit(recordHistory = false) { it.copy(settings = it.settings.copy(snappingEnabled = !it.settings.snappingEnabled)) }
    fun setPreviewQuality(q: PreviewQuality) { viewModelScope.launch { preferencesManager.setPreviewQuality(q) } }
    fun toggleDarkCanvas() { viewModelScope.launch { preferencesManager.setDarkEditingCanvas(!prefs.value.darkEditingCanvas) } }
    fun toggleSafeGuides() { viewModelScope.launch { preferencesManager.setSafeAreaGuides(!prefs.value.showSafeAreaGuides) } }

    fun importAndAddAsset(uri: Uri, kind: AssetKind) {
        viewModelScope.launch {
            assetRepository.importFromUri(uri, kind).onSuccess { addMediaAssetToTimeline(it) }
        }
    }

    fun addMediaAssetToTimeline(asset: MediaAsset) {
        val p = _project.value ?: return
        val targetType = when (asset.kind) {
            AssetKind.VIDEO -> TrackType.MAIN_VIDEO
            AssetKind.IMAGE, AssetKind.LOGO, AssetKind.GRAPHIC, AssetKind.TEXTURE -> TrackType.IMAGES
            AssetKind.AUDIO -> if (asset.name.contains("vo", true) || asset.name.contains("narr", true)) TrackType.VOICE_OVER else TrackType.MUSIC
            else -> TrackType.IMAGES
        }
        val track = p.tracks.first { it.type == targetType }
        val duration = if (asset.durationMs > 200L) asset.durationMs else 5_000L
        val payload = when (asset.kind) {
            AssetKind.VIDEO -> ClipPayload.Video(asset.id, asset.localPath ?: asset.uriString)
            AssetKind.AUDIO -> ClipPayload.Audio(asset.id, asset.localPath ?: asset.uriString)
            else -> ClipPayload.Image(asset.id, asset.localPath ?: asset.uriString)
        }
        val clip = TimelineClip(
            trackId = track.id,
            label = asset.name.substringBeforeLast("."),
            startMs = _playheadMs.value,
            durationMs = duration,
            payload = payload
        )
        commit { TimelineEngine.addClip(it, track.id, clip) }
        _selectedClipId.value = clip.id
        viewModelScope.launch {
            assetRepository.touchLastUsed(asset.id)
            _project.value?.let(::preloadWaveforms)
        }
    }

    fun addQuickText() {
        val p = _project.value ?: return
        val track = p.tracks.first { it.type == TrackType.TEXT }
        val clip = TimelineClip(
            trackId = track.id,
            label = "Headline",
            startMs = _playheadMs.value,
            durationMs = 4500L,
            payload = ClipPayload.Text(TextClipData(text = "DOCUMENTARY HEADLINE", backgroundColorArgb = 0xCC1B1E26))
        )
        commit { TimelineEngine.addClip(it, track.id, clip) }
        _selectedClipId.value = clip.id
    }

    fun addQuickShape(kind: ShapeKind = ShapeKind.HIGHLIGHT_BAR) {
        val p = _project.value ?: return
        val track = p.tracks.first { it.type == TrackType.SHAPES }
        val clip = TimelineClip(
            trackId = track.id,
            label = kind.label,
            startMs = _playheadMs.value,
            durationMs = 4000L,
            transform = ClipTransform(widthFraction = 0.35f, heightFraction = if (kind == ShapeKind.HIGHLIGHT_BAR) 0.03f else 0.22f),
            payload = ClipPayload.Shape(ShapeClipData(kind = kind, drawProgressEnabled = true))
        )
        commit { TimelineEngine.addClip(it, track.id, clip) }
        _selectedClipId.value = clip.id
    }

    fun addQuickMap() {
        val p = _project.value ?: return
        val track = p.tracks.first { it.type == TrackType.MAPS }
        val clip = TimelineClip(
            trackId = track.id,
            label = "Animated Map",
            startMs = _playheadMs.value,
            durationMs = 8000L,
            payload = ClipPayload.MapScene(
                MapSceneData(
                    pins = listOf(MapPin(label = "Addis Ababa", location = GeoPoint(9.03, 38.74))),
                    cameraKeyframes = listOf(
                        MapCameraKeyframe(timeMs = 0L, center = GeoPoint(9.03, 38.74), zoom = 3.5),
                        MapCameraKeyframe(timeMs = 5000L, center = GeoPoint(9.03, 38.74), zoom = 6.2)
                    )
                )
            )
        )
        commit { TimelineEngine.addClip(it, track.id, clip) }
        _selectedClipId.value = clip.id
    }

    fun addQuickEvidence() {
        val p = _project.value ?: return
        val track = p.tracks.first { it.type == TrackType.SHAPES }
        val clip = TimelineClip(
            trackId = track.id,
            label = "Evidence Board",
            startMs = _playheadMs.value,
            durationMs = 8000L,
            payload = ClipPayload.EvidenceBoard(
                EvidenceBoardData(
                    items = listOf(
                        EvidenceItem(kind = EvidenceItemKind.DATE_LABEL, title = "KEY DATE", x = 0.28f, y = 0.38f),
                        EvidenceItem(kind = EvidenceItemKind.TEXT_NOTE, title = "CLUE #1", subtitle = "Edit inside Evidence Studio", x = 0.68f, y = 0.52f)
                    )
                )
            )
        )
        commit { TimelineEngine.addClip(it, track.id, clip) }
        _selectedClipId.value = clip.id
    }

    fun addQuickChronology() {
        val p = _project.value ?: return
        val track = p.tracks.first { it.type == TrackType.SHAPES }
        val clip = TimelineClip(
            trackId = track.id,
            label = "Chronology",
            startMs = _playheadMs.value,
            durationMs = 8000L,
            payload = ClipPayload.ChronologyTimeline(
                ChronologyData(
                    events = listOf(
                        ChronologyEvent(dateLabel = "1945", title = "Start"),
                        ChronologyEvent(dateLabel = "1975", title = "Shift", isHighlighted = true),
                        ChronologyEvent(dateLabel = "2000", title = "Present")
                    )
                )
            )
        )
        commit { TimelineEngine.addClip(it, track.id, clip) }
        _selectedClipId.value = clip.id
    }

    fun addQuickSubtitle() {
        val p = _project.value ?: return
        val track = p.tracks.first { it.type == TrackType.SUBTITLES }
        val clip = TimelineClip(
            trackId = track.id,
            label = "Subtitles",
            startMs = _playheadMs.value,
            durationMs = 6000L,
            payload = ClipPayload.Subtitle(
                SubtitleTrackData(
                    cues = listOf(SubtitleCue(index = 1, startMs = _playheadMs.value, endMs = _playheadMs.value + 4000L, text = "Edit captions in Subtitle Studio."))
                )
            )
        )
        commit { TimelineEngine.addClip(it, track.id, clip) }
        _selectedClipId.value = clip.id
    }

    fun moveClip(clipId: String, newStartMs: Long, recordHistory: Boolean = true) =
        commit(recordHistory) { TimelineEngine.moveClip(it, clipId, newStartMs = newStartMs, playheadMs = _playheadMs.value) }

    fun trimStart(clipId: String, newStartMs: Long) =
        commit(false) { TimelineEngine.trimClipStart(it, clipId, newStartMs) }

    fun trimEnd(clipId: String, newEndMs: Long) =
        commit(false) { TimelineEngine.trimClipEnd(it, clipId, newEndMs) }

    fun splitSelected() {
        val id = _selectedClipId.value ?: return
        commit { TimelineEngine.splitClipAt(it, id, _playheadMs.value) }
    }

    fun duplicateSelected() {
        val id = _selectedClipId.value ?: return
        commit { TimelineEngine.duplicateClip(it, id) }
    }

    fun deleteSelected() {
        val id = _selectedClipId.value ?: return
        commit { TimelineEngine.deleteClip(it, id) }
        _selectedClipId.value = null
    }

    fun toggleTrackLock(trackId: String) = commit { TimelineEngine.toggleTrackLock(it, trackId) }
    fun toggleTrackHidden(trackId: String) = commit { TimelineEngine.toggleTrackHidden(it, trackId) }
    fun toggleTrackMuted(trackId: String) = commit { TimelineEngine.toggleTrackMuted(it, trackId) }
    fun moveTrackOrder(trackId: String, delta: Int) = commit { TimelineEngine.moveTrackZOrder(it, trackId, delta) }

    fun updateSelectedTransform(recordHistory: Boolean = false, transform: (ClipTransform) -> ClipTransform) {
        val id = _selectedClipId.value ?: return
        commit(recordHistory) { proj ->
            val (_, clip) = proj.findClip(id) ?: return@commit proj
            TimelineEngine.replaceClip(proj, clip.copy(transform = transform(clip.transform)))
        }
    }

    fun updateSelectedAudio(transform: (AudioClipSettings) -> AudioClipSettings) {
        val id = _selectedClipId.value ?: return
        commit { proj ->
            val (_, clip) = proj.findClip(id) ?: return@commit proj
            val updated = clip.copy(audioSettings = transform(clip.audioSettings))
            TimelineEngine.replaceClip(proj, updated)
        }
    }

    fun setSelectedPreset(inPreset: AnimationPresetRef?, outPreset: AnimationPresetRef?) {
        val id = _selectedClipId.value ?: return
        commit { proj ->
            val (_, clip) = proj.findClip(id) ?: return@commit proj
            TimelineEngine.replaceClip(proj, clip.copy(presetIn = inPreset, presetOut = outPreset))
        }
    }

    fun addKeyframeAtPlayhead(property: AnimatableProperty, value: Float, easing: EasingType, bezier: CubicBezierParams) {
        val id = _selectedClipId.value ?: return
        commit { proj ->
            val (_, clip) = proj.findClip(id) ?: return@commit proj
            val relMs = (_playheadMs.value - clip.startMs).coerceIn(0L, clip.durationMs)
            TimelineEngine.upsertKeyframe(proj, id, property, relMs, value, easing, bezier)
        }
    }

    fun deleteKeyframe(property: AnimatableProperty, keyframeId: String) {
        val id = _selectedClipId.value ?: return
        commit { TimelineEngine.deleteKeyframe(it, id, property, keyframeId) }
    }

    fun toggleEffect(type: VisualEffectType, intensity: Float = 0.5f) {
        val id = _selectedClipId.value ?: return
        commit { proj ->
            val (_, clip) = proj.findClip(id) ?: return@commit proj
            val existing = clip.effects.firstOrNull { it.type == type }
            val nextEffects = if (existing == null) {
                clip.effects + VisualEffect(type = type, intensity = intensity)
            } else {
                clip.effects.map { if (it.type == type) it.copy(intensity = intensity, enabled = true) else it }
            }
            TimelineEngine.replaceClip(proj, clip.copy(effects = nextEffects))
        }
    }

    fun removeEffect(type: VisualEffectType) {
        val id = _selectedClipId.value ?: return
        commit { proj ->
            val (_, clip) = proj.findClip(id) ?: return@commit proj
            TimelineEngine.replaceClip(proj, clip.copy(effects = clip.effects.filterNot { it.type == type }))
        }
    }

    fun setTransitions(inSpec: TransitionSpec?, outSpec: TransitionSpec?) {
        val id = _selectedClipId.value ?: return
        commit { proj ->
            val (_, clip) = proj.findClip(id) ?: return@commit proj
            TimelineEngine.replaceClip(proj, clip.copy(transitionIn = inSpec, transitionOut = outSpec))
        }
    }

    override fun onCleared() {
        playbackJob?.cancel()
        audioPreviewPlayer.release()
        super.onCleared()
    }
}
