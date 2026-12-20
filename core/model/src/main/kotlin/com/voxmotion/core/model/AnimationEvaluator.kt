package com.voxmotion.core.model

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

object AnimationEvaluator {

    fun ease(t: Float, type: EasingType, bezier: CubicBezierParams = CubicBezierParams()): Float {
        val x = t.coerceIn(0f, 1f)
        return when (type) {
            EasingType.LINEAR -> x
            EasingType.EASE_IN -> x * x * x
            EasingType.EASE_OUT -> 1f - (1f - x).pow(3)
            EasingType.EASE_IN_OUT -> if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f
            EasingType.HOLD -> if (x < 1f) 0f else 1f
            EasingType.CUBIC_BEZIER -> solveCubicBezier(x, bezier)
        }
    }

    /**
     * Evaluates y(x) for cubic-bezier(x1, y1, x2, y2) with endpoints (0,0) and (1,1).
     * Uses binary search on parameter u because x(u) is monotonic for x1,x2 in [0,1].
     */
    fun solveCubicBezier(xTarget: Float, params: CubicBezierParams): Float {
        val x1 = params.x1.coerceIn(0f, 1f)
        val x2 = params.x2.coerceIn(0f, 1f)
        val y1 = params.y1
        val y2 = params.y2
        val target = xTarget.coerceIn(0f, 1f)
        if (target == 0f || target == 1f) return target

        var low = 0f
        var high = 1f
        var u = target
        repeat(18) {
            u = 0.5f * (low + high)
            val x = bezierComponent(u, x1, x2)
            if (abs(x - target) < 1e-4f) return@repeat
            if (x < target) low = u else high = u
        }
        return bezierComponent(u, y1, y2)
    }

    private fun bezierComponent(u: Float, p1: Float, p2: Float): Float {
        val inv = 1f - u
        return 3f * inv * inv * u * p1 + 3f * inv * u * u * p2 + u * u * u
    }

    fun evaluateTrack(track: KeyframeTrack, clipTimeMs: Long): Float? {
        return evaluateKeyframes(track.keyframes, clipTimeMs)
    }

    fun evaluateKeyframes(keyframes: List<Keyframe>, clipTimeMs: Long): Float? {
        val sorted = keyframes.sortedBy { it.timeMs }
        if (sorted.isEmpty()) return null
        if (clipTimeMs <= sorted.first().timeMs) return sorted.first().value
        if (clipTimeMs >= sorted.last().timeMs) return sorted.last().value

        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (clipTimeMs in a.timeMs..b.timeMs) {
                if (a.easing == EasingType.HOLD) return a.value
                val span = (b.timeMs - a.timeMs).coerceAtLeast(1L).toFloat()
                val rawT = (clipTimeMs - a.timeMs).toFloat() / span
                val eased = ease(rawT, a.easing, a.bezier)
                return a.value + (b.value - a.value) * eased
            }
        }
        return sorted.last().value
    }

    fun evaluateEffectIntensity(effect: VisualEffect, clipTimeMs: Long): Float {
        if (!effect.enabled) return 0f
        if (effect.keyframes.isEmpty()) return effect.intensity.coerceIn(0f, 1f)
        return (evaluateKeyframes(effect.keyframes, clipTimeMs) ?: effect.intensity).coerceIn(0f, 1f)
    }

    fun evaluateAudioVolume(clip: TimelineClip, clipTimeMs: Long): Float {
        val track = clip.keyframes.firstOrNull { it.property == AnimatableProperty.AUDIO_VOLUME }
        return if (track != null && track.keyframes.isNotEmpty()) {
            (evaluateTrack(track, clipTimeMs) ?: clip.audioSettings.volume).coerceIn(0f, 2f)
        } else {
            clip.audioSettings.volume.coerceIn(0f, 2f)
        }
    }

    /**
     * Evaluates a smooth motion path using piecewise Catmull-Rom interpolation across
     * normalized waypoints (x, y, t in [0..1]). Also returns tangent angle in degrees.
     */
    fun evaluateMotionPath(
        points: List<MotionPathPoint>,
        progress: Float
    ): Triple<Float, Float, Float>? {
        if (points.size < 2) return null
        val sorted = points.sortedBy { it.t }
        val u = progress.coerceIn(0f, 1f)
        if (u <= sorted.first().t) {
            val a = sorted[0]
            val b = sorted[1]
            val ang = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
            return Triple(a.x, a.y, ang)
        }
        if (u >= sorted.last().t) {
            val a = sorted[sorted.lastIndex - 1]
            val b = sorted.last()
            val ang = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
            return Triple(b.x, b.y, ang)
        }
        for (i in 0 until sorted.lastIndex) {
            val p1 = sorted[i]
            val p2 = sorted[i + 1]
            if (u in p1.t..p2.t) {
                val p0 = sorted.getOrElse(i - 1) { p1 }
                val p3 = sorted.getOrElse(i + 2) { p2 }
                val span = (p2.t - p1.t).coerceAtLeast(0.0001f)
                val s = ((u - p1.t) / span).coerceIn(0f, 1f)
                val x = catmullRom(p0.x, p1.x, p2.x, p3.x, s)
                val y = catmullRom(p0.y, p1.y, p2.y, p3.y, s)
                val sNext = (s + 0.02f).coerceAtMost(1f)
                val nx = catmullRom(p0.x, p1.x, p2.x, p3.x, sNext)
                val ny = catmullRom(p0.y, p1.y, p2.y, p3.y, sNext)
                val dx = nx - x
                val dy = ny - y
                val ang = if (abs(dx) < 1e-5f && abs(dy) < 1e-5f) {
                    Math.toDegrees(atan2((p2.y - p1.y).toDouble(), (p2.x - p1.x).toDouble())).toFloat()
                } else {
                    Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                }
                return Triple(x, y, ang)
            }
        }
        val last = sorted.last()
        return Triple(last.x, last.y, 0f)
    }

    private fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val t2 = t * t
        val t3 = t2 * t
        return 0.5f * (
            (2f * p1) +
                (-p0 + p2) * t +
                (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                (-p0 + 3f * p1 - 3f * p2 + p3) * t3
            )
    }

    fun interpolateColorArgb(from: Long, to: Long, t: Float): Long {
        val k = t.coerceIn(0f, 1f)
        val a1 = ((from shr 24) and 0xFF).toInt()
        val r1 = ((from shr 16) and 0xFF).toInt()
        val g1 = ((from shr 8) and 0xFF).toInt()
        val b1 = (from and 0xFF).toInt()

        val a2 = ((to shr 24) and 0xFF).toInt()
        val r2 = ((to shr 16) and 0xFF).toInt()
        val g2 = ((to shr 8) and 0xFF).toInt()
        val b2 = (to and 0xFF).toInt()

        val a = (a1 + (a2 - a1) * k).toInt().coerceIn(0, 255)
        val r = (r1 + (r2 - r1) * k).toInt().coerceIn(0, 255)
        val g = (g1 + (g2 - g1) * k).toInt().coerceIn(0, 255)
        val b = (b1 + (b2 - b1) * k).toInt().coerceIn(0, 255)
        return ((a.toLong() shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong())
    }

    fun evaluateColorTrack(track: KeyframeTrack, clipTimeMs: Long): Long? {
        val sorted = track.keyframes.filter { it.colorValueArgb != null }.sortedBy { it.timeMs }
        if (sorted.isEmpty()) return null
        if (clipTimeMs <= sorted.first().timeMs) return sorted.first().colorValueArgb
        if (clipTimeMs >= sorted.last().timeMs) return sorted.last().colorValueArgb
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (clipTimeMs in a.timeMs..b.timeMs) {
                val c1 = a.colorValueArgb ?: continue
                val c2 = b.colorValueArgb ?: continue
                if (a.easing == EasingType.HOLD) return c1
                val span = (b.timeMs - a.timeMs).coerceAtLeast(1L).toFloat()
                val eased = ease((clipTimeMs - a.timeMs) / span, a.easing, a.bezier)
                return interpolateColorArgb(c1, c2, eased)
            }
        }
        return sorted.last().colorValueArgb
    }

    fun resolveClipTransform(clip: TimelineClip, clipTimeMs: Long): ResolvedTransform {
        val base = clip.transform
        val map = clip.keyframes.associateBy { it.property }
        var posX = map[AnimatableProperty.POSITION_X]?.let { evaluateTrack(it, clipTimeMs) } ?: base.positionX
        var posY = map[AnimatableProperty.POSITION_Y]?.let { evaluateTrack(it, clipTimeMs) } ?: base.positionY
        var scaleX = map[AnimatableProperty.SCALE_X]?.let { evaluateTrack(it, clipTimeMs) } ?: base.scaleX
        var scaleY = map[AnimatableProperty.SCALE_Y]?.let { evaluateTrack(it, clipTimeMs) } ?: base.scaleY
        var rot = map[AnimatableProperty.ROTATION]?.let { evaluateTrack(it, clipTimeMs) } ?: base.rotationDeg
        var opacity = map[AnimatableProperty.OPACITY]?.let { evaluateTrack(it, clipTimeMs) } ?: base.opacity
        val anchorX = map[AnimatableProperty.ANCHOR_X]?.let { evaluateTrack(it, clipTimeMs) } ?: base.anchorX
        val anchorY = map[AnimatableProperty.ANCHOR_Y]?.let { evaluateTrack(it, clipTimeMs) } ?: base.anchorY
        val widthF = map[AnimatableProperty.WIDTH]?.let { evaluateTrack(it, clipTimeMs) } ?: base.widthFraction
        val heightF = map[AnimatableProperty.HEIGHT]?.let { evaluateTrack(it, clipTimeMs) } ?: base.heightFraction
        val blurPx = map[AnimatableProperty.BLUR]?.let { evaluateTrack(it, clipTimeMs) } ?: 0f
        val strokeW = map[AnimatableProperty.STROKE_WIDTH]?.let { evaluateTrack(it, clipTimeMs) } ?: 4f
        val fillOp = map[AnimatableProperty.FILL_OPACITY]?.let { evaluateTrack(it, clipTimeMs) } ?: 1f
        val camX = map[AnimatableProperty.CAMERA_X]?.let { evaluateTrack(it, clipTimeMs) } ?: 0.5f
        val camY = map[AnimatableProperty.CAMERA_Y]?.let { evaluateTrack(it, clipTimeMs) } ?: 0.5f
        var camZoom = map[AnimatableProperty.CAMERA_ZOOM]?.let { evaluateTrack(it, clipTimeMs) } ?: 1f
        val camRot = map[AnimatableProperty.CAMERA_ROTATION]?.let { evaluateTrack(it, clipTimeMs) } ?: 0f
        val tintColor = map[AnimatableProperty.COLOR_ARGB]?.let { evaluateColorTrack(it, clipTimeMs) }

        var autoOrientAngle: Float? = null
        if (clip.motionPath.size >= 2) {
            val progress = (clipTimeMs.toFloat() / clip.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            evaluateMotionPath(clip.motionPath, progress)?.let { (mx, my, ang) ->
                posX = mx
                posY = my
                if (clip.autoOrientToPath) {
                    rot += ang
                    autoOrientAngle = ang
                }
            }
        }

        var maskProgress = 1f
        var typewriterProgress = 1f
        var trackingProgress = 1f
        var wipeProgress = 1f
        var parallaxOffset = 0f

        clip.presetIn?.let { ref ->
            val dur = ref.durationMs.coerceIn(1L, clip.durationMs.coerceAtLeast(1L))
            if (clipTimeMs < dur) {
                val u = ease(clipTimeMs.toFloat() / dur.toFloat(), ref.easing)
                when (ref.preset) {
                    AnimationPreset.FADE_IN -> opacity *= u
                    AnimationPreset.SLIDE_IN -> {
                        val delta = (1f - u) * 0.35f
                        when (ref.slideDirection) {
                            SlideDirection.LEFT -> posX -= delta
                            SlideDirection.RIGHT -> posX += delta
                            SlideDirection.UP -> posY += delta
                            SlideDirection.DOWN -> posY -= delta
                        }
                        opacity *= u.coerceAtMost(1f)
                    }
                    AnimationPreset.ZOOM_IN -> {
                        val s = 0.65f + 0.35f * u
                        scaleX *= s; scaleY *= s; opacity *= u
                    }
                    AnimationPreset.ZOOM_OUT -> {
                        val s = 1.35f - 0.35f * u
                        scaleX *= s; scaleY *= s; opacity *= u
                    }
                    AnimationPreset.POP_IN -> {
                        val overshoot = if (u < 0.7f) (u / 0.7f) * 1.12f else 1.12f - ((u - 0.7f) / 0.3f) * 0.12f
                        scaleX *= overshoot; scaleY *= overshoot; opacity *= (u * 1.4f).coerceAtMost(1f)
                    }
                    AnimationPreset.TYPEWRITER -> typewriterProgress = (clipTimeMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    AnimationPreset.TRACKING_REVEAL -> {
                        trackingProgress = u
                        opacity *= u
                    }
                    AnimationPreset.MASK_REVEAL -> maskProgress = u
                    AnimationPreset.WIPE -> wipeProgress = u
                    AnimationPreset.ROTATE_IN -> {
                        rot += (1f - u) * -28f
                        scaleX *= 0.8f + 0.2f * u
                        scaleY *= 0.8f + 0.2f * u
                        opacity *= u
                    }
                    AnimationPreset.SCALE_BOUNCE -> {
                        val bounce = 1f - (1f - u) * cos(u * Math.PI * 2.5).toFloat() * 0.35f
                        val s = (u * 0.7f + 0.3f) * bounce
                        scaleX *= s.coerceAtLeast(0.05f); scaleY *= s.coerceAtLeast(0.05f)
                        opacity *= (u * 1.6f).coerceAtMost(1f)
                    }
                    AnimationPreset.CAMERA_PUSH -> camZoom *= (1f + 0.16f * u)
                    AnimationPreset.CAMERA_PULL -> camZoom *= (1.16f - 0.16f * u)
                    AnimationPreset.PARALLAX_REVEAL -> {
                        parallaxOffset = 1f - u
                        opacity *= (u * 1.25f).coerceAtMost(1f)
                    }
                    AnimationPreset.FADE_OUT, AnimationPreset.SLIDE_OUT -> Unit
                }
            } else if (ref.preset == AnimationPreset.CAMERA_PUSH) {
                camZoom *= 1.16f
            }
        }

        clip.presetOut?.let { ref ->
            val dur = ref.durationMs.coerceIn(1L, clip.durationMs.coerceAtLeast(1L))
            val outStart = (clip.durationMs - dur).coerceAtLeast(0L)
            if (clipTimeMs > outStart) {
                val u = ease(((clipTimeMs - outStart).toFloat() / dur.toFloat()), ref.easing)
                when (ref.preset) {
                    AnimationPreset.FADE_OUT, AnimationPreset.FADE_IN -> opacity *= (1f - u)
                    AnimationPreset.SLIDE_OUT, AnimationPreset.SLIDE_IN -> {
                        val delta = u * 0.35f
                        when (ref.slideDirection) {
                            SlideDirection.LEFT -> posX -= delta
                            SlideDirection.RIGHT -> posX += delta
                            SlideDirection.UP -> posY += delta
                            SlideDirection.DOWN -> posY -= delta
                        }
                        opacity *= (1f - u)
                    }
                    AnimationPreset.ZOOM_OUT -> {
                        val s = 1f - 0.35f * u
                        scaleX *= s; scaleY *= s; opacity *= (1f - u)
                    }
                    AnimationPreset.ZOOM_IN -> {
                        val s = 1f + 0.35f * u
                        scaleX *= s; scaleY *= s; opacity *= (1f - u)
                    }
                    AnimationPreset.POP_IN, AnimationPreset.SCALE_BOUNCE -> {
                        val s = (1f - u * 0.65f).coerceAtLeast(0.05f)
                        scaleX *= s; scaleY *= s; opacity *= (1f - u)
                    }
                    AnimationPreset.ROTATE_IN -> {
                        rot += u * 28f
                        scaleX *= (1f - u * 0.25f).coerceAtLeast(0.05f)
                        scaleY *= (1f - u * 0.25f).coerceAtLeast(0.05f)
                        opacity *= (1f - u)
                    }
                    AnimationPreset.TYPEWRITER -> typewriterProgress *= (1f - u)
                    AnimationPreset.TRACKING_REVEAL -> {
                        trackingProgress *= (1f - u)
                        opacity *= (1f - u)
                    }
                    AnimationPreset.WIPE -> wipeProgress *= (1f - u)
                    AnimationPreset.MASK_REVEAL -> maskProgress *= (1f - u)
                    AnimationPreset.CAMERA_PUSH -> camZoom *= (1f + 0.14f * u)
                    AnimationPreset.CAMERA_PULL -> camZoom *= (1f - 0.14f * u).coerceAtLeast(0.2f)
                    AnimationPreset.PARALLAX_REVEAL -> {
                        parallaxOffset = -u
                        opacity *= (1f - u)
                    }
                }
            }
        }

        return ResolvedTransform(
            positionX = posX,
            positionY = posY,
            scaleX = scaleX.coerceAtLeast(0.01f),
            scaleY = scaleY.coerceAtLeast(0.01f),
            rotationDeg = rot,
            opacity = opacity.coerceIn(0f, 1f),
            anchorX = anchorX.coerceIn(0f, 1f),
            anchorY = anchorY.coerceIn(0f, 1f),
            widthFraction = widthF.coerceAtLeast(0.01f),
            heightFraction = heightF.coerceAtLeast(0.01f),
            blurPx = blurPx.coerceAtLeast(0f),
            strokeWidth = strokeW.coerceAtLeast(0f),
            fillOpacity = fillOp.coerceIn(0f, 1f),
            cameraX = camX,
            cameraY = camY,
            cameraZoom = camZoom.coerceIn(0.2f, 8f),
            cameraRotationDeg = camRot,
            flipHorizontal = base.flipHorizontal,
            flipVertical = base.flipVertical,
            maskProgress = maskProgress.coerceIn(0f, 1f),
            typewriterProgress = typewriterProgress.coerceIn(0f, 1f),
            trackingProgress = trackingProgress.coerceIn(0f, 1f),
            wipeProgress = wipeProgress.coerceIn(0f, 1f),
            parallaxOffset = parallaxOffset,
            tintColorArgb = tintColor,
            autoOrientAngleDeg = autoOrientAngle
        )
    }

    fun evaluateMapCamera(data: MapSceneData, clipTimeMs: Long): Pair<GeoPoint, Double> {
        val sorted = data.cameraKeyframes.sortedBy { it.timeMs }
        if (sorted.isEmpty()) return GeoPoint(9.03, 38.74) to 4.0
        if (clipTimeMs <= sorted.first().timeMs) return sorted.first().center to sorted.first().zoom
        if (clipTimeMs >= sorted.last().timeMs) return sorted.last().center to sorted.last().zoom
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (clipTimeMs in a.timeMs..b.timeMs) {
                val span = (b.timeMs - a.timeMs).coerceAtLeast(1L).toFloat()
                val u = ease((clipTimeMs - a.timeMs) / span, a.easing)
                val lat = a.center.latitude + (b.center.latitude - a.center.latitude) * u
                val lon = a.center.longitude + (b.center.longitude - a.center.longitude) * u
                val zoom = a.zoom + (b.zoom - a.zoom) * u
                return GeoPoint(lat, lon) to zoom
            }
        }
        return sorted.last().center to sorted.last().zoom
    }

    fun pulseFactor(timeMs: Long, periodMs: Long = 1400L): Float {
        val phase = (timeMs % periodMs).toFloat() / periodMs.toFloat()
        return 0.5f + 0.5f * sin(phase * 2.0 * Math.PI).toFloat()
    }
}
