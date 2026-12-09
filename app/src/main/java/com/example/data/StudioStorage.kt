package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.ui.theme.AccentColorOption
import com.example.ui.theme.GlassLevel
import com.example.ui.theme.ThemePreference
import com.example.ui.theme.UiStylePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class StudioStorage(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val sessionsFile: File by lazy {
        File(appContext.filesDir, SESSIONS_FILE_NAME)
    }

    suspend fun loadSettings(): StudioSettings = withContext(Dispatchers.IO) {
        val themeStr = prefs.getString(KEY_THEME, ThemePreference.SYSTEM.name)
        val theme = ThemePreference.entries.firstOrNull { it.name == themeStr } ?: ThemePreference.SYSTEM
        val styleStr = prefs.getString(KEY_UI_STYLE, UiStylePreset.ANDROID.name)
        val uiStyle = UiStylePreset.entries.firstOrNull { it.name == styleStr } ?: UiStylePreset.ANDROID
        val accentStr = prefs.getString(KEY_ACCENT_COLOR, AccentColorOption.CYAN.name)
        val accent = AccentColorOption.entries.firstOrNull { it.name == accentStr } ?: AccentColorOption.CYAN
        val glassStr = prefs.getString(KEY_GLASS_LEVEL, GlassLevel.FROSTED.name)
        val glass = GlassLevel.entries.firstOrNull { it.name == glassStr } ?: GlassLevel.FROSTED
        val lastSync = prefs.getLong(KEY_LAST_SYNC, -1L).takeIf { it > 0L }

        StudioSettings(
            apiKey = prefs.getString(KEY_API_KEY, "").orEmpty(),
            selectedModelId = prefs.getString(KEY_SELECTED_MODEL, FreeModelCatalog.DEFAULT_MODEL_ID)
                .orEmpty()
                .ifBlank { FreeModelCatalog.DEFAULT_MODEL_ID },
            systemInstruction = prefs.getString(KEY_SYSTEM_INSTRUCTION, "").orEmpty(),
            temperature = prefs.getFloat(KEY_TEMPERATURE, 0.7f).coerceIn(0f, 2f),
            maxOutputTokens = prefs.getInt(KEY_MAX_TOKENS, 2048).coerceIn(256, 8192),
            streamingEnabled = prefs.getBoolean(KEY_STREAMING, true),
            saveHistory = prefs.getBoolean(KEY_SAVE_HISTORY, true),
            themePreference = theme,
            uiStylePreset = uiStyle,
            accentColor = accent,
            glassLevel = glass,
            keyVerified = prefs.getBoolean(KEY_VERIFIED, false),
            lastSyncedAtMs = lastSync,
            githubToken = prefs.getString(KEY_GITHUB_TOKEN, "").orEmpty(),
            githubRepoName = prefs.getString(KEY_GITHUB_REPO, "lite-studio-apps")
                .orEmpty()
                .ifBlank { "lite-studio-apps" }
        )
    }

    suspend fun saveSettings(settings: StudioSettings) = withContext(Dispatchers.IO) {
        prefs.edit()
            .putString(KEY_API_KEY, settings.apiKey.trim())
            .putString(KEY_SELECTED_MODEL, settings.selectedModelId)
            .putString(KEY_SYSTEM_INSTRUCTION, settings.systemInstruction)
            .putFloat(KEY_TEMPERATURE, settings.temperature)
            .putInt(KEY_MAX_TOKENS, settings.maxOutputTokens)
            .putBoolean(KEY_STREAMING, settings.streamingEnabled)
            .putBoolean(KEY_SAVE_HISTORY, settings.saveHistory)
            .putString(KEY_THEME, settings.themePreference.name)
            .putString(KEY_UI_STYLE, settings.uiStylePreset.name)
            .putString(KEY_ACCENT_COLOR, settings.accentColor.name)
            .putString(KEY_GLASS_LEVEL, settings.glassLevel.name)
            .putBoolean(KEY_VERIFIED, settings.keyVerified)
            .putLong(KEY_LAST_SYNC, settings.lastSyncedAtMs ?: -1L)
            .putString(KEY_GITHUB_TOKEN, settings.githubToken.trim())
            .putString(KEY_GITHUB_REPO, settings.githubRepoName.trim().ifBlank { "lite-studio-apps" })
            .apply()
    }

    suspend fun loadSyncedModels(): List<AiModelInfo> = withContext(Dispatchers.IO) {
        val raw = prefs.getString(KEY_SYNCED_MODELS, null) ?: return@withContext emptyList()
        try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val catName = obj.optString("category", ModelCategory.ALL.name)
                val category = ModelCategory.entries.firstOrNull { it.name == catName } ?: ModelCategory.ALL
                AiModelInfo(
                    id = id,
                    displayName = obj.optString("displayName", id),
                    description = obj.optString("description", ""),
                    category = category,
                    tierTag = obj.optString("tierTag", "Live Model"),
                    inputTokenLimit = obj.optInt("inputTokenLimit", 32_768),
                    outputTokenLimit = obj.optInt("outputTokenLimit", 8_192),
                    isLiveSynced = true
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun saveSyncedModels(models: List<AiModelInfo>) = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        models.forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("displayName", m.displayName)
                    .put("description", m.description)
                    .put("category", m.category.name)
                    .put("tierTag", m.tierTag)
                    .put("inputTokenLimit", m.inputTokenLimit)
                    .put("outputTokenLimit", m.outputTokenLimit)
            )
        }
        prefs.edit().putString(KEY_SYNCED_MODELS, arr.toString()).apply()
    }

    suspend fun loadCustomModelIds(): List<String> = withContext(Dispatchers.IO) {
        val raw = prefs.getString(KEY_CUSTOM_MODELS, null) ?: return@withContext emptyList()
        try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optString(i).takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun saveCustomModelIds(ids: List<String>) = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        ids.distinct().forEach { arr.put(it) }
        prefs.edit().putString(KEY_CUSTOM_MODELS, arr.toString()).apply()
    }

    suspend fun loadSessions(): List<ChatSession> = withContext(Dispatchers.IO) {
        if (!sessionsFile.exists()) return@withContext emptyList()
        try {
            val content = sessionsFile.readText()
            if (content.isBlank()) return@withContext emptyList()
            val arr = JSONArray(content)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val msgsArr = obj.optJSONArray("messages") ?: JSONArray()
                val msgs = (0 until msgsArr.length()).mapNotNull { j ->
                    val mObj = msgsArr.optJSONObject(j) ?: return@mapNotNull null
                    val role = if (mObj.optString("role") == "USER") MessageRole.USER else MessageRole.MODEL
                    ChatMessage(
                        id = mObj.optString("id"),
                        role = role,
                        text = mObj.optString("text"),
                        modelId = mObj.optString("modelId").takeIf { it.isNotBlank() },
                        hasImage = mObj.optBoolean("hasImage", false),
                        timestampMs = mObj.optLong("timestampMs", 0L),
                        isError = mObj.optBoolean("isError", false)
                    )
                }
                ChatSession(
                    id = obj.optString("id"),
                    title = obj.optString("title", "New Chat"),
                    modelId = obj.optString("modelId", FreeModelCatalog.DEFAULT_MODEL_ID),
                    updatedAtMs = obj.optLong("updatedAtMs", 0L),
                    messages = msgs
                )
            }.sortedByDescending { it.updatedAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun saveSessions(sessions: List<ChatSession>) = withContext(Dispatchers.IO) {
        val capped = sessions.sortedByDescending { it.updatedAtMs }.take(MAX_SAVED_SESSIONS)
        val arr = JSONArray()
        capped.forEach { s ->
            val msgsArr = JSONArray()
            s.messages.filter { !it.isError }.takeLast(MAX_MESSAGES_PER_SESSION).forEach { m ->
                msgsArr.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("role", m.role.name)
                        .put("text", m.text)
                        .put("modelId", m.modelId ?: "")
                        .put("hasImage", m.hasImage)
                        .put("timestampMs", m.timestampMs)
                        .put("isError", m.isError)
                )
            }
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("title", s.title)
                    .put("modelId", s.modelId)
                    .put("updatedAtMs", s.updatedAtMs)
                    .put("messages", msgsArr)
            )
        }
        sessionsFile.writeText(arr.toString())
    }

    suspend fun clearSessions() = withContext(Dispatchers.IO) {
        if (sessionsFile.exists()) {
            sessionsFile.delete()
        }
    }

    companion object {
        private const val PREFS_NAME = "lite_studio_prefs"
        private const val SESSIONS_FILE_NAME = "sessions.json"
        private const val MAX_SAVED_SESSIONS = 20
        private const val MAX_MESSAGES_PER_SESSION = 60

        private const val KEY_API_KEY = "api_key"
        private const val KEY_SELECTED_MODEL = "selected_model"
        private const val KEY_SYSTEM_INSTRUCTION = "system_instruction"
        private const val KEY_TEMPERATURE = "temperature"
        private const val KEY_MAX_TOKENS = "max_tokens"
        private const val KEY_STREAMING = "streaming"
        private const val KEY_SAVE_HISTORY = "save_history"
        private const val KEY_THEME = "theme"
        private const val KEY_VERIFIED = "key_verified"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_SYNCED_MODELS = "synced_models"
        private const val KEY_CUSTOM_MODELS = "custom_models"
        private const val KEY_GITHUB_TOKEN = "github_token"
        private const val KEY_GITHUB_REPO = "github_repo"
        private const val KEY_UI_STYLE = "ui_style_preset"
        private const val KEY_ACCENT_COLOR = "accent_color"
        private const val KEY_GLASS_LEVEL = "glass_level"
    }
}
