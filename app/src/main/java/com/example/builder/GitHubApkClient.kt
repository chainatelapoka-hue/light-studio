package com.example.builder

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class GitHubUser(
    val login: String
)

data class WorkflowRunStatus(
    val id: Long,
    val status: String,
    val conclusion: String?,
    val htmlUrl: String
)

data class ApkReleaseInfo(
    val tagName: String,
    val apkDownloadUrl: String,
    val releasePageUrl: String,
    val sizeBytes: Long
)

class GitHubApkClient {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    suspend fun getAuthenticatedUser(token: String): Result<GitHubUser> =
        withContext(Dispatchers.IO) {
            val clean = token.trim()
            if (clean.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("GitHub token is empty."))
            }
            try {
                val req = baseRequestBuilder(clean, "$API_BASE/user").get().build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IOException(parseError(resp.code, body)))
                    }
                    val login = JSONObject(body).optString("login")
                    if (login.isBlank()) {
                        Result.failure(IOException("Could not read GitHub username."))
                    } else {
                        Result.success(GitHubUser(login))
                    }
                }
            } catch (e: Exception) {
                Result.failure(IOException(e.localizedMessage ?: "Network error."))
            }
        }

    suspend fun ensureRepository(
        token: String,
        owner: String,
        repoName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        val cleanRepo = repoName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "-")
        if (cleanRepo.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Repository name is empty."))
        }

        try {
            val checkReq = baseRequestBuilder(cleanToken, "$API_BASE/repos/$owner/$cleanRepo")
                .get()
                .build()
            client.newCall(checkReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val defaultBranch = JSONObject(resp.body?.string().orEmpty())
                        .optString("default_branch", "main")
                    return@withContext Result.success(defaultBranch)
                }
                if (resp.code != 404) {
                    val body = resp.body?.string().orEmpty()
                    return@withContext Result.failure(IOException(parseError(resp.code, body)))
                }
            }

            val createPayload = JSONObject()
                .put("name", cleanRepo)
                .put("description", "Android APK auto-built via Lite Studio")
                .put("private", false)
                .put("auto_init", true)
                .toString()

            val createReq = baseRequestBuilder(cleanToken, "$API_BASE/user/repos")
                .post(createPayload.toRequestBody(JSON_TYPE))
                .build()

            client.newCall(createReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException(parseError(resp.code, body)))
                }
                val branch = JSONObject(body).optString("default_branch", "main")
                Result.success(branch)
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.localizedMessage ?: "Failed to create repository."))
        }
    }

    suspend fun uploadOrUpdateFile(
        token: String,
        owner: String,
        repo: String,
        branch: String,
        file: RepoTemplateFile
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        val url = "$API_BASE/repos/$owner/$repo/contents/${file.path}"
        try {
            var existingSha: String? = null
            var existingDecoded: String? = null

            val getReq = baseRequestBuilder(cleanToken, "$url?ref=$branch").get().build()
            client.newCall(getReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    existingSha = json.optString("sha").takeIf { it.isNotBlank() }
                    val b64 = json.optString("content").replace("\n", "")
                    if (b64.isNotBlank()) {
                        existingDecoded = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
                    }
                }
            }

            // Skip unchanged files except the last workflow/code trigger so we don't spam commits
            if (existingDecoded == file.content && !file.path.endsWith("build-apk.yml")) {
                return@withContext Result.success(Unit)
            }

            val encodedContent = Base64.encodeToString(
                file.content.toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP
            )
            val putBody = JSONObject()
                .put("message", "Update ${file.path} via Lite Studio")
                .put("content", encodedContent)
                .put("branch", branch)
            if (existingSha != null) {
                putBody.put("sha", existingSha)
            }

            val putReq = baseRequestBuilder(cleanToken, url)
                .put(putBody.toString().toRequestBody(JSON_TYPE))
                .build()

            client.newCall(putReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("Upload ${file.path} failed: ${parseError(resp.code, body)}")
                    )
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(IOException(e.localizedMessage ?: "Failed uploading ${file.path}"))
        }
    }

    suspend fun triggerWorkflowDispatch(
        token: String,
        owner: String,
        repo: String,
        branch: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("ref", branch).toString()
            val req = baseRequestBuilder(
                token.trim(),
                "$API_BASE/repos/$owner/$repo/actions/workflows/build-apk.yml/dispatches"
            )
                .post(payload.toRequestBody(JSON_TYPE))
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful || resp.code == 204) {
                    Result.success(Unit)
                } else {
                    val body = resp.body?.string().orEmpty()
                    Result.failure(IOException(parseError(resp.code, body)))
                }
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.localizedMessage ?: "Failed to trigger build."))
        }
    }

    suspend fun getLatestWorkflowRun(
        token: String,
        owner: String,
        repo: String
    ): Result<WorkflowRunStatus?> = withContext(Dispatchers.IO) {
        try {
            val req = baseRequestBuilder(
                token.trim(),
                "$API_BASE/repos/$owner/$repo/actions/runs?per_page=3"
            ).get().build()

            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException(parseError(resp.code, body)))
                }
                val runs = JSONObject(body).optJSONArray("workflow_runs")
                if (runs == null || runs.length() == 0) {
                    return@withContext Result.success(null)
                }
                val first = runs.getJSONObject(0)
                Result.success(
                    WorkflowRunStatus(
                        id = first.optLong("id"),
                        status = first.optString("status"),
                        conclusion = first.optString("conclusion").takeIf { it.isNotBlank() && it != "null" },
                        htmlUrl = first.optString("html_url")
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.localizedMessage ?: "Failed to check build status."))
        }
    }

    suspend fun getLatestApkRelease(
        token: String,
        owner: String,
        repo: String
    ): Result<ApkReleaseInfo?> = withContext(Dispatchers.IO) {
        try {
            val req = baseRequestBuilder(
                token.trim(),
                "$API_BASE/repos/$owner/$repo/releases/latest"
            ).get().build()

            client.newCall(req).execute().use { resp ->
                if (resp.code == 404) return@withContext Result.success(null)
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException(parseError(resp.code, body)))
                }
                val json = JSONObject(body)
                val assets = json.optJSONArray("assets") ?: return@withContext Result.success(null)
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        return@withContext Result.success(
                            ApkReleaseInfo(
                                tagName = json.optString("tag_name"),
                                apkDownloadUrl = asset.optString("browser_download_url"),
                                releasePageUrl = json.optString("html_url"),
                                sizeBytes = asset.optLong("size", 0L)
                            )
                        )
                    }
                }
                Result.success(null)
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.localizedMessage ?: "Failed to fetch APK release."))
        }
    }

    private fun baseRequestBuilder(token: String, url: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .addHeader("X-GitHub-Api-Version", "2022-11-28")
    }

    private fun parseError(code: Int, body: String): String {
        val msg = try {
            JSONObject(body).optString("message")
        } catch (_: Exception) {
            ""
        }
        return when (code) {
            401 -> "GitHub token invalid or expired."
            403 -> msg.ifBlank { "GitHub permission denied. Ensure token has repo + workflow access." }
            404 -> "Repository or workflow not found."
            422 -> msg.ifBlank { "Repository already exists or invalid name." }
            else -> msg.ifBlank { "GitHub error (HTTP $code)." }
        }
    }

    companion object {
        private const val API_BASE = "https://api.github.com"
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
