package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.MessageRole
import com.example.ui.AppBuilderScreen
import com.example.ui.AppBuilderViewModel
import com.example.ui.ChatMessageItem
import com.example.ui.ComposerBar
import com.example.ui.EmptyReadyState
import com.example.ui.EmptySetupState
import com.example.ui.HistorySheet
import com.example.ui.ModelPickerSheet
import com.example.ui.SettingsScreen
import com.example.ui.StudioDestination
import com.example.ui.StudioTopBar
import com.example.ui.StudioUiState
import com.example.ui.StudioViewModel
import com.example.ui.theme.LiteStudioTheme
import com.example.ui.theme.studioBackdrop

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: StudioViewModel = viewModel()
            val builderViewModel: AppBuilderViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            LiteStudioTheme(
                themePreference = uiState.settings.themePreference,
                uiStylePreset = uiState.settings.uiStylePreset,
                accentColor = uiState.settings.accentColor,
                glassLevel = uiState.settings.glassLevel
            ) {
                LiteStudioApp(
                    uiState = uiState,
                    viewModel = viewModel,
                    builderViewModel = builderViewModel
                )
            }
        }
    }
}

@Composable
private fun LiteStudioApp(
    uiState: StudioUiState,
    viewModel: StudioViewModel,
    builderViewModel: AppBuilderViewModel
) {
    val builderState by builderViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val copiedMsg = stringResource(R.string.copied_toast)

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachImage(uri)
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .studioBackdrop()
                .padding(innerPadding)
        ) {
            when (uiState.destination) {
                StudioDestination.SETTINGS -> {
                    SettingsScreen(
                        settings = uiState.settings,
                        verificationState = uiState.keyVerificationState,
                        onSaveAndVerifyKey = viewModel::saveAndVerifyApiKey,
                        onClearKey = viewModel::clearApiKey,
                        onSystemInstructionChange = viewModel::updateSystemInstruction,
                        onTemperatureChange = viewModel::updateTemperature,
                        onMaxTokensChange = viewModel::updateMaxOutputTokens,
                        onStreamingChange = viewModel::updateStreamingEnabled,
                        onSaveHistoryChange = viewModel::updateSaveHistory,
                        onThemePreferenceChange = viewModel::updateThemePreference,
                        onUiStylePresetChange = viewModel::updateUiStylePreset,
                        onAccentColorChange = viewModel::updateAccentColor,
                        onGlassLevelChange = viewModel::updateGlassLevel,
                        onClearAllHistory = viewModel::clearAllHistory,
                        onBack = { viewModel.navigateTo(StudioDestination.CHAT) }
                    )
                }

                StudioDestination.BUILDER -> {
                    AppBuilderScreen(
                        builderState = builderState,
                        settings = uiState.settings,
                        onUpdateAppName = builderViewModel::updateAppName,
                        onUpdateMode = builderViewModel::updateMode,
                        onUpdatePrompt = builderViewModel::updateAppPrompt,
                        onUpdateCode = builderViewModel::updateCodeText,
                        onGenerateCode = {
                            builderViewModel.generateCodeWithAi(
                                apiKey = uiState.settings.apiKey,
                                modelId = uiState.settings.selectedModelId
                            )
                        },
                        onTogglePreview = builderViewModel::setShowLivePreview,
                        onSaveGitHubConfig = viewModel::updateGitHubConfig,
                        onBuildApk = { token, repo ->
                            builderViewModel.buildApkOnGitHub(token, repo)
                        },
                        onCancelBuild = builderViewModel::cancelBuildPolling,
                        onBack = { viewModel.navigateTo(StudioDestination.CHAT) }
                    )
                }

                StudioDestination.CHAT -> {
                    ChatWorkspaceScreen(
                        uiState = uiState,
                        onNewChat = viewModel::startNewChat,
                        onOpenModelPicker = { viewModel.setShowModelPicker(true) },
                        onOpenHistory = { viewModel.setShowHistorySheet(true) },
                        onOpenApkBuilder = { viewModel.navigateTo(StudioDestination.BUILDER) },
                        onOpenSettings = { viewModel.navigateTo(StudioDestination.SETTINGS) },
                        onStarterClick = { prompt -> viewModel.sendPrompt(prompt) },
                        onPromptChange = viewModel::updatePromptInput,
                        onPickImage = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onRemoveImage = viewModel::removeAttachedImage,
                        onSend = { viewModel.sendPrompt() },
                        onStop = viewModel::stopGeneration,
                        onCopyText = { text ->
                            clipboard.setText(AnnotatedString(text))
                            viewModel.showMessage(copiedMsg)
                        },
                        onSendToApkBuilder = { code ->
                            builderViewModel.importCodeFromChat(code)
                            viewModel.navigateTo(StudioDestination.BUILDER)
                        },
                        onRegenerate = viewModel::regenerateLastResponse
                    )
                }
            }
        }
    }

    if (uiState.showModelPicker) {
        ModelPickerSheet(
            models = uiState.filteredModels,
            selectedModelId = uiState.settings.selectedModelId,
            selectedCategory = uiState.modelFilterCategory,
            searchQuery = uiState.modelSearchQuery,
            isSyncing = uiState.isSyncingModels,
            syncError = uiState.modelSyncError,
            onSelectCategory = viewModel::updateModelFilter,
            onSearchQueryChange = viewModel::updateModelSearchQuery,
            onSelectModel = viewModel::selectModel,
            onSyncLiveModels = viewModel::syncLiveModels,
            onAddCustomModel = viewModel::addCustomModel,
            onDismiss = { viewModel.setShowModelPicker(false) }
        )
    }

    if (uiState.showHistorySheet) {
        HistorySheet(
            sessions = uiState.savedSessions,
            currentSessionId = uiState.currentSessionId,
            onSelectSession = viewModel::loadSession,
            onDeleteSession = viewModel::deleteSession,
            onDismiss = { viewModel.setShowHistorySheet(false) }
        )
    }
}

@Composable
private fun ChatWorkspaceScreen(
    uiState: StudioUiState,
    onNewChat: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenApkBuilder: () -> Unit,
    onOpenSettings: () -> Unit,
    onStarterClick: (String) -> Unit,
    onPromptChange: (String) -> Unit,
    onPickImage: () -> Unit,
    onRemoveImage: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onCopyText: (String) -> Unit,
    onSendToApkBuilder: (String) -> Unit,
    onRegenerate: () -> Unit
) {
    val listState = rememberLazyListState()
    val lastMsgTextLen = uiState.messages.lastOrNull()?.text?.length ?: 0

    LaunchedEffect(uiState.messages.size, lastMsgTextLen) {
        if (uiState.messages.isNotEmpty()) {
            listState.scrollToItem(uiState.messages.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            activeModel = uiState.activeModel,
            hasMessages = uiState.messages.isNotEmpty(),
            onNewChat = onNewChat,
            onOpenModelPicker = onOpenModelPicker,
            onOpenHistory = onOpenHistory,
            onOpenApkBuilder = onOpenApkBuilder,
            onOpenSettings = onOpenSettings
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (!uiState.isReady) {
                // Keep blank frame minimal for fastest perceived first draw
            } else if (uiState.messages.isEmpty()) {
                if (uiState.settings.apiKey.isBlank()) {
                    EmptySetupState(
                        onOpenSettings = onOpenSettings,
                        onOpenModelPicker = onOpenModelPicker
                    )
                } else {
                    EmptyReadyState(
                        activeModel = uiState.activeModel,
                        onStarterClick = onStarterClick,
                        onOpenModelPicker = onOpenModelPicker
                    )
                }
            } else {
                val lastModelIndex = uiState.messages.indexOfLast { it.role == MessageRole.MODEL }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = uiState.messages,
                        key = { _, item -> item.id }
                    ) { index, message ->
                        ChatMessageItem(
                            message = message,
                            isLastModelMessage = index == lastModelIndex,
                            isGenerating = uiState.isGenerating,
                            isThinking = uiState.isThinking,
                            onCopy = onCopyText,
                            onSendToApkBuilder = onSendToApkBuilder,
                            onRegenerate = onRegenerate
                        )
                    }
                }
            }
        }

        ComposerBar(
            promptText = uiState.promptInput,
            attachedImage = uiState.attachedImage,
            isGenerating = uiState.isGenerating,
            supportsMultimodal = uiState.activeModel.supportsSystemInstructionField,
            onPromptChange = onPromptChange,
            onPickImage = onPickImage,
            onRemoveImage = onRemoveImage,
            onSend = onSend,
            onStop = onStop
        )
    }
}
