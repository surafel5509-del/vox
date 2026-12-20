package com.voxmotion.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationEvaluatorTest {

    @Test
    fun easingCurves_matchEndpointsAndMonotonicity() {
        for (easing in EasingType.entries) {
            assertEquals(0f, AnimationEvaluator.ease(0f, easing), 0.005f)
            assertEquals(1f, AnimationEvaluator.ease(1f, easing), 0.005f)
        }
        val midIn = AnimationEvaluator.ease(0.5f, EasingType.EASE_IN)
        val midOut = AnimationEvaluator.ease(0.5f, EasingType.EASE_OUT)
        assertTrue(midIn < 0.5f)
        assertTrue(midOut > 0.5f)
        assertEquals(0f, AnimationEvaluator.ease(0.75f, EasingType.HOLD), 0.0001f)
    }

    @Test
    fun cubicBezierSolver_producesAccurateIntermediateValue() {
        val linear = CubicBezierParams(0.0f, 0.0f, 1.0f, 1.0f)
        assertEquals(0.4f, AnimationEvaluator.solveCubicBezier(0.4f, linear), 0.01f)

        val easeOut = CubicBezierParams(0.0f, 0.0f, 0.58f, 1.0f)
        assertTrue(AnimationEvaluator.solveCubicBezier(0.5f, easeOut) > 0.6f)
    }

    @Test
    fun evaluateTrack_interpolatesAndClampsOutOfRange() {
        val track = KeyframeTrack(
            property = AnimatableProperty.SCALE_X,
            keyframes = listOf(
                Keyframe(timeMs = 1000L, value = 1.0f, easing = EasingType.LINEAR),
                Keyframe(timeMs = 3000L, value = 2.0f, easing = EasingType.LINEAR)
            )
        )
        assertEquals(1.0f, AnimationEvaluator.evaluateTrack(track, 0L)!!, 0.001f)
        assertEquals(1.5f, AnimationEvaluator.evaluateTrack(track, 2000L)!!, 0.001f)
        assertEquals(2.0f, AnimationEvaluator.evaluateTrack(track, 5000L)!!, 0.001f)
    }

    @Test
    fun resolveClipTransform_appliesFadeInAndFadeOutPresets() {
        val clip = TimelineClip(
            trackId = "trk_text",
            label = "Fade",
            startMs = 0L,
            durationMs = 2000L,
            payload = ClipPayload.Text(TextClipData(text = "Fade")),
            presetIn = AnimationPresetRef(AnimationPreset.FADE_IN, 500L, EasingType.LINEAR),
            presetOut = AnimationPresetRef(AnimationPreset.FADE_OUT, 500L, EasingType.LINEAR)
        )
        assertEquals(0f, AnimationEvaluator.resolveClipTransform(clip, 0L).opacity, 0.01f)
        assertEquals(0.5f, AnimationEvaluator.resolveClipTransform(clip, 250L).opacity, 0.02f)
        assertEquals(1f, AnimationEvaluator.resolveClipTransform(clip, 1000L).opacity, 0.01f)
        assertEquals(0.5f, AnimationEvaluator.resolveClipTransform(clip, 1750L).opacity, 0.02f)
        assertEquals(0f, AnimationEvaluator.resolveClipTransform(clip, 2000L).opacity, 0.01f)
    }

    @Test
    fun mapCameraInterpolation_movesSmoothlyBetweenCities() {
        val data = MapSceneData(
            cameraKeyframes = listOf(
                MapCameraKeyframe(timeMs = 0L, center = GeoPoint(9.0, 38.0), zoom = 4.0, easing = EasingType.LINEAR),
                MapCameraKeyframe(timeMs = 1000L, center = GeoPoint(11.0, 42.0), zoom = 8.0, easing = EasingType.LINEAR)
            )
        )
        val (pt, zoom) = AnimationEvaluator.evaluateMapCamera(data, 500L)
        assertEquals(10.0, pt.latitude, 0.01)
        assertEquals(40.0, pt.longitude, 0.01)
        assertEquals(6.0, zoom, 0.01)
    }

    @Test
    fun motionPath_audioVolume_effectIntensity_andPresets() {
        val points = listOf(
            MotionPathPoint(0.0f, 0.5f, 0f),
            MotionPathPoint(0.5f, 0.2f, 0.5f),
            MotionPathPoint(1.0f, 0.5f, 1f)
        )
        val mid = AnimationEvaluator.evaluateMotionPath(points, 0.5f)!!
        assertEquals(0.5f, mid.first, 0.02f)
        assertEquals(0.2f, mid.second, 0.02f)

        val clip = TimelineClip(
            trackId = "trk_text",
            label = "Anim",
            startMs = 0L,
            durationMs = 2000L,
            transform = ClipTransform(flipHorizontal = true, flipVertical = false),
            payload = ClipPayload.Text(TextClipData(text = "Go")),
            motionPath = points,
            autoOrientToPath = true,
            keyframes = listOf(
                KeyframeTrack(
                    AnimatableProperty.AUDIO_VOLUME,
                    listOf(Keyframe(timeMs = 0L, value = 0.0f, easing = EasingType.LINEAR), Keyframe(timeMs = 1000L, value = 1.0f, easing = EasingType.LINEAR))
                )
            ),
            effects = listOf(
                VisualEffect(
                    type = VisualEffectType.GLITCH,
                    intensity = 0.5f,
                    keyframes = listOf(Keyframe(timeMs = 0L, value = 0.0f, easing = EasingType.LINEAR), Keyframe(timeMs = 1000L, value = 0.8f, easing = EasingType.LINEAR))
                )
            )
        )
        assertEquals(0.5f, AnimationEvaluator.evaluateAudioVolume(clip, 500L), 0.02f)
        assertEquals(0.4f, AnimationEvaluator.evaluateEffectIntensity(clip.effects.first(), 500L), 0.02f)
        val res = AnimationEvaluator.resolveClipTransform(clip, 1000L)
        assertTrue(res.flipHorizontal)
        assertEquals(0.5f, res.positionX, 0.03f)
        assertEquals(6, CubicBezierPreset.presets.size)
    }
}
