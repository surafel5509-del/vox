package com.voxmotion.feature.studios

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxmotion.core.design.VoxCard
import com.voxmotion.core.design.VoxColorSwatchRow
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.design.VoxLabeledSlider
import com.voxmotion.core.design.VoxPillBadge
import com.voxmotion.core.design.VoxPrimaryButton
import com.voxmotion.core.design.VoxRadii
import com.voxmotion.core.design.VoxSecondaryButton
import com.voxmotion.core.design.VoxSpacing
import com.voxmotion.core.design.VoxStudioTopBar
import com.voxmotion.core.model.AssetKind
import com.voxmotion.core.model.ChronologyData
import com.voxmotion.core.model.ChronologyEvent
import com.voxmotion.core.model.ChronologyLayout
import com.voxmotion.core.model.ClipPayload
import com.voxmotion.core.model.DocumentaryProject
import com.voxmotion.core.model.EvidenceBoardData
import com.voxmotion.core.model.EvidenceConnection
import com.voxmotion.core.model.EvidenceItem
import com.voxmotion.core.model.EvidenceItemKind
import com.voxmotion.core.model.GeoPoint
import com.voxmotion.core.model.MapCameraKeyframe
import com.voxmotion.core.model.MapPin
import com.voxmotion.core.model.MapRoute
import com.voxmotion.core.model.MapSceneData
import com.voxmotion.core.model.MapStyle
import com.voxmotion.core.model.MapVehicleType
import com.voxmotion.core.model.MaskKind
import com.voxmotion.core.model.MediaAsset
import com.voxmotion.core.model.PhotoAdjustments
import com.voxmotion.core.model.TextAlignMode
import com.voxmotion.core.model.TextAnimationStyle
import com.voxmotion.core.model.TextClipData
import com.voxmotion.core.model.TimelineClip
import com.voxmotion.core.model.TypographyPreset
import com.voxmotion.core.rendering.CompositionFrameRenderer
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint as OsmGeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

@Composable
private fun LivePreviewFrame(payload: ClipPayload, timeMs: Long, durationMs: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val renderer = remember { CompositionFrameRenderer(context) }
    DisposableEffect(Unit) { onDispose { renderer.release() } }
    val bmp = remember(payload, timeMs, durationMs) {
        val proj = DocumentaryProject(title = "Preview").let { base ->
            val track = base.tracks.first()
            base.copy(
                tracks = listOf(
                    track.copy(
                        clips = listOf(
                            TimelineClip(trackId = track.id, label = "Preview", startMs = 0L, durationMs = durationMs, payload = payload)
                        )
                    )
                )
            )
        }
        Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).also {
            renderer.renderFrame(AndroidCanvas(it), proj, timeMs, 640, 360, false, true, false)
        }
    }
    Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = "Studio Preview",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(VoxRadii.Md))
            .background(VoxColors.CanvasDark)
    )
}

/* -------------------------------------------------------------------------- */
/*                         1. DOCUMENTARY MAP STUDIO                          */
/* -------------------------------------------------------------------------- */
@Composable
fun MapStudioScreen(
    projectId: String,
    onBack: () -> Unit,
    viewModel: StudiosViewModel = hiltViewModel()
) {
    LaunchedEffect(projectId) {
        Configuration.getInstance().userAgentValue = "VoxMotionStudioAndroid/1.0"
        viewModel.loadProject(projectId)
    }
    val results by viewModel.searchResults.collectAsStateWithLifecycle()
    val searchErr by viewModel.searchError.collectAsStateWithLifecycle()

    var query by remember { mutableStateOf("") }
    var style by remember { mutableStateOf(MapStyle.EDITORIAL_LIGHT) }
    var vehicle by remember { mutableStateOf(MapVehicleType.AIRPLANE) }
    var dotted by remember { mutableStateOf(true) }
    var durationSec by remember { mutableFloatStateOf(10f) }
    var useLiveOsm by remember { mutableStateOf(true) }
    var mapCenter by remember { mutableStateOf(GeoPoint(9.03, 38.74)) }
    var mapZoom by remember { mutableFloatStateOf(4.2f) }
    val pins = remember { mutableStateListOf(MapPin(label = "Addis Ababa", location = GeoPoint(9.03, 38.74))) }
    var routeColor by remember { mutableStateOf(0xFFD93025L) }

    val mapSceneData = remember(style, vehicle, dotted, pins.toList(), routeColor, mapCenter, mapZoom, durationSec) {
        val routes = if (pins.size >= 2) {
            listOf(
                MapRoute(
                    label = "Animated Path",
                    points = pins.map { it.location },
                    colorArgb = routeColor,
                    isDotted = dotted,
                    vehicle = vehicle,
                    startDrawAtMs = 600L,
                    drawDurationMs = (durationSec * 700).toLong()
                )
            )
        } else emptyList()
        MapSceneData(
            style = style,
            pins = pins.toList(),
            routes = routes,
            cameraKeyframes = listOf(
                MapCameraKeyframe(timeMs = 0L, center = pins.firstOrNull()?.location ?: mapCenter, zoom = mapZoom.toDouble()),
                MapCameraKeyframe(timeMs = (durationSec * 1000).toLong(), center = pins.lastOrNull()?.location ?: mapCenter, zoom = (mapZoom + 1.4).coerceAtMost(12.0))
            )
        )
    }

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        VoxStudioTopBar(
            title = "Documentary Map Studio",
            subtitle = "Real OpenStreetMap data & animated camera routes",
            onBack = onBack,
            trailingAction = {
                TextButton(onClick = { viewModel.commitMapScene(mapSceneData, (durationSec * 1000).toLong(), onBack) }) {
                    Icon(Icons.Rounded.Check, null)
                    Spacer(Modifier.width(4.dp))
                    Text("Add")
                }
            }
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(VoxSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)
        ) {
            item {
                if (useLiveOsm) {
                    Box(modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(VoxRadii.Md))) {
                        AndroidView(
                            factory = { ctx ->
                                MapView(ctx).apply {
                                    setTileSource(TileSourceFactory.MAPNIK)
                                    setMultiTouchControls(true)
                                    controller.setZoom(mapZoom.toDouble())
                                    controller.setCenter(OsmGeoPoint(mapCenter.latitude, mapCenter.longitude))
                                }
                            },
                            update = { mv ->
                                mv.overlays.clear()
                                if (pins.size >= 2) {
                                    val line = Polyline(mv).apply {
                                        setPoints(pins.map { OsmGeoPoint(it.location.latitude, it.location.longitude) })
                                        outlinePaint.color = routeColor.toInt()
                                        outlinePaint.strokeWidth = 8f
                                    }
                                    mv.overlays.add(line)
                                }
                                pins.forEach { p ->
                                    val m = Marker(mv).apply {
                                        position = OsmGeoPoint(p.location.latitude, p.location.longitude)
                                        title = p.label
                                    }
                                    mv.overlays.add(m)
                                }
                                mv.controller.setCenter(OsmGeoPoint(mapCenter.latitude, mapCenter.longitude))
                                mv.controller.setZoom(mapZoom.toDouble())
                                mv.invalidate()
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        VoxPillBadge(
                            "© OpenStreetMap contributors",
                            backgroundColor = Color.White.copy(alpha = 0.85f),
                            contentColor = VoxColors.TextPrimary,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        )
                    }
                } else {
                    LivePreviewFrame(ClipPayload.MapScene(mapSceneData), (durationSec * 550).toLong(), (durationSec * 1000).toLong())
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = useLiveOsm, onClick = { useLiveOsm = true }, label = { Text("Live OSM Map") })
                    FilterChip(selected = !useLiveOsm, onClick = { useLiveOsm = false }, label = { Text("Rendered Frame") })
                }
            }
            item {
                VoxCard {
                    Text("Search Real Locations (Nominatim)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("e.g., Cairo, Addis Ababa, London") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { viewModel.searchLocation(query) }) { Icon(Icons.Rounded.Search, "Search") }
                    }
                    searchErr?.let { err ->
                        Spacer(Modifier.height(4.dp))
                        Text("Offline or unavailable: $err", style = MaterialTheme.typography.bodyMedium, color = VoxColors.Warning)
                    }
                    results.forEach { place ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                pins.add(MapPin(label = place.shortName, subtitle = place.displayName.take(40), location = place.point, appearAtMs = pins.size * 800L))
                                mapCenter = place.point
                            }.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(place.shortName, style = MaterialTheme.typography.titleMedium)
                                Text(place.displayName, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            VoxPillBadge("+ Pin")
                        }
                    }
                }
            }
            item {
                VoxCard {
                    Text("Pins & Route (${pins.size})", style = MaterialTheme.typography.titleMedium)
                    pins.forEachIndexed { idx, pin ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${idx + 1}. ${pin.label} (${String.format("%.2f, %.2f", pin.location.latitude, pin.location.longitude)})", style = MaterialTheme.typography.bodyMedium)
                            IconButton(onClick = { if (pins.size > 1) pins.removeAt(idx) }) { Icon(Icons.Rounded.Delete, "Remove") }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Map Render Style", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MapStyle.entries) { s -> FilterChip(selected = style == s, onClick = { style = s }, label = { Text(s.label) }) }
                    }
                    Text("Moving Marker", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MapVehicleType.entries) { v -> FilterChip(selected = vehicle == v, onClick = { vehicle = v }, label = { Text(v.label) }) }
                    }
                    Text("Route Color", style = MaterialTheme.typography.labelLarge)
                    VoxColorSwatchRow(routeColor, { routeColor = it })
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Dotted route line")
                        Switch(checked = dotted, onCheckedChange = { dotted = it })
                    }
                    VoxLabeledSlider("Camera Zoom", mapZoom, String.format("%.1f", mapZoom), { mapZoom = it }, valueRange = 1.5f..12f)
                    VoxLabeledSlider("Animation Duration", durationSec, "${durationSec.toInt()}s", { durationSec = it }, valueRange = 4f..25f)
                }
            }
            item {
                VoxPrimaryButton("Add Animated Map to Timeline", {
                    viewModel.commitMapScene(mapSceneData, (durationSec * 1000).toLong(), onBack)
                }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/*                       2. DOCUMENTARY TYPOGRAPHY STUDIO                     */
/* -------------------------------------------------------------------------- */
@Composable
fun TypographyStudioScreen(
    projectId: String,
    onBack: () -> Unit,
    viewModel: StudiosViewModel = hiltViewModel()
) {
    LaunchedEffect(projectId) { viewModel.loadProject(projectId) }
    var text by remember { mutableStateOf("WHY EMPIRES FALL") }
    var preset by remember { mutableStateOf(TypographyPreset.EDITORIAL_HEADLINE) }
    var animStyle by remember { mutableStateOf(TextAnimationStyle.TRACKING) }
    var fontSize by remember { mutableFloatStateOf(46f) }
    var bold by remember { mutableStateOf(true) }
    var italic by remember { mutableStateOf(false) }
    var alignment by remember { mutableStateOf(TextAlignMode.CENTER) }
    var textColor by remember { mutableStateOf(0xFFFFFFFFL) }
    var bgColor by remember { mutableStateOf(0xCC1B1E26L) }
    var accentColor by remember { mutableStateOf(0xFFF4C542L) }
    var outlineWidth by remember { mutableFloatStateOf(0f) }
    var letterSpacing by remember { mutableFloatStateOf(0.02f) }
    var lineSpacing by remember { mutableFloatStateOf(1.15f) }
    var shadowRadius by remember { mutableFloatStateOf(8f) }
    var boxPadding by remember { mutableFloatStateOf(18f) }
    var boxCornerRadius by remember { mutableFloatStateOf(10f) }
    var maxWidthFraction by remember { mutableFloatStateOf(0.85f) }
    var gradientEnabled by remember { mutableStateOf(false) }
    var gradStart by remember { mutableStateOf(0xFF6957E8L) }
    var gradEnd by remember { mutableStateOf(0xFF29A89BL) }
    var gradAngle by remember { mutableFloatStateOf(0f) }
    var customFontPath by remember { mutableStateOf<String?>(null) }
    var previewTime by remember { mutableFloatStateOf(0.75f) }
    var counterEnd by remember { mutableStateOf("1945") }
    var durationSec by remember { mutableFloatStateOf(5f) }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importCustomFont(uri) { path -> customFontPath = path }
    }

    val data = remember(
        text, preset, animStyle, fontSize, bold, italic, alignment, textColor, bgColor, accentColor,
        outlineWidth, letterSpacing, lineSpacing, shadowRadius, boxPadding, boxCornerRadius,
        maxWidthFraction, gradientEnabled, gradStart, gradEnd, gradAngle, customFontPath, counterEnd
    ) {
        TextClipData(
            text = text,
            preset = preset,
            customFontPath = customFontPath,
            fontSizeSp = fontSize,
            isBold = bold,
            isItalic = italic,
            letterSpacingEm = letterSpacing,
            lineSpacingMultiplier = lineSpacing,
            alignment = alignment,
            textColorArgb = textColor,
            gradientEnabled = gradientEnabled,
            gradientStartColorArgb = gradStart,
            gradientEndColorArgb = gradEnd,
            gradientAngleDeg = gradAngle,
            backgroundColorArgb = bgColor,
            backgroundPaddingPx = boxPadding,
            backgroundCornerRadiusPx = boxCornerRadius,
            outlineWidthPx = outlineWidth,
            shadowRadiusPx = shadowRadius,
            accentColorArgb = accentColor,
            animationStyle = animStyle,
            counterEnd = counterEnd.toDoubleOrNull() ?: 1945.0,
            maxWidthFraction = maxWidthFraction
        )
    }

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        VoxStudioTopBar("Typography Studio", "Vox-style animated headlines, counters & Amharic/Unicode", onBack)
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)) {
            item { LivePreviewFrame(ClipPayload.Text(data), (previewTime * durationSec * 1000).toLong(), (durationSec * 1000).toLong()) }
            item {
                VoxCard {
                    VoxLabeledSlider("Scrub Animation Preview", previewTime, "${(previewTime * 100).toInt()}%", { previewTime = it })
                    OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Text (supports English, Amharic & Unicode)") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("Documentary Presets (10)", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(TypographyPreset.entries) { p ->
                            FilterChip(selected = preset == p, onClick = { preset = p; text = p.sampleText }, label = { Text(p.label) })
                        }
                    }
                    Text("Animation Style (13)", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(TextAnimationStyle.entries) { a ->
                            FilterChip(selected = animStyle == a, onClick = { animStyle = a }, label = { Text(a.label) })
                        }
                    }
                    if (animStyle == TextAnimationStyle.COUNTER) {
                        OutlinedTextField(value = counterEnd, onValueChange = { counterEnd = it }, label = { Text("Target number") }, singleLine = true)
                    }
                    VoxLabeledSlider("Font Size", fontSize, "${fontSize.toInt()} sp", { fontSize = it }, valueRange = 16f..96f)
                    VoxLabeledSlider("Letter Spacing", letterSpacing, String.format("%.2fem", letterSpacing), { letterSpacing = it }, valueRange = -0.05f..0.45f)
                    VoxLabeledSlider("Line Spacing", lineSpacing, String.format("%.2fx", lineSpacing), { lineSpacing = it }, valueRange = 0.85f..2.2f)
                    VoxLabeledSlider("Box Wrap Width", maxWidthFraction, "${(maxWidthFraction * 100).toInt()}%", { maxWidthFraction = it }, valueRange = 0.35f..0.96f)
                    VoxLabeledSlider("Box Padding", boxPadding, "${boxPadding.toInt()} px", { boxPadding = it }, valueRange = 0f..48f)
                    VoxLabeledSlider("Box Corner", boxCornerRadius, "${boxCornerRadius.toInt()} px", { boxCornerRadius = it }, valueRange = 0f..36f)
                    VoxLabeledSlider("Outline Width", outlineWidth, "${outlineWidth.toInt()} px", { outlineWidth = it }, valueRange = 0f..10f)
                    VoxLabeledSlider("Drop Shadow", shadowRadius, "${shadowRadius.toInt()} px", { shadowRadius = it }, valueRange = 0f..24f)
                    VoxLabeledSlider("Clip Duration", durationSec, "${durationSec.toInt()}s", { durationSec = it }, valueRange = 2f..15f)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        VoxSecondaryButton(
                            if (customFontPath == null) "Import Custom Font (.ttf/.otf)" else "Font Loaded ✓",
                            { fontPicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f)
                        )
                        if (customFontPath != null) TextButton(onClick = { customFontPath = null }) { Text("Reset") }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Gradient Fill Text", style = MaterialTheme.typography.labelLarge)
                        Switch(checked = gradientEnabled, onCheckedChange = { gradientEnabled = it })
                    }
                    if (gradientEnabled) {
                        Text("Gradient Start", style = MaterialTheme.typography.labelSmall)
                        VoxColorSwatchRow(gradStart, { gradStart = it })
                        Text("Gradient End", style = MaterialTheme.typography.labelSmall)
                        VoxColorSwatchRow(gradEnd, { gradEnd = it })
                        VoxLabeledSlider("Gradient Angle", gradAngle, "${gradAngle.toInt()}°", { gradAngle = it }, valueRange = 0f..360f)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = bold, onClick = { bold = !bold }, label = { Text("Bold") })
                        FilterChip(selected = italic, onClick = { italic = !italic }, label = { Text("Italic") })
                        TextAlignMode.entries.forEach { al ->
                            FilterChip(selected = alignment == al, onClick = { alignment = al }, label = { Text(al.label) })
                        }
                    }
                    Text("Text Color", style = MaterialTheme.typography.labelLarge)
                    VoxColorSwatchRow(textColor, { textColor = it })
                    Text("Background Box", style = MaterialTheme.typography.labelLarge)
                    VoxColorSwatchRow(bgColor, { bgColor = it })
                    Text("Accent / Highlight Color", style = MaterialTheme.typography.labelLarge)
                    VoxColorSwatchRow(accentColor, { accentColor = it })
                }
            }
            item {
                VoxPrimaryButton("Add Animated Text to Timeline", {
                    viewModel.commitTypography(data, (durationSec * 1000).toLong(), onBack)
                }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/*                     3. HISTORICAL PHOTO ANIMATION STUDIO                   */
/* -------------------------------------------------------------------------- */
@Composable
fun PhotoAnimationStudioScreen(
    projectId: String,
    onBack: () -> Unit,
    viewModel: StudiosViewModel = hiltViewModel()
) {
    LaunchedEffect(projectId) { viewModel.loadProject(projectId) }
    val assets by viewModel.assets.collectAsStateWithLifecycle()
    val photos = remember(assets) { assets.filter { it.kind == AssetKind.IMAGE || it.kind == AssetKind.TEXTURE } }
    var selectedAsset by remember(photos) { mutableStateOf(photos.firstOrNull()) }
    var adj by remember { mutableStateOf(PhotoAdjustments(kenBurnsEnabled = true, vignette = 0.35f, filmGrain = 0.15f)) }
    var durationSec by remember { mutableFloatStateOf(7f) }
    var scrub by remember { mutableFloatStateOf(0.3f) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importAsset(uri, AssetKind.IMAGE) { selectedAsset = it }
    }

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        VoxStudioTopBar("Historical Photo 2.5D", "Ken Burns, color grading, grain, masks & parallax", onBack)
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)) {
            item {
                selectedAsset?.let { a ->
                    LivePreviewFrame(ClipPayload.Image(a.id, a.localPath ?: a.uriString, adj), (scrub * durationSec * 1000).toLong(), (durationSec * 1000).toLong())
                } ?: VoxCard {
                    Text("Import a historical photograph to begin animating.", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(8.dp))
                    VoxPrimaryButton("Import Photo", { picker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth())
                }
            }
            if (photos.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { VoxSecondaryButton("+ Import", { picker.launch(arrayOf("image/*")) }) }
                        items(photos) { p ->
                            FilterChip(selected = selectedAsset?.id == p.id, onClick = { selectedAsset = p }, label = { Text(p.name.take(18)) })
                        }
                    }
                }
            }
            item {
                VoxCard {
                    VoxLabeledSlider("Motion Preview", scrub, "${(scrub * 100).toInt()}%", { scrub = it })
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Ken Burns Camera Motion", style = MaterialTheme.typography.titleMedium)
                        Switch(checked = adj.kenBurnsEnabled, onCheckedChange = { adj = adj.copy(kenBurnsEnabled = it) })
                    }
                    VoxLabeledSlider("Zoom Start", adj.kenBurnsStartScale, String.format("%.2fx", adj.kenBurnsStartScale), { adj = adj.copy(kenBurnsStartScale = it) }, valueRange = 1f..1.8f)
                    VoxLabeledSlider("Zoom End", adj.kenBurnsEndScale, String.format("%.2fx", adj.kenBurnsEndScale), { adj = adj.copy(kenBurnsEndScale = it) }, valueRange = 1f..2.0f)
                    Text("Mask Shape", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(MaskKind.entries.filter { it != MaskKind.POLYGON }) { m ->
                            FilterChip(selected = adj.maskKind == m, onClick = { adj = adj.copy(maskKind = m) }, label = { Text(m.label) })
                        }
                    }
                    VoxLabeledSlider("Rotation", adj.rotateDeg, "${adj.rotateDeg.toInt()}°", { adj = adj.copy(rotateDeg = it) }, valueRange = -30f..30f)
                    VoxLabeledSlider("Brightness", adj.brightness, String.format("%.2f", adj.brightness), { adj = adj.copy(brightness = it) }, valueRange = -0.5f..0.5f)
                    VoxLabeledSlider("Contrast", adj.contrast, String.format("%.2f", adj.contrast), { adj = adj.copy(contrast = it) }, valueRange = 0.5f..1.8f)
                    VoxLabeledSlider("Saturation", adj.saturation, String.format("%.2f", adj.saturation), { adj = adj.copy(saturation = it) }, valueRange = 0f..2f)
                    VoxLabeledSlider("Sepia", adj.sepia, "${(adj.sepia * 100).toInt()}%", { adj = adj.copy(sepia = it) })
                    VoxLabeledSlider("Grayscale", adj.grayscale, "${(adj.grayscale * 100).toInt()}%", { adj = adj.copy(grayscale = it) })
                    VoxLabeledSlider("Film Grain", adj.filmGrain, "${(adj.filmGrain * 100).toInt()}%", { adj = adj.copy(filmGrain = it) })
                    VoxLabeledSlider("Vignette", adj.vignette, "${(adj.vignette * 100).toInt()}%", { adj = adj.copy(vignette = it) })
                    VoxLabeledSlider("Vintage Paper", adj.vintagePaper, "${(adj.vintagePaper * 100).toInt()}%", { adj = adj.copy(vintagePaper = it) })
                    VoxLabeledSlider("Blur", adj.blurPx, "${adj.blurPx.toInt()} px", { adj = adj.copy(blurPx = it) }, valueRange = 0f..20f)
                    VoxLabeledSlider("Duration", durationSec, "${durationSec.toInt()}s", { durationSec = it }, valueRange = 3f..20f)
                    Text(
                        "2.5D Parallax Separation: Automatic AI foreground removal requires an optional external segmentation API. Without a configured provider, VoxMotion uses manual mask framing and never fakes layer separation.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            item {
                VoxPrimaryButton(
                    "Add Animated Photo to Timeline",
                    { selectedAsset?.let { viewModel.commitPhotoAnimation(it, adj, (durationSec * 1000).toLong(), onBack) } },
                    enabled = selectedAsset != null,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/*                         4. EVIDENCE BOARD BUILDER                          */
/* -------------------------------------------------------------------------- */
@Composable
fun EvidenceBoardStudioScreen(
    projectId: String,
    onBack: () -> Unit,
    viewModel: StudiosViewModel = hiltViewModel()
) {
    LaunchedEffect(projectId) { viewModel.loadProject(projectId) }
    val items = remember {
        mutableStateListOf(
            EvidenceItem(id = "e1", kind = EvidenceItemKind.DATE_LABEL, title = "MAY 12, 1964", subtitle = "Report filed", x = 0.22f, y = 0.30f, rotationDeg = -3f),
            EvidenceItem(id = "e2", kind = EvidenceItemKind.DOCUMENT, title = "EXHIBIT B-02", subtitle = "Classified memo", x = 0.54f, y = 0.50f, rotationDeg = 2f, appearAtMs = 500L),
            EvidenceItem(id = "e3", kind = EvidenceItemKind.TEXT_NOTE, title = "LEAD", subtitle = "Check harbor logs", x = 0.80f, y = 0.32f, rotationDeg = -2f, appearAtMs = 900L)
        )
    }
    val connections = remember {
        mutableStateListOf(
            EvidenceConnection(fromItemId = "e1", toItemId = "e2", startDrawAtMs = 700L),
            EvidenceConnection(fromItemId = "e2", toItemId = "e3", isArrow = true, startDrawAtMs = 1500L)
        )
    }
    var newTitle by remember { mutableStateOf("") }
    var newSubtitle by remember { mutableStateOf("") }
    var newKind by remember { mutableStateOf(EvidenceItemKind.TEXT_NOTE) }
    var durationSec by remember { mutableFloatStateOf(10f) }

    val boardData = remember(items.toList(), connections.toList()) {
        EvidenceBoardData(items = items.toList(), connections = connections.toList())
    }

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        VoxStudioTopBar("Evidence Board Builder", "Investigation cards, pins & animated red string", onBack)
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)) {
            item { LivePreviewFrame(ClipPayload.EvidenceBoard(boardData), 3000L, (durationSec * 1000).toLong()) }
            item {
                VoxCard {
                    Text("Add Evidence Item", style = MaterialTheme.typography.titleMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(EvidenceItemKind.entries) { k -> FilterChip(selected = newKind == k, onClick = { newKind = k }, label = { Text(k.label) }) }
                    }
                    OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("Card Title") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = newSubtitle, onValueChange = { newSubtitle = it }, label = { Text("Short Note / Date") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VoxSecondaryButton("Add Card", {
                            if (newTitle.isNotBlank()) {
                                val nextX = (0.18f + (items.size * 0.19f) % 0.68f)
                                val nextY = (0.28f + (items.size * 0.17f) % 0.50f)
                                val item = EvidenceItem(kind = newKind, title = newTitle, subtitle = newSubtitle, x = nextX, y = nextY, appearAtMs = items.size * 450L)
                                val prev = items.lastOrNull()
                                items.add(item)
                                if (prev != null) connections.add(EvidenceConnection(fromItemId = prev.id, toItemId = item.id, startDrawAtMs = items.size * 450L))
                                newTitle = ""; newSubtitle = ""
                            }
                        }, modifier = Modifier.weight(1f))
                    }
                    VoxLabeledSlider("Board Duration", durationSec, "${durationSec.toInt()}s", { durationSec = it }, valueRange = 4f..25f)
                }
            }
            item {
                VoxCard {
                    Text("Position & Manage Cards (${items.size})", style = MaterialTheme.typography.titleMedium)
                    items.toList().forEachIndexed { idx, evItem ->
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${idx + 1}. ${evItem.title} (${evItem.kind.label})", style = MaterialTheme.typography.labelLarge)
                                IconButton(onClick = {
                                    if (items.size > 1) {
                                        items.removeAll { it.id == evItem.id }
                                        connections.removeAll { it.fromItemId == evItem.id || it.toItemId == evItem.id }
                                    }
                                }) { Icon(Icons.Rounded.Delete, "Delete card") }
                            }
                            VoxLabeledSlider("X Pos", evItem.x, "${(evItem.x * 100).toInt()}%", { nx ->
                                items[idx] = evItem.copy(x = nx)
                            }, valueRange = 0.08f..0.92f)
                            VoxLabeledSlider("Y Pos", evItem.y, "${(evItem.y * 100).toInt()}%", { ny ->
                                items[idx] = evItem.copy(y = ny)
                            }, valueRange = 0.12f..0.88f)
                        }
                    }
                }
            }
            item {
                VoxPrimaryButton("Add Evidence Board to Timeline", {
                    viewModel.commitEvidenceBoard(boardData, (durationSec * 1000).toLong(), onBack)
                }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/*                       5. CHRONOLOGY TIMELINE BUILDER                       */
/* -------------------------------------------------------------------------- */
@Composable
fun ChronologyStudioScreen(
    projectId: String,
    onBack: () -> Unit,
    viewModel: StudiosViewModel = hiltViewModel()
) {
    LaunchedEffect(projectId) { viewModel.loadProject(projectId) }
    var layout by remember { mutableStateOf(ChronologyLayout.HORIZONTAL) }
    var accentColor by remember { mutableStateOf(0xFF6957E8L) }
    var durationSec by remember { mutableFloatStateOf(10f) }
    val events = remember {
        mutableStateListOf(
            ChronologyEvent(dateLabel = "1945", title = "Foundation", description = "Opening milestone", isHighlighted = false),
            ChronologyEvent(dateLabel = "1968", title = "Turning Point", description = "Major shift", isHighlighted = true, accentColorArgb = 0xFF29A89BL),
            ChronologyEvent(dateLabel = "1991", title = "Modern Era", description = "Long-term outcome", isHighlighted = false)
        )
    }
    var dateInput by remember { mutableStateOf("") }
    var titleInput by remember { mutableStateOf("") }
    var statInput by remember { mutableStateOf("") }

    val data = remember(layout, accentColor, events.toList()) {
        ChronologyData(layout = layout, lineColorArgb = accentColor, events = events.toList())
    }

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        VoxStudioTopBar("Chronology Timeline Builder", "Animated horizontal & vertical historical timelines", onBack)
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)) {
            item { LivePreviewFrame(ClipPayload.ChronologyTimeline(data), (durationSec * 800).toLong(), (durationSec * 1000).toLong()) }
            item {
                VoxCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChronologyLayout.entries.forEach { l -> FilterChip(selected = layout == l, onClick = { layout = l }, label = { Text(l.label) }) }
                    }
                    VoxColorSwatchRow(accentColor, { accentColor = it })
                    VoxLabeledSlider("Duration", durationSec, "${durationSec.toInt()}s", { durationSec = it }, valueRange = 4f..25f)
                    OutlinedTextField(value = dateInput, onValueChange = { dateInput = it }, label = { Text("Date / Year") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = titleInput, onValueChange = { titleInput = it }, label = { Text("Event Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = statInput, onValueChange = { statInput = it }, label = { Text("Optional Statistic") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    VoxSecondaryButton("Add Milestone", {
                        if (dateInput.isNotBlank() && titleInput.isNotBlank()) {
                            events.add(ChronologyEvent(dateLabel = dateInput, title = titleInput, statistic = statInput, accentColorArgb = accentColor))
                            dateInput = ""; titleInput = ""; statInput = ""
                        }
                    }, icon = Icons.Rounded.Add, modifier = Modifier.fillMaxWidth())
                    events.forEachIndexed { idx, ev ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${ev.dateLabel} — ${ev.title}", style = MaterialTheme.typography.bodyMedium)
                            IconButton(onClick = { if (events.size > 1) events.removeAt(idx) }) { Icon(Icons.Rounded.Delete, "Delete") }
                        }
                    }
                }
            }
            item {
                VoxPrimaryButton("Add Chronology to Timeline", {
                    viewModel.commitChronology(data, (durationSec * 1000).toLong(), onBack)
                }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
