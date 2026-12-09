package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class GeminiRestClient {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchAvailableModels(apiKey: String): Result<List<AiModelInfo>> =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("API key is empty."))
            }

            try {
                val allModels = mutableListOf<AiModelInfo>()
                var pageToken: String? = null
                var pageCount = 0

                do {
                    val urlBuilder = StringBuilder("$BASE_URL/models?pageSize=100")
                    if (!pageToken.isNullOrBlank()) {
                        urlBuilder.append("&pageToken=").append(pageToken)
                    }

                    val request = Request.Builder()
                        .url(urlBuilder.toString())
                        .addHeader("x-goog-api-key", cleanKey)
                        .get()
                        .build()

                    client.newCall(request).execute().use { response ->
                        val bodyText = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            return@withContext Result.failure(
                                IOException(parseApiErrorMessage(response.code, bodyText))
                            )
                        }
                        allModels.addAll(FreeModelCatalog.parseModelsFromApiJson(bodyText))
                        pageToken = JSONObject(bodyText).optString("nextPageToken").takeIf { it.isNotBlank() }
                    }
                    pageCount++
                } while (!pageToken.isNullOrBlank() && pageCount < 3)

                val distinct = allModels.distinctBy { it.id }
                if (distinct.isEmpty()) {
                    Result.failure(IOException("Key verified, but no compatible chat models were returned."))
                } else {
                    Result.success(distinct)
                }
            } catch (e: Exception) {
                Result.failure(IOException(e.localizedMessage ?: "Network error while syncing models."))
            }
        }

    fun streamGenerateContent(
        apiKey: String,
        modelId: String,
        messages: List<ChatMessage>,
        systemInstruction: String,
        temperature: Float,
        maxOutputTokens: Int
    ): Flow<StreamEvent> = callbackFlow {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            trySend(StreamEvent.Error("Please add your Google AI Studio API key in Settings."))
            close()
            return@callbackFlow
        }

        val payload = buildGeneratePayload(
            modelId = modelId,
            messages = messages,
            systemInstruction = systemInstruction,
            temperature = temperature,
            maxOutputTokens = maxOutputTokens
        )

        val url = "$BASE_URL/models/${modelId.trim()}:streamGenerateContent?alt=sse"
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", cleanKey)
            .addHeader("Accept", "text/event-stream")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        var call: Call? = null
        try {
            call = client.newCall(request)
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body?.string().orEmpty()
                    trySend(StreamEvent.Error(parseApiErrorMessage(response.code, errBody)))
                    close()
                    return@callbackFlow
                }

                val source = response.body?.charStream()?.buffered()
                if (source == null) {
                    trySend(StreamEvent.Error("Empty response stream from server."))
                    close()
                    return@callbackFlow
                }

                var emittedAnyText = false
                var line: String?
                while (source.readLine().also { line = it } != null) {
                    val currentLine = line?.trim() ?: continue
                    if (!currentLine.startsWith("data:")) continue
                    val dataJson = currentLine.removePrefix("data:").trim()
                    if (dataJson.isEmpty() || dataJson == "[DONE]") continue

                    val chunkResult = extractChunkFromJson(dataJson)
                    when {
                        chunkResult.errorMessage != null -> {
                            trySend(StreamEvent.Error(chunkResult.errorMessage))
                            close()
                            return@callbackFlow
                        }
                        chunkResult.text.isNotEmpty() -> {
                            emittedAnyText = true
                            trySend(StreamEvent.Delta(chunkResult.text))
                        }
                        chunkResult.isThinking -> {
                            if (!emittedAnyText) {
                                trySend(StreamEvent.Thinking)
                            }
                        }
                    }
                }

                if (!emittedAnyText) {
                    trySend(StreamEvent.Error("Model returned no text output. Try another model or prompt."))
                } else {
                    trySend(StreamEvent.Done)
                }
            }
        } catch (e: IOException) {
            val msg = e.localizedMessage ?: "Connection interrupted."
            trySend(StreamEvent.Error(msg))
        } catch (e: Exception) {
            trySend(StreamEvent.Error(e.localizedMessage ?: "Unexpected error."))
        } finally {
            close()
        }

        awaitClose {
            call?.cancel()
        }
    }.flowOn(Dispatchers.IO)

    suspend fun generateContentUnary(
        apiKey: String,
        modelId: String,
        messages: List<ChatMessage>,
        systemInstruction: String,
        temperature: Float,
        maxOutputTokens: Int
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Please add your Google AI Studio API key in Settings.")
            )
        }

        val payload = buildGeneratePayload(
            modelId = modelId,
            messages = messages,
            systemInstruction = systemInstruction,
            temperature = temperature,
            maxOutputTokens = maxOutputTokens
        )

        val url = "$BASE_URL/models/${modelId.trim()}:generateContent"
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", cleanKey)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IOException(parseApiErrorMessage(response.code, body)))
                }
                val chunk = extractChunkFromJson(body)
                if (chunk.errorMessage != null) {
                    Result.failure(IOException(chunk.errorMessage))
                } else if (chunk.text.isBlank()) {
                    Result.failure(IOException("Model returned an empty response."))
                } else {
                    Result.success(chunk.text)
                }
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.localizedMessage ?: "Request failed."))
        }
    }

    internal fun buildGeneratePayload(
        modelId: String,
        messages: List<ChatMessage>,
        systemInstruction: String,
        temperature: Float,
        maxOutputTokens: Int
    ): String {
        val root = JSONObject()
        val contentsArray = JSONArray()
        val supportsSystemField = !modelId.trim().startsWith("gemma", ignoreCase = true)
        val cleanSystem = systemInstruction.trim()

        val validHistory = messages.filter { !it.isError && (it.text.isNotBlank() || it.imageBase64 != null) }
        var systemPrepended = false

        validHistory.forEach { msg ->
            val parts = JSONArray()
            val roleStr = if (msg.role == MessageRole.USER) "user" else "model"

            if (!supportsSystemField && !systemPrepended && cleanSystem.isNotEmpty() && msg.role == MessageRole.USER) {
                parts.put(JSONObject().put("text", "Instructions: $cleanSystem\n\n${msg.text}"))
                systemPrepended = true
            } else if (msg.text.isNotBlank()) {
                parts.put(JSONObject().put("text", msg.text))
            }

            if (!msg.imageBase64.isNullOrBlank() && msg.role == MessageRole.USER) {
                parts.put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", msg.imageBase64)
                    )
                )
            }

            if (parts.length() > 0) {
                contentsArray.put(
                    JSONObject()
                        .put("role", roleStr)
                        .put("parts", parts)
                )
            }
        }

        root.put("contents", contentsArray)

        if (supportsSystemField && cleanSystem.isNotEmpty()) {
            root.put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", cleanSystem))
                )
            )
        }

        root.put(
            "generationConfig",
            JSONObject()
                .put("temperature", temperature.toDouble())
                .put("maxOutputTokens", maxOutputTokens)
        )

        return root.toString()
    }

    internal data class ChunkParseResult(
        val text: String = "",
        val isThinking: Boolean = false,
        val errorMessage: String? = null
    )

    internal fun extractChunkFromJson(jsonString: String): ChunkParseResult {
        return try {
            val root = JSONObject(jsonString)
            val err = root.optJSONObject("error")
            if (err != null) {
                return ChunkParseResult(errorMessage = err.optString("message").ifBlank { "API Error" })
            }

            val candidates = root.optJSONArray("candidates") ?: return ChunkParseResult()
            if (candidates.length() == 0) {
                val promptFeedback = root.optJSONObject("promptFeedback")
                val blockReason = promptFeedback?.optString("blockReason").orEmpty()
                return if (blockReason.isNotBlank()) {
                    ChunkParseResult(errorMessage = "Response blocked ($blockReason).")
                } else {
                    ChunkParseResult()
                }
            }

            val firstCandidate = candidates.optJSONObject(0) ?: return ChunkParseResult()
            val content = firstCandidate.optJSONObject("content")
            val parts = content?.optJSONArray("parts")
            if (parts == null || parts.length() == 0) {
                val finishReason = firstCandidate.optString("finishReason")
                if (finishReason == "SAFETY" || finishReason == "RECITATION") {
                    return ChunkParseResult(errorMessage = "Stopped due to $finishReason policy.")
                }
                return ChunkParseResult()
            }

            val sb = StringBuilder()
            var thinkingSeen = false
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) {
                    thinkingSeen = true
                    continue
                }
                val partText = part.optString("text", "")
                if (partText.isNotEmpty()) {
                    sb.append(partText)
                }
            }
            ChunkParseResult(text = sb.toString(), isThinking = thinkingSeen)
        } catch (_: Exception) {
            ChunkParseResult()
        }
    }

    private fun parseApiErrorMessage(code: Int, body: String): String {
        val serverMsg = try {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        } catch (_: Exception) {
            ""
        }

        return when (code) {
            400 -> if (serverMsg.contains("API key", ignoreCase = true)) {
                "Invalid API key. Check your key in Settings."
            } else {
                serverMsg.ifBlank { "Bad request (HTTP 400). Try another model or shorter prompt." }
            }
            401, 403 -> "API key rejected (HTTP $code). Verify your key in Settings."
            404 -> "Selected model is unavailable (HTTP 404). Try syncing live models."
            429 -> "Free tier rate limit reached (HTTP 429). Wait a few seconds or switch to Flash-Lite / Gemma."
            500, 503 -> "Google AI server is temporarily busy (HTTP $code). Try again or switch model."
            else -> serverMsg.ifBlank { "Request failed (HTTP $code)." }
        }
    }

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
