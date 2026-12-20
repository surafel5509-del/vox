package com.voxmotion.feature.studios

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxmotion.core.common.TimecodeFormatter
import com.voxmotion.core.design.VoxCard
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.design.VoxPillBadge
import com.voxmotion.core.design.VoxPrimaryButton
import com.voxmotion.core.design.VoxRadii
import com.voxmotion.core.design.VoxSecondaryButton
import com.voxmotion.core.design.VoxSpacing
import com.voxmotion.core.design.VoxStudioTopBar
import com.voxmotion.core.model.AssetKind
import com.voxmotion.core.model.SrtCodec
import com.voxmotion.core.model.StoryboardScene
import com.voxmotion.core.model.SubtitleCue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* -------------------------------------------------------------------------- */
/*                       6. AUDIO & VOICE-OVER STUDIO                         */
/* -------------------------------------------------------------------------- */
@Composable
fun AudioVoiceStudioScreen(
    projectId: String,
    onBack: () -> Unit,
    viewModel: StudiosViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    LaunchedEffect(projectId) { viewModel.loadProject(projectId) }
    val recState by viewModel.voiceRecorder.state.collectAsStateWithLifecycle()
    val voices by viewModel.voices.collectAsStateWithLifecycle()
    val status by viewModel.statusMessage.collectAsStateWithLifecycle()
    val busy by viewModel.aiBusy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(status) {
        status?.let { snackbar.showSnackbar(it); viewModel.clearStatus() }
    }
    LaunchedEffect(recState.isRecording) {
        while (recState.isRecording) {
            viewModel.voiceRecorder.pollMeter()
            delay(80L)
        }
    }

    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(Unit) { onDispose { runCatching { previewPlayer?.release() } } }

    var hasMicPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMicPermission = granted
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importAsset(uri, AssetKind.AUDIO)
    }

    var narrationText by remember { mutableStateOf("") }
    var selectedVoiceId by remember { mutableStateOf("21m00Tcm4TlvDq8ikWAM") }

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        VoxStudioTopBar("Audio & Voice-Over Studio", "Microphone recorder, audio import & ElevenLabs AI voice", onBack)
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)) {
            item {
                VoxCard {
                    Text("Direct Voice-Over Recording", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        TimecodeFormatter.formatTimecode(recState.elapsedMs, 30),
                        style = MaterialTheme.typography.displaySmall,
                        color = if (recState.isRecording) VoxColors.Danger else VoxColors.TextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { recState.amplitudeNormalized },
                        modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(VoxRadii.Pill)),
                        color = if (recState.isRecording) VoxColors.Danger else VoxColors.AccentSecondary,
                        trackColor = VoxColors.TimelineBackground
                    )
                    Spacer(Modifier.height(12.dp))
                    if (!recState.isRecording) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoxPrimaryButton(
                                text = if (hasMicPermission) "Record Narration" else "Grant Mic Permission",
                                icon = Icons.Rounded.Mic,
                                onClick = {
                                    if (!hasMicPermission) permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    else viewModel.voiceRecorder.startRecording()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            VoxSecondaryButton("Import Audio", { audioPicker.launch(arrayOf("audio/*")) })
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoxSecondaryButton(
                                text = if (recState.isPaused) "Resume" else "Pause",
                                icon = if (recState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                onClick = {
                                    if (recState.isPaused) viewModel.voiceRecorder.resumeRecording()
                                    else viewModel.voiceRecorder.pauseRecording()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            VoxPrimaryButton("Stop", { viewModel.voiceRecorder.stopRecording() }, icon = Icons.Rounded.Stop, modifier = Modifier.weight(1f))
                        }
                    }
                    recState.error?.let { Text(it, color = VoxColors.Danger, style = MaterialTheme.typography.bodyMedium) }

                    val recordedFile = recState.outputFile
                    if (!recState.isRecording && recordedFile != null && recordedFile.exists()) {
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoxSecondaryButton("Play", {
                                runCatching {
                                    previewPlayer?.release()
                                    previewPlayer = MediaPlayer().apply {
                                        setDataSource(recordedFile.absolutePath)
                                        prepare()
                                        start()
                                    }
                                }
                            }, icon = Icons.Rounded.PlayArrow)
                            VoxSecondaryButton("Retake", { viewModel.voiceRecorder.discardLastRecording() })
                            VoxPrimaryButton("Save to Track", { viewModel.saveRecordingToProject(recordedFile, onBack) }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // ElevenLabs AI Voice Generation (Real API, requires user key)
            item {
                VoxCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("AI Voice Synthesis (ElevenLabs)", style = MaterialTheme.typography.titleMedium)
                        VoxPillBadge(
                            if (viewModel.voiceProvider.isConfigured()) "Connected" else "Key Required",
                            backgroundColor = if (viewModel.voiceProvider.isConfigured()) VoxColors.SuccessSoft else VoxColors.WarningSoft,
                            contentColor = if (viewModel.voiceProvider.isConfigured()) VoxColors.Success else VoxColors.Warning
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Enter your ElevenLabs API key in Settings → AI & Voice Providers. Audio is generated strictly from your connected account and saved locally.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    VoxSecondaryButton("Fetch Available Voices", { viewModel.loadElevenLabsVoices() }, modifier = Modifier.fillMaxWidth())
                    if (voices.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(voices) { v -> FilterChip(selected = selectedVoiceId == v.voiceId, onClick = { selectedVoiceId = v.voiceId }, label = { Text(v.name) }) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = narrationText,
                        onValueChange = { narrationText = it },
                        label = { Text("Narration script") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    VoxPrimaryButton(
                        text = if (busy) "Generating..." else "Generate & Add to Timeline",
                        enabled = !busy && narrationText.isNotBlank(),
                        onClick = { viewModel.generateAiVoice(narrationText, selectedVoiceId, onBack) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Built-in Documentary Sound Effects Library (Real 44.1kHz PCM WAV synthesis)
            item {
                VoxCard {
                    Text("Documentary SFX Library (10 Built-In WAV)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text("Synthesized locally in 44.1 kHz 16-bit PCM WAV — preview and drop directly onto the SFX track.", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    viewModel.soundEffectsLibrary.presets.forEach { preset ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(preset.title, style = MaterialTheme.typography.labelLarge)
                                Text("${preset.category} • ${preset.durationMs}ms — ${preset.description}", style = MaterialTheme.typography.labelSmall)
                            }
                            IconButton(onClick = {
                                viewModel.previewSoundEffectFile(preset) { wav ->
                                    runCatching {
                                        previewPlayer?.release()
                                        previewPlayer = MediaPlayer().apply {
                                            setDataSource(wav.absolutePath)
                                            prepare()
                                            start()
                                        }
                                    }
                                }
                            }) { Icon(Icons.Rounded.PlayArrow, "Preview SFX") }
                            TextButton(onClick = { viewModel.addSoundEffectToTimeline(preset, onBack) }) { Text("+ SFX") }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar)
    }
}

/* -------------------------------------------------------------------------- */
/*                       7. SUBTITLE & CAPTION STUDIO                         */
/* -------------------------------------------------------------------------- */
@Composable
fun SubtitleStudioScreen(
    projectId: String,
    onBack: () -> Unit,
    viewModel: StudiosViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    LaunchedEffect(projectId) { viewModel.loadProject(projectId) }
    val status by viewModel.statusMessage.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(status) { status?.let { snackbar.showSnackbar(it); viewModel.clearStatus() } }

    val cues = remember {
        mutableStateListOf(
            SubtitleCue(index = 1, startMs = 0L, endMs = 3500L, text = "History leaves clues in plain sight."),
            SubtitleCue(index = 2, startMs = 3600L, endMs = 7500L, text = "አዲስ አበባ — የታሪክ መነሻ።")
        )
    }
    var languageTag by remember { mutableStateOf("en") }
    var newCueText by remember { mutableStateOf("") }

    val importSrtLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
                val parsed = SrtCodec.parse(raw)
                if (parsed.isNotEmpty()) {
                    cues.clear(); cues.addAll(parsed)
                    scope.launch { snackbar.showSnackbar("Imported ${parsed.size} SRT cues.") }
                } else {
                    scope.launch { snackbar.showSnackbar("No valid SRT cues found.") }
                }
            }
        }
    }
    val exportSrtLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(SrtCodec.serialize(cues.toList()))
                }
                scope.launch { snackbar.showSnackbar("Exported SRT file.") }
            }
        }
    }
    val busy by viewModel.aiBusy.collectAsStateWithLifecycle()
    val sttAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val tmp = java.io.File(context.cacheDir, "stt_input_${System.currentTimeMillis()}.m4a")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                }
                viewModel.transcribeAudioForSubtitles(tmp, languageTag) { generated ->
                    if (generated.isNotEmpty()) {
                        cues.clear(); cues.addAll(generated)
                        scope.launch { snackbar.showSnackbar("Transcribed ${generated.size} captions via Whisper STT.") }
                    }
                    tmp.delete()
                }
            }.onFailure { err ->
                scope.launch { snackbar.showSnackbar("Could not read audio: ${err.message}") }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        VoxStudioTopBar(
            title = "Subtitle & Caption Studio",
            subtitle = "SRT import/export • Full Unicode & Amharic support",
            onBack = onBack,
            trailingAction = {
                TextButton(onClick = { viewModel.commitSubtitles(cues.toList(), languageTag, onBack) }) {
                    Icon(Icons.Rounded.Check, null)
                    Text("Save")
                }
            }
        )
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(VoxSpacing.Sm)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VoxSecondaryButton("Import SRT", { importSrtLauncher.launch(arrayOf("*/*")) }, icon = Icons.Rounded.FileUpload, modifier = Modifier.weight(1f))
                    VoxSecondaryButton("Export SRT", { exportSrtLauncher.launch("subtitles.srt") }, icon = Icons.Rounded.FileDownload, modifier = Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = languageTag == "en", onClick = { languageTag = "en" }, label = { Text("English") })
                    FilterChip(selected = languageTag == "am", onClick = { languageTag = "am" }, label = { Text("አማርኛ") })
                    VoxPillBadge(
                        if (viewModel.sttProvider.isConfigured()) "Whisper STT Ready" else "STT Key Optional",
                        backgroundColor = if (viewModel.sttProvider.isConfigured()) VoxColors.SuccessSoft else VoxColors.BackgroundPrimary,
                        contentColor = if (viewModel.sttProvider.isConfigured()) VoxColors.Success else VoxColors.TextSecondary
                    )
                }
                Spacer(Modifier.height(6.dp))
                VoxSecondaryButton(
                    text = if (busy) "Transcribing..." else "Auto-Transcribe Audio (Whisper STT)",
                    icon = Icons.Rounded.AutoAwesome,
                    enabled = !busy,
                    onClick = {
                        if (viewModel.sttProvider.isConfigured()) sttAudioLauncher.launch(arrayOf("audio/*"))
                        else scope.launch { snackbar.showSnackbar("Configure your OpenAI/Whisper API key in Settings first.") }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                VoxCard {
                    OutlinedTextField(value = newCueText, onValueChange = { newCueText = it }, label = { Text("New caption text") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    VoxPrimaryButton("Add Cue", {
                        if (newCueText.isNotBlank()) {
                            val start = cues.lastOrNull()?.endMs?.plus(100L) ?: 0L
                            cues.add(SubtitleCue(index = cues.size + 1, startMs = start, endMs = start + 3500L, text = newCueText))
                            newCueText = ""
                        }
                    }, modifier = Modifier.fillMaxWidth())
                }
            }
            items(cues.toList(), key = { it.id }) { cue ->
                VoxCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "#${cue.index} • ${SrtCodec.formatTimestamp(cue.startMs)} → ${SrtCodec.formatTimestamp(cue.endMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = VoxColors.AccentPrimary
                        )
                        Row {
                            TextButton(onClick = {
                                val mid = (cue.startMs + cue.endMs) / 2L
                                val split = SrtCodec.splitCue(cue, mid)
                                if (split != null) {
                                    val idx = cues.indexOfFirst { it.id == cue.id }
                                    if (idx >= 0) {
                                        cues[idx] = split.first
                                        cues.add(idx + 1, split.second)
                                    }
                                }
                            }) { Text("Split") }
                            IconButton(onClick = { cues.removeAll { it.id == cue.id } }) { Icon(Icons.Rounded.Delete, "Delete") }
                        }
                    }
                    Text(cue.text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        SnackbarHost(snackbar)
    }
}

/* -------------------------------------------------------------------------- */
/*                   8. AI DOCUMENTARY ASSISTANT & STORYBOARD                 */
/* -------------------------------------------------------------------------- */
@Composable
fun AiAssistantStudioScreen(
    projectId: String,
    onBack: () -> Unit,
    viewModel: StudiosViewModel = hiltViewModel()
) {
    LaunchedEffect(projectId) { viewModel.loadProject(projectId) }
    val proj by viewModel.project.collectAsStateWithLifecycle()
    val busy by viewModel.aiBusy.collectAsStateWithLifecycle()
    val status by viewModel.statusMessage.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(status) { status?.let { snackbar.showSnackbar(it); viewModel.clearStatus() } }

    var scriptInput by remember { mutableStateOf("") }
    var aiOutput by remember { mutableStateOf("") }
    var imagePrompt by remember { mutableStateOf("") }
    val scenes = remember(proj?.id) {
        mutableStateListOf<StoryboardScene>().apply { proj?.storyboard?.let(::addAll) }
    }

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        VoxStudioTopBar("AI Documentary Assistant", "Script writing, storyboard planning & asset requests", onBack)
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(VoxSpacing.Md), verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)) {
            item {
                VoxCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Provider Status", style = MaterialTheme.typography.titleMedium)
                        VoxPillBadge(
                            if (viewModel.aiScriptProvider.isConfigured()) "Configured" else "API Key Required",
                            backgroundColor = if (viewModel.aiScriptProvider.isConfigured()) VoxColors.SuccessSoft else VoxColors.WarningSoft,
                            contentColor = if (viewModel.aiScriptProvider.isConfigured()) VoxColors.Success else VoxColors.Warning
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "AI features are strictly optional and call your configured endpoint from Settings. No responses or images are ever simulated.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            item {
                VoxCard {
                    Text("Script & Story Workshop", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = scriptInput,
                        onValueChange = { scriptInput = it },
                        label = { Text("Documentary topic, notes, or full script") },
                        minLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { FilterChip(selected = false, onClick = { viewModel.runAiScriptPrompt("Suggest 5 compelling Vox-style documentary ideas & titles for: $scriptInput") { aiOutput = it } }, label = { Text("Title Ideas") }) }
                        item { FilterChip(selected = false, onClick = { viewModel.runAiScriptPrompt("Write a tight documentary script outline with chapter hooks for: $scriptInput") { aiOutput = it } }, label = { Text("Outline") }) }
                        item { FilterChip(selected = false, onClick = { viewModel.runAiScriptPrompt("Suggest animated map sequences, transitions, and voice-over pacing for: $scriptInput") { aiOutput = it } }, label = { Text("Map & VO Notes") }) }
                    }
                    Spacer(Modifier.height(8.dp))
                    VoxPrimaryButton(
                        text = if (busy) "Working..." else "Generate Structured Storyboard",
                        icon = Icons.Rounded.AutoAwesome,
                        enabled = !busy && scriptInput.isNotBlank(),
                        onClick = {
                            viewModel.generateStoryboard(scriptInput) { generated ->
                                scenes.clear(); scenes.addAll(generated)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (busy) {
                        Spacer(Modifier.height(8.dp))
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    }
                    if (aiOutput.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(aiOutput, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (scenes.isNotEmpty()) {
                item {
                    VoxCard {
                        Text("Storyboard Scenes (${scenes.size})", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        scenes.forEachIndexed { idx, scene ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                                Checkbox(
                                    checked = scene.isApproved,
                                    onCheckedChange = { checked -> scenes[idx] = scene.copy(isApproved = checked) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Scene ${scene.sceneNumber}: ${scene.title} (${scene.durationMs / 1000}s)", style = MaterialTheme.typography.titleMedium)
                                    Text("VO: ${scene.narration}", style = MaterialTheme.typography.bodyMedium)
                                    Text("Visual: ${scene.visualDescription} • Cam: ${scene.cameraMovement}", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        VoxPrimaryButton("Apply Approved Scenes to Timeline", {
                            viewModel.applyStoryboardToTimeline(scenes.toList(), onBack)
                        }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            item {
                VoxCard {
                    Text("AI Visual Asset Request", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = imagePrompt, onValueChange = { imagePrompt = it }, label = { Text("Describe documentary visual asset") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    VoxSecondaryButton(
                        text = "Generate & Import Image",
                        enabled = !busy && imagePrompt.isNotBlank(),
                        onClick = { viewModel.generateAiImage(imagePrompt) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        SnackbarHost(snackbar)
    }
}
