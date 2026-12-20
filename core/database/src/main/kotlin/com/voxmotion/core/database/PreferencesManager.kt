package com.voxmotion.core.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.voxmotion.core.model.PreviewQuality
import com.voxmotion.core.model.VideoResolutionPreset
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.voxDataStore: DataStore<Preferences> by preferencesDataStore(name = "voxmotion_prefs")

data class StudioPreferences(
    val darkEditingCanvas: Boolean = true,
    val previewQuality: PreviewQuality = PreviewQuality.MEDIUM,
    val defaultResolution: VideoResolutionPreset = VideoResolutionPreset.FHD_1080P,
    val defaultFps: Int = 30,
    val appLanguage: String = "en",
    val activeEditingProjectId: String? = null,
    val aiBaseUrl: String = "https://api.openai.com/v1",
    val aiModel: String = "gpt-4o-mini",
    val elevenLabsVoiceId: String = "21m00Tcm4TlvDq8ikWAM",
    val sttBaseUrl: String = "https://api.openai.com/v1",
    val imageBaseUrl: String = "https://api.openai.com/v1",
    val autoSaveEnabled: Boolean = true,
    val showSafeAreaGuides: Boolean = false
)

@Singleton
class PreferencesManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val DARK_CANVAS = booleanPreferencesKey("dark_editing_canvas")
        val PREVIEW_QUALITY = stringPreferencesKey("preview_quality")
        val DEFAULT_RES = stringPreferencesKey("default_resolution")
        val DEFAULT_FPS = intPreferencesKey("default_fps")
        val APP_LANG = stringPreferencesKey("app_language")
        val ACTIVE_PROJECT = stringPreferencesKey("active_editing_project_id")
        val AI_BASE_URL = stringPreferencesKey("ai_base_url")
        val AI_MODEL = stringPreferencesKey("ai_model")
        val ELEVENLABS_VOICE_ID = stringPreferencesKey("elevenlabs_voice_id")
        val STT_BASE_URL = stringPreferencesKey("stt_base_url")
        val IMAGE_BASE_URL = stringPreferencesKey("image_base_url")
        val AUTO_SAVE = booleanPreferencesKey("auto_save_enabled")
        val SAFE_GUIDES = booleanPreferencesKey("show_safe_area_guides")
    }

    val preferences: Flow<StudioPreferences> = context.voxDataStore.data.map { p ->
        StudioPreferences(
            darkEditingCanvas = p[Keys.DARK_CANVAS] ?: true,
            previewQuality = runCatching {
                PreviewQuality.valueOf(p[Keys.PREVIEW_QUALITY] ?: PreviewQuality.MEDIUM.name)
            }.getOrDefault(PreviewQuality.MEDIUM),
            defaultResolution = runCatching {
                VideoResolutionPreset.valueOf(p[Keys.DEFAULT_RES] ?: VideoResolutionPreset.FHD_1080P.name)
            }.getOrDefault(VideoResolutionPreset.FHD_1080P),
            defaultFps = p[Keys.DEFAULT_FPS] ?: 30,
            appLanguage = p[Keys.APP_LANG] ?: "en",
            activeEditingProjectId = p[Keys.ACTIVE_PROJECT],
            aiBaseUrl = p[Keys.AI_BASE_URL] ?: "https://api.openai.com/v1",
            aiModel = p[Keys.AI_MODEL] ?: "gpt-4o-mini",
            elevenLabsVoiceId = p[Keys.ELEVENLABS_VOICE_ID] ?: "21m00Tcm4TlvDq8ikWAM",
            sttBaseUrl = p[Keys.STT_BASE_URL] ?: "https://api.openai.com/v1",
            imageBaseUrl = p[Keys.IMAGE_BASE_URL] ?: "https://api.openai.com/v1",
            autoSaveEnabled = p[Keys.AUTO_SAVE] ?: true,
            showSafeAreaGuides = p[Keys.SAFE_GUIDES] ?: false
        )
    }

    suspend fun setDarkEditingCanvas(enabled: Boolean) {
        context.voxDataStore.edit { it[Keys.DARK_CANVAS] = enabled }
    }

    suspend fun setPreviewQuality(quality: PreviewQuality) {
        context.voxDataStore.edit { it[Keys.PREVIEW_QUALITY] = quality.name }
    }

    suspend fun setDefaultResolution(res: VideoResolutionPreset) {
        context.voxDataStore.edit { it[Keys.DEFAULT_RES] = res.name }
    }

    suspend fun setDefaultFps(fps: Int) {
        context.voxDataStore.edit { it[Keys.DEFAULT_FPS] = fps.coerceIn(24, 60) }
    }

    suspend fun setAppLanguage(langTag: String) {
        context.voxDataStore.edit { it[Keys.APP_LANG] = langTag }
    }

    suspend fun setActiveEditingProjectId(id: String?) {
        context.voxDataStore.edit {
            if (id == null) it.remove(Keys.ACTIVE_PROJECT) else it[Keys.ACTIVE_PROJECT] = id
        }
    }

    suspend fun setAiConfig(baseUrl: String, model: String) {
        context.voxDataStore.edit {
            it[Keys.AI_BASE_URL] = baseUrl.trim().trimEnd('/')
            it[Keys.AI_MODEL] = model.trim()
        }
    }

    suspend fun setElevenLabsVoiceId(voiceId: String) {
        context.voxDataStore.edit { it[Keys.ELEVENLABS_VOICE_ID] = voiceId.trim() }
    }

    suspend fun setSttBaseUrl(url: String) {
        context.voxDataStore.edit { it[Keys.STT_BASE_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setImageBaseUrl(url: String) {
        context.voxDataStore.edit { it[Keys.IMAGE_BASE_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setAutoSaveEnabled(enabled: Boolean) {
        context.voxDataStore.edit { it[Keys.AUTO_SAVE] = enabled }
    }

    suspend fun setSafeAreaGuides(enabled: Boolean) {
        context.voxDataStore.edit { it[Keys.SAFE_GUIDES] = enabled }
    }
}
