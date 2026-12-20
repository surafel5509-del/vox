package com.voxmotion.feature.editor

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.model.AnimationPreset
import com.voxmotion.core.model.StickerKind
import com.voxmotion.core.model.TransitionType
import com.voxmotion.core.model.VisualEffectType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * CapCut-style animated live preview cards for Effects, Transitions, Animation Presets, and Stickers.
 * Every card visibly animates so the editor immediately sees the look and motion before applying.
 */
@Composable
fun AnimatedEffectPreviewCard(
    effectType: VisualEffectType,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val inf = rememberInfiniteTransition(label = "fx_${effectType.name}")
    val t by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "t"
    )
    Column(
        modifier = modifier
            .width(78.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) VoxColors.AccentPrimarySoft else VoxColors.BackgroundSecondary)
            .border(if (isActive) 1.5.dp else 1.dp, if (isActive) VoxColors.AccentPrimary else VoxColors.Border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(width = 70.dp, height = 46.dp).clip(RoundedCornerShape(7.dp))) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width; val h = size.height
                // Base miniature documentary scene gradient
                drawRect(Brush.linearGradient(listOf(Color(0xFF1F2B44), Color(0xFF3A5A8C), Color(0xFFC4925A))))
                drawCircle(Color(0xFFFFD89B), radius = h * 0.22f, center = Offset(w * 0.72f, h * 0.32f))
                val hills = Path().apply {
                    moveTo(0f, h); lineTo(0f, h * 0.65f); lineTo(w * 0.3f, h * 0.48f)
                    lineTo(w * 0.6f, h * 0.66f); lineTo(w, h * 0.52f); lineTo(w, h); close()
                }
                drawPath(hills, Color(0xFF1A2230))

                when (effectType) {
                    VisualEffectType.GLITCH -> {
                        val yBar = (t * h * 1.3f) % h
                        drawRect(Color(0xAAFF2A5F), Offset(sin(t * 20f) * 6f, yBar), Size(w, 6f))
                        drawRect(Color(0xAA00EEFF), Offset(-cos(t * 18f) * 6f, (yBar + 18f) % h), Size(w, 4f))
                    }
                    VisualEffectType.RGB_SPLIT -> {
                        val shift = (sin(t * PI * 2).toFloat() * 5f)
                        drawCircle(Color(0x88FF2A5F), h * 0.2f, Offset(w * 0.5f + shift, h * 0.45f))
                        drawCircle(Color(0x8800EEFF), h * 0.2f, Offset(w * 0.5f - shift, h * 0.45f))
                    }
                    VisualEffectType.VHS -> {
                        var y = 0f
                        while (y < h) { drawLine(Color(0x55000000), Offset(0f, y), Offset(w, y), 1f); y += 4f }
                        drawRect(Color(0x88FFF6DD), Offset(0f, t * h), Size(w, 4f))
                    }
                    VisualEffectType.FILM_SCRATCH -> {
                        drawRect(Color(0x44A87E48))
                        val sx = ((t * 3.7f) % 1f) * w
                        drawLine(Color(0xBBFFF5DC), Offset(sx, 0f), Offset(sx + 2f, h), 1.4f)
                        drawCircle(Color(0xAA201A14), 2.5f, Offset(((t * 1.9f) % 1f) * w, h * 0.6f))
                    }
                    VisualEffectType.CINEMATIC -> {
                        drawRect(Color(0x4410465A))
                        drawRect(Color.Black, Offset.Zero, Size(w, h * 0.16f))
                        drawRect(Color.Black, Offset(0f, h * 0.84f), Size(w, h * 0.16f))
                    }
                    VisualEffectType.PARTICLES -> {
                        for (i in 0..7) {
                            val px = ((i * 0.13f + sin(t * PI * 2 + i).toFloat() * 0.04f) % 1f) * w
                            val py = (1f - ((t + i * 0.17f) % 1f)) * h
                            drawCircle(Color(0xDDFFE096), 2.2f + (i % 2), Offset(px, py))
                        }
                    }
                    VisualEffectType.LIGHT_LEAKS -> {
                        val lx = w * (0.15f + 0.7f * sin(t * PI).toFloat())
                        drawCircle(Brush.radialGradient(listOf(Color(0xEEFF9440), Color(0x88E83E8C), Color.Transparent), Offset(lx, h * 0.45f), w * 0.55f))
                    }
                    VisualEffectType.GLOW -> {
                        val pulse = 0.45f + 0.4f * sin(t * PI * 2).toFloat()
                        drawCircle(Color(0xFFFFF4D2).copy(alpha = pulse), h * 0.42f, Offset(w * 0.72f, h * 0.32f))
                    }
                    VisualEffectType.VIGNETTE -> {
                        drawCircle(Brush.radialGradient(listOf(Color.Transparent, Color(0xCC000000)), Offset(w / 2f, h / 2f), w * 0.7f))
                    }
                    VisualEffectType.SEPIA -> drawRect(Color(0x77A87E48))
                    VisualEffectType.BLACK_AND_WHITE -> drawRect(Color(0x883A3A3A))
                    VisualEffectType.GAUSSIAN_BLUR -> {
                        drawCircle(Color(0x55FFFFFF), h * 0.35f, Offset(w * 0.5f, h * 0.5f))
                        drawRect(Color(0x443A5A8C))
                    }
                    VisualEffectType.MOTION_BLUR -> {
                        val dx = (sin(t * PI * 2).toFloat() * 10f)
                        for (i in 1..3) drawCircle(Color(0x55FFD89B), h * 0.18f, Offset(w * 0.5f + dx * i * 0.4f, h * 0.45f))
                    }
                    VisualEffectType.SHARPEN -> {
                        drawRect(Color.White.copy(alpha = 0.12f))
                        drawLine(Color.White, Offset(w * 0.2f, h * 0.5f), Offset(w * 0.8f, h * 0.5f), 2f)
                    }
                    VisualEffectType.DROP_SHADOW -> {
                        drawRoundRect(Color(0xAA000000), Offset(w * 0.32f + 4f, h * 0.26f + 4f), Size(w * 0.42f, h * 0.48f), CornerRadius(4f))
                        drawRoundRect(Color.White, Offset(w * 0.32f, h * 0.26f), Size(w * 0.42f, h * 0.48f), CornerRadius(4f))
                    }
                    VisualEffectType.FILM_GRAIN -> {
                        for (i in 0..16) {
                            val gx = (((i * 37 + (t * 20).toInt() * 13) % 100) / 100f) * w
                            val gy = (((i * 53 + (t * 20).toInt() * 7) % 100) / 100f) * h
                            drawRect(if (i % 2 == 0) Color(0x88FFFFFF) else Color(0x88000000), Offset(gx, gy), Size(2f, 2f))
                        }
                    }
                    VisualEffectType.COLOR_CORRECTION, VisualEffectType.RGB_BALANCE -> {
                        drawRect(Brush.horizontalGradient(listOf(Color(0x66FF5E62), Color(0x4400C6FF))))
                    }
                    else -> {
                        val a = 0.2f + 0.35f * sin(t * PI * 2).toFloat()
                        drawRect(Color.White.copy(alpha = a.coerceIn(0.05f, 0.55f)))
                    }
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            effectType.label,
            fontSize = 10.sp,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
            color = if (isActive) VoxColors.AccentPrimary else VoxColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AnimatedTransitionPreviewCard(
    type: TransitionType,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val inf = rememberInfiniteTransition(label = "tr_${type.name}")
    val p by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "p"
    )
    Column(
        modifier = Modifier
            .width(78.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) VoxColors.AccentPrimarySoft else VoxColors.BackgroundSecondary)
            .border(if (isActive) 1.5.dp else 1.dp, if (isActive) VoxColors.AccentPrimary else VoxColors.Border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(width = 70.dp, height = 42.dp).clip(RoundedCornerShape(7.dp))) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width; val h = size.height
                // Clip A
                drawRect(VoxColors.AccentPrimary)
                // Clip B revealed by transition curve
                when (type) {
                    TransitionType.CROSS_DISSOLVE -> drawRect(VoxColors.AccentSecondary.copy(alpha = p))
                    TransitionType.FADE_TO_BLACK -> drawRect(if (p < 0.5f) Color.Black.copy(alpha = p * 2f) else VoxColors.AccentSecondary)
                    TransitionType.FADE_TO_WHITE -> drawRect(if (p < 0.5f) Color.White.copy(alpha = p * 2f) else VoxColors.AccentSecondary)
                    TransitionType.SLIDE, TransitionType.WIPE_LEFT -> drawRect(VoxColors.AccentSecondary, Offset(w * (1f - p), 0f), Size(w * p, h))
                    TransitionType.WIPE_RIGHT -> drawRect(VoxColors.AccentSecondary, Offset.Zero, Size(w * p, h))
                    TransitionType.ZOOM -> {
                        val r = w * p
                        drawRect(VoxColors.AccentSecondary, Offset((w - r) / 2f, (h - h * p) / 2f), Size(r, h * p))
                    }
                    TransitionType.MASK_CIRCLE -> drawCircle(VoxColors.AccentSecondary, maxOf(w, h) * 0.72f * p, Offset(w / 2f, h / 2f))
                    TransitionType.BLUR -> drawRect(VoxColors.AccentSecondary.copy(alpha = (p * 0.9f).coerceIn(0.1f, 1f)))
                    TransitionType.GLITCH_CUT -> {
                        drawRect(VoxColors.AccentSecondary, Offset.Zero, Size(w * p, h))
                        drawRect(Color(0xCCFF2A5F), Offset(0f, h * p), Size(w, 4f))
                    }
                    TransitionType.LIGHT_FLASH -> {
                        drawRect(VoxColors.AccentSecondary.copy(alpha = p))
                        val flash = 1f - abs(p - 0.5f) * 2f
                        drawRect(Color(0xFFFFF4D6).copy(alpha = flash.coerceIn(0f, 1f)))
                    }
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            type.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() },
            fontSize = 9.5.sp,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
            color = if (isActive) VoxColors.AccentPrimary else VoxColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AnimatedMotionPresetCard(
    preset: AnimationPreset,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val inf = rememberInfiniteTransition(label = "ap_${preset.name}")
    val p by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "p"
    )
    Column(
        modifier = Modifier
            .width(74.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) VoxColors.AccentPrimarySoft else VoxColors.BackgroundSecondary)
            .border(if (isActive) 1.5.dp else 1.dp, if (isActive) VoxColors.AccentPrimary else VoxColors.Border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(width = 66.dp, height = 38.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF191C24))) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width; val h = size.height
                val dx = when (preset) {
                    AnimationPreset.SLIDE_IN -> (1f - p) * -w * 0.45f
                    AnimationPreset.SLIDE_OUT -> p * w * 0.45f
                    else -> 0f
                }
                val dy = when (preset) {
                    AnimationPreset.PARALLAX_REVEAL -> (1f - p) * h * 0.25f
                    else -> 0f
                }
                val sc = when (preset) {
                    AnimationPreset.POP_IN, AnimationPreset.ZOOM_IN, AnimationPreset.CAMERA_PUSH -> 0.55f + 0.45f * p
                    AnimationPreset.ZOOM_OUT, AnimationPreset.CAMERA_PULL -> 1.3f - 0.3f * p
                    AnimationPreset.SCALE_BOUNCE -> 0.6f + 0.5f * abs(sin(p * PI.toFloat() * 1.5f))
                    else -> 1f
                }
                val rot = if (preset == AnimationPreset.ROTATE_IN) (1f - p) * -45f else 0f
                val alpha = when (preset) {
                    AnimationPreset.FADE_IN, AnimationPreset.TRACKING_REVEAL -> p
                    AnimationPreset.FADE_OUT -> 1f - p
                    else -> 1f
                }
                translate(left = dx, top = dy) {
                    rotate(rot, pivot = Offset(w / 2f, h / 2f)) {
                        scale(sc, sc, pivot = Offset(w / 2f, h / 2f)) {
                            drawRoundRect(VoxColors.AccentPrimary.copy(alpha = alpha.coerceIn(0.1f, 1f)), Offset(w * 0.26f, h * 0.22f), Size(w * 0.48f, h * 0.56f), CornerRadius(5f))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            preset.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() },
            fontSize = 9.sp,
            color = if (isActive) VoxColors.AccentPrimary else VoxColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StickerPreviewCard(
    kind: StickerKind,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(74.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(VoxColors.BackgroundSecondary)
            .border(1.dp, VoxColors.Border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(modifier = Modifier.size(36.dp)) {
            val r = size.minDimension * 0.4f
            val c = Offset(size.width / 2f, size.height / 2f)
            when (kind) {
                StickerKind.CIRCLE_CALLOUT -> drawCircle(VoxColors.Warning, r, c, style = Stroke(4f))
                StickerKind.PULSE_ARROW -> {
                    drawLine(VoxColors.Danger, Offset(c.x - r, c.y), Offset(c.x + r * 0.7f, c.y), 4f)
                    drawLine(VoxColors.Danger, Offset(c.x + r * 0.7f, c.y), Offset(c.x + r * 0.1f, c.y - r * 0.5f), 4f)
                    drawLine(VoxColors.Danger, Offset(c.x + r * 0.7f, c.y), Offset(c.x + r * 0.1f, c.y + r * 0.5f), 4f)
                }
                StickerKind.REC_BADGE -> {
                    drawRoundRect(Color(0xFF14171E), Offset(c.x - r, c.y - r * 0.55f), Size(r * 2f, r * 1.1f), CornerRadius(6f))
                    drawCircle(Color(0xFFFF3B30), r * 0.25f, Offset(c.x - r * 0.45f, c.y))
                }
                StickerKind.CHECK_BADGE -> drawCircle(VoxColors.Success, r * 0.9f, c)
                StickerKind.CROSS_MARK -> {
                    drawLine(VoxColors.Danger, Offset(c.x - r * 0.6f, c.y - r * 0.6f), Offset(c.x + r * 0.6f, c.y + r * 0.6f), 4f)
                    drawLine(VoxColors.Danger, Offset(c.x + r * 0.6f, c.y - r * 0.6f), Offset(c.x - r * 0.6f, c.y + r * 0.6f), 4f)
                }
                StickerKind.ALERT_BADGE -> {
                    val p = Path().apply { moveTo(c.x, c.y - r); lineTo(c.x + r, c.y + r * 0.8f); lineTo(c.x - r, c.y + r * 0.8f); close() }
                    drawPath(p, VoxColors.Warning)
                }
                StickerKind.SPARKLE -> {
                    drawLine(VoxColors.AccentPrimary, Offset(c.x, c.y - r), Offset(c.x, c.y + r), 3f)
                    drawLine(VoxColors.AccentPrimary, Offset(c.x - r, c.y), Offset(c.x + r, c.y), 3f)
                }
                StickerKind.LOCATION_PIN -> drawCircle(VoxColors.TrackMap, r * 0.72f, Offset(c.x, c.y - r * 0.2f))
                StickerKind.STAR_BADGE -> drawCircle(Color(0xFFFFC107), r * 0.82f, c)
                StickerKind.LIGHTNING -> drawLine(Color(0xFFFF9800), Offset(c.x + r * 0.3f, c.y - r), Offset(c.x - r * 0.3f, c.y + r), 5f)
                StickerKind.PROGRESS_BAR -> {
                    drawRoundRect(VoxColors.Border, Offset(c.x - r, c.y - 4f), Size(r * 2f, 8f), CornerRadius(4f))
                    drawRoundRect(VoxColors.AccentPrimary, Offset(c.x - r, c.y - 4f), Size(r * 1.25f, 8f), CornerRadius(4f))
                }
                StickerKind.QUOTE_CARD -> drawRoundRect(VoxColors.AccentSecondary, Offset(c.x - r, c.y - r * 0.7f), Size(r * 2f, r * 1.4f), CornerRadius(6f))
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(kind.label, fontSize = 9.5.sp, color = VoxColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
