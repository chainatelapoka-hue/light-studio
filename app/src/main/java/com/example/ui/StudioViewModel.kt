package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiModelInfo
import com.example.data.AttachedImage
import com.example.data.ChatMessage
import com.example.data.ChatSession
import com.example.data.FreeModelCatalog
import com.example.data.GeminiRestClient
import com.example.data.ImageCompressor
import com.example.data.MessageRole
import com.example.data.ModelCategory
import com.example.data.StreamEvent
import com.example.data.StudioSettings
import com.example.data.StudioStorage
import com.example.ui.theme.AccentColorOption
import com.example.ui.theme.GlassLevel
import com.example.ui.theme.ThemePreference
import com.example.ui.theme.UiStylePreset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class StudioDestination {
    CHAT, SETTINGS, BUILDER
}

sealed interface KeyVerificationState {
    data object Idle : KeyVerificationState
    data object Verifying : KeyVerificationState
    data class Verified(val modelCount: Int) : KeyVerificationState
    data class Failed(val message: String) : KeyVerificationState
}

data class StudioUiState(
    val isReady: Boolean = false,
    val destination: StudioDestination = StudioDestination.CHAT,
    val settings: StudioSettings = StudioSettings(),
    val availableModels: List<AiModelInfo> = FreeModelCatalog.defaultFreeModels,
    val modelFilterCategory: ModelCategory = ModelCategory.ALL,
    val modelSearchQuery: String = "",
    val isSyncingModels: Boolean = false,
    val modelSyncError: String? = null,
    val keyVerificationState: KeyVerificationState = KeyVerificationState.Idle,
    val currentSessionId: String = UUID.randomUUID().toString(),
    val messages: List<ChatMessage> = emptyList(),
    val savedSessions: List<ChatSession> = emptyList(),
    val promptInput: String = "",
    val attachedImage: AttachedImage? = null,
    val isGenerating: Boolean = false,
    val isThinking: Boolean = false,
    val showModelPicker: Boolean = false,
    val showHistorySheet: Boolean = false,
    val snackbarMessage: String? = null
) {
    val activeModel: AiModelInfo
        get() = availableModels.firstOrNull { it.id == settings.selectedModelId }
            ?: AiModelInfo(
                id = settings.selectedModelId,
                displayName = settings.selectedModelId,
                description = "Selected Gemini model",
                category = FreeModelCatalog.classifyCategory(settings.selectedModelId.lowercase()),
                tierTag = "Model"
            )

    val filteredModels: List<AiModelInfo>
        get() {
            val query = modelSearchQuery.trim().lowercase()
            return availableModels.filter { model ->
                val matchesCat = modelFilterCategory == ModelCategory.ALL ||
                    model.category == modelFilterCategory
                val matchesQuery = query.isEmpty() ||
                    model.id.lowercase().contains(query) ||
                    model.displayName.lowercase().contains(query)
                matchesCat && matchesQuery
            }
        }
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val storage = StudioStorage(application)
    private val restClient = GeminiRestClient()

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var generationJob: Job? = null
    private var syncedModelsCache: List<AiModelInfo> = emptyList()
    private var customModelIdsCache: List<String> = emptyList()

    init {
        loadInitialData()
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            val settings = storage.loadSettings()
            val synced = storage.loadSyncedModels()
            val customIds = storage.loadCustomModelIds()
            val sessions = if (settings.saveHistory) storage.loadSessions() else emptyList()

            syncedModelsCache = synced
            customModelIdsCache = customIds
            val merged = FreeModelCatalog.mergeModels(synced, customIds)

            _uiState.update {
                it.copy(
                    isReady = true,
                    settings = settings,
                    availableModels = merged,
                    savedSessions = sessions,
                    keyVerificationState = if (settings.keyVerified && synced.isNotEmpty()) {
                        KeyVerificationState.Verified(synced.size)
                    } else {
                        KeyVerificationState.Idle
                    }
                )
            }
        }
    }

    fun navigateTo(destination: StudioDestination) {
        _uiState.update { it.copy(destination = destination) }
    }

    fun setShowModelPicker(show: Boolean) {
        _uiState.update {
            it.copy(
                showModelPicker = show,
                modelSyncError = if (show) it.modelSyncError else null
            )
        }
    }

    fun setShowHistorySheet(show: Boolean) {
        _uiState.update { it.copy(showHistorySheet = show) }
    }

    fun updatePromptInput(text: String) {
        _uiState.update { it.copy(promptInput = text) }
    }

    fun updateModelFilter(category: ModelCategory) {
        _uiState.update { it.copy(modelFilterCategory = category) }
    }

    fun updateModelSearchQuery(query: String) {
        _uiState.update { it.copy(modelSearchQuery = query) }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun attachImage(uri: Uri) {
        viewModelScope.launch {
            val compressed = ImageCompressor.compressFromUri(getApplication(), uri)
            if (compressed == null) {
                showMessage("Could not load image.")
            } else {
                _uiState.update { it.copy(attachedImage = compressed) }
            }
        }
    }

    fun removeAttachedImage() {
        _uiState.update { it.copy(attachedImage = null) }
    }

    fun selectModel(modelId: String) {
        val updatedSettings = _uiState.value.settings.copy(selectedModelId = modelId)
        _uiState.update {
            it.copy(
                settings = updatedSettings,
                showModelPicker = false
            )
        }
        viewModelScope.launch {
            storage.saveSettings(updatedSettings)
        }
    }

    fun addCustomModel(rawId: String) {
        val cleanId = rawId.trim().removePrefix("models/")
        if (cleanId.isBlank()) return
        if (!customModelIdsCache.contains(cleanId)) {
            customModelIdsCache = customModelIdsCache + cleanId
        }
        val merged = FreeModelCatalog.mergeModels(syncedModelsCache, customModelIdsCache)
        val updatedSettings = _uiState.value.settings.copy(selectedModelId = cleanId)
        _uiState.update {
            it.copy(
                availableModels = merged,
                settings = updatedSettings,
                showModelPicker = false,
                snackbarMessage = "Switched to $cleanId"
            )
        }
        viewModelScope.launch {
            storage.saveCustomModelIds(customModelIdsCache)
            storage.saveSettings(updatedSettings)
        }
    }

    fun syncLiveModels() {
        val apiKey = _uiState.value.settings.apiKey.trim()
        if (apiKey.isBlank()) {
            _uiState.update {
                it.copy(modelSyncError = "Add your API key in Settings first to sync live models.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingModels = true, modelSyncError = null) }
            val result = restClient.fetchAvailableModels(apiKey)
            result.fold(
                onSuccess = { models ->
                    syncedModelsCache = models
                    val merged = FreeModelCatalog.mergeModels(models, customModelIdsCache)
                    val currentSelected = _uiState.value.settings.selectedModelId
                    val validSelected = if (merged.any { it.id == currentSelected }) {
                        currentSelected
                    } else {
                        models.firstOrNull()?.id ?: currentSelected
                    }
                    val updatedSettings = _uiState.value.settings.copy(
                        selectedModelId = validSelected,
                        keyVerified = true,
                        lastSyncedAtMs = System.currentTimeMillis()
                    )
                    storage.saveSyncedModels(models)
                    storage.saveSettings(updatedSettings)
                    _uiState.update {
                        it.copy(
                            isSyncingModels = false,
                            availableModels = merged,
                            settings = updatedSettings,
                            keyVerificationState = KeyVerificationState.Verified(models.size),
                            snackbarMessage = "Synced ${models.size} live models"
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isSyncingModels = false,
                            modelSyncError = error.localizedMessage ?: "Failed to sync models."
                        )
                    }
                }
            )
        }
    }

    fun saveAndVerifyApiKey(rawKey: String) {
        val cleanKey = rawKey.trim()
        if (cleanKey.isBlank()) {
            val updated = _uiState.value.settings.copy(apiKey = "", keyVerified = false)
            _uiState.update {
                it.copy(
                    settings = updated,
                    keyVerificationState = KeyVerificationState.Failed("API key cannot be empty.")
                )
            }
            viewModelScope.launch { storage.saveSettings(updated) }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    settings = it.settings.copy(apiKey = cleanKey, keyVerified = false),
                    keyVerificationState = KeyVerificationState.Verifying
                )
            }
            val result = restClient.fetchAvailableModels(cleanKey)
            result.fold(
                onSuccess = { models ->
                    syncedModelsCache = models
                    val merged = FreeModelCatalog.mergeModels(models, customModelIdsCache)
                    val currentSelected = _uiState.value.settings.selectedModelId
                    val validSelected = if (merged.any { it.id == currentSelected }) {
                        currentSelected
                    } else {
                        models.firstOrNull()?.id ?: currentSelected
                    }
                    val updated = _uiState.value.settings.copy(
                        apiKey = cleanKey,
                        selectedModelId = validSelected,
                        keyVerified = true,
                        lastSyncedAtMs = System.currentTimeMillis()
                    )
                    storage.saveSyncedModels(models)
                    storage.saveSettings(updated)
                    _uiState.update {
                        it.copy(
                            settings = updated,
                            availableModels = merged,
                            keyVerificationState = KeyVerificationState.Verified(models.size),
                            snackbarMessage = "Key verified (${models.size} models ready)"
                        )
                    }
                },
                onFailure = { error ->
                    val updated = _uiState.value.settings.copy(apiKey = cleanKey, keyVerified = false)
                    storage.saveSettings(updated)
                    _uiState.update {
                        it.copy(
                            settings = updated,
                            keyVerificationState = KeyVerificationState.Failed(
                                error.localizedMessage ?: "Verification failed."
                            )
                        )
                    }
                }
            )
        }
    }

    fun clearApiKey() {
        val updated = _uiState.value.settings.copy(
            apiKey = "",
            keyVerified = false,
            lastSyncedAtMs = null
        )
        syncedModelsCache = emptyList()
        val merged = FreeModelCatalog.mergeModels(emptyList(), customModelIdsCache)
        _uiState.update {
            it.copy(
                settings = updated,
                availableModels = merged,
                keyVerificationState = KeyVerificationState.Idle,
                snackbarMessage = "API key cleared"
            )
        }
        viewModelScope.launch {
            storage.saveSyncedModels(emptyList())
            storage.saveSettings(updated)
        }
    }

    fun updateSystemInstruction(instruction: String) {
        updateAndPersistSettings { it.copy(systemInstruction = instruction) }
    }

    fun updateTemperature(temp: Float) {
        val rounded = (Math.round(temp * 10f) / 10f).coerceIn(0f, 2f)
        updateAndPersistSettings { it.copy(temperature = rounded) }
    }

    fun updateMaxOutputTokens(tokens: Int) {
        updateAndPersistSettings { it.copy(maxOutputTokens = tokens) }
    }

    fun updateStreamingEnabled(enabled: Boolean) {
        updateAndPersistSettings { it.copy(streamingEnabled = enabled) }
    }

    fun updateSaveHistory(enabled: Boolean) {
        updateAndPersistSettings { it.copy(saveHistory = enabled) }
    }

    fun updateThemePreference(theme: ThemePreference) {
        updateAndPersistSettings { it.copy(themePreference = theme) }
    }

    fun updateUiStylePreset(preset: UiStylePreset) {
        updateAndPersistSettings { it.copy(uiStylePreset = preset) }
    }

    fun updateAccentColor(accent: AccentColorOption) {
        updateAndPersistSettings { it.copy(accentColor = accent) }
    }

    fun updateGlassLevel(level: GlassLevel) {
        updateAndPersistSettings { it.copy(glassLevel = level) }
    }

    fun updateGitHubConfig(token: String, repoName: String) {
        updateAndPersistSettings {
            it.copy(
                githubToken = token.trim(),
                githubRepoName = repoName.trim().ifBlank { "lite-studio-apps" }
            )
        }
    }

    private fun updateAndPersistSettings(transform: (StudioSettings) -> StudioSettings) {
        val updated = transform(_uiState.value.settings)
        _uiState.update { it.copy(settings = updated) }
        viewModelScope.launch {
            storage.saveSettings(updated)
        }
    }

    fun sendPrompt(overridePrompt: String? = null) {
        val state = _uiState.value
        if (state.isGenerating) return

        val promptText = (overridePrompt ?: state.promptInput).trim()
        val image = state.attachedImage
        if (promptText.isEmpty() && image == null) return

        if (state.settings.apiKey.isBlank()) {
            _uiState.update {
                it.copy(
                    destination = StudioDestination.SETTINGS,
                    snackbarMessage = "Enter your Google AI Studio API key to begin."
                )
            }
            return
        }

        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = MessageRole.USER,
            text = promptText.ifEmpty { "Describe this image." },
            hasImage = image != null,
            imageBase64 = image?.base64
        )
        val modelPlaceholderId = UUID.randomUUID().toString()
        val activeModelId = state.settings.selectedModelId
        val modelPlaceholder = ChatMessage(
            id = modelPlaceholderId,
            role = MessageRole.MODEL,
            text = "",
            modelId = activeModelId
        )

        val conversationWithUser = state.messages + userMsg
        _uiState.update {
            it.copy(
                messages = conversationWithUser + modelPlaceholder,
                promptInput = if (overridePrompt == null) "" else it.promptInput,
                attachedImage = null,
                isGenerating = true,
                isThinking = false
            )
        }

        startGeneration(
            historyForRequest = conversationWithUser,
            modelMsgId = modelPlaceholderId,
            modelId = activeModelId
        )
    }

    fun regenerateLastResponse() {
        val state = _uiState.value
        if (state.isGenerating) return
        val currentMessages = state.messages
        val lastUserIndex = currentMessages.indexOfLast { it.role == MessageRole.USER }
        if (lastUserIndex == -1) return

        val trimmedHistory = currentMessages.subList(0, lastUserIndex + 1)
        val modelPlaceholderId = UUID.randomUUID().toString()
        val activeModelId = state.settings.selectedModelId
        val placeholder = ChatMessage(
            id = modelPlaceholderId,
            role = MessageRole.MODEL,
            text = "",
            modelId = activeModelId
        )

        _uiState.update {
            it.copy(
                messages = trimmedHistory + placeholder,
                isGenerating = true,
                isThinking = false
            )
        }

        startGeneration(
            historyForRequest = trimmedHistory,
            modelMsgId = modelPlaceholderId,
            modelId = activeModelId
        )
    }

    private fun startGeneration(
        historyForRequest: List<ChatMessage>,
        modelMsgId: String,
        modelId: String
    ) {
        val settings = _uiState.value.settings
        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            try {
                if (settings.streamingEnabled) {
                    val buffer = StringBuilder()
                    restClient.streamGenerateContent(
                        apiKey = settings.apiKey,
                        modelId = modelId,
                        messages = historyForRequest,
                        systemInstruction = settings.systemInstruction,
                        temperature = settings.temperature,
                        maxOutputTokens = settings.maxOutputTokens
                    ).collect { event ->
                        when (event) {
                            StreamEvent.Thinking -> {
                                _uiState.update { it.copy(isThinking = true) }
                            }
                            is StreamEvent.Delta -> {
                                buffer.append(event.text)
                                val currentText = buffer.toString()
                                _uiState.update { state ->
                                    state.copy(
                                        isThinking = false,
                                        messages = state.messages.map { msg ->
                                            if (msg.id == modelMsgId) msg.copy(text = currentText) else msg
                                        }
                                    )
                                }
                            }
                            is StreamEvent.Error -> {
                                _uiState.update { state ->
                                    state.copy(
                                        isGenerating = false,
                                        isThinking = false,
                                        messages = state.messages.map { msg ->
                                            if (msg.id == modelMsgId) {
                                                val fallback = if (buffer.isNotEmpty()) {
                                                    "${buffer}\n\n[Stopped: ${event.message}]"
                                                } else {
                                                    event.message
                                                }
                                                msg.copy(text = fallback, isError = buffer.isEmpty())
                                            } else msg
                                        }
                                    )
                                }
                            }
                            StreamEvent.Done -> {
                                _uiState.update { it.copy(isGenerating = false, isThinking = false) }
                                persistCurrentSession()
                            }
                        }
                    }
                } else {
                    val result = restClient.generateContentUnary(
                        apiKey = settings.apiKey,
                        modelId = modelId,
                        messages = historyForRequest,
                        systemInstruction = settings.systemInstruction,
                        temperature = settings.temperature,
                        maxOutputTokens = settings.maxOutputTokens
                    )
                    result.fold(
                        onSuccess = { text ->
                            _uiState.update { state ->
                                state.copy(
                                    isGenerating = false,
                                    messages = state.messages.map { msg ->
                                        if (msg.id == modelMsgId) msg.copy(text = text) else msg
                                    }
                                )
                            }
                            persistCurrentSession()
                        },
                        onFailure = { error ->
                            _uiState.update { state ->
                                state.copy(
                                    isGenerating = false,
                                    messages = state.messages.map { msg ->
                                        if (msg.id == modelMsgId) {
                                            msg.copy(
                                                text = error.localizedMessage ?: "Request failed.",
                                                isError = true
                                            )
                                        } else msg
                                    }
                                )
                            }
                        }
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { state ->
                    val cleaned = state.messages.mapNotNull { msg ->
                        if (msg.id == modelMsgId && msg.text.isBlank()) null else msg
                    }
                    state.copy(isGenerating = false, isThinking = false, messages = cleaned)
                }
                throw e
            }
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
        generationJob = null
        _uiState.update { state ->
            val cleaned = state.messages.mapNotNull { msg ->
                if (msg.role == MessageRole.MODEL && msg.text.isBlank()) null else msg
            }
            state.copy(isGenerating = false, isThinking = false, messages = cleaned)
        }
        viewModelScope.launch {
            persistCurrentSession()
        }
    }

    fun startNewChat() {
        generationJob?.cancel()
        _uiState.update {
            it.copy(
                currentSessionId = UUID.randomUUID().toString(),
                messages = emptyList(),
                promptInput = "",
                attachedImage = null,
                isGenerating = false,
                isThinking = false
            )
        }
    }

    fun loadSession(session: ChatSession) {
        generationJob?.cancel()
        val updatedSettings = _uiState.value.settings.copy(selectedModelId = session.modelId)
        _uiState.update {
            it.copy(
                currentSessionId = session.id,
                messages = session.messages,
                settings = updatedSettings,
                showHistorySheet = false,
                isGenerating = false,
                isThinking = false
            )
        }
    }

    fun deleteSession(sessionId: String) {
        val updated = _uiState.value.savedSessions.filterNot { it.id == sessionId }
        val isCurrent = _uiState.value.currentSessionId == sessionId
        _uiState.update {
            it.copy(
                savedSessions = updated,
                messages = if (isCurrent) emptyList() else it.messages,
                currentSessionId = if (isCurrent) UUID.randomUUID().toString() else it.currentSessionId
            )
        }
        viewModelScope.launch {
            storage.saveSessions(updated)
        }
    }

    fun clearAllHistory() {
        _uiState.update {
            it.copy(
                savedSessions = emptyList(),
                messages = emptyList(),
                currentSessionId = UUID.randomUUID().toString(),
                snackbarMessage = "History cleared"
            )
        }
        viewModelScope.launch {
            storage.clearSessions()
        }
    }

    private suspend fun persistCurrentSession() {
        val state = _uiState.value
        if (!state.settings.saveHistory) return
        val nonError = state.messages.filter { !it.isError && it.text.isNotBlank() }
        if (nonError.isEmpty()) return

        val firstUserText = nonError.firstOrNull { it.role == MessageRole.USER }?.text ?: "Chat"
        val title = firstUserText.replace("\n", " ").take(42)

        val session = ChatSession(
            id = state.currentSessionId,
            title = title,
            modelId = state.settings.selectedModelId,
            updatedAtMs = System.currentTimeMillis(),
            messages = nonError
        )
        val updatedList = (listOf(session) + state.savedSessions.filterNot { it.id == session.id })
            .take(20)

        _uiState.update { it.copy(savedSessions = updatedList) }
        storage.saveSessions(updatedList)
    }
}
