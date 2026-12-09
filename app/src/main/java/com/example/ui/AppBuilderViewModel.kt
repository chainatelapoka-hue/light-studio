package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.builder.AndroidRepoTemplate
import com.example.builder.ApkReleaseInfo
import com.example.builder.BuilderCodeMode
import com.example.builder.GitHubApkClient
import com.example.data.ChatMessage
import com.example.data.GeminiRestClient
import com.example.data.MessageRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ApkBuildStatus {
    data object Idle : ApkBuildStatus
    data class Running(val stepText: String, val runUrl: String? = null) : ApkBuildStatus
    data class Ready(val release: ApkReleaseInfo) : ApkBuildStatus
    data class Failed(val message: String, val runUrl: String? = null) : ApkBuildStatus
}

data class AppBuilderUiState(
    val appName: String = "Quick Tool",
    val mode: BuilderCodeMode = BuilderCodeMode.WEB_APP,
    val appPrompt: String = "",
    val codeText: String = "",
    val isGeneratingCode: Boolean = false,
    val codeGenError: String? = null,
    val showLivePreview: Boolean = false,
    val buildStatus: ApkBuildStatus = ApkBuildStatus.Idle
)

class AppBuilderViewModel : ViewModel() {

    private val geminiClient = GeminiRestClient()
    private val githubClient = GitHubApkClient()

    private val _uiState = MutableStateFlow(AppBuilderUiState())
    val uiState: StateFlow<AppBuilderUiState> = _uiState.asStateFlow()

    private var codeGenJob: Job? = null
    private var buildJob: Job? = null

    fun updateAppName(name: String) {
        _uiState.update { it.copy(appName = name) }
    }

    fun updateMode(mode: BuilderCodeMode) {
        _uiState.update { it.copy(mode = mode, codeGenError = null) }
    }

    fun updateAppPrompt(prompt: String) {
        _uiState.update { it.copy(appPrompt = prompt) }
    }

    fun updateCodeText(code: String) {
        _uiState.update { it.copy(codeText = code) }
    }

    fun setShowLivePreview(show: Boolean) {
        _uiState.update { it.copy(showLivePreview = show) }
    }

    fun importCodeFromChat(rawText: String) {
        val isHtml = rawText.contains("<html", ignoreCase = true) ||
            rawText.contains("<!doctype", ignoreCase = true)
        val mode = if (isHtml) BuilderCodeMode.WEB_APP else BuilderCodeMode.COMPOSE_KOTLIN
        val extracted = if (mode == BuilderCodeMode.WEB_APP) {
            AndroidRepoTemplate.extractHtmlCode(rawText)
        } else {
            AndroidRepoTemplate.extractKotlinCode(rawText)
        }
        _uiState.update {
            it.copy(
                mode = mode,
                codeText = extracted,
                codeGenError = null,
                buildStatus = ApkBuildStatus.Idle
            )
        }
    }

    fun generateCodeWithAi(apiKey: String, modelId: String) {
        val state = _uiState.value
        val prompt = state.appPrompt.trim()
        if (prompt.isBlank()) {
            _uiState.update { it.copy(codeGenError = "Describe the app you want to build.") }
            return
        }
        if (apiKey.isBlank()) {
            _uiState.update { it.copy(codeGenError = "Add your Google AI Studio API key in Settings first.") }
            return
        }

        val systemPrompt = if (state.mode == BuilderCodeMode.WEB_APP) {
            """
            You are an expert mobile web developer. Output ONLY a single complete, self-contained HTML5 document (<!DOCTYPE html> ... </html>) with embedded <style> and <script>.
            Optimize the UI for a compact 720x1440 Android phone screen, clean touch buttons (min 44px), offline localStorage persistence if needed, and zero external CDN dependencies.
            Do not include any explanation outside the HTML.
            """.trimIndent()
        } else {
            """
            You are an expert Android Jetpack Compose developer. Output ONLY a complete single-file Kotlin MainActivity.kt in `package com.generated.app`.
            Use only `androidx.activity.ComponentActivity`, `androidx.activity.compose.setContent`, `androidx.compose.material3.*`, `androidx.compose.foundation.layout.*`, and `androidx.compose.runtime.*` (do NOT import material-icons-extended or external libraries).
            Do not include any explanation outside the Kotlin code.
            """.trimIndent()
        }

        codeGenJob?.cancel()
        codeGenJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isGeneratingCode = true, codeGenError = null)
            }
            try {
                val result = geminiClient.generateContentUnary(
                    apiKey = apiKey,
                    modelId = modelId,
                    messages = listOf(
                        ChatMessage(
                            id = "builder_prompt",
                            role = MessageRole.USER,
                            text = "App Name: ${state.appName.ifBlank { "Quick Tool" }}\nBuild this app: $prompt"
                        )
                    ),
                    systemInstruction = systemPrompt,
                    temperature = 0.4f,
                    maxOutputTokens = 4096
                )
                result.fold(
                    onSuccess = { raw ->
                        val cleaned = if (state.mode == BuilderCodeMode.WEB_APP) {
                            AndroidRepoTemplate.extractHtmlCode(raw)
                        } else {
                            AndroidRepoTemplate.extractKotlinCode(raw)
                        }
                        _uiState.update {
                            it.copy(
                                isGeneratingCode = false,
                                codeText = cleaned,
                                codeGenError = null
                            )
                        }
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                isGeneratingCode = false,
                                codeGenError = err.localizedMessage ?: "Code generation failed."
                            )
                        }
                    }
                )
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isGeneratingCode = false) }
                throw e
            }
        }
    }

    fun buildApkOnGitHub(
        githubToken: String,
        repoName: String
    ) {
        val state = _uiState.value
        val token = githubToken.trim()
        val cleanRepo = repoName.trim().ifBlank { "lite-studio-apps" }
        if (token.isBlank()) {
            _uiState.update {
                it.copy(buildStatus = ApkBuildStatus.Failed("Enter your GitHub Token first."))
            }
            return
        }
        if (state.codeText.isBlank()) {
            _uiState.update {
                it.copy(buildStatus = ApkBuildStatus.Failed("Generate or paste app code before building APK."))
            }
            return
        }

        buildJob?.cancel()
        buildJob = viewModelScope.launch {
            try {
                _uiState.update { it.copy(buildStatus = ApkBuildStatus.Running("Verifying GitHub account…")) }
                val user = githubClient.getAuthenticatedUser(token).getOrElse { err ->
                    _uiState.update {
                        it.copy(buildStatus = ApkBuildStatus.Failed(err.localizedMessage ?: "GitHub auth failed."))
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(buildStatus = ApkBuildStatus.Running("Preparing repo ${user.login}/$cleanRepo…"))
                }
                val branch = githubClient.ensureRepository(token, user.login, cleanRepo).getOrElse { err ->
                    _uiState.update {
                        it.copy(buildStatus = ApkBuildStatus.Failed(err.localizedMessage ?: "Repo setup failed."))
                    }
                    return@launch
                }

                val files = AndroidRepoTemplate.buildProjectFiles(
                    appName = state.appName,
                    mode = state.mode,
                    code = state.codeText
                )

                val previousRunId = githubClient.getLatestWorkflowRun(token, user.login, cleanRepo)
                    .getOrNull()?.id

                files.forEachIndexed { idx, file ->
                    _uiState.update {
                        it.copy(
                            buildStatus = ApkBuildStatus.Running(
                                "Uploading files (${idx + 1}/${files.size})…"
                            )
                        )
                    }
                    githubClient.uploadOrUpdateFile(token, user.login, cleanRepo, branch, file)
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    buildStatus = ApkBuildStatus.Failed(
                                        err.localizedMessage ?: "Failed uploading ${file.path}"
                                    )
                                )
                            }
                            return@launch
                        }
                }

                // Trigger workflow explicitly if unchanged workflow didn't start a new run
                delay(2500L)
                val postPushRun = githubClient.getLatestWorkflowRun(token, user.login, cleanRepo)
                    .getOrNull()
                if (postPushRun == null || postPushRun.id == previousRunId) {
                    githubClient.triggerWorkflowDispatch(token, user.login, cleanRepo, branch)
                }

                // Poll GitHub Actions until completion (max ~6 minutes)
                var latestUrl: String? = postPushRun?.htmlUrl
                for (attempt in 1..72) {
                    delay(5000L)
                    val run = githubClient.getLatestWorkflowRun(token, user.login, cleanRepo)
                        .getOrNull()
                    if (run != null) {
                        latestUrl = run.htmlUrl
                        when (run.status) {
                            "queued", "waiting", "pending" -> {
                                _uiState.update {
                                    it.copy(
                                        buildStatus = ApkBuildStatus.Running(
                                            "Queued on GitHub Actions…",
                                            latestUrl
                                        )
                                    )
                                }
                            }
                            "in_progress" -> {
                                _uiState.update {
                                    it.copy(
                                        buildStatus = ApkBuildStatus.Running(
                                            "Compiling APK in cloud… (${attempt * 5}s)",
                                            latestUrl
                                        )
                                    )
                                }
                            }
                            "completed" -> {
                                if (run.conclusion == "success") {
                                    _uiState.update {
                                        it.copy(
                                            buildStatus = ApkBuildStatus.Running(
                                                "Fetching APK download link…",
                                                latestUrl
                                            )
                                        )
                                    }
                                    val release = githubClient.getLatestApkRelease(token, user.login, cleanRepo)
                                        .getOrNull()
                                    if (release != null) {
                                        _uiState.update {
                                            it.copy(buildStatus = ApkBuildStatus.Ready(release))
                                        }
                                    } else {
                                        _uiState.update {
                                            it.copy(
                                                buildStatus = ApkBuildStatus.Failed(
                                                    "Build finished, but release APK wasn't found. Open run page to check.",
                                                    latestUrl
                                                )
                                            )
                                        }
                                    }
                                    return@launch
                                } else {
                                    _uiState.update {
                                        it.copy(
                                            buildStatus = ApkBuildStatus.Failed(
                                                "Build failed (${run.conclusion ?: "error"}). Check code or run log.",
                                                latestUrl
                                            )
                                        )
                                    }
                                    return@launch
                                }
                            }
                        }
                    }
                }

                _uiState.update {
                    it.copy(
                        buildStatus = ApkBuildStatus.Failed(
                            "Build is still running on GitHub. Check progress in browser.",
                            latestUrl
                        )
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(buildStatus = ApkBuildStatus.Idle) }
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        buildStatus = ApkBuildStatus.Failed(
                            e.localizedMessage ?: "Unexpected error during APK build."
                        )
                    )
                }
            }
        }
    }

    fun cancelBuildPolling() {
        buildJob?.cancel()
        _uiState.update { it.copy(buildStatus = ApkBuildStatus.Idle) }
    }
}
