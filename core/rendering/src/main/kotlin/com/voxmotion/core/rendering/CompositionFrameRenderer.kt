package com.voxmotion.core.rendering

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import com.voxmotion.core.model.AnimationEvaluator
import com.voxmotion.core.model.ChronologyData
import com.voxmotion.core.model.ChronologyLayout
import com.voxmotion.core.model.ClipPayload
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.EasingType
import com.voxmotion.core.model.EvidenceBoardData
import com.voxmotion.core.model.EvidenceItemKind
import com.voxmotion.core.model.GeoPoint
import com.voxmotion.core.model.MapSceneData
import com.voxmotion.core.model.MapVehicleType
import com.voxmotion.core.model.MaskKind
import com.voxmotion.core.model.PhotoAdjustments
import com.voxmotion.core.model.ResolvedTransform
import com.voxmotion.core.model.ShapeClipData
import com.voxmotion.core.model.ShapeKind
import com.voxmotion.core.model.StickerClipData
import com.voxmotion.core.model.StickerKind
import com.voxmotion.core.model.SubtitleTrackData
import com.voxmotion.core.model.TextAlignMode
import com.voxmotion.core.model.TextAnimationStyle
import com.voxmotion.core.model.TextClipData
import com.voxmotion.core.model.TimelineClip
import com.voxmotion.core.model.TimelineEngine
import com.voxmotion.core.model.TransitionType
import com.voxmotion.core.model.VisualEffect
import com.voxmotion.core.model.VisualEffectType
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random

/**
 * Unified non-destructive multilayer composition renderer used identically by BOTH
 * the live Compose preview surface AND the MediaCodec MP4 export pipeline.
 * Supports video reverse/freeze/speed, chroma key, masking w/ invert & feather,
 * anchor points, flip H/V, motion blur, glow, shadow, sharpen, glitch, RGB split,
 * VHS, film reel, cinematic grade, particles, light leaks, gradient text, custom fonts,
 * animated stickers, track-level effect overlays, maps, evidence boards & chronologies.
 */
class CompositionFrameRenderer(
    private val context: Context
) {
    private val imageCache = object : LruCache<String, Bitmap>(20 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val videoFrameCache = object : LruCache<String, Bitmap>(20 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val processedBitmapCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val fontCache = mutableMapOf<String, Typeface>()
    private val retrieverPool = mutableMapOf<String, MediaMetadataRetriever>()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val tempPath = Path()
    private val tempRect = RectF()
    private val screenXfer = PorterDuffXfermode(PorterDuff.Mode.SCREEN)

    fun renderFrame(
        canvas: Canvas,
        project: DocumentaryProject,
        timeMs: Long,
        width: Int,
        height: Int,
        showSafeGuides: Boolean = false,
        burnSubtitles: Boolean = true,
        isExportMode: Boolean = false
    ) {
        canvas.drawColor(project.settings.backgroundColorArgb.toInt())

        val activeClips = TimelineEngine.activeVisualClipsAt(project, timeMs)
        for (clip in activeClips) {
            if (!burnSubtitles && clip.payload is ClipPayload.Subtitle) continue
            val clipTimeMs = (timeMs - clip.startMs).coerceIn(0L, clip.durationMs)
            val resolved = AnimationEvaluator.resolveClipTransform(clip, clipTimeMs)
            if (resolved.opacity <= 0.005f) continue

            // Evaluate track-level effect overlay clips directly over composed pixels
            if (clip.payload is ClipPayload.EffectOverlay) {
                val ov = (clip.payload as ClipPayload.EffectOverlay).effect
                val effIntensity = AnimationEvaluator.evaluateEffectIntensity(ov, clipTimeMs)
                if (effIntensity > 0.005f) {
                    applyGlobalEffectOverlay(canvas, width, height, ov.copy(intensity = effIntensity), timeMs)
                }
                continue
            }

            val transitionState = evaluateTransition(clip, clipTimeMs)
            val layerSave = if (transitionState.alphaMultiplier < 0.995f) {
                canvas.saveLayerAlpha(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    (transitionState.alphaMultiplier * 255).toInt().coerceIn(0, 255)
                )
            } else {
                canvas.save()
            }

            if (resolved.wipeProgress < 0.999f) {
                canvas.clipRect(0f, 0f, width * resolved.wipeProgress, height.toFloat())
            }
            if (resolved.maskProgress < 0.999f) {
                val cx = width * 0.5f
                val cy = height * 0.5f
                val maxR = min(width, height) * 0.72f * resolved.maskProgress
                tempPath.reset()
                tempPath.addCircle(cx, cy, maxR, Path.Direction.CW)
                canvas.clipPath(tempPath)
            }
            applyTransitionTransform(canvas, transitionState, width, height)

            // Motion blur multi-tap ghosting when effect active
            val mbFx = clip.effects.firstOrNull { it.enabled && it.type == VisualEffectType.MOTION_BLUR }
            val mbStrength = mbFx?.let { AnimationEvaluator.evaluateEffectIntensity(it, clipTimeMs) } ?: 0f
            val effectiveClipEffects = if (transitionState.extraBlurPx > 0.5f) {
                clip.effects + VisualEffect(type = VisualEffectType.GAUSSIAN_BLUR, intensity = (transitionState.extraBlurPx / 18f).coerceIn(0f, 1f))
            } else clip.effects

            if (mbStrength > 0.04f && (clip.payload is ClipPayload.Video || clip.payload is ClipPayload.Image || clip.payload is ClipPayload.Text || clip.payload is ClipPayload.Sticker)) {
                val taps = 3
                val prevResolved = AnimationEvaluator.resolveClipTransform(clip, (clipTimeMs - 34L).coerceAtLeast(0L))
                val dx = (resolved.positionX - prevResolved.positionX) * width
                val dy = (resolved.positionY - prevResolved.positionY) * height
                val fallbackDx = if (abs(dx) < 0.5f && abs(dy) < 0.5f) mbStrength * 14f else dx * mbStrength * 1.4f
                val fallbackDy = if (abs(dx) < 0.5f && abs(dy) < 0.5f) 0f else dy * mbStrength * 1.4f
                for (i in taps downTo 1) {
                    val frac = i.toFloat() / taps.toFloat()
                    canvas.save()
                    canvas.translate(-fallbackDx * frac, -fallbackDy * frac)
                    drawPayloadLayer(
                        canvas, clip, effectiveClipEffects,
                        resolved.copy(opacity = resolved.opacity * (0.28f * (1f - frac * 0.5f))),
                        clipTimeMs, width, height, isExportMode
                    )
                    canvas.restore()
                }
            }

            drawPayloadLayer(canvas, clip, effectiveClipEffects, resolved, clipTimeMs, width, height, isExportMode)

            // Transition overlays (fade black/white, light flash, glitch cut)
            if (transitionState.glitchIntensity > 0.02f) {
                drawGlitchOverlay(canvas, width, height, transitionState.glitchIntensity, timeMs)
            }
            transitionState.fadeOverlayColor?.let { color ->
                if (transitionState.fadeOverlayAlpha > 0.005f) {
                    fillPaint.reset()
                    fillPaint.color = color
                    fillPaint.alpha = (transitionState.fadeOverlayAlpha * 255).toInt().coerceIn(0, 255)
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
                }
            }
            canvas.restoreToCount(layerSave)
        }

        if (showSafeGuides && !isExportMode) {
            drawSafeAreaGuides(canvas, width, height)
        }
    }

    private fun drawPayloadLayer(
        canvas: Canvas,
        clip: TimelineClip,
        effects: List<VisualEffect>,
        resolved: ResolvedTransform,
        clipTimeMs: Long,
        width: Int,
        height: Int,
        isExportMode: Boolean
    ) {
        when (val payload = clip.payload) {
            is ClipPayload.Video -> drawVideoLayer(canvas, clip, payload, effects, resolved, clipTimeMs, width, height, isExportMode)
            is ClipPayload.Image -> drawImageLayer(canvas, clip, payload, effects, resolved, clipTimeMs, width, height)
            is ClipPayload.Shape -> drawShapeLayer(canvas, payload.data, resolved, clipTimeMs, clip.durationMs, width, height)
            is ClipPayload.Sticker -> drawStickerLayer(canvas, payload.data, resolved, clipTimeMs, width, height)
            is ClipPayload.Text -> drawTextLayer(canvas, payload.data, resolved, clipTimeMs, clip.durationMs, width, height)
            is ClipPayload.MapScene -> drawMapScene(canvas, payload.data, clipTimeMs, width, height)
            is ClipPayload.EvidenceBoard -> drawEvidenceBoard(canvas, payload.data, resolved, clipTimeMs, width, height)
            is ClipPayload.ChronologyTimeline -> drawChronology(canvas, payload.data, clipTimeMs, clip.durationMs, width, height)
            is ClipPayload.Subtitle -> drawSubtitles(canvas, payload.data, clip.startMs + clipTimeMs, width, height)
            is ClipPayload.EffectOverlay, is ClipPayload.Audio -> Unit
        }
    }

    private fun drawVideoLayer(
        canvas: Canvas,
        clip: TimelineClip,
        payload: ClipPayload.Video,
        effects: List<VisualEffect>,
        transform: ResolvedTransform,
        clipTimeMs: Long,
        width: Int,
        height: Int,
        isExportMode: Boolean
    ) {
        val sampleTimeMs = when {
            payload.isFreezeFrame -> payload.freezeAtSourceMs.coerceAtLeast(0L)
            payload.isReversed -> {
                val endSource = (clip.sourceStartMs + (clip.sourceDurationMs * payload.playbackSpeed).toLong()).coerceAtLeast(clip.sourceStartMs)
                (endSource - (clipTimeMs * payload.playbackSpeed).toLong()).coerceIn(0L, endSource)
            }
            else -> (clip.sourceStartMs + (clipTimeMs * payload.playbackSpeed).toLong()).coerceAtLeast(0L)
        }
        val bucketMs = if (isExportMode || payload.isFreezeFrame) sampleTimeMs else (sampleTimeMs / 66L) * 66L
        val cacheKey = "${payload.mediaUri}@$bucketMs"
        val bmp = videoFrameCache.get(cacheKey) ?: fetchVideoFrame(payload.mediaUri, bucketMs)?.also {
            videoFrameCache.put(cacheKey, it)
        }
        if (bmp == null) {
            drawMissingMediaPlaceholder(canvas, width, height, "Video frame unavailable\n${clip.label}")
            return
        }
        drawBitmapWithAdjustments(
            canvas, bmp, payload.mediaUri, bucketMs, payload.adjustments, effects, transform, clipTimeMs, clip.durationMs, width, height, false
        )
    }

    private fun drawImageLayer(
        canvas: Canvas,
        clip: TimelineClip,
        payload: ClipPayload.Image,
        effects: List<VisualEffect>,
        transform: ResolvedTransform,
        clipTimeMs: Long,
        width: Int,
        height: Int
    ) {
        val bmp = loadImageBitmap(payload.mediaUri, width, height)
        if (bmp == null) {
            drawMissingMediaPlaceholder(canvas, width, height, "Missing photo\n${clip.label}")
            return
        }
        val adj = payload.adjustments
        val fgPath = adj.foregroundMaskPath
        if (adj.parallaxEnabled && fgPath != null && File(fgPath).exists()) {
            val progress = (clipTimeMs.toFloat() / clip.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            val bgScale = 1f + (adj.backgroundDepthScale - 1f) * progress
            val fgScale = 1f + (adj.foregroundDepthScale - 1f) * progress
            drawBitmapWithAdjustments(
                canvas, bmp, payload.mediaUri, 0L, adj.copy(kenBurnsEnabled = false), effects,
                transform.copy(scaleX = transform.scaleX * bgScale, scaleY = transform.scaleY * bgScale),
                clipTimeMs, clip.durationMs, width, height, false
            )
            loadImageBitmap(fgPath, width, height)?.let { fg ->
                drawBitmapWithAdjustments(
                    canvas, fg, fgPath, 0L, adj.copy(kenBurnsEnabled = false, blurPx = 0f), effects,
                    transform.copy(
                        scaleX = transform.scaleX * fgScale,
                        scaleY = transform.scaleY * fgScale,
                        positionX = transform.positionX + (progress - 0.5f) * 0.03f
                    ),
                    clipTimeMs, clip.durationMs, width, height, false
                )
            }
        } else {
            drawBitmapWithAdjustments(
                canvas, bmp, payload.mediaUri, 0L, adj, effects, transform, clipTimeMs, clip.durationMs, width, height, true
            )
        }
    }

    private fun drawBitmapWithAdjustments(
        canvas: Canvas,
        rawBmp: Bitmap,
        sourceKey: String,
        frameBucketMs: Long,
        adj: PhotoAdjustments,
        effects: List<VisualEffect>,
        transform: ResolvedTransform,
        clipTimeMs: Long,
        durationMs: Long,
        canvasW: Int,
        canvasH: Int,
        allowKenBurns: Boolean
    ) {
        val progress = (clipTimeMs.toFloat() / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        val kbScale = if (allowKenBurns && adj.kenBurnsEnabled) {
            adj.kenBurnsStartScale + (adj.kenBurnsEndScale - adj.kenBurnsStartScale) * progress
        } else 1f
        val kbX = if (allowKenBurns && adj.kenBurnsEnabled) {
            (adj.kenBurnsStartX + (adj.kenBurnsEndX - adj.kenBurnsStartX) * progress - 0.5f) * canvasW
        } else 0f
        val kbY = if (allowKenBurns && adj.kenBurnsEnabled) {
            (adj.kenBurnsStartY + (adj.kenBurnsEndY - adj.kenBurnsStartY) * progress - 0.5f) * canvasH
        } else 0f

        // Real cached pixel processing for Chroma Key and/or Sharpen
        val sharpenAmt = maxOf(adj.sharpness, effectIntensity(effects, VisualEffectType.SHARPEN, clipTimeMs))
        val workingBmp = applyCachedPixelProcessors(
            rawBmp, sourceKey, frameBucketMs, adj, sharpenAmt
        )

        val srcRect = Rect(
            (workingBmp.width * adj.cropLeft.coerceIn(0f, 0.9f)).toInt(),
            (workingBmp.height * adj.cropTop.coerceIn(0f, 0.9f)).toInt(),
            (workingBmp.width * adj.cropRight.coerceIn(0.1f, 1f)).toInt(),
            (workingBmp.height * adj.cropBottom.coerceIn(0.1f, 1f)).toInt()
        )
        if (srcRect.width() <= 0 || srcRect.height() <= 0) return

        val fitScale = min(canvasW.toFloat() / srcRect.width(), canvasH.toFloat() / srcRect.height())
        val drawW = srcRect.width() * fitScale * transform.widthFraction
        val drawH = srcRect.height() * fitScale * transform.heightFraction

        val cx = canvasW * transform.positionX - kbX + transform.parallaxOffset * canvasW * 0.06f
        val cy = canvasH * transform.positionY - kbY
        val pivotX = (transform.anchorX - 0.5f) * drawW
        val pivotY = (transform.anchorY - 0.5f) * drawH
        val sx = transform.scaleX * kbScale * transform.cameraZoom * (if (transform.flipHorizontal) -1f else 1f)
        val sy = transform.scaleY * kbScale * transform.cameraZoom * (if (transform.flipVertical) -1f else 1f)

        val dst = RectF(-drawW / 2f, -drawH / 2f, drawW / 2f, drawH / 2f)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.translate(pivotX, pivotY)
        canvas.rotate(transform.rotationDeg + adj.rotateDeg)
        canvas.scale(sx, sy)
        canvas.translate(-pivotX, -pivotY)

        // Mask clipping with center, scale, invert & feather edge halo
        applyMaskClip(canvas, dst, adj)

        val fxDropShadow = effectIntensity(effects, VisualEffectType.DROP_SHADOW, clipTimeMs)
        if (fxDropShadow > 0.02f) {
            fillPaint.reset()
            fillPaint.color = Color.argb((fxDropShadow * 165).toInt().coerceIn(0, 200), 0, 0, 0)
            val off = fxDropShadow * 22f
            canvas.drawRect(dst.left + off, dst.top + off, dst.right + off, dst.bottom + off, fillPaint)
        }

        val combinedMatrix = buildColorMatrix(adj, effects, clipTimeMs)
        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.isFilterBitmap = true
        val fxOpacity = effects.firstOrNull { it.enabled && it.type == VisualEffectType.OPACITY }
            ?.let { AnimationEvaluator.evaluateEffectIntensity(it, clipTimeMs) } ?: 1f
        fillPaint.alpha = (transform.opacity * fxOpacity * 255).toInt().coerceIn(0, 255)
        fillPaint.colorFilter = ColorMatrixColorFilter(combinedMatrix)

        val fxBlur = effectIntensity(effects, VisualEffectType.GAUSSIAN_BLUR, clipTimeMs) * 18f
        val blurAmount = maxOf(adj.blurPx, maxOf(fxBlur, transform.blurPx))
        val targetBitmap = if (blurAmount >= 1.5f) fastDownscaleBlur(workingBmp, blurAmount) else workingBmp
        val targetSrc = if (targetBitmap === workingBmp) srcRect else Rect(0, 0, targetBitmap.width, targetBitmap.height)
        canvas.drawBitmap(targetBitmap, targetSrc, dst, fillPaint)

        // Glow bloom pass (soft downscaled screen composite)
        val glowAmt = effectIntensity(effects, VisualEffectType.GLOW, clipTimeMs)
        if (glowAmt > 0.03f) {
            val bloomBmp = fastDownscaleBlur(workingBmp, 12f + glowAmt * 14f)
            fillPaint.colorFilter = null
            fillPaint.xfermode = screenXfer
            fillPaint.alpha = (glowAmt * 175 * transform.opacity).toInt().coerceIn(0, 220)
            canvas.drawBitmap(bloomBmp, Rect(0, 0, bloomBmp.width, bloomBmp.height), dst, fillPaint)
            fillPaint.xfermode = null
            if (bloomBmp !== workingBmp) bloomBmp.recycle()
        }

        if (targetBitmap !== workingBmp) targetBitmap.recycle()

        // Vintage paper warmth overlay
        if (adj.vintagePaper > 0.01f) {
            fillPaint.colorFilter = null
            fillPaint.color = Color.argb((adj.vintagePaper * 90).toInt().coerceIn(0, 120), 214, 188, 138)
            canvas.drawRect(dst, fillPaint)
        }
        canvas.restore()

        // Screen-space visual effects
        val vigAmount = maxOf(adj.vignette, effectIntensity(effects, VisualEffectType.VIGNETTE, clipTimeMs))
        if (vigAmount > 0.01f) drawVignetteOverlay(canvas, canvasW, canvasH, vigAmount)

        val grainAmount = maxOf(adj.filmGrain, effectIntensity(effects, VisualEffectType.FILM_GRAIN, clipTimeMs))
        if (grainAmount > 0.01f) drawFilmGrainOverlay(canvas, canvasW, canvasH, grainAmount, clipTimeMs)

        val rgbSplit = effectIntensity(effects, VisualEffectType.RGB_SPLIT, clipTimeMs)
        if (rgbSplit > 0.02f) drawRgbSplitOverlay(canvas, targetForOverlay(workingBmp), dst, canvasW, canvasH, rgbSplit, transform)

        val glitch = effectIntensity(effects, VisualEffectType.GLITCH, clipTimeMs)
        if (glitch > 0.02f) drawGlitchOverlay(canvas, canvasW, canvasH, glitch, clipTimeMs)

        val vhs = effectIntensity(effects, VisualEffectType.VHS, clipTimeMs)
        if (vhs > 0.02f) drawVhsOverlay(canvas, canvasW, canvasH, vhs, clipTimeMs)

        val film = effectIntensity(effects, VisualEffectType.FILM_SCRATCH, clipTimeMs)
        if (film > 0.02f) drawFilmScratchOverlay(canvas, canvasW, canvasH, film, clipTimeMs)

        val cinematic = effectIntensity(effects, VisualEffectType.CINEMATIC, clipTimeMs)
        if (cinematic > 0.02f) drawCinematicBars(canvas, canvasW, canvasH, cinematic)

        val particles = effectIntensity(effects, VisualEffectType.PARTICLES, clipTimeMs)
        if (particles > 0.02f) drawParticlesOverlay(canvas, canvasW, canvasH, particles, clipTimeMs)

        val leaks = effectIntensity(effects, VisualEffectType.LIGHT_LEAKS, clipTimeMs)
        if (leaks > 0.02f) drawLightLeakOverlay(canvas, canvasW, canvasH, leaks, clipTimeMs)
    }

    private fun targetForOverlay(bmp: Bitmap): Bitmap = bmp

    private fun applyGlobalEffectOverlay(canvas: Canvas, w: Int, h: Int, fx: VisualEffect, timeMs: Long) {
        val i = fx.intensity.coerceIn(0f, 1f)
        when (fx.type) {
            VisualEffectType.VIGNETTE -> drawVignetteOverlay(canvas, w, h, i)
            VisualEffectType.FILM_GRAIN -> drawFilmGrainOverlay(canvas, w, h, i, timeMs)
            VisualEffectType.GLITCH -> drawGlitchOverlay(canvas, w, h, i, timeMs)
            VisualEffectType.VHS -> drawVhsOverlay(canvas, w, h, i, timeMs)
            VisualEffectType.FILM_SCRATCH -> drawFilmScratchOverlay(canvas, w, h, i, timeMs)
            VisualEffectType.CINEMATIC -> {
                fillPaint.reset()
                fillPaint.color = Color.argb((i * 45).toInt(), 18, 52, 68)
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
                drawCinematicBars(canvas, w, h, i)
            }
            VisualEffectType.PARTICLES -> drawParticlesOverlay(canvas, w, h, i, timeMs)
            VisualEffectType.LIGHT_LEAKS -> drawLightLeakOverlay(canvas, w, h, i, timeMs)
            VisualEffectType.SEPIA -> {
                fillPaint.reset()
                fillPaint.color = Color.argb((i * 110).toInt(), 168, 126, 72)
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
            }
            VisualEffectType.BLACK_AND_WHITE -> {
                fillPaint.reset()
                fillPaint.color = Color.argb((i * 95).toInt(), 30, 32, 36)
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
            }
            VisualEffectType.RGB_SPLIT -> {
                fillPaint.reset()
                fillPaint.color = Color.argb((i * 40).toInt(), 255, 40, 80)
                canvas.drawRect(0f, 0f, w * 0.5f, h.toFloat(), fillPaint)
                fillPaint.color = Color.argb((i * 40).toInt(), 0, 230, 255)
                canvas.drawRect(w * 0.5f, 0f, w.toFloat(), h.toFloat(), fillPaint)
            }
            VisualEffectType.GLOW -> {
                fillPaint.reset()
                fillPaint.shader = RadialGradient(
                    w * 0.5f, h * 0.5f, maxOf(w, h) * 0.65f,
                    intArrayOf(Color.argb((i * 95).toInt(), 255, 248, 224), 0x00000000),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
                fillPaint.shader = null
            }
            VisualEffectType.BRIGHTNESS -> {
                val alpha = (abs(i - 0.5f) * 180).toInt().coerceIn(0, 180)
                fillPaint.reset()
                fillPaint.color = if (i >= 0.5f) Color.argb(alpha, 255, 255, 255) else Color.argb(alpha, 0, 0, 0)
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
            }
            else -> {
                fillPaint.reset()
                fillPaint.color = Color.argb((i * 55).toInt(), 105, 87, 232)
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
            }
        }
    }

    private fun applyMaskClip(canvas: Canvas, dst: RectF, adj: PhotoAdjustments) {
        if (adj.maskKind == MaskKind.NONE) return
        val mw = dst.width() * adj.maskScale.coerceIn(0.15f, 1.5f)
        val mh = dst.height() * adj.maskScale.coerceIn(0.15f, 1.5f)
        val mcx = dst.left + dst.width() * adj.maskCenterX.coerceIn(0f, 1f)
        val mcy = dst.top + dst.height() * adj.maskCenterY.coerceIn(0f, 1f)
        val maskRect = RectF(mcx - mw / 2f, mcy - mh / 2f, mcx + mw / 2f, mcy + mh / 2f)

        tempPath.reset()
        when (adj.maskKind) {
            MaskKind.NONE -> return
            MaskKind.RECTANGLE -> tempPath.addRect(maskRect, Path.Direction.CW)
            MaskKind.ELLIPSE -> tempPath.addOval(maskRect, Path.Direction.CW)
            MaskKind.ROUNDED_RECT -> {
                val r = min(mw, mh) * 0.12f
                tempPath.addRoundRect(maskRect, r, r, Path.Direction.CW)
            }
            MaskKind.LINEAR_SPLIT -> {
                tempPath.addRect(dst.left, dst.top, mcx, dst.bottom, Path.Direction.CW)
            }
            MaskKind.MIRROR_BAND -> {
                val bandH = (mh * 0.42f).coerceAtLeast(16f)
                tempPath.addRect(dst.left, mcy - bandH / 2f, dst.right, mcy + bandH / 2f, Path.Direction.CW)
            }
            MaskKind.POLYGON -> if (adj.maskPolygon.size >= 3) {
                adj.maskPolygon.forEachIndexed { idx, pt ->
                    val px = dst.left + dst.width() * pt.x
                    val py = dst.top + dst.height() * pt.y
                    if (idx == 0) tempPath.moveTo(px, py) else tempPath.lineTo(px, py)
                }
                tempPath.close()
            } else {
                tempPath.addRect(dst, Path.Direction.CW)
            }
        }
        if (adj.maskInvert) {
            tempPath.fillType = Path.FillType.INVERSE_EVEN_ODD
        }
        canvas.clipPath(tempPath)
        if (adj.maskFeatherPx > 1f) {
            strokePaint.reset()
            strokePaint.style = Paint.Style.STROKE
            strokePaint.color = Color.argb(65, 0, 0, 0)
            strokePaint.strokeWidth = adj.maskFeatherPx * 2f
            canvas.drawPath(tempPath, strokePaint)
        }
    }

    private fun applyCachedPixelProcessors(
        raw: Bitmap,
        sourceKey: String,
        frameBucketMs: Long,
        adj: PhotoAdjustments,
        sharpenAmt: Float
    ): Bitmap {
        val needChroma = adj.chromaKeyEnabled
        val needSharpen = sharpenAmt > 0.08f
        if (!needChroma && !needSharpen) return raw

        val cacheKey = buildString {
            append(sourceKey).append('@').append(frameBucketMs)
            if (needChroma) {
                append("|ck=").append(adj.chromaKeyColorArgb)
                append(':').append((adj.chromaKeySimilarity * 100).toInt())
                append(':').append((adj.chromaKeySmoothness * 100).toInt())
                append(':').append((adj.chromaKeySpillSuppression * 100).toInt())
            }
            if (needSharpen) append("|sh=").append((sharpenAmt * 100).toInt())
        }
        processedBitmapCache.get(cacheKey)?.let { if (!it.isRecycled) return it }

        // Keep pixel-pass working resolution fast for mid-range phones
        val maxEdge = 640
        val scale = (maxEdge.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1)).coerceAtMost(1f)
        val w = (raw.width * scale).toInt().coerceAtLeast(8)
        val h = (raw.height * scale).toInt().coerceAtLeast(8)
        val work = if (scale < 1f) Bitmap.createScaledBitmap(raw, w, h, true) else raw.copy(Bitmap.Config.ARGB_8888, true)

        val pixels = IntArray(w * h)
        work.getPixels(pixels, 0, w, 0, 0, w, h)

        if (needChroma) {
            val kc = adj.chromaKeyColorArgb.toInt()
            val kr = Color.red(kc).toFloat()
            val kg = Color.green(kc).toFloat()
            val kb = Color.blue(kc).toFloat()
            val sim = adj.chromaKeySimilarity.coerceIn(0.02f, 0.9f) * 260f
            val smooth = adj.chromaKeySmoothness.coerceIn(0.01f, 0.6f) * 260f
            val spill = adj.chromaKeySpillSuppression.coerceIn(0f, 1f)

            for (i in pixels.indices) {
                val p = pixels[i]
                var r = Color.red(p).toFloat()
                var g = Color.green(p).toFloat()
                var b = Color.blue(p).toFloat()
                val a = Color.alpha(p)
                val dr = r - kr
                val dg = g - kg
                val db = b - kb
                val dist = sqrt(dr * dr + dg * dg + db * db)
                val mask = when {
                    dist <= sim -> 0f
                    dist >= sim + smooth -> 1f
                    else -> (dist - sim) / smooth
                }
                if (spill > 0.01f && kg > kr && kg > kb) {
                    val avgRb = (r + b) * 0.5f
                    if (g > avgRb) g -= (g - avgRb) * spill * (1f - mask * 0.4f)
                }
                pixels[i] = Color.argb(
                    (a * mask).toInt().coerceIn(0, 255),
                    r.toInt().coerceIn(0, 255),
                    g.toInt().coerceIn(0, 255),
                    b.toInt().coerceIn(0, 255)
                )
            }
        }

        if (needSharpen) {
            val amt = sharpenAmt.coerceIn(0f, 1f) * 0.85f
            val src = pixels.copyOf()
            for (y in 1 until h - 1) {
                val row = y * w
                for (x in 1 until w - 1) {
                    val idx = row + x
                    val c = src[idx]
                    val l = src[idx - 1]; val r = src[idx + 1]
                    val u = src[idx - w]; val d = src[idx + w]
                    val nr = (Color.red(c) * (1f + 4f * amt) - (Color.red(l) + Color.red(r) + Color.red(u) + Color.red(d)) * amt).toInt().coerceIn(0, 255)
                    val ng = (Color.green(c) * (1f + 4f * amt) - (Color.green(l) + Color.green(r) + Color.green(u) + Color.green(d)) * amt).toInt().coerceIn(0, 255)
                    val nb = (Color.blue(c) * (1f + 4f * amt) - (Color.blue(l) + Color.blue(r) + Color.blue(u) + Color.blue(d)) * amt).toInt().coerceIn(0, 255)
                    pixels[idx] = Color.argb(Color.alpha(c), nr, ng, nb)
                }
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        if (work !== raw) work.recycle()
        processedBitmapCache.put(cacheKey, out)
        return out
    }

    private fun drawShapeLayer(
        canvas: Canvas,
        data: ShapeClipData,
        transform: ResolvedTransform,
        clipTimeMs: Long,
        durationMs: Long,
        canvasW: Int,
        canvasH: Int
    ) {
        val w = canvasW * transform.widthFraction
        val h = canvasH * transform.heightFraction
        val cx = canvasW * transform.positionX
        val cy = canvasH * transform.positionY
        val pivotX = (transform.anchorX - 0.5f) * w
        val pivotY = (transform.anchorY - 0.5f) * h
        val drawProgress = if (data.drawProgressEnabled) {
            AnimationEvaluator.ease((clipTimeMs.toFloat() / (durationMs * 0.65f).coerceAtLeast(1f)).coerceIn(0f, 1f), EasingType.EASE_OUT)
        } else 1f

        canvas.save()
        canvas.translate(cx, cy)
        canvas.translate(pivotX, pivotY)
        canvas.rotate(transform.rotationDeg)
        canvas.scale(transform.scaleX * (if (transform.flipHorizontal) -1f else 1f), transform.scaleY * (if (transform.flipVertical) -1f else 1f))
        canvas.translate(-pivotX, -pivotY)

        val alphaInt = (transform.opacity * 255).toInt().coerceIn(0, 255)
        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.color = data.fillColorArgb.toInt()
        fillPaint.alpha = (Color.alpha(data.fillColorArgb.toInt()) * transform.opacity * transform.fillOpacity).toInt().coerceIn(0, 255)

        strokePaint.reset()
        strokePaint.isAntiAlias = true
        strokePaint.style = Paint.Style.STROKE
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeJoin = Paint.Join.ROUND
        strokePaint.color = data.strokeColorArgb.toInt()
        strokePaint.strokeWidth = data.strokeWidthPx.coerceAtLeast(1f)
        strokePaint.alpha = alphaInt
        if (data.dashed || data.kind == ShapeKind.DOTTED_LINE) {
            strokePaint.pathEffect = DashPathEffect(floatArrayOf(18f, 12f), 0f)
        }

        tempRect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
        when (data.kind) {
            ShapeKind.RECTANGLE, ShapeKind.HIGHLIGHT_BAR -> {
                val animRect = RectF(-w / 2f, -h / 2f, -w / 2f + w * drawProgress, h / 2f)
                canvas.drawRect(animRect, fillPaint)
                if (data.strokeWidthPx > 0f) canvas.drawRect(animRect, strokePaint)
            }
            ShapeKind.ROUNDED_RECT, ShapeKind.CALLOUT -> {
                canvas.drawRoundRect(tempRect, data.cornerRadiusPx, data.cornerRadiusPx, fillPaint)
                if (data.strokeWidthPx > 0f) canvas.drawRoundRect(tempRect, data.cornerRadiusPx, data.cornerRadiusPx, strokePaint)
            }
            ShapeKind.CIRCLE -> {
                val r = min(w, h) / 2f
                canvas.drawCircle(0f, 0f, r * drawProgress, fillPaint)
                if (data.strokeWidthPx > 0f) canvas.drawCircle(0f, 0f, r * drawProgress, strokePaint)
            }
            ShapeKind.LINE, ShapeKind.DOTTED_LINE -> {
                val endX = -w / 2f + w * drawProgress
                canvas.drawLine(-w / 2f, 0f, endX, 0f, strokePaint)
            }
            ShapeKind.ARROW -> {
                val endX = -w / 2f + w * drawProgress
                canvas.drawLine(-w / 2f, 0f, endX, 0f, strokePaint)
                val head = min(32f, w * 0.14f)
                canvas.drawLine(endX, 0f, endX - head, -head * 0.6f, strokePaint)
                canvas.drawLine(endX, 0f, endX - head, head * 0.6f, strokePaint)
            }
            ShapeKind.BRACKET -> {
                canvas.drawLine(-w / 2f, -h / 2f, -w / 2f, h / 2f, strokePaint)
                canvas.drawLine(-w / 2f, -h / 2f, -w / 2f + 24f, -h / 2f, strokePaint)
                canvas.drawLine(-w / 2f, h / 2f, -w / 2f + 24f, h / 2f, strokePaint)
            }
            ShapeKind.PIN_ICON -> {
                val r = min(w, h) * 0.36f
                canvas.drawCircle(0f, -r * 0.4f, r, fillPaint)
                tempPath.reset()
                tempPath.moveTo(-r * 0.65f, -r * 0.05f)
                tempPath.lineTo(0f, r * 1.15f)
                tempPath.lineTo(r * 0.65f, -r * 0.05f)
                tempPath.close()
                canvas.drawPath(tempPath, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(0f, -r * 0.4f, r * 0.36f, fillPaint)
            }
            ShapeKind.STAR -> {
                val outer = min(w, h) / 2f
                val inner = outer * 0.44f
                tempPath.reset()
                for (i in 0 until 10) {
                    val angle = -PI / 2.0 + i * PI / 5.0
                    val rad = if (i % 2 == 0) outer else inner
                    val px = (cos(angle) * rad).toFloat()
                    val py = (sin(angle) * rad).toFloat()
                    if (i == 0) tempPath.moveTo(px, py) else tempPath.lineTo(px, py)
                }
                tempPath.close()
                canvas.drawPath(tempPath, fillPaint)
            }
        }
        if (data.labelText.isNotBlank()) {
            textPaint.reset()
            textPaint.isAntiAlias = true
            textPaint.color = data.labelColorArgb.toInt()
            textPaint.alpha = alphaInt
            textPaint.textSize = (min(w, h) * 0.32f).coerceIn(18f, 48f)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            val baseline = -(textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(data.labelText, 0f, baseline, textPaint)
        }
        canvas.restore()
    }

    private fun drawStickerLayer(
        canvas: Canvas,
        data: StickerClipData,
        transform: ResolvedTransform,
        clipTimeMs: Long,
        canvasW: Int,
        canvasH: Int
    ) {
        val baseSize = min(canvasW, canvasH) * 0.22f
        val pulse = if (data.animated) 0.92f + 0.14f * AnimationEvaluator.pulseFactor((clipTimeMs * data.animationSpeed).toLong(), 900L) else 1f
        val cx = canvasW * transform.positionX
        val cy = canvasH * transform.positionY
        val alpha = (transform.opacity * 255).toInt().coerceIn(0, 255)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(transform.rotationDeg)
        canvas.scale(transform.scaleX * pulse, transform.scaleY * pulse)

        fillPaint.reset(); fillPaint.isAntiAlias = true
        fillPaint.color = data.primaryColorArgb.toInt(); fillPaint.alpha = alpha
        strokePaint.reset(); strokePaint.isAntiAlias = true; strokePaint.style = Paint.Style.STROKE
        strokePaint.strokeCap = Paint.Cap.ROUND; strokePaint.strokeJoin = Paint.Join.ROUND
        strokePaint.color = data.primaryColorArgb.toInt(); strokePaint.alpha = alpha
        strokePaint.strokeWidth = baseSize * 0.10f

        when (data.kind) {
            StickerKind.CIRCLE_CALLOUT -> {
                canvas.drawCircle(0f, 0f, baseSize * 0.45f, strokePaint)
                strokePaint.color = data.secondaryColorArgb.toInt(); strokePaint.alpha = (alpha * 0.55f).toInt()
                strokePaint.strokeWidth = baseSize * 0.04f
                canvas.drawCircle(0f, 0f, baseSize * 0.60f, strokePaint)
            }
            StickerKind.PULSE_ARROW -> {
                val shift = if (data.animated) sin(clipTimeMs * 0.008f * data.animationSpeed) * baseSize * 0.12f else 0f
                canvas.translate(shift, 0f)
                canvas.drawLine(-baseSize * 0.5f, 0f, baseSize * 0.35f, 0f, strokePaint)
                canvas.drawLine(baseSize * 0.35f, 0f, baseSize * 0.05f, -baseSize * 0.28f, strokePaint)
                canvas.drawLine(baseSize * 0.35f, 0f, baseSize * 0.05f, baseSize * 0.28f, strokePaint)
            }
            StickerKind.REC_BADGE -> {
                fillPaint.color = 0xE614171E.toInt(); fillPaint.alpha = alpha
                canvas.drawRoundRect(RectF(-baseSize * 0.65f, -baseSize * 0.26f, baseSize * 0.65f, baseSize * 0.26f), baseSize * 0.14f, baseSize * 0.14f, fillPaint)
                val blink = if (!data.animated || ((clipTimeMs / 450L) % 2L == 0L)) alpha else (alpha * 0.25f).toInt()
                fillPaint.color = 0xFFFF3B30.toInt(); fillPaint.alpha = blink
                canvas.drawCircle(-baseSize * 0.34f, 0f, baseSize * 0.12f, fillPaint)
                textPaint.reset(); textPaint.isAntiAlias = true; textPaint.color = Color.WHITE; textPaint.alpha = alpha
                textPaint.textSize = baseSize * 0.28f; textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(data.label.ifBlank { "REC" }, -baseSize * 0.14f, baseSize * 0.10f, textPaint)
            }
            StickerKind.CHECK_BADGE -> {
                canvas.drawCircle(0f, 0f, baseSize * 0.44f, fillPaint)
                strokePaint.color = Color.WHITE; strokePaint.alpha = alpha; strokePaint.strokeWidth = baseSize * 0.10f
                tempPath.reset()
                tempPath.moveTo(-baseSize * 0.20f, 0f)
                tempPath.lineTo(-baseSize * 0.04f, baseSize * 0.16f)
                tempPath.lineTo(baseSize * 0.22f, -baseSize * 0.14f)
                canvas.drawPath(tempPath, strokePaint)
            }
            StickerKind.CROSS_MARK -> {
                canvas.drawLine(-baseSize * 0.36f, -baseSize * 0.36f, baseSize * 0.36f, baseSize * 0.36f, strokePaint)
                canvas.drawLine(baseSize * 0.36f, -baseSize * 0.36f, -baseSize * 0.36f, baseSize * 0.36f, strokePaint)
            }
            StickerKind.ALERT_BADGE -> {
                tempPath.reset()
                tempPath.moveTo(0f, -baseSize * 0.45f)
                tempPath.lineTo(baseSize * 0.48f, baseSize * 0.38f)
                tempPath.lineTo(-baseSize * 0.48f, baseSize * 0.38f)
                tempPath.close()
                canvas.drawPath(tempPath, fillPaint)
                textPaint.reset(); textPaint.isAntiAlias = true; textPaint.color = 0xFF202124.toInt()
                textPaint.textSize = baseSize * 0.46f; textPaint.textAlign = Paint.Align.CENTER
                textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                canvas.drawText("!", 0f, baseSize * 0.26f, textPaint)
            }
            StickerKind.SPARKLE -> {
                for (i in 0 until 4) {
                    canvas.save()
                    canvas.rotate(i * 45f + if (data.animated) clipTimeMs * 0.04f else 0f)
                    canvas.drawLine(0f, -baseSize * 0.44f, 0f, baseSize * 0.44f, strokePaint)
                    canvas.restore()
                }
            }
            StickerKind.LOCATION_PIN -> {
                val r = baseSize * 0.32f
                canvas.drawCircle(0f, -r * 0.4f, r, fillPaint)
                tempPath.reset()
                tempPath.moveTo(-r * 0.65f, -r * 0.05f)
                tempPath.lineTo(0f, r * 1.15f)
                tempPath.lineTo(r * 0.65f, -r * 0.05f)
                tempPath.close()
                canvas.drawPath(tempPath, fillPaint)
                fillPaint.color = Color.WHITE; fillPaint.alpha = alpha
                canvas.drawCircle(0f, -r * 0.4f, r * 0.38f, fillPaint)
            }
            StickerKind.STAR_BADGE -> {
                val outer = baseSize * 0.46f; val inner = outer * 0.45f
                tempPath.reset()
                for (i in 0 until 10) {
                    val a = -PI / 2 + i * PI / 5
                    val rad = if (i % 2 == 0) outer else inner
                    val px = (cos(a) * rad).toFloat(); val py = (sin(a) * rad).toFloat()
                    if (i == 0) tempPath.moveTo(px, py) else tempPath.lineTo(px, py)
                }
                tempPath.close()
                canvas.drawPath(tempPath, fillPaint)
            }
            StickerKind.LIGHTNING -> {
                tempPath.reset()
                tempPath.moveTo(baseSize * 0.08f, -baseSize * 0.48f)
                tempPath.lineTo(-baseSize * 0.28f, baseSize * 0.06f)
                tempPath.lineTo(baseSize * 0.02f, baseSize * 0.06f)
                tempPath.lineTo(-baseSize * 0.12f, baseSize * 0.48f)
                tempPath.lineTo(baseSize * 0.28f, -baseSize * 0.08f)
                tempPath.lineTo(-baseSize * 0.02f, -baseSize * 0.08f)
                tempPath.close()
                canvas.drawPath(tempPath, fillPaint)
            }
            StickerKind.PROGRESS_BAR -> {
                val p = ((clipTimeMs % 3000L) / 3000f)
                fillPaint.color = data.secondaryColorArgb.toInt(); fillPaint.alpha = (alpha * 0.35f).toInt()
                canvas.drawRoundRect(RectF(-baseSize * 0.9f, -baseSize * 0.09f, baseSize * 0.9f, baseSize * 0.09f), baseSize * 0.09f, baseSize * 0.09f, fillPaint)
                fillPaint.color = data.primaryColorArgb.toInt(); fillPaint.alpha = alpha
                canvas.drawRoundRect(RectF(-baseSize * 0.9f, -baseSize * 0.09f, -baseSize * 0.9f + baseSize * 1.8f * p, baseSize * 0.09f), baseSize * 0.09f, baseSize * 0.09f, fillPaint)
            }
            StickerKind.QUOTE_CARD -> {
                canvas.drawRoundRect(RectF(-baseSize * 0.6f, -baseSize * 0.42f, baseSize * 0.6f, baseSize * 0.42f), baseSize * 0.12f, baseSize * 0.12f, fillPaint)
                textPaint.reset(); textPaint.isAntiAlias = true; textPaint.color = Color.WHITE; textPaint.alpha = alpha
                textPaint.textSize = baseSize * 0.65f; textPaint.textAlign = Paint.Align.CENTER
                textPaint.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                canvas.drawText("“”", 0f, baseSize * 0.26f, textPaint)
            }
        }
        canvas.restore()
    }

    private fun drawTextLayer(
        canvas: Canvas,
        data: TextClipData,
        transform: ResolvedTransform,
        clipTimeMs: Long,
        durationMs: Long,
        canvasW: Int,
        canvasH: Int
    ) {
        val animDur = (durationMs * 0.55f).coerceAtLeast(350f)
        val p = (clipTimeMs.toFloat() / animDur).coerceIn(0f, 1f)
        val easedP = AnimationEvaluator.ease(p, EasingType.EASE_OUT)

        val displayText = when (data.animationStyle) {
            TextAnimationStyle.TYPEWRITER, TextAnimationStyle.LETTER_BY_LETTER -> {
                val frac = min(p, transform.typewriterProgress)
                val count = (data.text.length * frac).toInt().coerceIn(0, data.text.length)
                data.text.take(count)
            }
            TextAnimationStyle.WORD_BY_WORD -> {
                val words = data.text.split(Regex("\\s+"))
                val count = (words.size * p).toInt().coerceIn(1, words.size)
                words.take(count).joinToString(" ")
            }
            TextAnimationStyle.COUNTER -> {
                val value = data.counterStart + (data.counterEnd - data.counterStart) * easedP
                val formatted = if (abs(data.counterEnd - data.counterStart) >= 10) value.toInt().toString()
                else String.format(Locale.US, "%.1f", value)
                "${data.counterPrefix}$formatted${data.counterSuffix}"
            }
            TextAnimationStyle.QUOTE_MARKS -> "“${data.text}”"
            else -> data.text
        }
        if (displayText.isEmpty()) return

        val scaleRatio = (canvasW / 1080f).coerceAtLeast(0.45f)
        val fontSizePx = data.fontSizeSp * scaleRatio * 1.45f
        val extraAlpha = when (data.animationStyle) {
            TextAnimationStyle.FADE -> easedP
            TextAnimationStyle.TRACKING -> min(easedP, transform.trackingProgress)
            else -> 1f
        }
        val effectiveScale = if (data.animationStyle == TextAnimationStyle.SCALE) 0.72f + 0.28f * easedP else 1f
        val slideOffsetY = if (data.animationStyle == TextAnimationStyle.SLIDE) (1f - easedP) * 48f * scaleRatio else 0f
        val tracking = if (data.animationStyle == TextAnimationStyle.TRACKING) {
            data.letterSpacingEm + (1f - easedP) * 0.28f
        } else data.letterSpacingEm

        val styleInt = when {
            data.isBold && data.isItalic -> Typeface.BOLD_ITALIC
            data.isBold -> Typeface.BOLD
            data.isItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        textPaint.reset()
        textPaint.isAntiAlias = true
        textPaint.textSize = fontSizePx
        textPaint.typeface = resolveTypeface(data.fontFamily, data.customFontPath, styleInt)
        textPaint.letterSpacing = tracking
        textPaint.color = data.textColorArgb.toInt()
        textPaint.alpha = (Color.alpha(data.textColorArgb.toInt()) * transform.opacity * extraAlpha).toInt().coerceIn(0, 255)
        if (data.shadowRadiusPx > 0f) {
            textPaint.setShadowLayer(data.shadowRadiusPx * scaleRatio, 0f, data.shadowOffsetYPx * scaleRatio, data.shadowColorArgb.toInt())
        }

        val maxTextW = (canvasW * data.maxWidthFraction).toInt().coerceAtLeast(60)
        val align = when (data.alignment) {
            TextAlignMode.LEFT -> Layout.Alignment.ALIGN_NORMAL
            TextAlignMode.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlignMode.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        val layout = StaticLayout.Builder.obtain(displayText, 0, displayText.length, textPaint, maxTextW)
            .setAlignment(align)
            .setLineSpacing(0f, data.lineSpacingMultiplier)
            .setIncludePad(false)
            .build()

        val tightW = (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: maxTextW.toFloat()
        val textH = layout.height.toFloat()
        val pad = data.backgroundPaddingPx * scaleRatio
        val pivotX = (transform.anchorX - 0.5f) * tightW
        val pivotY = (transform.anchorY - 0.5f) * textH

        canvas.save()
        canvas.translate(canvasW * transform.positionX, canvasH * transform.positionY + slideOffsetY)
        canvas.translate(pivotX, pivotY)
        canvas.rotate(transform.rotationDeg)
        canvas.scale(
            transform.scaleX * effectiveScale * (if (transform.flipHorizontal) -1f else 1f),
            transform.scaleY * effectiveScale * (if (transform.flipVertical) -1f else 1f)
        )
        canvas.translate(-pivotX, -pivotY)

        if (data.animationStyle == TextAnimationStyle.MASK_REVEAL) {
            canvas.clipRect(-maxTextW / 2f - pad, -textH / 2f - pad, -maxTextW / 2f + (maxTextW + pad * 2f) * easedP, textH / 2f + pad)
        }

        val bgAlpha = Color.alpha(data.backgroundColorArgb.toInt())
        if (bgAlpha > 0) {
            fillPaint.reset()
            fillPaint.isAntiAlias = true
            fillPaint.color = data.backgroundColorArgb.toInt()
            fillPaint.alpha = (bgAlpha * transform.opacity * extraAlpha).toInt().coerceIn(0, 255)
            val boxRect = RectF(-tightW / 2f - pad, -textH / 2f - pad * 0.7f, tightW / 2f + pad, textH / 2f + pad * 0.7f)
            canvas.drawRoundRect(boxRect, data.backgroundCornerRadiusPx * scaleRatio, data.backgroundCornerRadiusPx * scaleRatio, fillPaint)
        }

        if (data.animationStyle == TextAnimationStyle.HIGHLIGHT) {
            fillPaint.reset()
            fillPaint.color = data.accentColorArgb.toInt()
            fillPaint.alpha = (210 * transform.opacity).toInt().coerceIn(0, 255)
            canvas.drawRect(-tightW / 2f - 8f, -textH / 2f, -tightW / 2f + (tightW + 16f) * easedP, textH / 2f, fillPaint)
        }

        canvas.save()
        canvas.translate(-maxTextW / 2f, -textH / 2f)
        if (data.outlineWidthPx > 0f) {
            textPaint.shader = null
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeWidth = data.outlineWidthPx * scaleRatio
            textPaint.color = data.outlineColorArgb.toInt()
            textPaint.alpha = (255 * transform.opacity * extraAlpha).toInt().coerceIn(0, 255)
            layout.draw(canvas)
            textPaint.style = Paint.Style.FILL
        }

        if (data.gradientEnabled) {
            val rad = Math.toRadians(data.gradientAngleDeg.toDouble())
            val dx = (cos(rad) * maxTextW * 0.5).toFloat()
            val dy = (sin(rad) * textH * 0.5).toFloat()
            val gcx = maxTextW * 0.5f
            val gcy = textH * 0.5f
            textPaint.shader = LinearGradient(
                gcx - dx, gcy - dy, gcx + dx, gcy + dy,
                data.gradientStartColorArgb.toInt(),
                data.gradientEndColorArgb.toInt(),
                Shader.TileMode.CLAMP
            )
            textPaint.alpha = (255 * transform.opacity * extraAlpha).toInt().coerceIn(0, 255)
        } else {
            textPaint.shader = null
            textPaint.color = data.textColorArgb.toInt()
            textPaint.alpha = (Color.alpha(data.textColorArgb.toInt()) * transform.opacity * extraAlpha).toInt().coerceIn(0, 255)
        }
        layout.draw(canvas)
        textPaint.shader = null
        canvas.restore()

        if (data.animationStyle == TextAnimationStyle.UNDERLINE_DRAW) {
            strokePaint.reset()
            strokePaint.color = data.accentColorArgb.toInt()
            strokePaint.strokeWidth = 6f * scaleRatio
            strokePaint.strokeCap = Paint.Cap.ROUND
            strokePaint.alpha = (255 * transform.opacity).toInt().coerceIn(0, 255)
            val y = textH / 2f + 10f * scaleRatio
            canvas.drawLine(-tightW / 2f, y, -tightW / 2f + tightW * easedP, y, strokePaint)
        }
        canvas.restore()
    }

    private fun resolveTypeface(family: String, customFontPath: String?, styleInt: Int): Typeface {
        if (!customFontPath.isNullOrBlank()) {
            val key = "$customFontPath:$styleInt"
            fontCache[key]?.let { return it }
            val file = File(customFontPath)
            if (file.exists()) {
                val base = runCatching { Typeface.createFromFile(file) }.getOrNull()
                if (base != null) {
                    val styled = Typeface.create(base, styleInt)
                    fontCache[key] = styled
                    return styled
                }
            }
        }
        return Typeface.create(family, styleInt)
    }

    private fun drawMapScene(
        canvas: Canvas,
        data: MapSceneData,
        clipTimeMs: Long,
        canvasW: Int,
        canvasH: Int
    ) {
        val (center, zoom) = AnimationEvaluator.evaluateMapCamera(data, clipTimeMs)
        val scaleRatio = (canvasW / 1080f).coerceAtLeast(0.45f)

        canvas.drawColor(data.style.waterArgb.toInt())
        val mapScale = 256.0 * 2.0.pow(zoom) * (canvasW / 640.0)
        val centerX = lonToWorldX(center.longitude, mapScale)
        val centerY = latToWorldY(center.latitude, mapScale)

        fun project(pt: GeoPoint): Pair<Float, Float> {
            val wx = lonToWorldX(pt.longitude, mapScale)
            val wy = latToWorldY(pt.latitude, mapScale)
            return ((wx - centerX) + canvasW / 2.0).toFloat() to ((wy - centerY) + canvasH / 2.0).toFloat()
        }

        if (data.showGrid) {
            strokePaint.reset()
            strokePaint.color = data.style.gridArgb.toInt()
            strokePaint.strokeWidth = 1.5f
            val step = if (zoom >= 6.0) 2 else if (zoom >= 3.5) 5 else 15
            var lon = -180
            while (lon <= 180) {
                val (px, _) = project(GeoPoint(center.latitude, lon.toDouble()))
                if (px in -20f..canvasW + 20f) canvas.drawLine(px, 0f, px, canvasH.toFloat(), strokePaint)
                lon += step
            }
            var lat = -75
            while (lat <= 75) {
                val (_, py) = project(GeoPoint(lat.toDouble(), center.longitude))
                if (py in -20f..canvasH + 20f) canvas.drawLine(0f, py, canvasW.toFloat(), py, strokePaint)
                lat += step
            }
        }

        strokePaint.reset(); strokePaint.style = Paint.Style.STROKE
        strokePaint.color = data.style.borderArgb.toInt(); strokePaint.alpha = 80; strokePaint.strokeWidth = 2f
        val compassCx = canvasW - 64f * scaleRatio; val compassCy = 64f * scaleRatio
        canvas.drawCircle(compassCx, compassCy, 28f * scaleRatio, strokePaint)
        textPaint.reset(); textPaint.textSize = 14f * scaleRatio; textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = data.style.borderArgb.toInt(); textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        canvas.drawText("N", compassCx, compassCy - 10f * scaleRatio, textPaint)

        for (region in data.regions) {
            if (clipTimeMs < region.appearAtMs || region.points.size < 3) continue
            val fade = ((clipTimeMs - region.appearAtMs) / 500f).coerceIn(0f, 1f)
            tempPath.reset()
            region.points.forEachIndexed { idx, gp ->
                val (px, py) = project(gp)
                if (idx == 0) tempPath.moveTo(px, py) else tempPath.lineTo(px, py)
            }
            tempPath.close()
            fillPaint.reset(); fillPaint.isAntiAlias = true; fillPaint.color = region.fillColorArgb.toInt()
            fillPaint.alpha = (Color.alpha(region.fillColorArgb.toInt()) * fade).toInt().coerceIn(0, 255)
            canvas.drawPath(tempPath, fillPaint)
            strokePaint.reset(); strokePaint.isAntiAlias = true; strokePaint.style = Paint.Style.STROKE
            strokePaint.color = region.borderColorArgb.toInt(); strokePaint.strokeWidth = region.borderWidthPx * scaleRatio
            strokePaint.alpha = (255 * fade).toInt().coerceIn(0, 255)
            canvas.drawPath(tempPath, strokePaint)
        }

        for (route in data.routes) {
            if (route.points.size < 2 || clipTimeMs < route.startDrawAtMs) continue
            val progress = ((clipTimeMs - route.startDrawAtMs).toFloat() / route.drawDurationMs.coerceAtLeast(100L)).coerceIn(0f, 1f)
            val fullPath = Path()
            route.points.forEachIndexed { idx, gp ->
                val (px, py) = project(gp)
                if (idx == 0) fullPath.moveTo(px, py) else fullPath.lineTo(px, py)
            }
            val pm = PathMeasure(fullPath, false)
            val partial = Path()
            pm.getSegment(0f, pm.length * progress, partial, true)

            strokePaint.reset(); strokePaint.isAntiAlias = true; strokePaint.style = Paint.Style.STROKE
            strokePaint.strokeCap = Paint.Cap.ROUND; strokePaint.strokeJoin = Paint.Join.ROUND
            strokePaint.color = route.colorArgb.toInt(); strokePaint.strokeWidth = route.strokeWidthPx * scaleRatio
            if (route.isDotted) strokePaint.pathEffect = DashPathEffect(floatArrayOf(18f * scaleRatio, 12f * scaleRatio), 0f)
            canvas.drawPath(partial, strokePaint)

            val pos = FloatArray(2); val tan = FloatArray(2)
            if (pm.getPosTan(pm.length * progress, pos, tan)) {
                val angleDeg = Math.toDegrees(atan2(tan[1].toDouble(), tan[0].toDouble())).toFloat()
                if (route.showArrowHead && route.vehicle == MapVehicleType.NONE) {
                    canvas.save(); canvas.translate(pos[0], pos[1]); canvas.rotate(angleDeg)
                    fillPaint.reset(); fillPaint.color = route.colorArgb.toInt()
                    tempPath.reset()
                    val hs = 14f * scaleRatio
                    tempPath.moveTo(hs, 0f); tempPath.lineTo(-hs * 0.8f, -hs * 0.65f); tempPath.lineTo(-hs * 0.8f, hs * 0.65f); tempPath.close()
                    canvas.drawPath(tempPath, fillPaint); canvas.restore()
                }
                if (route.vehicle != MapVehicleType.NONE) {
                    drawMapVehicle(canvas, pos[0], pos[1], angleDeg, route.vehicle, route.colorArgb.toInt(), scaleRatio, clipTimeMs)
                }
            }
        }

        for (pin in data.pins) {
            if (clipTimeMs < pin.appearAtMs) continue
            val bounce = AnimationEvaluator.ease(((clipTimeMs - pin.appearAtMs) / 350f).coerceIn(0f, 1f), EasingType.EASE_OUT)
            val (px, py) = project(pin.location)
            val r = 13f * scaleRatio * bounce
            val pulseR = r * (1.2f + 0.9f * AnimationEvaluator.pulseFactor(clipTimeMs, 1500L))
            fillPaint.reset(); fillPaint.isAntiAlias = true; fillPaint.color = pin.colorArgb.toInt(); fillPaint.alpha = 55
            canvas.drawCircle(px, py, pulseR, fillPaint)
            fillPaint.alpha = 255; canvas.drawCircle(px, py, r, fillPaint)
            fillPaint.color = Color.WHITE; canvas.drawCircle(px, py, r * 0.42f, fillPaint)

            if (pin.showLabel && pin.label.isNotBlank()) {
                val labelText = pin.label.uppercase()
                textPaint.reset(); textPaint.isAntiAlias = true; textPaint.textSize = data.labelFontSizeSp * scaleRatio * 1.1f
                textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                val tw = textPaint.measureText(labelText)
                val box = RectF(px + r + 8f, py - 18f * scaleRatio, px + r + 26f + tw, py + 14f * scaleRatio)
                fillPaint.reset()
                fillPaint.color = if (data.style == com.voxmotion.core.model.MapStyle.NIGHT_DOC) 0xDD1A1E28.toInt() else 0xEBFFFFFF.toInt()
                canvas.drawRoundRect(box, 8f * scaleRatio, 8f * scaleRatio, fillPaint)
                textPaint.color = if (data.style == com.voxmotion.core.model.MapStyle.NIGHT_DOC) Color.WHITE else 0xFF202124.toInt()
                canvas.drawText(labelText, box.left + 9f, box.centerY() + 5f * scaleRatio, textPaint)
            }
        }

        if (data.showAttribution) {
            textPaint.reset(); textPaint.isAntiAlias = true; textPaint.textSize = 11f * scaleRatio
            textPaint.color = if (data.style == com.voxmotion.core.model.MapStyle.NIGHT_DOC) 0xAAFFFFFF.toInt() else 0xAA202124.toInt()
            textPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(data.attributionText, canvasW - 14f * scaleRatio, canvasH - 12f * scaleRatio, textPaint)
        }
    }

    private fun drawMapVehicle(canvas: Canvas, x: Float, y: Float, angleDeg: Float, vehicle: MapVehicleType, color: Int, scale: Float, timeMs: Long) {
        canvas.save(); canvas.translate(x, y)
        fillPaint.reset(); fillPaint.isAntiAlias = true; fillPaint.color = color
        when (vehicle) {
            MapVehicleType.MARKER_DOT -> {
                val pulse = 1f + 0.6f * AnimationEvaluator.pulseFactor(timeMs, 1000L)
                fillPaint.alpha = 80; canvas.drawCircle(0f, 0f, 16f * scale * pulse, fillPaint)
                fillPaint.alpha = 255; canvas.drawCircle(0f, 0f, 9f * scale, fillPaint)
            }
            MapVehicleType.AIRPLANE -> {
                canvas.rotate(angleDeg); val s = 14f * scale
                tempPath.reset()
                tempPath.moveTo(s * 1.4f, 0f); tempPath.lineTo(-s * 0.2f, -s * 0.35f)
                tempPath.lineTo(-s * 0.9f, -s * 1.25f); tempPath.lineTo(-s * 0.55f, -s * 0.2f)
                tempPath.lineTo(-s * 1.25f, 0f); tempPath.lineTo(-s * 0.55f, s * 0.2f)
                tempPath.lineTo(-s * 0.9f, s * 1.25f); tempPath.lineTo(-s * 0.2f, s * 0.35f); tempPath.close()
                canvas.drawPath(tempPath, fillPaint)
            }
            MapVehicleType.SHIP -> {
                canvas.rotate(angleDeg); val s = 13f * scale
                tempPath.reset()
                tempPath.moveTo(s * 1.3f, 0f); tempPath.lineTo(s * 0.4f, -s * 0.6f)
                tempPath.lineTo(-s * 1.1f, -s * 0.55f); tempPath.lineTo(-s * 1.1f, s * 0.55f); tempPath.lineTo(s * 0.4f, s * 0.6f); tempPath.close()
                canvas.drawPath(tempPath, fillPaint)
            }
            MapVehicleType.TRAIN -> {
                canvas.rotate(angleDeg); val s = 11f * scale
                canvas.drawRoundRect(RectF(-s * 1.3f, -s * 0.6f, s * 1.3f, s * 0.6f), 4f * scale, 4f * scale, fillPaint)
            }
            MapVehicleType.NONE -> Unit
        }
        canvas.restore()
    }

    private fun drawEvidenceBoard(canvas: Canvas, data: EvidenceBoardData, transform: ResolvedTransform, clipTimeMs: Long, canvasW: Int, canvasH: Int) {
        val scaleRatio = (canvasW / 1080f).coerceAtLeast(0.45f)
        canvas.drawColor(data.backgroundColorArgb.toInt())
        fillPaint.reset()
        fillPaint.shader = RadialGradient(
            canvasW * 0.5f, canvasH * 0.45f, canvasW * 0.85f,
            intArrayOf(0x28FFFFFF, 0x00000000, 0x552B1E12),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, canvasW.toFloat(), canvasH.toFloat(), fillPaint)
        fillPaint.shader = null

        canvas.save()
        canvas.translate(canvasW * 0.5f, canvasH * 0.5f)
        canvas.scale(transform.cameraZoom, transform.cameraZoom)
        canvas.translate(-canvasW * transform.cameraX, -canvasH * transform.cameraY)

        val itemMap = data.items.associateBy { it.id }
        for (conn in data.connections) {
            if (clipTimeMs < conn.startDrawAtMs) continue
            val from = itemMap[conn.fromItemId] ?: continue
            val to = itemMap[conn.toItemId] ?: continue
            val p = ((clipTimeMs - conn.startDrawAtMs).toFloat() / conn.drawDurationMs.coerceAtLeast(100L)).coerceIn(0f, 1f)
            val fx = from.x * canvasW; val fy = from.y * canvasH - from.height * canvasH * 0.38f
            val tx = to.x * canvasW; val ty = to.y * canvasH - to.height * canvasH * 0.38f
            tempPath.reset(); tempPath.moveTo(fx, fy); tempPath.quadTo((fx + tx) / 2f, (fy + ty) / 2f + 28f * scaleRatio, tx, ty)
            val pm = PathMeasure(tempPath, false)
            val partial = Path(); pm.getSegment(0f, pm.length * p, partial, true)
            strokePaint.reset(); strokePaint.isAntiAlias = true; strokePaint.style = Paint.Style.STROKE
            strokePaint.color = conn.colorArgb.toInt(); strokePaint.strokeWidth = 4.5f * scaleRatio
            canvas.drawPath(partial, strokePaint)
        }

        for (item in data.items) {
            if (clipTimeMs < item.appearAtMs) continue
            val appear = AnimationEvaluator.ease(((clipTimeMs - item.appearAtMs) / 380f).coerceIn(0f, 1f), EasingType.EASE_OUT)
            val iw = item.width * canvasW; val ih = item.height * canvasH
            canvas.save()
            canvas.translate(item.x * canvasW, item.y * canvasH)
            canvas.rotate(item.rotationDeg)
            canvas.scale(0.85f + 0.15f * appear, 0.85f + 0.15f * appear)
            val cardRect = RectF(-iw / 2f, -ih / 2f, iw / 2f, ih / 2f)
            fillPaint.reset(); fillPaint.color = 0x55000000
            canvas.drawRoundRect(RectF(cardRect.left + 6f, cardRect.top + 8f, cardRect.right + 6f, cardRect.bottom + 8f), 6f, 6f, fillPaint)
            fillPaint.color = when (item.kind) {
                EvidenceItemKind.PHOTO -> Color.WHITE
                EvidenceItemKind.DOCUMENT -> 0xFFFBF8EE.toInt()
                EvidenceItemKind.TEXT_NOTE -> item.accentColorArgb.toInt()
                EvidenceItemKind.LOCATION_CARD -> 0xFFE6F6F4.toInt()
                EvidenceItemKind.DATE_LABEL -> 0xFF202124.toInt()
            }
            canvas.drawRoundRect(cardRect, 6f * scaleRatio, 6f * scaleRatio, fillPaint)
            val itemMediaUri = item.mediaUri
            if (item.kind == EvidenceItemKind.PHOTO && itemMediaUri != null) {
                loadImageBitmap(itemMediaUri, iw.toInt(), ih.toInt())?.let { bmp ->
                    canvas.drawBitmap(bmp, null, RectF(cardRect.left + 10f, cardRect.top + 10f, cardRect.right - 10f, cardRect.bottom - 36f * scaleRatio), fillPaint)
                }
            }
            textPaint.reset(); textPaint.isAntiAlias = true; textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textPaint.textSize = (15f * scaleRatio).coerceIn(12f, 28f)
            textPaint.color = if (item.kind == EvidenceItemKind.DATE_LABEL) Color.WHITE else 0xFF202124.toInt()
            canvas.drawText(item.title, 0f, if (item.kind == EvidenceItemKind.PHOTO) cardRect.bottom - 14f * scaleRatio else -4f * scaleRatio, textPaint)
            if (item.subtitle.isNotBlank() && item.kind != EvidenceItemKind.PHOTO) {
                textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textPaint.textSize = (12f * scaleRatio).coerceIn(10f, 20f)
                textPaint.color = if (item.kind == EvidenceItemKind.DATE_LABEL) 0xFFE0E4EB.toInt() else 0xFF5F6368.toInt()
                canvas.drawText(item.subtitle.take(36), 0f, 18f * scaleRatio, textPaint)
            }
            if (item.hasPin) {
                fillPaint.color = item.pinColorArgb.toInt(); canvas.drawCircle(0f, cardRect.top + 10f * scaleRatio, 8f * scaleRatio, fillPaint)
                fillPaint.color = 0x66FFFFFF; canvas.drawCircle(-2f * scaleRatio, cardRect.top + 8f * scaleRatio, 3f * scaleRatio, fillPaint)
            }
            canvas.restore()
        }
        canvas.restore()
    }

    private fun drawChronology(canvas: Canvas, data: ChronologyData, clipTimeMs: Long, durationMs: Long, canvasW: Int, canvasH: Int) {
        val scaleRatio = (canvasW / 1080f).coerceAtLeast(0.45f)
        canvas.drawColor(data.backgroundColorArgb.toInt())
        if (data.events.isEmpty()) return
        val progress = (clipTimeMs.toFloat() / (durationMs * 0.85f).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val count = data.events.size
        if (data.layout == ChronologyLayout.HORIZONTAL) {
            val lineY = canvasH * 0.52f; val marginX = canvasW * 0.1f; val spanW = canvasW - marginX * 2f
            strokePaint.reset(); strokePaint.color = data.lineColorArgb.toInt(); strokePaint.strokeWidth = 6f * scaleRatio; strokePaint.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(marginX, lineY, marginX + spanW * progress, lineY, strokePaint)
            data.events.forEachIndexed { idx, event ->
                val threshold = if (count <= 1) 0f else idx.toFloat() / count
                if (progress < threshold) return@forEachIndexed
                val appear = ((progress - threshold) * count).coerceIn(0f, 1f)
                val x = if (count == 1) canvasW * 0.5f else marginX + spanW * (idx.toFloat() / (count - 1))
                val above = idx % 2 == 0
                fillPaint.reset(); fillPaint.color = event.accentColorArgb.toInt()
                val nodeR = (if (event.isHighlighted) 18f else 12f) * scaleRatio * appear
                canvas.drawCircle(x, lineY, nodeR, fillPaint); fillPaint.color = Color.WHITE; canvas.drawCircle(x, lineY, nodeR * 0.4f, fillPaint)
                val dateY = if (above) lineY - 36f * scaleRatio else lineY + 48f * scaleRatio
                val titleY = if (above) lineY - 68f * scaleRatio else lineY + 78f * scaleRatio
                textPaint.reset(); textPaint.isAntiAlias = true; textPaint.textAlign = Paint.Align.CENTER
                textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textPaint.textSize = 26f * scaleRatio; textPaint.color = event.accentColorArgb.toInt(); textPaint.alpha = (255 * appear).toInt().coerceIn(0, 255)
                canvas.drawText(event.dateLabel, x, dateY, textPaint)
                textPaint.textSize = 18f * scaleRatio; textPaint.color = data.textColorArgb.toInt()
                canvas.drawText(event.title, x, titleY, textPaint)
                if (event.statistic.isNotBlank()) {
                    textPaint.textSize = 14f * scaleRatio; textPaint.color = 0xFF747B87.toInt()
                    canvas.drawText(event.statistic, x, titleY + if (above) -24f * scaleRatio else 24f * scaleRatio, textPaint)
                }
            }
        } else {
            val lineX = canvasW * 0.24f; val marginY = canvasH * 0.14f; val spanH = canvasH - marginY * 2f
            strokePaint.reset(); strokePaint.color = data.lineColorArgb.toInt(); strokePaint.strokeWidth = 6f * scaleRatio
            canvas.drawLine(lineX, marginY, lineX, marginY + spanH * progress, strokePaint)
            data.events.forEachIndexed { idx, event ->
                val threshold = if (count <= 1) 0f else idx.toFloat() / count
                if (progress < threshold) return@forEachIndexed
                val appear = ((progress - threshold) * count).coerceIn(0f, 1f)
                val y = if (count == 1) canvasH * 0.5f else marginY + spanH * (idx.toFloat() / (count - 1))
                fillPaint.reset(); fillPaint.color = event.accentColorArgb.toInt()
                canvas.drawCircle(lineX, y, (if (event.isHighlighted) 16f else 11f) * scaleRatio * appear, fillPaint)
                textPaint.reset(); textPaint.isAntiAlias = true; textPaint.textAlign = Paint.Align.RIGHT
                textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textPaint.textSize = 24f * scaleRatio; textPaint.color = event.accentColorArgb.toInt(); textPaint.alpha = (255 * appear).toInt().coerceIn(0, 255)
                canvas.drawText(event.dateLabel, lineX - 28f * scaleRatio, y + 8f * scaleRatio, textPaint)
                textPaint.textAlign = Paint.Align.LEFT; textPaint.color = data.textColorArgb.toInt(); textPaint.textSize = 22f * scaleRatio
                canvas.drawText(event.title, lineX + 34f * scaleRatio, y + 2f * scaleRatio, textPaint)
                if (event.description.isNotBlank()) {
                    textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                    textPaint.textSize = 15f * scaleRatio; textPaint.color = 0xFF747B87.toInt()
                    canvas.drawText(event.description.take(56), lineX + 34f * scaleRatio, y + 26f * scaleRatio, textPaint)
                }
            }
        }
    }

    private fun drawSubtitles(canvas: Canvas, data: SubtitleTrackData, absoluteTimeMs: Long, canvasW: Int, canvasH: Int) {
        val cue = data.cues.firstOrNull { absoluteTimeMs in it.startMs..it.endMs } ?: return
        val style = data.style
        val scaleRatio = (canvasW / 1080f).coerceAtLeast(0.45f)
        val maxW = (canvasW * 0.86f).toInt().coerceAtLeast(100)
        textPaint.reset(); textPaint.isAntiAlias = true
        textPaint.textSize = style.fontSizeSp * scaleRatio * 1.4f
        textPaint.typeface = Typeface.create(style.fontFamily, Typeface.BOLD)
        textPaint.color = style.textColorArgb.toInt()
        val layout = StaticLayout.Builder.obtain(cue.text, 0, cue.text.length, textPaint, maxW).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        val tightW = (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: maxW.toFloat()
        val padX = 24f * scaleRatio; val padY = 12f * scaleRatio
        val bottomY = canvasH * (1f - style.bottomMarginFraction)
        val topY = bottomY - layout.height - padY * 2f
        fillPaint.reset(); fillPaint.isAntiAlias = true; fillPaint.color = style.backgroundColorArgb.toInt()
        canvas.drawRoundRect(RectF(canvasW / 2f - tightW / 2f - padX, topY, canvasW / 2f + tightW / 2f + padX, bottomY), 12f * scaleRatio, 12f * scaleRatio, fillPaint)
        canvas.save(); canvas.translate((canvasW - maxW) / 2f, topY + padY)
        if (style.outlineWidthPx > 0f) {
            textPaint.style = Paint.Style.STROKE; textPaint.strokeWidth = style.outlineWidthPx * scaleRatio
            textPaint.color = style.outlineColorArgb.toInt(); layout.draw(canvas)
            textPaint.style = Paint.Style.FILL; textPaint.color = style.textColorArgb.toInt()
        }
        layout.draw(canvas); canvas.restore()
    }

    private fun drawVignetteOverlay(canvas: Canvas, w: Int, h: Int, intensity: Float) {
        fillPaint.reset()
        fillPaint.shader = RadialGradient(
            w / 2f, h / 2f, maxOf(w, h) * 0.72f,
            intArrayOf(0x00000000, Color.argb((intensity * 210).toInt().coerceIn(0, 230), 0, 0, 0)),
            floatArrayOf(0.42f, 1.0f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
        fillPaint.shader = null
    }

    private fun drawFilmGrainOverlay(canvas: Canvas, w: Int, h: Int, intensity: Float, seedMs: Long) {
        val rng = Random(seedMs / 40L)
        val count = (intensity * 220).toInt().coerceIn(20, 280)
        fillPaint.reset()
        for (i in 0 until count) {
            val bright = rng.nextBoolean()
            fillPaint.color = if (bright) Color.argb((intensity * 55).toInt().coerceIn(8, 80), 255, 255, 255)
            else Color.argb((intensity * 55).toInt().coerceIn(8, 80), 0, 0, 0)
            val rx = rng.nextFloat() * w; val ry = rng.nextFloat() * h
            canvas.drawRect(rx, ry, rx + 2.5f, ry + 2.5f, fillPaint)
        }
    }

    private fun drawRgbSplitOverlay(canvas: Canvas, bmp: Bitmap, dst: RectF, canvasW: Int, canvasH: Int, intensity: Float, transform: ResolvedTransform) {
        val shift = intensity * canvasW * 0.025f
        canvas.save()
        canvas.translate(canvasW * transform.positionX, canvasH * transform.positionY)
        canvas.rotate(transform.rotationDeg)
        canvas.scale(transform.scaleX, transform.scaleY)
        val src = Rect(0, 0, bmp.width, bmp.height)
        fillPaint.reset()
        fillPaint.xfermode = screenXfer
        fillPaint.alpha = (intensity * 105).toInt().coerceIn(20, 125)
        fillPaint.colorFilter = ColorMatrixColorFilter(
            ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
        )
        canvas.drawBitmap(bmp, src, RectF(dst.left + shift, dst.top, dst.right + shift, dst.bottom), fillPaint)
        fillPaint.colorFilter = ColorMatrixColorFilter(
            ColorMatrix(floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0.85f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
        )
        canvas.drawBitmap(bmp, src, RectF(dst.left - shift, dst.top, dst.right - shift, dst.bottom), fillPaint)
        fillPaint.xfermode = null; fillPaint.colorFilter = null
        canvas.restore()
    }

    private fun drawGlitchOverlay(canvas: Canvas, w: Int, h: Int, intensity: Float, timeMs: Long) {
        val rng = Random(timeMs / 65L)
        val bars = (intensity * 10).toInt().coerceIn(2, 12)
        fillPaint.reset()
        for (i in 0 until bars) {
            val y = rng.nextFloat() * h
            val bh = (4f + rng.nextFloat() * 18f) * intensity.coerceAtLeast(0.3f)
            val xOff = (rng.nextFloat() - 0.5f) * w * 0.25f
            val color = when (i % 3) {
                0 -> Color.argb((intensity * 115).toInt().coerceIn(20, 140), 255, 42, 95)
                1 -> Color.argb((intensity * 105).toInt().coerceIn(20, 130), 0, 238, 255)
                else -> Color.argb((intensity * 90).toInt().coerceIn(15, 110), 255, 255, 255)
            }
            fillPaint.color = color
            canvas.drawRect(xOff.coerceAtLeast(0f), y, (w + xOff).coerceAtMost(w.toFloat()), y + bh, fillPaint)
        }
    }

    private fun drawVhsOverlay(canvas: Canvas, w: Int, h: Int, intensity: Float, timeMs: Long) {
        // Horizontal CRT scanlines
        strokePaint.reset(); strokePaint.strokeWidth = 1.5f
        strokePaint.color = Color.argb((intensity * 65).toInt().coerceIn(10, 80), 0, 0, 0)
        var y = 0f
        while (y < h) {
            canvas.drawLine(0f, y, w.toFloat(), y, strokePaint)
            y += 6f
        }
        // Moving VHS tracking noise bar
        val rollY = ((timeMs % 2800L) / 2800f) * h
        fillPaint.reset()
        fillPaint.shader = LinearGradient(
            0f, rollY - 24f, 0f, rollY + 24f,
            intArrayOf(0x00FFFFFF, Color.argb((intensity * 85).toInt(), 255, 250, 235), 0x00FFFFFF),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, rollY - 24f, w.toFloat(), rollY + 24f, fillPaint)
        fillPaint.shader = null
        // Warm analog bleed tint
        fillPaint.color = Color.argb((intensity * 26).toInt(), 240, 175, 110)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
    }

    private fun drawFilmScratchOverlay(canvas: Canvas, w: Int, h: Int, intensity: Float, timeMs: Long) {
        val rng = Random(timeMs / 90L)
        // Subtle projector flicker
        if (rng.nextFloat() < 0.35f) {
            fillPaint.reset()
            fillPaint.color = Color.argb((intensity * rng.nextFloat() * 32f).toInt(), 255, 245, 220)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
        }
        // Vertical scratches
        strokePaint.reset(); strokePaint.strokeWidth = 1.6f
        val scratchCount = (intensity * 4).toInt().coerceIn(1, 5)
        for (i in 0 until scratchCount) {
            val sx = rng.nextFloat() * w
            strokePaint.color = Color.argb((intensity * 90).toInt().coerceIn(15, 120), 255, 248, 225)
            canvas.drawLine(sx, rng.nextFloat() * h * 0.2f, sx + (rng.nextFloat() - 0.5f) * 8f, h.toFloat(), strokePaint)
        }
        // Dust specks
        fillPaint.reset()
        repeat((intensity * 18).toInt().coerceIn(3, 24)) {
            fillPaint.color = Color.argb((intensity * 90).toInt(), 30, 26, 20)
            canvas.drawCircle(rng.nextFloat() * w, rng.nextFloat() * h, 1.5f + rng.nextFloat() * 2.5f, fillPaint)
        }
    }

    private fun drawCinematicBars(canvas: Canvas, w: Int, h: Int, intensity: Float) {
        val barH = h * 0.11f * intensity.coerceIn(0f, 1f)
        fillPaint.reset(); fillPaint.color = Color.BLACK
        canvas.drawRect(0f, 0f, w.toFloat(), barH, fillPaint)
        canvas.drawRect(0f, h - barH, w.toFloat(), h.toFloat(), fillPaint)
    }

    private fun drawParticlesOverlay(canvas: Canvas, w: Int, h: Int, intensity: Float, timeMs: Long) {
        val rng = Random(4242)
        val count = (intensity * 36).toInt().coerceIn(8, 42)
        val tSec = timeMs / 1000f
        fillPaint.reset()
        for (i in 0 until count) {
            val baseX = rng.nextFloat()
            val baseY = rng.nextFloat()
            val speed = 0.025f + rng.nextFloat() * 0.06f
            val r = (2f + rng.nextFloat() * 7f) * (w / 720f).coerceAtLeast(0.6f)
            val px = ((baseX + sin(tSec * speed * 6f + i) * 0.03f) * w).coerceIn(0f, w.toFloat())
            val py = (((baseY - tSec * speed) % 1f + 1f) % 1f) * h
            val alpha = (intensity * (45 + rng.nextInt(95))).toInt().coerceIn(15, 165)
            fillPaint.color = if (i % 3 == 0) Color.argb(alpha, 255, 224, 150) else Color.argb(alpha, 255, 255, 255)
            canvas.drawCircle(px, py, r, fillPaint)
        }
    }

    private fun drawLightLeakOverlay(canvas: Canvas, w: Int, h: Int, intensity: Float, timeMs: Long) {
        val phase = (timeMs % 4200L) / 4200f
        val lx = w * (0.12f + 0.76f * sin(phase * PI).toFloat())
        val ly = h * (0.18f + 0.28f * cos(phase * PI * 2.0).toFloat())
        fillPaint.reset()
        fillPaint.xfermode = screenXfer
        fillPaint.shader = RadialGradient(
            lx, ly, maxOf(w, h) * 0.58f,
            intArrayOf(
                Color.argb((intensity * 175).toInt().coerceIn(0, 210), 255, 148, 64),
                Color.argb((intensity * 105).toInt().coerceIn(0, 140), 232, 62, 140),
                0x00000000
            ),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
        fillPaint.shader = null
        fillPaint.xfermode = null
    }

    private fun drawMissingMediaPlaceholder(canvas: Canvas, w: Int, h: Int, message: String) {
        fillPaint.reset(); fillPaint.color = 0xFF232732.toInt()
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
        textPaint.reset(); textPaint.isAntiAlias = true; textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = (w / 32f).coerceIn(18f, 36f); textPaint.color = 0xFFD0D5DD.toInt()
        message.lines().forEachIndexed { i, line -> canvas.drawText(line, w / 2f, h / 2f + i * textPaint.textSize * 1.35f, textPaint) }
    }

    private fun drawSafeAreaGuides(canvas: Canvas, w: Int, h: Int) {
        strokePaint.reset(); strokePaint.color = 0x66FFFFFF; strokePaint.strokeWidth = 1.5f
        strokePaint.pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
        canvas.drawRect(w * 0.05f, h * 0.05f, w * 0.95f, h * 0.95f, strokePaint)
        canvas.drawRect(w * 0.10f, h * 0.10f, w * 0.90f, h * 0.90f, strokePaint)
        strokePaint.pathEffect = null
    }

    private data class TransitionEval(
        val alphaMultiplier: Float = 1f,
        val scaleMultiplier: Float = 1f,
        val slideOffsetFraction: Float = 0f,
        val circleMaskFraction: Float = 1f,
        val fadeOverlayColor: Int? = null,
        val fadeOverlayAlpha: Float = 0f,
        val extraBlurPx: Float = 0f,
        val glitchIntensity: Float = 0f
    )

    private fun evaluateTransition(clip: TimelineClip, clipTimeMs: Long): TransitionEval {
        clip.transitionIn?.let { spec ->
            val dur = spec.durationMs.coerceIn(1L, clip.durationMs.coerceAtLeast(1L))
            if (clipTimeMs < dur) {
                val u = AnimationEvaluator.ease(clipTimeMs.toFloat() / dur.toFloat(), spec.easing)
                return when (spec.type) {
                    TransitionType.CROSS_DISSOLVE -> TransitionEval(alphaMultiplier = u)
                    TransitionType.BLUR -> TransitionEval(alphaMultiplier = (u * 1.25f).coerceAtMost(1f), extraBlurPx = (1f - u) * 16f)
                    TransitionType.FADE_TO_BLACK -> TransitionEval(fadeOverlayColor = Color.BLACK, fadeOverlayAlpha = 1f - u)
                    TransitionType.FADE_TO_WHITE -> TransitionEval(fadeOverlayColor = Color.WHITE, fadeOverlayAlpha = 1f - u)
                    TransitionType.ZOOM -> TransitionEval(alphaMultiplier = u, scaleMultiplier = 1.25f - 0.25f * u)
                    TransitionType.SLIDE -> TransitionEval(slideOffsetFraction = 1f - u)
                    TransitionType.WIPE_LEFT, TransitionType.WIPE_RIGHT -> TransitionEval(alphaMultiplier = u, slideOffsetFraction = if (spec.type == TransitionType.WIPE_LEFT) 1f - u else -(1f - u))
                    TransitionType.MASK_CIRCLE -> TransitionEval(circleMaskFraction = u)
                    TransitionType.GLITCH_CUT -> TransitionEval(alphaMultiplier = (u * 1.5f).coerceAtMost(1f), glitchIntensity = 1f - u)
                    TransitionType.LIGHT_FLASH -> TransitionEval(fadeOverlayColor = 0xFFFFF4D6.toInt(), fadeOverlayAlpha = (1f - u).pow(1.4f))
                }
            }
        }
        clip.transitionOut?.let { spec ->
            val dur = spec.durationMs.coerceIn(1L, clip.durationMs.coerceAtLeast(1L))
            val outStart = (clip.durationMs - dur).coerceAtLeast(0L)
            if (clipTimeMs > outStart) {
                val u = AnimationEvaluator.ease((clipTimeMs - outStart).toFloat() / dur.toFloat(), spec.easing)
                return when (spec.type) {
                    TransitionType.CROSS_DISSOLVE -> TransitionEval(alphaMultiplier = 1f - u)
                    TransitionType.BLUR -> TransitionEval(alphaMultiplier = 1f - u * 0.85f, extraBlurPx = u * 16f)
                    TransitionType.FADE_TO_BLACK -> TransitionEval(fadeOverlayColor = Color.BLACK, fadeOverlayAlpha = u)
                    TransitionType.FADE_TO_WHITE -> TransitionEval(fadeOverlayColor = Color.WHITE, fadeOverlayAlpha = u)
                    TransitionType.ZOOM -> TransitionEval(alphaMultiplier = 1f - u, scaleMultiplier = 1f + 0.2f * u)
                    TransitionType.SLIDE -> TransitionEval(slideOffsetFraction = -u)
                    TransitionType.WIPE_LEFT, TransitionType.WIPE_RIGHT -> TransitionEval(alphaMultiplier = 1f - u)
                    TransitionType.MASK_CIRCLE -> TransitionEval(circleMaskFraction = 1f - u)
                    TransitionType.GLITCH_CUT -> TransitionEval(alphaMultiplier = 1f - u * 0.6f, glitchIntensity = u)
                    TransitionType.LIGHT_FLASH -> TransitionEval(fadeOverlayColor = 0xFFFFF4D6.toInt(), fadeOverlayAlpha = u.pow(1.3f))
                }
            }
        }
        return TransitionEval()
    }

    private fun applyTransitionTransform(canvas: Canvas, state: TransitionEval, w: Int, h: Int) {
        if (state.slideOffsetFraction != 0f) canvas.translate(w * state.slideOffsetFraction, 0f)
        if (state.scaleMultiplier != 1f) canvas.scale(state.scaleMultiplier, state.scaleMultiplier, w / 2f, h / 2f)
        if (state.circleMaskFraction < 0.999f) {
            tempPath.reset()
            tempPath.addCircle(w / 2f, h / 2f, maxOf(w, h) * 0.72f * state.circleMaskFraction, Path.Direction.CW)
            canvas.clipPath(tempPath)
        }
    }

    private fun effectIntensity(effects: List<VisualEffect>, type: VisualEffectType, clipTimeMs: Long): Float {
        val fx = effects.firstOrNull { it.enabled && it.type == type } ?: return 0f
        return AnimationEvaluator.evaluateEffectIntensity(fx, clipTimeMs)
    }

    private fun buildColorMatrix(adj: PhotoAdjustments, effects: List<VisualEffect>, clipTimeMs: Long): ColorMatrix {
        val result = ColorMatrix()
        val satFx = effects.firstOrNull { it.enabled && it.type == VisualEffectType.SATURATION }
            ?.let { AnimationEvaluator.evaluateEffectIntensity(it, clipTimeMs) * 2f } ?: 1f
        val bwFx = effectIntensity(effects, VisualEffectType.BLACK_AND_WHITE, clipTimeMs)
        val sepiaFx = effectIntensity(effects, VisualEffectType.SEPIA, clipTimeMs)
        val brightFx = effects.firstOrNull { it.enabled && it.type == VisualEffectType.BRIGHTNESS }
            ?.let { (AnimationEvaluator.evaluateEffectIntensity(it, clipTimeMs) - 0.5f) * 0.8f } ?: 0f
        val contrastFx = effects.firstOrNull { it.enabled && it.type == VisualEffectType.CONTRAST }
            ?.let { 0.5f + AnimationEvaluator.evaluateEffectIntensity(it, clipTimeMs) } ?: 1f
        val gradeFx = effectIntensity(effects, VisualEffectType.COLOR_CORRECTION, clipTimeMs)
        val cinemaFx = effectIntensity(effects, VisualEffectType.CINEMATIC, clipTimeMs)

        val saturation = (adj.saturation * satFx) * (1f - maxOf(adj.grayscale, bwFx))
        result.setSaturation(saturation.coerceIn(0f, 3f))

        val sepiaAmt = maxOf(adj.sepia, sepiaFx)
        if (sepiaAmt > 0.01f) {
            val sepia = ColorMatrix(
                floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            val blended = FloatArray(20)
            val base = result.array
            for (i in 0..19) blended[i] = base[i] * (1f - sepiaAmt) + sepia.array[i] * sepiaAmt
            result.set(blended)
        }

        val c = adj.contrast * contrastFx * (1f + cinemaFx * 0.18f)
        val b = (adj.brightness + brightFx) * 255f + (1f - c) * 128f
        val rgb = effects.firstOrNull { it.enabled && it.type == VisualEffectType.RGB_BALANCE }
        val rGain = adj.redGain * (rgb?.red ?: 1f) * (1f + gradeFx * 0.12f + cinemaFx * 0.09f)
        val gGain = adj.greenGain * (rgb?.green ?: 1f) * (1f + gradeFx * 0.02f)
        val bGain = adj.blueGain * (rgb?.blue ?: 1f) * (1f - gradeFx * 0.06f + cinemaFx * 0.14f)

        val bc = ColorMatrix(
            floatArrayOf(
                c * rGain, 0f, 0f, 0f, b,
                0f, c * gGain, 0f, 0f, b,
                0f, 0f, c * bGain, 0f, b,
                0f, 0f, 0f, 1f, 0f
            )
        )
        result.postConcat(bc)
        return result
    }

    private fun fastDownscaleBlur(src: Bitmap, radius: Float): Bitmap {
        val scale = (1f / (1f + radius * 0.45f)).coerceIn(0.06f, 0.8f)
        val sw = (src.width * scale).toInt().coerceAtLeast(8)
        val sh = (src.height * scale).toInt().coerceAtLeast(8)
        return Bitmap.createScaledBitmap(src, sw, sh, true)
    }

    private fun loadImageBitmap(pathOrUri: String, targetW: Int, targetH: Int): Bitmap? {
        imageCache.get(pathOrUri)?.let { if (!it.isRecycled) return it }
        return runCatching {
            val file = File(pathOrUri.removePrefix("file://"))
            val decoded = if (file.exists()) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, targetW, targetH)
                BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            } else {
                val uri = Uri.parse(pathOrUri)
                context.contentResolver.openInputStream(uri)?.use { stream -> BitmapFactory.decodeStream(stream) }
            }
            decoded?.also { imageCache.put(pathOrUri, it) }
        }.getOrNull()
    }

    private fun fetchVideoFrame(pathOrUri: String, timeMs: Long): Bitmap? {
        return runCatching {
            val mmr = retrieverPool.getOrPut(pathOrUri) {
                MediaMetadataRetriever().apply {
                    if (pathOrUri.startsWith("content://") || pathOrUri.startsWith("file://")) {
                        setDataSource(context, Uri.parse(pathOrUri))
                    } else {
                        setDataSource(pathOrUri)
                    }
                }
            }
            mmr.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.getFrameAtTime(0L)
        }.getOrNull()
    }

    private fun computeInSampleSize(w: Int, h: Int, reqW: Int, reqH: Int): Int {
        var inSample = 1
        while (w / inSample > reqW * 2 && h / inSample > reqH * 2) inSample *= 2
        return inSample
    }

    private fun lonToWorldX(lon: Double, mapScale: Double): Double = ((lon + 180.0) / 360.0) * mapScale
    private fun latToWorldY(lat: Double, mapScale: Double): Double {
        val clamped = lat.coerceIn(-85.0511, 85.0511)
        val rad = clamped * PI / 180.0
        return ((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0) * mapScale
    }

    fun release() {
        retrieverPool.values.forEach { runCatching { it.release() } }
        retrieverPool.clear()
        fontCache.clear()
        imageCache.evictAll()
        videoFrameCache.evictAll()
        processedBitmapCache.evictAll()
    }
}
