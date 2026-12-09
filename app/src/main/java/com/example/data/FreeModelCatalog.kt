package com.example.data

import org.json.JSONArray
import org.json.JSONObject

object FreeModelCatalog {
    const val DEFAULT_MODEL_ID = "gemini-2.5-flash"

    val defaultFreeModels: List<AiModelInfo> = listOf(
        AiModelInfo(
            id = "gemini-2.5-flash",
            displayName = "Gemini 2.5 Flash",
            description = "Fast, balanced multimodal model for everyday chat and coding.",
            category = ModelCategory.FLASH,
            tierTag = "Free • Balanced",
            inputTokenLimit = 1_048_576,
            outputTokenLimit = 65_536
        ),
        AiModelInfo(
            id = "gemini-2.5-flash-lite",
            displayName = "Gemini 2.5 Flash-Lite",
            description = "Ultra-fast lightweight model with generous free rate limits.",
            category = ModelCategory.FLASH,
            tierTag = "Free • Ultra Fast",
            inputTokenLimit = 1_048_576,
            outputTokenLimit = 65_536
        ),
        AiModelInfo(
            id = "gemini-2.5-pro",
            displayName = "Gemini 2.5 Pro",
            description = "Strong reasoning, math, and complex code generation.",
            category = ModelCategory.PRO,
            tierTag = "Free • Reasoning",
            inputTokenLimit = 1_048_576,
            outputTokenLimit = 65_536
        ),
        AiModelInfo(
            id = "gemini-2.0-flash",
            displayName = "Gemini 2.0 Flash",
            description = "Reliable low-latency multimodal model.",
            category = ModelCategory.FLASH,
            tierTag = "Free • Fast",
            inputTokenLimit = 1_048_576,
            outputTokenLimit = 8_192
        ),
        AiModelInfo(
            id = "gemini-2.0-flash-lite",
            displayName = "Gemini 2.0 Flash-Lite",
            description = "Minimal-latency text and quick answers.",
            category = ModelCategory.FLASH,
            tierTag = "Free • Lite",
            inputTokenLimit = 1_048_576,
            outputTokenLimit = 8_192
        ),
        AiModelInfo(
            id = "gemma-3-27b-it",
            displayName = "Gemma 3 27B",
            description = "Large open-weights instruction model with high free quota.",
            category = ModelCategory.GEMMA,
            tierTag = "Free • Open",
            inputTokenLimit = 131_072,
            outputTokenLimit = 8_192
        ),
        AiModelInfo(
            id = "gemma-3-12b-it",
            displayName = "Gemma 3 12B",
            description = "Medium open-weights model for fast everyday queries.",
            category = ModelCategory.GEMMA,
            tierTag = "Free • Open",
            inputTokenLimit = 131_072,
            outputTokenLimit = 8_192
        ),
        AiModelInfo(
            id = "gemma-3-4b-it",
            displayName = "Gemma 3 4B",
            description = "Compact open-weights model with snappy responses.",
            category = ModelCategory.GEMMA,
            tierTag = "Free • Compact",
            inputTokenLimit = 131_072,
            outputTokenLimit = 8_192
        ),
        AiModelInfo(
            id = "gemini-3-flash-preview",
            displayName = "Gemini 3 Flash Preview",
            description = "Next-gen fast preview model when available on your key.",
            category = ModelCategory.FLASH,
            tierTag = "Free • Preview",
            inputTokenLimit = 1_048_576,
            outputTokenLimit = 65_536
        ),
        AiModelInfo(
            id = "gemini-3.1-flash-lite-preview",
            displayName = "Gemini 3.1 Flash-Lite Preview",
            description = "High-speed lightweight preview model.",
            category = ModelCategory.FLASH,
            tierTag = "Free • Preview",
            inputTokenLimit = 1_048_576,
            outputTokenLimit = 65_536
        )
    )

    private val excludedKeywords = listOf(
        "embedding",
        "aqa",
        "imagen",
        "veo",
        "tts",
        "native-audio",
        "robotics",
        "computer-use",
        "deep-research"
    )

    fun parseModelsFromApiJson(jsonString: String): List<AiModelInfo> {
        val root = JSONObject(jsonString)
        val array = root.optJSONArray("models") ?: JSONArray()
        val parsed = mutableListOf<AiModelInfo>()

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val methods = obj.optJSONArray("supportedGenerationMethods") ?: continue
            val supportsGenerateContent = (0 until methods.length()).any { idx ->
                methods.optString(idx) == "generateContent"
            }
            if (!supportsGenerateContent) continue

            val rawName = obj.optString("name").removePrefix("models/").trim()
            if (rawName.isBlank()) continue
            val lower = rawName.lowercase()

            if (excludedKeywords.any { it in lower }) continue
            if (!lower.startsWith("gemini") && !lower.startsWith("gemma")) continue

            val displayName = obj.optString("displayName").ifBlank { rawName }
            val description = obj.optString("description").ifBlank { "Available on your API key." }
            val inputLimit = obj.optInt("inputTokenLimit", 32_768)
            val outputLimit = obj.optInt("outputTokenLimit", 8_192)

            val category = classifyCategory(lower)
            val tierTag = buildTierTag(lower, category)

            parsed.add(
                AiModelInfo(
                    id = rawName,
                    displayName = displayName,
                    description = description,
                    category = category,
                    tierTag = tierTag,
                    inputTokenLimit = inputLimit,
                    outputTokenLimit = outputLimit,
                    isLiveSynced = true
                )
            )
        }

        return parsed.sortedWith(
            compareBy<AiModelInfo>(
                { priorityRank(it.id) },
                { it.category.ordinal },
                { it.displayName }
            )
        )
    }

    fun classifyCategory(modelIdLower: String): ModelCategory {
        return when {
            "gemma" in modelIdLower -> ModelCategory.GEMMA
            "flash" in modelIdLower -> ModelCategory.FLASH
            "pro" in modelIdLower -> ModelCategory.PRO
            else -> ModelCategory.ALL
        }
    }

    private fun buildTierTag(modelIdLower: String, category: ModelCategory): String {
        return when {
            "lite" in modelIdLower -> "Free • Lite"
            "exp" in modelIdLower || "preview" in modelIdLower -> "Free • Preview"
            category == ModelCategory.GEMMA -> "Free • Open"
            category == ModelCategory.FLASH -> "Free • Fast"
            category == ModelCategory.PRO -> "Free • Reasoning"
            else -> "Live Model"
        }
    }

    private fun priorityRank(id: String): Int {
        val lower = id.lowercase()
        return when {
            lower == "gemini-2.5-flash" -> 0
            lower == "gemini-2.5-flash-lite" -> 1
            lower.contains("flash-lite") -> 2
            lower.contains("flash") -> 3
            lower.contains("gemma-3-27b") -> 4
            lower.contains("gemma") -> 5
            lower.contains("pro") -> 6
            else -> 7
        }
    }

    fun mergeModels(
        syncedModels: List<AiModelInfo>,
        customModelIds: List<String>
    ): List<AiModelInfo> {
        val base = if (syncedModels.isNotEmpty()) syncedModels else defaultFreeModels
        val byId = LinkedHashMap<String, AiModelInfo>()
        base.forEach { byId[it.id] = it }
        customModelIds.forEach { rawId ->
            val trimmed = rawId.trim()
            if (trimmed.isNotBlank() && !byId.containsKey(trimmed)) {
                byId[trimmed] = AiModelInfo(
                    id = trimmed,
                    displayName = trimmed,
                    description = "Custom model ID added manually.",
                    category = ModelCategory.CUSTOM,
                    tierTag = "Custom",
                    isCustom = true
                )
            }
        }
        return byId.values.toList()
    }
}
