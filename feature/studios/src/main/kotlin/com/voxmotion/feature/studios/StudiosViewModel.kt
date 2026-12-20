package com.voxmotion.feature.studios

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxmotion.core.data.AssetRepository
import com.voxmotion.core.data.ProjectRepository
import com.voxmotion.core.media.BuiltInSfxPreset
import com.voxmotion.core.media.SoundEffectsLibrary
import com.voxmotion.core.media.VoiceOverRecorder
import com.voxmotion.core.model.AnimationPreset
import com.voxmotion.core.model.AnimationPresetRef
import com.voxmotion.core.model.AssetKind
import com.voxmotion.core.model.ChronologyData
import com.voxmotion.core.model.ClipPayload
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.EvidenceBoardData
import com.voxmotion.core.model.GeoPoint
import com.voxmotion.core.model.MapCameraKeyframe
import com.voxmotion.core.model.MapPin
import com.voxmotion.core.model.MapSceneData
import com.voxmotion.core.model.MediaAsset
import com.voxmotion.core.model.PhotoAdjustments
import com.voxmotion.core.model.StoryboardScene
import com.voxmotion.core.model.SubtitleCue
import com.voxmotion.core.model.SubtitleTrackData
import com.voxmotion.core.model.TextClipData
import com.voxmotion.core.model.TimelineClip
import com.voxmotion.core.model.TimelineEngine
import com.voxmotion.core.model.TrackType
import com.voxmotion.core.network.AiImageProvider
import com.voxmotion.core.network.AiScriptProvider
import com.voxmotion.core.network.GeocodedPlace
import com.voxmotion.core.network.GeocodingProvider
import com.voxmotion.core.network.SpeechToTextProvider
import com.voxmotion.core.network.VoiceOption
import com.voxmotion.core.network.VoiceProvider
import com.voxmotion.core.storage.StudioStorageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class StudiosViewModel @Inject constructor(
    private val projectRepository: ProjectRepository,
    private val assetRepository: AssetRepository,
    private val storageManager: StudioStorageManager,
    private val geocoder: GeocodingProvider,
    val soundEffectsLibrary: SoundEffectsLibrary,
    val voiceRecorder: VoiceOverRecorder,
    val aiScriptProvider: AiScriptProvider,
    val aiImageProvider: AiImageProvider,
    val voiceProvider: VoiceProvider,
    val sttProvider: SpeechToTextProvider
) : ViewModel() {

    private val _project = MutableStateFlow<DocumentaryProject?>(null)
    val project: StateFlow<DocumentaryProject?> = _project.asStateFlow()

    val assets: StateFlow<List<MediaAsset>> = assetRepository.observeAssets()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val searchResults = MutableStateFlow<List<GeocodedPlace>>(emptyList())
    val searchError = MutableStateFlow<String?>(null)
    val voices = MutableStateFlow<List<VoiceOption>>(emptyList())
    val statusMessage = MutableStateFlow<String?>(null)
    val aiBusy = MutableStateFlow(false)

    fun loadProject(projectId: String) {
        viewModelScope.launch {
            _project.value = projectRepository.loadProject(projectId)
        }
    }

    fun clearStatus() { statusMessage.value = null }

    fun searchLocation(query: String) {
        viewModelScope.launch {
            searchError.value = null
            geocoder.search(query).fold(
                onSuccess = { searchResults.value = it },
                onFailure = { searchError.value = it.message ?: "Offline or geocoding error." }
            )
        }
    }

    fun commitClipToTrack(type: TrackType, label: String, durationMs: Long, payload: ClipPayload, onDone: () -> Unit) {
        val proj = _project.value ?: return
        val track = proj.tracks.first { it.type == type }
        val startAt = proj.totalDurationMs.takeIf { it > 0 && type != TrackType.SUBTITLES } ?: 0L
        val clip = TimelineClip(
            trackId = track.id,
            label = label,
            startMs = startAt,
            durationMs = durationMs.coerceAtLeast(1000L),
            payload = payload,
            presetIn = if (type == TrackType.TEXT) AnimationPresetRef(AnimationPreset.FADE_IN, 500L) else null
        )
        val updated = TimelineEngine.addClip(proj, track.id, clip)
        viewModelScope.launch {
            projectRepository.saveProject(updated, createVersionSnapshot = true, snapshotLabel = "Added $label")
            _project.value = updated
            statusMessage.value = "Added \"$label\" to ${type.displayName} track."
            onDone()
        }
    }

    fun commitMapScene(data: MapSceneData, durationMs: Long, onDone: () -> Unit) =
        commitClipToTrack(TrackType.MAPS, "Animated Map (${data.pins.size} pins)", durationMs, ClipPayload.MapScene(data), onDone)

    fun commitTypography(data: TextClipData, durationMs: Long, onDone: () -> Unit) =
        commitClipToTrack(TrackType.TEXT, data.text.take(20), durationMs, ClipPayload.Text(data), onDone)

    fun commitPhotoAnimation(asset: MediaAsset, adjustments: PhotoAdjustments, durationMs: Long, onDone: () -> Unit) =
        commitClipToTrack(
            TrackType.IMAGES,
            asset.name.substringBeforeLast("."),
            durationMs,
            ClipPayload.Image(asset.id, asset.localPath ?: asset.uriString, adjustments),
            onDone
        )

    fun commitEvidenceBoard(data: EvidenceBoardData, durationMs: Long, onDone: () -> Unit) =
        commitClipToTrack(TrackType.SHAPES, "Evidence Board (${data.items.size} items)", durationMs, ClipPayload.EvidenceBoard(data), onDone)

    fun commitChronology(data: ChronologyData, durationMs: Long, onDone: () -> Unit) =
        commitClipToTrack(TrackType.SHAPES, "Chronology (${data.events.size} events)", durationMs, ClipPayload.ChronologyTimeline(data), onDone)

    fun commitSubtitles(cues: List<SubtitleCue>, languageTag: String, onDone: () -> Unit) {
        val totalEnd = cues.maxOfOrNull { it.endMs } ?: 6000L
        commitClipToTrack(TrackType.SUBTITLES, "Subtitles (${cues.size})", totalEnd.coerceAtLeast(3000L), ClipPayload.Subtitle(SubtitleTrackData(languageTag = languageTag, cues = cues)), onDone)
    }

    fun importAsset(uri: Uri, kind: AssetKind, onImported: (MediaAsset) -> Unit = {}) {
        viewModelScope.launch {
            assetRepository.importFromUri(uri, kind).fold(
                onSuccess = {
                    statusMessage.value = "Imported ${it.name}"
                    onImported(it)
                },
                onFailure = { statusMessage.value = "Import failed: ${it.message}" }
            )
        }
    }

    fun saveRecordingToProject(file: File, onDone: () -> Unit) {
        viewModelScope.launch {
            val asset = assetRepository.registerLocalFile(file, "VoiceOver_${System.currentTimeMillis()}.m4a", AssetKind.AUDIO, "audio/mp4", "Recordings")
            commitClipToTrack(
                TrackType.VOICE_OVER,
                "Voice-Over",
                asset.durationMs.coerceAtLeast(1500L),
                ClipPayload.Audio(asset.id, asset.localPath ?: asset.uriString),
                onDone
            )
        }
    }

    fun addSoundEffectToTimeline(preset: BuiltInSfxPreset, onDone: () -> Unit) {
        viewModelScope.launch {
            val wav = soundEffectsLibrary.getOrSynthesizeWav(preset)
            val asset = assetRepository.registerLocalFile(wav, "${preset.title}.wav", AssetKind.AUDIO, "audio/wav", "SFX")
            commitClipToTrack(
                TrackType.SFX,
                preset.title,
                preset.durationMs.coerceAtLeast(400L),
                ClipPayload.Audio(asset.id, asset.localPath ?: asset.uriString),
                onDone
            )
        }
    }

    fun previewSoundEffectFile(preset: BuiltInSfxPreset, onReady: (File) -> Unit) {
        viewModelScope.launch {
            val wav = soundEffectsLibrary.getOrSynthesizeWav(preset)
            onReady(wav)
        }
    }

    fun importCustomFont(uri: Uri, onImported: (String) -> Unit) {
        viewModelScope.launch {
            assetRepository.importFromUri(uri, AssetKind.FONT).fold(
                onSuccess = { asset ->
                    val path = asset.localPath
                    if (!path.isNullOrBlank()) {
                        statusMessage.value = "Loaded font: ${asset.name}"
                        onImported(path)
                    } else {
                        statusMessage.value = "Font imported without local file path."
                    }
                },
                onFailure = { statusMessage.value = "Font import failed: ${it.message}" }
            )
        }
    }

    fun loadElevenLabsVoices() {
        viewModelScope.launch {
            aiBusy.value = true
            voiceProvider.listVoices().fold(
                onSuccess = { voices.value = it; statusMessage.value = "Loaded ${it.size} voices." },
                onFailure = { statusMessage.value = it.message }
            )
            aiBusy.value = false
        }
    }

    fun generateAiVoice(text: String, voiceId: String, onDone: () -> Unit) {
        viewModelScope.launch {
            aiBusy.value = true
            voiceProvider.synthesizeSpeech(text, voiceId).fold(
                onSuccess = { bytes ->
                    val imported = storageManager.copyBytesToAsset(bytes, "ai_vo_${System.currentTimeMillis()}.mp3", "audio/mpeg")
                    val asset = assetRepository.registerLocalFile(imported.localFile, imported.displayName, AssetKind.AUDIO, "audio/mpeg", "AI Voice")
                    commitClipToTrack(
                        TrackType.VOICE_OVER,
                        "AI Narration",
                        asset.durationMs.coerceAtLeast(2000L),
                        ClipPayload.Audio(asset.id, asset.localPath ?: asset.uriString),
                        onDone
                    )
                },
                onFailure = { statusMessage.value = it.message }
            )
            aiBusy.value = false
        }
    }

    fun runAiScriptPrompt(prompt: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            aiBusy.value = true
            aiScriptProvider.generateDocumentaryResponse(
                systemPrompt = "You are a senior Vox-style documentary writer and director. Produce crisp, factual, visually structured narration and production guidance.",
                userPrompt = prompt
            ).fold(
                onSuccess = { onResult(it) },
                onFailure = { statusMessage.value = it.message }
            )
            aiBusy.value = false
        }
    }

    fun generateStoryboard(script: String, onResult: (List<StoryboardScene>) -> Unit) {
        viewModelScope.launch {
            aiBusy.value = true
            aiScriptProvider.generateStoryboardFromScript(script).fold(
                onSuccess = { scenes ->
                    val proj = _project.value
                    if (proj != null) {
                        val updated = proj.copy(storyboard = scenes)
                        projectRepository.saveProject(updated)
                        _project.value = updated
                    }
                    onResult(scenes)
                },
                onFailure = { statusMessage.value = it.message }
            )
            aiBusy.value = false
        }
    }

    fun generateAiImage(prompt: String) {
        viewModelScope.launch {
            aiBusy.value = true
            aiImageProvider.generateImageBytes(prompt).fold(
                onSuccess = { bytes ->
                    val imported = storageManager.copyBytesToAsset(bytes, "ai_img_${System.currentTimeMillis()}.png", "image/png")
                    val asset = assetRepository.registerLocalFile(imported.localFile, imported.displayName, AssetKind.IMAGE, "image/png", "AI Images")
                    statusMessage.value = "Generated & saved ${asset.name} to Media Library."
                },
                onFailure = { statusMessage.value = it.message }
            )
            aiBusy.value = false
        }
    }

    fun applyStoryboardToTimeline(scenes: List<StoryboardScene>, onDone: () -> Unit) {
        val proj = _project.value ?: return
        var cursorMs = proj.totalDurationMs
        var nextProj = proj.copy(storyboard = scenes)
        val textTrack = nextProj.tracks.first { it.type == TrackType.TEXT }
        val mapTrack = nextProj.tracks.first { it.type == TrackType.MAPS }
        val subTrack = nextProj.tracks.first { it.type == TrackType.SUBTITLES }

        val cues = mutableListOf<SubtitleCue>()
        scenes.filter { it.isApproved || scenes.size <= 12 }.forEachIndexed { idx, scene ->
            val dur = scene.durationMs.coerceAtLeast(2500L)
            if (scene.onScreenText.isNotBlank()) {
                nextProj = TimelineEngine.addClip(
                    nextProj,
                    textTrack.id,
                    TimelineClip(
                        trackId = textTrack.id,
                        label = "S${scene.sceneNumber}: ${scene.title}",
                        startMs = cursorMs,
                        durationMs = dur,
                        payload = ClipPayload.Text(com.voxmotion.core.model.TextClipData(text = scene.onScreenText)),
                        presetIn = AnimationPresetRef(AnimationPreset.SLIDE_IN, 500L)
                    )
                )
            }
            val mapReq = scene.mapRequirement
            if (!mapReq.isNullOrBlank()) {
                nextProj = TimelineEngine.addClip(
                    nextProj,
                    mapTrack.id,
                    TimelineClip(
                        trackId = mapTrack.id,
                        label = "Map: $mapReq",
                        startMs = cursorMs,
                        durationMs = dur,
                        payload = ClipPayload.MapScene(
                            MapSceneData(
                                pins = listOf(MapPin(label = mapReq.take(24), location = GeoPoint(9.03, 38.74))),
                                cameraKeyframes = listOf(
                                    MapCameraKeyframe(timeMs = 0L, center = GeoPoint(9.03, 38.74), zoom = 3.5),
                                    MapCameraKeyframe(timeMs = dur, center = GeoPoint(9.03, 38.74), zoom = 6.0)
                                )
                            )
                        )
                    )
                )
            }
            if (scene.narration.isNotBlank()) {
                cues.add(SubtitleCue(index = idx + 1, startMs = cursorMs, endMs = cursorMs + dur, text = scene.narration))
            }
            cursorMs += dur
        }
        if (cues.isNotEmpty()) {
            nextProj = TimelineEngine.addClip(
                nextProj,
                subTrack.id,
                TimelineClip(
                    trackId = subTrack.id,
                    label = "Storyboard Captions",
                    startMs = cues.first().startMs,
                    durationMs = (cues.last().endMs - cues.first().startMs).coerceAtLeast(2000L),
                    payload = ClipPayload.Subtitle(SubtitleTrackData(cues = cues))
                )
            )
        }
        viewModelScope.launch {
            projectRepository.saveProject(nextProj, createVersionSnapshot = true, snapshotLabel = "Applied AI Storyboard")
            _project.value = nextProj
            statusMessage.value = "Applied ${scenes.size} scenes to timeline."
            onDone()
        }
    }

    fun transcribeAudioForSubtitles(audioFile: File, language: String?, onResult: (List<SubtitleCue>) -> Unit) {
        viewModelScope.launch {
            aiBusy.value = true
            sttProvider.transcribeAudioToSrt(audioFile, language).fold(
                onSuccess = onResult,
                onFailure = { statusMessage.value = it.message }
            )
            aiBusy.value = false
        }
    }
}
