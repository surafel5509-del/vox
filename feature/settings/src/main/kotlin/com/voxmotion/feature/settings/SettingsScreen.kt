package com.voxmotion.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.voxmotion.core.common.SecureCredentialStore
import com.voxmotion.core.common.TimecodeFormatter
import com.voxmotion.core.database.PreferencesManager
import com.voxmotion.core.database.StudioPreferences
import com.voxmotion.core.design.VoxCard
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.design.VoxPillBadge
import com.voxmotion.core.design.VoxSecondaryButton
import com.voxmotion.core.design.VoxSectionHeader
import com.voxmotion.core.design.VoxSpacing
import com.voxmotion.core.model.PreviewQuality
import com.voxmotion.core.model.VideoResolutionPreset
import com.voxmotion.core.storage.StorageStats
import com.voxmotion.core.storage.StudioStorageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesManager: PreferencesManager,
    private val credentials: SecureCredentialStore,
    private val storageManager: StudioStorageManager
) : ViewModel() {

    val prefs: StateFlow<StudioPreferences> = preferencesManager.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StudioPreferences())

    val storageStats = MutableStateFlow<StorageStats?>(null)
    val credentialStatus = MutableStateFlow<Map<String, String>>(emptyMap())

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            storageStats.value = storageManager.computeStorageStats()
            credentialStatus.value = mapOf(
                SecureCredentialStore.KEY_AI_API_KEY to credentials.maskedPreview(SecureCredentialStore.KEY_AI_API_KEY),
                SecureCredentialStore.KEY_ELEVENLABS_API_KEY to credentials.maskedPreview(SecureCredentialStore.KEY_ELEVENLABS_API_KEY),
                SecureCredentialStore.KEY_IMAGE_API_KEY to credentials.maskedPreview(SecureCredentialStore.KEY_IMAGE_API_KEY),
                SecureCredentialStore.KEY_STT_API_KEY to credentials.maskedPreview(SecureCredentialStore.KEY_STT_API_KEY)
            )
        }
    }

    fun setDarkCanvas(v: Boolean) { viewModelScope.launch { preferencesManager.setDarkEditingCanvas(v) } }
    fun setPreviewQuality(q: PreviewQuality) { viewModelScope.launch { preferencesManager.setPreviewQuality(q) } }
    fun setDefaultResolution(r: VideoResolutionPreset) { viewModelScope.launch { preferencesManager.setDefaultResolution(r) } }
    fun setDefaultFps(f: Int) { viewModelScope.launch { preferencesManager.setDefaultFps(f) } }
    fun setAutoSave(v: Boolean) { viewModelScope.launch { preferencesManager.setAutoSaveEnabled(v) } }
    fun setLanguage(tag: String) { viewModelScope.launch { preferencesManager.setAppLanguage(tag) } }
    fun setAiConfig(url: String, model: String) { viewModelScope.launch { preferencesManager.setAiConfig(url, model) } }

    fun saveSecret(key: String, value: String, onSaved: () -> Unit) {
        credentials.putSecret(key, value)
        refresh()
        onSaved()
    }

    fun clearCaches(onCleared: (String) -> Unit) {
        viewModelScope.launch {
            val freed = storageManager.clearCaches()
            storageStats.value = storageManager.computeStorageStats()
            onCleared("Cleared ${TimecodeFormatter.formatBytes(freed)} of cached thumbnails, waveforms & temp files.")
        }
    }
}

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val stats by viewModel.storageStats.collectAsStateWithLifecycle()
    val creds by viewModel.credentialStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var keyDialogTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(Unit) { viewModel.refresh() }

    val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    Column(modifier = Modifier.fillMaxSize().background(VoxColors.BackgroundSecondary)) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(VoxSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)
        ) {
            item {
                Text("Settings", style = MaterialTheme.typography.headlineMedium)
                Text("Preferences, storage, secure provider keys & privacy", style = MaterialTheme.typography.bodyMedium)
            }

            // Appearance & Canvas
            item {
                VoxSectionHeader("Appearance & Editor")
                Spacer(Modifier.height(VoxSpacing.Xs))
                VoxCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dark Editing Canvas", style = MaterialTheme.typography.titleMedium)
                            Text("Keep the app in Premium Light Mode while giving the video preview stage a dark cinema backdrop.", style = MaterialTheme.typography.bodyMedium)
                        }
                        Switch(checked = prefs.darkEditingCanvas, onCheckedChange = viewModel::setDarkCanvas)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Automatic Save & Recovery", style = MaterialTheme.typography.titleMedium)
                        Switch(checked = prefs.autoSaveEnabled, onCheckedChange = viewModel::setAutoSave)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Preview Quality", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PreviewQuality.entries.forEach { q ->
                            FilterChip(selected = prefs.previewQuality == q, onClick = { viewModel.setPreviewQuality(q) }, label = { Text(q.label) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Language", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = prefs.appLanguage == "en", onClick = { viewModel.setLanguage("en") }, label = { Text("English") })
                        FilterChip(selected = prefs.appLanguage == "am", onClick = { viewModel.setLanguage("am") }, label = { Text("አማርኛ (Subtitles & Text)") })
                    }
                }
            }

            // Project & Export Defaults
            item {
                VoxSectionHeader("Project & Export Defaults")
                Spacer(Modifier.height(VoxSpacing.Xs))
                VoxCard {
                    Text("Default Resolution", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(VideoResolutionPreset.SD_480P, VideoResolutionPreset.HD_720P, VideoResolutionPreset.FHD_1080P, VideoResolutionPreset.UHD_4K).forEach { r ->
                            FilterChip(selected = prefs.defaultResolution == r, onClick = { viewModel.setDefaultResolution(r) }, label = { Text(r.label.substringBefore(" ")) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Default Frame Rate", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(24, 25, 30, 60).forEach { f ->
                            FilterChip(selected = prefs.defaultFps == f, onClick = { viewModel.setDefaultFps(f) }, label = { Text("${f}fps") })
                        }
                    }
                }
            }

            // Secure AI & Voice Provider Configuration
            item {
                VoxSectionHeader("AI & Voice Providers (Keystore Encrypted)")
                Spacer(Modifier.height(VoxSpacing.Xs))
                VoxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Security, null, tint = VoxColors.AccentSecondary)
                        Spacer(Modifier.padding(4.dp))
                        Text(
                            "API keys are optional, never hardcoded, and encrypted locally with Android Keystore AES-256-GCM. Media is never uploaded without your action.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    ProviderKeyRow("OpenAI-Compatible AI Script / Storyboard", creds[SecureCredentialStore.KEY_AI_API_KEY] ?: "Not configured") {
                        keyDialogTarget = SecureCredentialStore.KEY_AI_API_KEY to "AI Script API Key"
                    }
                    ProviderKeyRow("ElevenLabs Voice-Over Synthesis", creds[SecureCredentialStore.KEY_ELEVENLABS_API_KEY] ?: "Not configured") {
                        keyDialogTarget = SecureCredentialStore.KEY_ELEVENLABS_API_KEY to "ElevenLabs API Key"
                    }
                    ProviderKeyRow("AI Image Generation Provider", creds[SecureCredentialStore.KEY_IMAGE_API_KEY] ?: "Not configured") {
                        keyDialogTarget = SecureCredentialStore.KEY_IMAGE_API_KEY to "AI Image API Key"
                    }
                    ProviderKeyRow("Whisper Speech-to-Text Captions", creds[SecureCredentialStore.KEY_STT_API_KEY] ?: "Not configured") {
                        keyDialogTarget = SecureCredentialStore.KEY_STT_API_KEY to "STT API Key"
                    }
                    Spacer(Modifier.height(10.dp))
                    var aiUrl by remember(prefs.aiBaseUrl) { mutableStateOf(prefs.aiBaseUrl) }
                    var aiModel by remember(prefs.aiModel) { mutableStateOf(prefs.aiModel) }
                    OutlinedTextField(value = aiUrl, onValueChange = { aiUrl = it }, label = { Text("AI Endpoint Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = aiModel, onValueChange = { aiModel = it }, label = { Text("AI Model Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    VoxSecondaryButton("Save AI Endpoint & Model", {
                        viewModel.setAiConfig(aiUrl, aiModel)
                        scope.launch { snackbar.showSnackbar("AI endpoint settings saved.") }
                    }, modifier = Modifier.fillMaxWidth())
                }
            }

            // Storage & Cache
            item {
                VoxSectionHeader("Storage & Cache")
                Spacer(Modifier.height(VoxSpacing.Xs))
                VoxCard {
                    stats?.let { s ->
                        Text("Media assets: ${TimecodeFormatter.formatBytes(s.assetsBytes)}", style = MaterialTheme.typography.bodyMedium)
                        Text("Voice recordings: ${TimecodeFormatter.formatBytes(s.recordingsBytes)}", style = MaterialTheme.typography.bodyMedium)
                        Text("Exported MP4s: ${TimecodeFormatter.formatBytes(s.exportsBytes)}", style = MaterialTheme.typography.bodyMedium)
                        Text("Cached thumbnails/waveforms/temp: ${TimecodeFormatter.formatBytes(s.thumbnailsBytes + s.waveformsBytes + s.tempBytes)}", style = MaterialTheme.typography.bodyMedium)
                        Text("Device free space: ${TimecodeFormatter.formatBytes(s.deviceAvailableBytes)}", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(10.dp))
                    VoxSecondaryButton(
                        text = "Clear Thumbnail & Temp Cache",
                        icon = Icons.Rounded.CleaningServices,
                        onClick = { viewModel.clearCaches { msg -> scope.launch { snackbar.showSnackbar(msg) } } },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Permissions & About
            item {
                VoxSectionHeader("Permissions, Privacy & About")
                Spacer(Modifier.height(VoxSpacing.Xs))
                VoxCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Microphone (Voice-Over)", style = MaterialTheme.typography.bodyLarge)
                        VoxPillBadge(
                            if (micGranted) "Granted" else "Not granted",
                            backgroundColor = if (micGranted) VoxColors.SuccessSoft else VoxColors.WarningSoft,
                            contentColor = if (micGranted) VoxColors.Success else VoxColors.Warning
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Storage Access", style = MaterialTheme.typography.bodyLarge)
                    Text("Uses Android Storage Access Framework (SAF) — no broad storage permission required.", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Text("VoxMotion Studio v1.0.0", style = MaterialTheme.typography.titleMedium)
                    Text("Map data & geocoding © OpenStreetMap contributors (ODbL). Built with Android Media3, MediaCodec, OpenGL ES, Room, Jetpack Compose & OSMDroid.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        SnackbarHost(snackbar)
    }

    keyDialogTarget?.let { (storageKey, label) ->
        var value by remember(storageKey) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { keyDialogTarget = null },
            icon = { Icon(Icons.Rounded.Key, null, tint = VoxColors.AccentPrimary) },
            title = { Text(label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Stored encrypted with Android Keystore AES-256-GCM. Leave blank and save to remove.")
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveSecret(storageKey, value.trim()) {
                        keyDialogTarget = null
                        scope.launch { snackbar.showSnackbar(if (value.isBlank()) "Key removed." else "Key encrypted & saved.") }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { keyDialogTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ProviderKeyRow(title: String, status: String, onConfigure: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(status, style = MaterialTheme.typography.labelSmall, color = if (status.startsWith("••")) VoxColors.Success else VoxColors.TextSecondary)
        }
        TextButton(onClick = onConfigure) { Text("Configure") }
    }
}
