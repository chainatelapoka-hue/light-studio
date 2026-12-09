package com.example.data

import com.example.ui.theme.AccentColorOption
import com.example.ui.theme.GlassLevel
import com.example.ui.theme.ThemePreference
import com.example.ui.theme.UiStylePreset

enum class ModelCategory(val label: String) {
    ALL("All"),
    FLASH("Flash"),
    PRO("Pro"),
    GEMMA("Gemma"),
    CUSTOM("Custom")
}

data class AiModelInfo(
    val id: String,
    val displayName: String,
    val description: String,
    val category: ModelCategory,
    val tierTag: String,
    val inputTokenLimit: Int = 1_048_576,
    val outputTokenLimit: Int = 65_536,
    val isLiveSynced: Boolean = false,
    val isCustom: Boolean = false
) {
    val supportsSystemInstructionField: Boolean
        get() = !id.startsWith("gemma", ignoreCase = true)

    fun formattedContextLimit(): String {
        return when {
            inputTokenLimit >= 1_000_000 -> "${inputTokenLimit / 1_000_000}M ctx"
            inputTokenLimit >= 1_000 -> "${inputTokenLimit / 1_000}K ctx"
            else -> "$inputTokenLimit ctx"
        }
    }
}

enum class MessageRole {
    USER, MODEL
}

data class ChatMessage(
    val id: String,
    val role: MessageRole,
    val text: String,
    val modelId: String? = null,
    val hasImage: Boolean = false,
    val imageBase64: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
    val isError: Boolean = false
)

data class ChatSession(
    val id: String,
    val title: String,
    val modelId: String,
    val updatedAtMs: Long,
    val messages: List<ChatMessage>
)

data class StudioSettings(
    val apiKey: String = "",
    val selectedModelId: String = FreeModelCatalog.DEFAULT_MODEL_ID,
    val systemInstruction: String = "",
    val temperature: Float = 0.7f,
    val maxOutputTokens: Int = 2048,
    val streamingEnabled: Boolean = true,
    val saveHistory: Boolean = true,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val uiStylePreset: UiStylePreset = UiStylePreset.ANDROID,
    val accentColor: AccentColorOption = AccentColorOption.CYAN,
    val glassLevel: GlassLevel = GlassLevel.FROSTED,
    val keyVerified: Boolean = false,
    val lastSyncedAtMs: Long? = null,
    val githubToken: String = "",
    val githubRepoName: String = "lite-studio-apps"
)

sealed interface StreamEvent {
    data object Thinking : StreamEvent
    data class Delta(val text: String) : StreamEvent
    data class Error(val message: String) : StreamEvent
    data object Done : StreamEvent
}
