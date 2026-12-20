package com.voxmotion.core.network

import com.voxmotion.core.common.DispatcherProvider
import com.voxmotion.core.common.SecureCredentialStore
import com.voxmotion.core.database.PreferencesManager
import com.voxmotion.core.model.GeoPoint
import com.voxmotion.core.model.StoryboardScene
import com.voxmotion.core.model.SubtitleCue
import com.voxmotion.core.model.SrtCodec
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class GeocodedPlace(
    val displayName: String,
    val shortName: String,
    val point: GeoPoint
)

@Serializable
data class VoiceOption(
    val voiceId: String,
    val name: String,
    val category: String = "",
    val previewUrl: String? = null
)

interface GeocodingProvider {
    suspend fun search(query: String, limit: Int = 6): Result<List<GeocodedPlace>>
}

interface AiScriptProvider {
    fun isConfigured(): Boolean
    suspend fun generateDocumentaryResponse(systemPrompt: String, userPrompt: String): Result<String>
    suspend fun generateStoryboardFromScript(script: String): Result<List<StoryboardScene>>
}

interface AiImageProvider {
    fun isConfigured(): Boolean
    suspend fun generateImageBytes(prompt: String, size: String = "1024x1024"): Result<ByteArray>
}

interface AiVideoProvider {
    fun isConfigured(): Boolean
    suspend fun submitVideoGeneration(prompt: String, durationSec: Int): Result<String>
}

interface VoiceProvider {
    fun isConfigured(): Boolean
    suspend fun listVoices(): Result<List<VoiceOption>>
    suspend fun synthesizeSpeech(text: String, voiceId: String, stability: Float = 0.5f, similarityBoost: Float = 0.75f): Result<ByteArray>
}

interface SpeechToTextProvider {
    fun isConfigured(): Boolean
    suspend fun transcribeAudioToSrt(audioFile: File, languageTag: String? = null): Result<List<SubtitleCue>>
}

@Singleton
class NominatimGeocodingProvider @Inject constructor(
    private val client: OkHttpClient,
    private val dispatchers: DispatcherProvider
) : GeocodingProvider {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun search(query: String, limit: Int): Result<List<GeocodedPlace>> = withContext(dispatchers.io) {
        runCatching {
            val trimmed = query.trim()
            require(trimmed.length >= 2) { "Enter at least 2 characters to search." }
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val req = Request.Builder()
                .url("https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=$limit")
                .header("User-Agent", "VoxMotionStudioAndroid/1.0 (Documentary Editor)")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("Location service returned HTTP ${res.code}. Check internet connection.")
                val body = res.body?.string().orEmpty()
                val arr = json.parseToJsonElement(body).jsonArray
                arr.mapNotNull { el ->
                    val obj = el.jsonObject
                    val lat = obj["lat"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val lon = obj["lon"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val full = obj["display_name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    GeocodedPlace(
                        displayName = full,
                        shortName = obj["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: full.substringBefore(","),
                        point = GeoPoint(lat, lon)
                    )
                }
            }
        }
    }
}

@Singleton
class OpenAiCompatibleScriptProvider @Inject constructor(
    private val client: OkHttpClient,
    private val credentials: SecureCredentialStore,
    private val preferences: PreferencesManager,
    private val dispatchers: DispatcherProvider
) : AiScriptProvider {
    private val json = Json { ignoreUnknownKeys = true }

    override fun isConfigured(): Boolean = credentials.hasSecret(SecureCredentialStore.KEY_AI_API_KEY)

    override suspend fun generateDocumentaryResponse(systemPrompt: String, userPrompt: String): Result<String> =
        withContext(dispatchers.io) {
            runCatching {
                val apiKey = credentials.getSecret(SecureCredentialStore.KEY_AI_API_KEY)
                    ?: error("No AI API key configured. Add your provider key in Settings → AI Providers.")
                val prefs = preferences.preferences.first()
                val payload = buildJsonObject {
                    put("model", prefs.aiModel)
                    put("messages", buildJsonArray {
                        add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                        add(buildJsonObject { put("role", "user"); put("content", userPrompt) })
                    })
                    put("temperature", 0.7)
                }
                val req = Request.Builder()
                    .url("${prefs.aiBaseUrl.trimEnd('/')}/chat/completions")
                    .header("Authorization", "Bearer $apiKey")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) error("AI provider HTTP ${res.code}: ${raw.take(240)}")
                    val obj = json.parseToJsonElement(raw).jsonObject
                    obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
                        ?: error("Empty AI response received.")
                }
            }
        }

    override suspend fun generateStoryboardFromScript(script: String): Result<List<StoryboardScene>> = runCatching {
        val sys = """
            You are a documentary director. Return strictly a JSON array of objects with keys:
            sceneNumber (int), title (string), durationMs (int), narration (string),
            visualDescription (string), onScreenText (string), cameraMovement (string),
            animationInstructions (string), mapRequirement (string or null).
            Do not wrap in markdown fences.
        """.trimIndent()
        val raw = generateDocumentaryResponse(sys, "Create a storyboard from this script:\n$script").getOrThrow()
            .trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        json.decodeFromString<List<StoryboardScene>>(raw)
    }
}

@Singleton
class OpenAiCompatibleImageProvider @Inject constructor(
    private val client: OkHttpClient,
    private val credentials: SecureCredentialStore,
    private val preferences: PreferencesManager,
    private val dispatchers: DispatcherProvider
) : AiImageProvider {
    private val json = Json { ignoreUnknownKeys = true }

    override fun isConfigured(): Boolean = credentials.hasSecret(SecureCredentialStore.KEY_IMAGE_API_KEY)

    override suspend fun generateImageBytes(prompt: String, size: String): Result<ByteArray> = withContext(dispatchers.io) {
        runCatching {
            val apiKey = credentials.getSecret(SecureCredentialStore.KEY_IMAGE_API_KEY)
                ?: error("No AI Image API key configured. Add it in Settings → AI Providers.")
            val prefs = preferences.preferences.first()
            val payload = buildJsonObject {
                put("prompt", prompt)
                put("n", 1)
                put("size", size)
                put("response_format", "b64_json")
            }
            val req = Request.Builder()
                .url("${prefs.imageBaseUrl.trimEnd('/')}/images/generations")
                .header("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("Image provider HTTP ${res.code}: ${raw.take(220)}")
                val obj = json.parseToJsonElement(raw).jsonObject
                val firstItem = obj["data"]?.jsonArray?.firstOrNull()?.jsonObject ?: error("No image returned.")
                val b64 = firstItem["b64_json"]?.jsonPrimitive?.content
                if (!b64.isNullOrBlank()) {
                    Base64.getDecoder().decode(b64)
                } else {
                    val url = firstItem["url"]?.jsonPrimitive?.content ?: error("No image data in response.")
                    client.newCall(Request.Builder().url(url).get().build()).execute().use { imgRes ->
                        if (!imgRes.isSuccessful) error("Failed downloading generated image (${imgRes.code}).")
                        imgRes.body?.bytes() ?: error("Downloaded empty image.")
                    }
                }
            }
        }
    }
}

@Singleton
class DefaultAiVideoProvider @Inject constructor(
    private val credentials: SecureCredentialStore
) : AiVideoProvider {
    override fun isConfigured(): Boolean = credentials.hasSecret(SecureCredentialStore.KEY_VIDEO_API_KEY)

    override suspend fun submitVideoGeneration(prompt: String, durationSec: Int): Result<String> {
        return Result.failure(
            IllegalStateException(
                if (!isConfigured()) {
                    "No AI Video provider configured. Add an API key in Settings → AI Providers or import recorded video clips directly."
                } else {
                    "Connect a compatible video generation webhook adapter for your provider to submit '$prompt' (${durationSec}s)."
                }
            )
        )
    }
}

@Singleton
class ElevenLabsVoiceProvider @Inject constructor(
    private val client: OkHttpClient,
    private val credentials: SecureCredentialStore,
    private val dispatchers: DispatcherProvider
) : VoiceProvider {
    private val json = Json { ignoreUnknownKeys = true }

    override fun isConfigured(): Boolean = credentials.hasSecret(SecureCredentialStore.KEY_ELEVENLABS_API_KEY)

    override suspend fun listVoices(): Result<List<VoiceOption>> = withContext(dispatchers.io) {
        runCatching {
            val apiKey = credentials.getSecret(SecureCredentialStore.KEY_ELEVENLABS_API_KEY)
                ?: error("ElevenLabs API key not configured. Add it in Settings → Voice Providers.")
            val req = Request.Builder()
                .url("https://api.elevenlabs.io/v1/voices")
                .header("xi-api-key", apiKey)
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("ElevenLabs HTTP ${res.code}: ${raw.take(220)}")
                val voices = json.parseToJsonElement(raw).jsonObject["voices"]?.jsonArray ?: error("Invalid voices response.")
                voices.mapNotNull { el ->
                    val o = el.jsonObject
                    val id = o["voice_id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val name = o["name"]?.jsonPrimitive?.content ?: id
                    VoiceOption(
                        voiceId = id,
                        name = name,
                        category = o["category"]?.jsonPrimitive?.content.orEmpty(),
                        previewUrl = o["preview_url"]?.jsonPrimitive?.content
                    )
                }
            }
        }
    }

    override suspend fun synthesizeSpeech(
        text: String,
        voiceId: String,
        stability: Float,
        similarityBoost: Float
    ): Result<ByteArray> = withContext(dispatchers.io) {
        runCatching {
            val apiKey = credentials.getSecret(SecureCredentialStore.KEY_ELEVENLABS_API_KEY)
                ?: error("ElevenLabs API key not configured. Add it in Settings → Voice Providers.")
            require(text.isNotBlank()) { "Narration text cannot be empty." }
            val payload = buildJsonObject {
                put("text", text)
                put("model_id", "eleven_multilingual_v2")
                put("voice_settings", buildJsonObject {
                    put("stability", stability.coerceIn(0f, 1f))
                    put("similarity_boost", similarityBoost.coerceIn(0f, 1f))
                })
            }
            val req = Request.Builder()
                .url("https://api.elevenlabs.io/v1/text-to-speech/$voiceId")
                .header("xi-api-key", apiKey)
                .header("Accept", "audio/mpeg")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("Voice generation failed (HTTP ${res.code}). Verify API key & quota.")
                res.body?.bytes()?.takeIf { it.isNotEmpty() } ?: error("Received empty audio stream.")
            }
        }
    }
}

@Singleton
class OpenAiWhisperSttProvider @Inject constructor(
    private val client: OkHttpClient,
    private val credentials: SecureCredentialStore,
    private val preferences: PreferencesManager,
    private val dispatchers: DispatcherProvider
) : SpeechToTextProvider {
    override fun isConfigured(): Boolean = credentials.hasSecret(SecureCredentialStore.KEY_STT_API_KEY)

    override suspend fun transcribeAudioToSrt(audioFile: File, languageTag: String?): Result<List<SubtitleCue>> =
        withContext(dispatchers.io) {
            runCatching {
                val apiKey = credentials.getSecret(SecureCredentialStore.KEY_STT_API_KEY)
                    ?: error("No Speech-to-Text API key configured. Add it in Settings → AI Providers.")
                require(audioFile.exists()) { "Audio file not found." }
                val prefs = preferences.preferences.first()
                val bodyBuilder = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("file", audioFile.name, audioFile.asRequestBody("audio/mpeg".toMediaType()))
                    .addFormDataPart("model", "whisper-1")
                    .addFormDataPart("response_format", "srt")
                if (!languageTag.isNullOrBlank()) {
                    bodyBuilder.addFormDataPart("language", languageTag)
                }
                val req = Request.Builder()
                    .url("${prefs.sttBaseUrl.trimEnd('/')}/audio/transcriptions")
                    .header("Authorization", "Bearer $apiKey")
                    .post(bodyBuilder.build())
                    .build()
                client.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) error("Transcription HTTP ${res.code}: ${raw.take(200)}")
                    SrtCodec.parse(raw)
                }
            }
        }
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    @Provides @Singleton fun provideGeocoder(impl: NominatimGeocodingProvider): GeocodingProvider = impl
    @Provides @Singleton fun provideAiScript(impl: OpenAiCompatibleScriptProvider): AiScriptProvider = impl
    @Provides @Singleton fun provideAiImage(impl: OpenAiCompatibleImageProvider): AiImageProvider = impl
    @Provides @Singleton fun provideAiVideo(impl: DefaultAiVideoProvider): AiVideoProvider = impl
    @Provides @Singleton fun provideVoice(impl: ElevenLabsVoiceProvider): VoiceProvider = impl
    @Provides @Singleton fun provideStt(impl: OpenAiWhisperSttProvider): SpeechToTextProvider = impl
}
