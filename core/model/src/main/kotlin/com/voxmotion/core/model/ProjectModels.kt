package com.voxmotion.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(prefix: String = "id"): String = "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(12)}"

@Serializable
enum class ProjectAspectRatio(val label: String, val ratioWidth: Int, val ratioHeight: Int) {
    LANDSCAPE_16_9("16:9", 16, 9),
    VERTICAL_9_16("9:16", 9, 16),
    SQUARE_1_1("1:1", 1, 1),
    PORTRAIT_4_5("4:5", 4, 5),
    CUSTOM("Custom", 16, 9);

    fun resolveDimensions(shortSidePx: Int, customW: Int = 1920, customH: Int = 1080): Pair<Int, Int> {
        if (this == CUSTOM) return evenDim(customW.coerceIn(320, 4096)) to evenDim(customH.coerceIn(320, 4096))
        val longSide = when (ratioWidth >= ratioHeight) {
            true -> evenDim((shortSidePx.toDouble() * ratioWidth / ratioHeight).toInt())
            false -> evenDim((shortSidePx.toDouble() * ratioHeight / ratioWidth).toInt())
        }
        return if (ratioWidth >= ratioHeight) longSide to evenDim(shortSidePx) else evenDim(shortSidePx) to longSide
    }

    private fun evenDim(v: Int): Int = if (v % 2 == 0) v else v + 1
}

@Serializable
enum class VideoResolutionPreset(val label: String, val shortSidePx: Int, val recommendedVideoBitrateMbps: Int) {
    SD_480P("480p SD", 480, 4),
    HD_720P("720p HD", 720, 8),
    FHD_1080P("1080p Full HD", 1080, 16),
    QHD_1440P("1440p 2K", 1440, 28),
    UHD_4K("4K Ultra HD", 2160, 48)
}

@Serializable
enum class VideoCodec(val mimeType: String, val label: String) {
    H264("video/avc", "H.264 (AVC)"),
    H265("video/hevc", "H.265 (HEVC)")
}

@Serializable
enum class AudioCodec(val mimeType: String, val label: String) {
    AAC("audio/mp4a-latm", "AAC-LC")
}

@Serializable
enum class PreviewQuality(val label: String, val scaleFactor: Float) {
    LOW("Draft (Fast)", 0.4f),
    MEDIUM("Balanced", 0.65f),
    HIGH("Full Preview", 1.0f)
}

@Serializable
enum class TrackType(
    val displayName: String,
    val isAudioTrack: Boolean,
    val defaultZOrder: Int
) {
    MAIN_VIDEO("Main Video", false, 1),
    SECONDARY_VIDEO("Overlay Video", false, 2),
    IMAGES("Images", false, 3),
    MAPS("Maps", false, 4),
    SHAPES("Shapes & Graphics", false, 5),
    STICKER("Stickers", false, 6),
    TEXT("Text", false, 7),
    SUBTITLES("Subtitles", false, 8),
    EFFECTS("Effects", false, 9),
    VOICE_OVER("Voice-Over", true, 10),
    MUSIC("Music", true, 11),
    SFX("Sound Effects", true, 12);

    companion object {
        val visualOrder: List<TrackType> = listOf(
            MAIN_VIDEO, SECONDARY_VIDEO, IMAGES, MAPS, SHAPES, STICKER, TEXT, SUBTITLES, EFFECTS,
            VOICE_OVER, MUSIC, SFX
        )
    }
}

@Serializable
enum class AssetKind(val label: String) {
    VIDEO("Video"),
    IMAGE("Photo"),
    AUDIO("Audio"),
    FONT("Font"),
    LOGO("Logo"),
    GRAPHIC("Graphic"),
    DOCUMENT("Document"),
    TEXTURE("Texture")
}

@Serializable
data class MediaAsset(
    val id: String = newId("ast"),
    val name: String,
    val kind: AssetKind,
    val uriString: String,
    val localPath: String? = null,
    val thumbnailPath: String? = null,
    val waveformCachePath: String? = null,
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val rotationDegrees: Int = 0,
    val sha256Hash: String? = null,
    val folderName: String = "All Media",
    val isFavorite: Boolean = false,
    val isMissing: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val lastUsedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class ProjectSettings(
    val aspectRatio: ProjectAspectRatio = ProjectAspectRatio.LANDSCAPE_16_9,
    val resolution: VideoResolutionPreset = VideoResolutionPreset.FHD_1080P,
    val customWidth: Int = 1920,
    val customHeight: Int = 1080,
    val fps: Int = 30,
    val backgroundColorArgb: Long = 0xFF101318,
    val snappingEnabled: Boolean = true,
    val previewQuality: PreviewQuality = PreviewQuality.MEDIUM
) {
    val outputWidth: Int get() = aspectRatio.resolveDimensions(resolution.shortSidePx, customWidth, customHeight).first
    val outputHeight: Int get() = aspectRatio.resolveDimensions(resolution.shortSidePx, customWidth, customHeight).second
    val frameDurationMs: Long get() = (1000.0 / fps.coerceIn(15, 60)).toLong().coerceAtLeast(16L)
}

@Serializable
data class ClipTransform(
    val positionX: Float = 0.5f,   // normalized 0..1 of canvas width
    val positionY: Float = 0.5f,   // normalized 0..1 of canvas height
    val scaleX: Float = 1.0f,
    val scaleY: Float = 1.0f,
    val rotationDeg: Float = 0.0f,
    val opacity: Float = 1.0f,
    val anchorX: Float = 0.5f,
    val anchorY: Float = 0.5f,
    val widthFraction: Float = 1.0f,
    val heightFraction: Float = 1.0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false
)

@Serializable
sealed interface ClipPayload {
    @Serializable
    @SerialName("video")
    data class Video(
        val assetId: String,
        val mediaUri: String,
        val playbackSpeed: Float = 1.0f,
        val keepAudioPitch: Boolean = true,
        val isReversed: Boolean = false,
        val isFreezeFrame: Boolean = false,
        val freezeAtSourceMs: Long = 0L,
        val adjustments: PhotoAdjustments = PhotoAdjustments()
    ) : ClipPayload

    @Serializable
    @SerialName("image")
    data class Image(
        val assetId: String,
        val mediaUri: String,
        val adjustments: PhotoAdjustments = PhotoAdjustments()
    ) : ClipPayload

    @Serializable
    @SerialName("text")
    data class Text(
        val data: TextClipData
    ) : ClipPayload

    @Serializable
    @SerialName("shape")
    data class Shape(
        val data: ShapeClipData
    ) : ClipPayload

    @Serializable
    @SerialName("sticker")
    data class Sticker(
        val data: StickerClipData
    ) : ClipPayload

    @Serializable
    @SerialName("effect_overlay")
    data class EffectOverlay(
        val effect: VisualEffect
    ) : ClipPayload

    @Serializable
    @SerialName("map")
    data class MapScene(
        val data: MapSceneData
    ) : ClipPayload

    @Serializable
    @SerialName("evidence")
    data class EvidenceBoard(
        val data: EvidenceBoardData
    ) : ClipPayload

    @Serializable
    @SerialName("chronology")
    data class ChronologyTimeline(
        val data: ChronologyData
    ) : ClipPayload

    @Serializable
    @SerialName("audio")
    data class Audio(
        val assetId: String,
        val mediaUri: String,
        val settings: AudioClipSettings = AudioClipSettings()
    ) : ClipPayload

    @Serializable
    @SerialName("subtitle")
    data class Subtitle(
        val data: SubtitleTrackData
    ) : ClipPayload
}

@Serializable
data class TimelineMarker(
    val id: String = newId("mkr"),
    val timeMs: Long,
    val label: String = "Marker",
    val colorArgb: Long = 0xFFF4C542
)

@Serializable
data class TimelineClip(
    val id: String = newId("clp"),
    val trackId: String,
    val label: String,
    val startMs: Long,
    val durationMs: Long,
    val sourceStartMs: Long = 0L,
    val sourceDurationMs: Long = durationMs,
    val transform: ClipTransform = ClipTransform(),
    val payload: ClipPayload,
    val keyframes: List<KeyframeTrack> = emptyList(),
    val motionPath: List<MotionPathPoint> = emptyList(),
    val autoOrientToPath: Boolean = false,
    val presetIn: AnimationPresetRef? = null,
    val presetOut: AnimationPresetRef? = null,
    val effects: List<VisualEffect> = emptyList(),
    val transitionIn: TransitionSpec? = null,
    val transitionOut: TransitionSpec? = null,
    val audioSettings: AudioClipSettings = AudioClipSettings(),
    val isLocked: Boolean = false,
    val isHidden: Boolean = false
) {
    val endMs: Long get() = startMs + durationMs
}

@Serializable
data class TimelineTrack(
    val id: String = newId("trk"),
    val type: TrackType,
    val name: String = type.displayName,
    val zOrder: Int = type.defaultZOrder,
    val isLocked: Boolean = false,
    val isHidden: Boolean = false,
    val isMuted: Boolean = false,
    val volume: Float = 1.0f,
    val clips: List<TimelineClip> = emptyList()
)

@Serializable
data class DocumentaryProject(
    val id: String = newId("prj"),
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val title: String,
    val description: String = "",
    val folderId: String? = null,
    val templateId: String? = null,
    val thumbnailPath: String? = null,
    val settings: ProjectSettings = ProjectSettings(),
    val tracks: List<TimelineTrack> = defaultTracks(),
    val markers: List<TimelineMarker> = emptyList(),
    val storyboard: List<StoryboardScene> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val versionNumber: Int = 1
) {
    val totalDurationMs: Long
        get() = tracks.flatMap { it.clips }.maxOfOrNull { it.endMs } ?: 0L

    val clipCount: Int
        get() = tracks.sumOf { it.clips.size }

    fun findClip(clipId: String): Pair<TimelineTrack, TimelineClip>? {
        for (track in tracks) {
            val clip = track.clips.firstOrNull { it.id == clipId }
            if (clip != null) return track to clip
        }
        return null
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1

        fun defaultTracks(): List<TimelineTrack> = TrackType.visualOrder.map { type ->
            TimelineTrack(
                id = "trk_${type.name.lowercase()}",
                type = type,
                name = type.displayName,
                zOrder = type.defaultZOrder
            )
        }
    }
}

@Serializable
data class ProjectFolder(
    val id: String = newId("fld"),
    val name: String,
    val colorHex: Long = 0xFF6957E8,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class ProjectSnapshot(
    val id: String = newId("snp"),
    val projectId: String,
    val label: String,
    val jsonPayload: String,
    val isCrashRecovery: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Serializable
enum class ExportStatus {
    QUEUED,
    PREPARING,
    RENDERING_VIDEO,
    MIXING_AUDIO,
    MUXING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Serializable
data class ExportConfig(
    val resolution: VideoResolutionPreset = VideoResolutionPreset.FHD_1080P,
    val aspectRatioOverride: ProjectAspectRatio? = null,
    val fps: Int = 30,
    val videoCodec: VideoCodec = VideoCodec.H264,
    val audioCodec: AudioCodec = AudioCodec.AAC,
    val videoBitrateMbps: Int = 16,
    val audioBitrateKbps: Int = 192,
    val audioSampleRateHz: Int = 48_000,
    val audioChannels: Int = 2,
    val burnSubtitles: Boolean = true,
    val saveToGallery: Boolean = true,
    val outputFileName: String = "voxmotion_export.mp4"
)

@Serializable
data class ExportJob(
    val id: String = newId("exp"),
    val projectId: String,
    val projectTitle: String,
    val config: ExportConfig,
    val status: ExportStatus = ExportStatus.QUEUED,
    val progress: Float = 0f,
    val framesRendered: Int = 0,
    val totalFrames: Int = 0,
    val etaSeconds: Long? = null,
    val outputPath: String? = null,
    val galleryUri: String? = null,
    val outputSizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val encoderUsed: String? = null,
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long? = null
)

@Serializable
data class DeviceCapabilities(
    val supportsH264: Boolean = true,
    val supportsH265: Boolean = false,
    val maxVideoWidth: Int = 1920,
    val maxVideoHeight: Int = 1080,
    val maxFpsAt1080p: Int = 60,
    val maxFpsAt4k: Int = 30,
    val supportedResolutions: List<VideoResolutionPreset> = listOf(
        VideoResolutionPreset.SD_480P,
        VideoResolutionPreset.HD_720P,
        VideoResolutionPreset.FHD_1080P
    ),
    val supportedFps: List<Int> = listOf(24, 25, 30, 50, 60),
    val availableRamMb: Long = 2048L,
    val availableStorageMb: Long = 4096L,
    val deviceSummary: String = ""
)

@Serializable
enum class TemplateCategory(val displayName: String, val accentHex: Long) {
    HISTORICAL("Historical Documentary", 0xFF6957E8),
    MYSTERY("Mystery Documentary", 0xFF455A64),
    CRIME_INVESTIGATION("Crime Investigation", 0xFFD93025),
    GEOGRAPHY("Geography Documentary", 0xFF29A89B),
    BIOGRAPHY("Biography Documentary", 0xFFB06D2F),
    SCIENCE("Science Documentary", 0xFF1976D2),
    MILITARY_HISTORY("Military History", 0xFF5D6B4A),
    POLITICAL_HISTORY("Political History", 0xFF5C4D7D),
    AVIATION_HISTORY("Aviation History", 0xFF00838F),
    TIMELINE_EXPLAINER("Timeline Explainer", 0xFF6957E8),
    MAP_EXPLAINER("Map Explainer", 0xFF29A89B),
    EVIDENCE_INVESTIGATION("Evidence Investigation", 0xFFC0392B)
}

@Serializable
data class DocumentaryTemplate(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: TemplateCategory,
    val aspectRatio: ProjectAspectRatio = ProjectAspectRatio.LANDSCAPE_16_9,
    val durationMs: Long,
    val sceneCount: Int,
    val tags: List<String> = emptyList(),
    val previewColorStart: Long = 0xFF6957E8,
    val previewColorEnd: Long = 0xFF29A89B
)

@Serializable
data class StoryboardScene(
    val id: String = newId("scn"),
    val sceneNumber: Int,
    val title: String,
    val durationMs: Long = 6000L,
    val narration: String = "",
    val visualDescription: String = "",
    val requiredImages: List<String> = emptyList(),
    val requiredVideos: List<String> = emptyList(),
    val mapRequirement: String? = null,
    val onScreenText: String = "",
    val cameraMovement: String = "Slow Push In",
    val animationInstructions: String = "",
    val soundEffects: List<String> = emptyList(),
    val isApproved: Boolean = false
)
