package com.voxmotion.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ShapeKind(val label: String) {
    RECTANGLE("Rectangle"),
    ROUNDED_RECT("Rounded Card"),
    CIRCLE("Circle"),
    LINE("Line"),
    ARROW("Arrow"),
    DOTTED_LINE("Dotted Line"),
    CALLOUT("Callout Box"),
    HIGHLIGHT_BAR("Highlight Bar"),
    BRACKET("Bracket"),
    PIN_ICON("Pin Icon"),
    STAR("Star")
}

@Serializable
data class ShapeClipData(
    val kind: ShapeKind = ShapeKind.RECTANGLE,
    val fillColorArgb: Long = 0xFF6957E8,
    val strokeColorArgb: Long = 0xFF202124,
    val strokeWidthPx: Float = 4f,
    val cornerRadiusPx: Float = 16f,
    val drawProgressEnabled: Boolean = false,
    val labelText: String = "",
    val labelColorArgb: Long = 0xFFFFFFFF,
    val dashed: Boolean = false
)

@Serializable
enum class StickerKind(val label: String) {
    PULSE_ARROW("Pulse Arrow"),
    CIRCLE_CALLOUT("Focus Ring"),
    REC_BADGE("REC Indicator"),
    CHECK_BADGE("Verified Check"),
    ALERT_BADGE("Alert Triangle"),
    SPARKLE("Sparkle Burst"),
    LOCATION_PIN("Map Drop Pin"),
    STAR_BADGE("Star Seal"),
    CROSS_MARK("Red Cross"),
    LIGHTNING("Energy Bolt"),
    PROGRESS_BAR("Progress Line"),
    QUOTE_CARD("Quote Stamp")
}

@Serializable
data class StickerClipData(
    val kind: StickerKind = StickerKind.CIRCLE_CALLOUT,
    val primaryColorArgb: Long = 0xFFF4C542,
    val secondaryColorArgb: Long = 0xFF6957E8,
    val label: String = "",
    val animated: Boolean = true,
    val animationSpeed: Float = 1.0f
)

@Serializable
enum class TextAnimationStyle(val label: String) {
    NONE("None"),
    TYPEWRITER("Typewriter"),
    WORD_BY_WORD("Word by Word"),
    LETTER_BY_LETTER("Letter by Letter"),
    TRACKING("Tracking Reveal"),
    MASK_REVEAL("Mask Reveal"),
    SLIDE("Slide"),
    FADE("Fade"),
    SCALE("Scale"),
    COUNTER("Number Counter"),
    HIGHLIGHT("Highlight Sweep"),
    UNDERLINE_DRAW("Underline Draw"),
    QUOTE_MARKS("Animated Quotes")
}

@Serializable
enum class TypographyPreset(val label: String, val sampleText: String) {
    EDITORIAL_HEADLINE("Editorial Headline", "WHY EMPIRES FALL"),
    HISTORICAL_DATE("Historical Date", "NOVEMBER 9, 1989"),
    LOCATION_LABEL("Location Label", "ADDIS ABABA, ETHIOPIA"),
    EVIDENCE_NUMBER("Evidence Number", "EXHIBIT A-04"),
    STATISTIC("Statistic Counter", "1945"),
    TIMELINE_DATE("Timeline Date", "1914 — 1918"),
    LOWER_THIRD("Lower Third", "Dr. Helena Bekele\nSenior Historian"),
    CHAPTER_TITLE("Chapter Title", "CHAPTER 01\nThe Turning Point"),
    SUBTITLE("Subtitle", "Archive footage from the northern corridor."),
    NEWSPAPER_HEADLINE("Newspaper Headline", "BREAKING DISPATCH: TREATY SIGNED")
}

@Serializable
enum class TextAlignMode(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right")
}

@Serializable
data class TextClipData(
    val text: String,
    val preset: TypographyPreset = TypographyPreset.EDITORIAL_HEADLINE,
    val fontFamily: String = "sans-serif",
    val customFontPath: String? = null,
    val fontSizeSp: Float = 42f,
    val isBold: Boolean = true,
    val isItalic: Boolean = false,
    val letterSpacingEm: Float = 0.02f,
    val lineSpacingMultiplier: Float = 1.15f,
    val alignment: TextAlignMode = TextAlignMode.CENTER,
    val textColorArgb: Long = 0xFFFFFFFF,
    val gradientEnabled: Boolean = false,
    val gradientStartColorArgb: Long = 0xFF6957E8,
    val gradientEndColorArgb: Long = 0xFF29A89B,
    val gradientAngleDeg: Float = 0f,
    val backgroundColorArgb: Long = 0x00000000,
    val backgroundPaddingPx: Float = 18f,
    val backgroundCornerRadiusPx: Float = 10f,
    val outlineColorArgb: Long = 0xFF000000,
    val outlineWidthPx: Float = 0f,
    val shadowColorArgb: Long = 0x80000000,
    val shadowRadiusPx: Float = 8f,
    val shadowOffsetYPx: Float = 4f,
    val accentColorArgb: Long = 0xFFF4C542,
    val animationStyle: TextAnimationStyle = TextAnimationStyle.FADE,
    val counterStart: Double = 0.0,
    val counterEnd: Double = 100.0,
    val counterPrefix: String = "",
    val counterSuffix: String = "",
    val maxWidthFraction: Float = 0.85f
)

@Serializable
enum class MaskKind(val label: String) {
    NONE("No Mask"),
    RECTANGLE("Rectangle"),
    ELLIPSE("Circle / Oval"),
    ROUNDED_RECT("Rounded Frame"),
    LINEAR_SPLIT("Linear Split"),
    MIRROR_BAND("Mirror Band"),
    POLYGON("Custom Polygon")
}

@Serializable
data class NormalizedPoint(val x: Float, val y: Float)

@Serializable
data class PhotoAdjustments(
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val rotateDeg: Float = 0f,
    val brightness: Float = 0f,      // -1..1
    val contrast: Float = 1f,        // 0..2
    val saturation: Float = 1f,      // 0..2
    val sharpness: Float = 0f,       // 0..1
    val grayscale: Float = 0f,       // 0..1
    val sepia: Float = 0f,           // 0..1
    val filmGrain: Float = 0f,       // 0..1
    val vignette: Float = 0f,        // 0..1
    val blurPx: Float = 0f,          // 0..25
    val vintagePaper: Float = 0f,    // 0..1
    val redGain: Float = 1f,
    val greenGain: Float = 1f,
    val blueGain: Float = 1f,
    val maskKind: MaskKind = MaskKind.NONE,
    val maskPolygon: List<NormalizedPoint> = emptyList(),
    val maskFeatherPx: Float = 0f,
    val maskInvert: Boolean = false,
    val maskScale: Float = 1f,
    val maskCenterX: Float = 0.5f,
    val maskCenterY: Float = 0.5f,
    val chromaKeyEnabled: Boolean = false,
    val chromaKeyColorArgb: Long = 0xFF00D138,
    val chromaKeySimilarity: Float = 0.28f,
    val chromaKeySmoothness: Float = 0.12f,
    val chromaKeySpillSuppression: Float = 0.35f,
    val parallaxEnabled: Boolean = false,
    val foregroundMaskPath: String? = null,
    val foregroundDepthScale: Float = 1.08f,
    val backgroundDepthScale: Float = 0.96f,
    val kenBurnsEnabled: Boolean = false,
    val kenBurnsStartScale: Float = 1.0f,
    val kenBurnsEndScale: Float = 1.18f,
    val kenBurnsStartX: Float = 0.5f,
    val kenBurnsStartY: Float = 0.5f,
    val kenBurnsEndX: Float = 0.52f,
    val kenBurnsEndY: Float = 0.46f
)

@Serializable
enum class MapStyle(val label: String, val landArgb: Long, val waterArgb: Long, val borderArgb: Long, val gridArgb: Long) {
    EDITORIAL_LIGHT("Editorial Light", 0xFFF3EFE6, 0xFFCDE0EB, 0xFFB8B09E, 0x22747B87),
    ARCHIVE_SEPIA("Archive Sepia", 0xFFE8DCC6, 0xFFC6CFD0, 0xFF9C896C, 0x266B5840),
    NIGHT_DOC("Documentary Dark", 0xFF252A34, 0xFF151922, 0xFF4F5A6E, 0x228994A6),
    TOPO_TEAL("Atlas Teal", 0xFFE7F0EE, 0xFFBBD7E0, 0xFF6B9994, 0x2229A89B)
}

@Serializable
data class GeoPoint(
    val latitude: Double,
    val longitude: Double
)

@Serializable
enum class MapVehicleType(val label: String) {
    NONE("No Marker"),
    AIRPLANE("Airplane"),
    SHIP("Ship"),
    TRAIN("Train"),
    MARKER_DOT("Pulse Dot")
}

@Serializable
data class MapPin(
    val id: String = newId("pin"),
    val label: String,
    val subtitle: String = "",
    val location: GeoPoint,
    val colorArgb: Long = 0xFFD93025,
    val appearAtMs: Long = 0L,
    val showLabel: Boolean = true
)

@Serializable
data class MapRoute(
    val id: String = newId("rte"),
    val label: String = "",
    val points: List<GeoPoint>,
    val colorArgb: Long = 0xFFD93025,
    val strokeWidthPx: Float = 6f,
    val isDotted: Boolean = false,
    val showArrowHead: Boolean = true,
    val vehicle: MapVehicleType = MapVehicleType.NONE,
    val startDrawAtMs: Long = 500L,
    val drawDurationMs: Long = 2500L
)

@Serializable
data class MapRegion(
    val id: String = newId("reg"),
    val label: String,
    val points: List<GeoPoint>,
    val fillColorArgb: Long = 0x446957E8,
    val borderColorArgb: Long = 0xFF6957E8,
    val borderWidthPx: Float = 3f,
    val appearAtMs: Long = 400L
)

@Serializable
data class MapCameraKeyframe(
    val id: String = newId("mck"),
    val timeMs: Long,
    val center: GeoPoint,
    val zoom: Double,
    val easing: EasingType = EasingType.EASE_IN_OUT
)

@Serializable
data class MapSceneData(
    val style: MapStyle = MapStyle.EDITORIAL_LIGHT,
    val showOsmTiles: Boolean = true,
    val showGrid: Boolean = true,
    val showAttribution: Boolean = true,
    val attributionText: String = "© OpenStreetMap contributors",
    val labelFontSizeSp: Float = 16f,
    val pins: List<MapPin> = emptyList(),
    val routes: List<MapRoute> = emptyList(),
    val regions: List<MapRegion> = emptyList(),
    val cameraKeyframes: List<MapCameraKeyframe> = listOf(
        MapCameraKeyframe(timeMs = 0L, center = GeoPoint(9.03, 38.74), zoom = 4.0)
    )
)

@Serializable
enum class EvidenceItemKind(val label: String) {
    PHOTO("Photograph"),
    DOCUMENT("Document Scan"),
    TEXT_NOTE("Sticky Note"),
    LOCATION_CARD("Location Card"),
    DATE_LABEL("Date Tag")
}

@Serializable
data class EvidenceItem(
    val id: String = newId("evi"),
    val kind: EvidenceItemKind,
    val title: String,
    val subtitle: String = "",
    val mediaUri: String? = null,
    val x: Float = 0.5f,          // board coords 0..1
    val y: Float = 0.5f,
    val width: Float = 0.22f,
    val height: Float = 0.24f,
    val rotationDeg: Float = 0f,
    val accentColorArgb: Long = 0xFFF4E4BA,
    val hasPin: Boolean = true,
    val pinColorArgb: Long = 0xFFC0392B,
    val groupId: String? = null,
    val appearAtMs: Long = 0L
)

@Serializable
data class EvidenceConnection(
    val id: String = newId("con"),
    val fromItemId: String,
    val toItemId: String,
    val colorArgb: Long = 0xFFC0392B,
    val isArrow: Boolean = false,
    val label: String = "",
    val startDrawAtMs: Long = 600L,
    val drawDurationMs: Long = 900L
)

@Serializable
data class EvidenceBoardData(
    val backgroundColorArgb: Long = 0xFFC9AE84,
    val boardTextureName: String = "Vintage Cork",
    val items: List<EvidenceItem> = emptyList(),
    val connections: List<EvidenceConnection> = emptyList(),
    val cameraKeyframes: List<KeyframeTrack> = emptyList()
)

@Serializable
enum class ChronologyLayout(val label: String) {
    HORIZONTAL("Horizontal Timeline"),
    VERTICAL("Vertical Timeline")
}

@Serializable
data class ChronologyEvent(
    val id: String = newId("ev"),
    val dateLabel: String,
    val title: String,
    val description: String = "",
    val location: String = "",
    val statistic: String = "",
    val mediaUri: String? = null,
    val isHighlighted: Boolean = false,
    val accentColorArgb: Long = 0xFF6957E8
)

@Serializable
data class ChronologyData(
    val layout: ChronologyLayout = ChronologyLayout.HORIZONTAL,
    val backgroundColorArgb: Long = 0xFFF7F8FA,
    val lineColorArgb: Long = 0xFF6957E8,
    val textColorArgb: Long = 0xFF202124,
    val events: List<ChronologyEvent> = emptyList(),
    val animateCamera: Boolean = true
)

@Serializable
data class AudioClipSettings(
    val volume: Float = 1.0f,        // 0..2
    val gainDb: Float = 0f,          // -18..+18 dB
    val stereoBalance: Float = 0f,   // -1 left .. +1 right
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val isLooping: Boolean = false,
    val isMuted: Boolean = false,
    val eqLowDb: Float = 0f,         // -12..+12 dB
    val eqMidDb: Float = 0f,
    val eqHighDb: Float = 0f,
    val duckingEnabled: Boolean = false,
    val duckingLevel: Float = 0.28f, // multiplier while voice-over is active
    val noiseReductionEnabled: Boolean = false,
    val limiterEnabled: Boolean = true
)

@Serializable
data class SubtitleCue(
    val id: String = newId("sub"),
    val index: Int = 1,
    val startMs: Long,
    val endMs: Long,
    val text: String
)

@Serializable
data class SubtitleStyle(
    val fontFamily: String = "sans-serif",
    val fontSizeSp: Float = 24f,
    val textColorArgb: Long = 0xFFFFFFFF,
    val highlightColorArgb: Long = 0xFFF4C542,
    val backgroundColorArgb: Long = 0xB8181B22,
    val outlineColorArgb: Long = 0xFF000000,
    val outlineWidthPx: Float = 2f,
    val bottomMarginFraction: Float = 0.08f,
    val wordHighlightEnabled: Boolean = true,
    val animationStyle: TextAnimationStyle = TextAnimationStyle.FADE
)

@Serializable
data class SubtitleTrackData(
    val languageTag: String = "en",
    val cues: List<SubtitleCue> = emptyList(),
    val style: SubtitleStyle = SubtitleStyle()
)

@Serializable
enum class EffectCategory(val label: String) {
    ALL("All"),
    BASIC("Basic"),
    COLOR("Color"),
    GLITCH("Glitch"),
    RETRO("Retro / VHS"),
    CINEMATIC("Cinematic"),
    PARTICLES("Particles & Leaks")
}

@Serializable
enum class VisualEffectType(val label: String, val category: EffectCategory) {
    FILM_GRAIN("Film Grain", EffectCategory.RETRO),
    VIGNETTE("Vignette", EffectCategory.BASIC),
    GAUSSIAN_BLUR("Blur", EffectCategory.BASIC),
    MOTION_BLUR("Motion Blur", EffectCategory.BASIC),
    COLOR_CORRECTION("Color Grade", EffectCategory.COLOR),
    BRIGHTNESS("Brightness", EffectCategory.COLOR),
    CONTRAST("Contrast", EffectCategory.COLOR),
    SATURATION("Saturation", EffectCategory.COLOR),
    SEPIA("Sepia", EffectCategory.RETRO),
    BLACK_AND_WHITE("B&W", EffectCategory.COLOR),
    SHARPEN("Sharpen", EffectCategory.BASIC),
    GLOW("Glow", EffectCategory.CINEMATIC),
    DROP_SHADOW("Shadow", EffectCategory.BASIC),
    OPACITY("Opacity", EffectCategory.BASIC),
    RGB_BALANCE("RGB Split Gain", EffectCategory.COLOR),
    MASK("Masking", EffectCategory.BASIC),
    CROP("Crop", EffectCategory.BASIC),
    IMAGE_OVERLAY("Image Overlay", EffectCategory.CINEMATIC),
    TEXTURE_OVERLAY("Texture Overlay", EffectCategory.RETRO),
    GLITCH("Glitch", EffectCategory.GLITCH),
    RGB_SPLIT("RGB Split", EffectCategory.GLITCH),
    VHS("VHS Retro", EffectCategory.RETRO),
    FILM_SCRATCH("Film Reel", EffectCategory.RETRO),
    CINEMATIC("Cinema Look", EffectCategory.CINEMATIC),
    PARTICLES("Particles", EffectCategory.PARTICLES),
    LIGHT_LEAKS("Light Leaks", EffectCategory.PARTICLES)
}

@Serializable
data class VisualEffect(
    val id: String = newId("fx"),
    val type: VisualEffectType,
    val intensity: Float = 0.5f, // 0..1
    val red: Float = 1f,
    val green: Float = 1f,
    val blue: Float = 1f,
    val paramA: Float = 0.5f,
    val paramB: Float = 0.5f,
    val enabled: Boolean = true,
    val keyframes: List<Keyframe> = emptyList()
)

@Serializable
enum class TransitionType(val label: String) {
    CROSS_DISSOLVE("Cross Dissolve"),
    FADE_TO_BLACK("Fade Black"),
    FADE_TO_WHITE("Fade White"),
    WIPE_LEFT("Wipe Left"),
    WIPE_RIGHT("Wipe Right"),
    ZOOM("Zoom"),
    SLIDE("Slide"),
    MASK_CIRCLE("Iris Mask"),
    BLUR("Blur Dissolve"),
    GLITCH_CUT("Glitch Cut"),
    LIGHT_FLASH("Light Flash")
}

@Serializable
data class TransitionSpec(
    val type: TransitionType = TransitionType.CROSS_DISSOLVE,
    val durationMs: Long = 500L,
    val easing: EasingType = EasingType.EASE_IN_OUT
)
