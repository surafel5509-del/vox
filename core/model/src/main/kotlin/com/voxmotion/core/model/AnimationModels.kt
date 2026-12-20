package com.voxmotion.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AnimatableProperty(val label: String, val defaultValue: Float) {
    POSITION_X("Position X", 0.5f),
    POSITION_Y("Position Y", 0.5f),
    SCALE_X("Scale X", 1f),
    SCALE_Y("Scale Y", 1f),
    ROTATION("Rotation (°)", 0f),
    OPACITY("Opacity", 1f),
    ANCHOR_X("Anchor X", 0.5f),
    ANCHOR_Y("Anchor Y", 0.5f),
    WIDTH("Width", 1f),
    HEIGHT("Height", 1f),
    BLUR("Blur (px)", 0f),
    COLOR_ARGB("Color", 0xFFFFFFFF.toFloat()),
    STROKE_WIDTH("Stroke Width", 4f),
    FILL_OPACITY("Fill Opacity", 1f),
    CAMERA_X("Camera X", 0.5f),
    CAMERA_Y("Camera Y", 0.5f),
    CAMERA_ZOOM("Camera Zoom", 1f),
    CAMERA_ROTATION("Camera Rotation (°)", 0f),
    AUDIO_VOLUME("Audio Volume", 1f),
    EFFECT_INTENSITY("Effect Intensity", 0.5f)
}

@Serializable
enum class EasingType(val label: String) {
    LINEAR("Linear"),
    EASE_IN("Ease In"),
    EASE_OUT("Ease Out"),
    EASE_IN_OUT("Ease In Out"),
    CUBIC_BEZIER("Cubic Bézier"),
    HOLD("Hold")
}

@Serializable
data class CubicBezierParams(
    val x1: Float = 0.25f,
    val y1: Float = 0.1f,
    val x2: Float = 0.25f,
    val y2: Float = 1.0f
)

data class CubicBezierPreset(
    val label: String,
    val params: CubicBezierParams
) {
    companion object {
        val presets = listOf(
            CubicBezierPreset("Smooth", CubicBezierParams(0.25f, 0.10f, 0.25f, 1.00f)),
            CubicBezierPreset("Snap", CubicBezierParams(0.05f, 0.85f, 0.15f, 1.00f)),
            CubicBezierPreset("Cinematic", CubicBezierParams(0.65f, 0.00f, 0.35f, 1.00f)),
            CubicBezierPreset("Sharp In", CubicBezierParams(0.75f, 0.00f, 0.90f, 0.20f)),
            CubicBezierPreset("Sharp Out", CubicBezierParams(0.10f, 0.80f, 0.25f, 1.00f)),
            CubicBezierPreset("Overshoot", CubicBezierParams(0.34f, 1.45f, 0.64f, 1.00f))
        )
    }
}

@Serializable
data class MotionPathPoint(
    val x: Float,  // normalized 0..1 of canvas width
    val y: Float,  // normalized 0..1 of canvas height
    val t: Float   // normalized 0..1 along clip duration
)

@Serializable
data class Keyframe(
    val id: String = newId("kf"),
    val timeMs: Long, // relative to clip start
    val value: Float,
    val easing: EasingType = EasingType.EASE_IN_OUT,
    val bezier: CubicBezierParams = CubicBezierParams(),
    val colorValueArgb: Long? = null
)

@Serializable
data class KeyframeTrack(
    val property: AnimatableProperty,
    val keyframes: List<Keyframe> = emptyList()
)

@Serializable
enum class AnimationPreset(val label: String, val defaultDurationMs: Long = 650L) {
    FADE_IN("Fade In", 500L),
    FADE_OUT("Fade Out", 500L),
    SLIDE_IN("Slide In", 650L),
    SLIDE_OUT("Slide Out", 650L),
    ZOOM_IN("Zoom In", 700L),
    ZOOM_OUT("Zoom Out", 700L),
    POP_IN("Pop In", 500L),
    TYPEWRITER("Typewriter", 1400L),
    TRACKING_REVEAL("Tracking Reveal", 900L),
    MASK_REVEAL("Mask Reveal", 800L),
    WIPE("Wipe", 700L),
    ROTATE_IN("Rotate In", 700L),
    SCALE_BOUNCE("Scale Bounce", 750L),
    CAMERA_PUSH("Camera Push", 2500L),
    CAMERA_PULL("Camera Pull", 2500L),
    PARALLAX_REVEAL("Parallax Reveal", 1400L)
}

@Serializable
data class AnimationPresetRef(
    val preset: AnimationPreset,
    val durationMs: Long = preset.defaultDurationMs,
    val easing: EasingType = EasingType.EASE_OUT,
    val slideDirection: SlideDirection = SlideDirection.LEFT
)

@Serializable
enum class SlideDirection(val label: String) {
    LEFT("From Left"),
    RIGHT("From Right"),
    UP("From Bottom"),
    DOWN("From Top")
}

data class ResolvedTransform(
    val positionX: Float,
    val positionY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val rotationDeg: Float,
    val opacity: Float,
    val anchorX: Float,
    val anchorY: Float,
    val widthFraction: Float,
    val heightFraction: Float,
    val blurPx: Float,
    val strokeWidth: Float,
    val fillOpacity: Float,
    val cameraX: Float,
    val cameraY: Float,
    val cameraZoom: Float,
    val cameraRotationDeg: Float,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val maskProgress: Float = 1f,        // 0..1 reveal
    val typewriterProgress: Float = 1f,  // 0..1 reveal
    val trackingProgress: Float = 1f,    // 0..1 reveal
    val wipeProgress: Float = 1f,        // 0..1 reveal
    val parallaxOffset: Float = 0f,      // -1..1 offset
    val tintColorArgb: Long? = null,
    val autoOrientAngleDeg: Float? = null
)
