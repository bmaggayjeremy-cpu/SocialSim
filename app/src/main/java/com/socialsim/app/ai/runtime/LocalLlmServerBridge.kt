package com.socialsim.app.ai.runtime

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI

private val Context.localLlmServerDataStore by preferencesDataStore(name = "socialsim_local_llm_server")

data class LocalLlmServerSettings(
    val enabled: Boolean = false,
    val baseUrl: String = LocalLlmServerBridge.DEFAULT_BASE_URL
)

class LocalLlmServerStore(private val context: Context) {
    val settings: Flow<LocalLlmServerSettings> = context.localLlmServerDataStore.data.map { preferences ->
        LocalLlmServerSettings(
            enabled = preferences[booleanPreferencesKey("enabled")] ?: false,
            baseUrl = preferences[stringPreferencesKey("base_url")] ?: LocalLlmServerBridge.DEFAULT_BASE_URL
        )
    }

    suspend fun setEnabled(enabled: Boolean) {
        context.localLlmServerDataStore.edit { it[booleanPreferencesKey("enabled")] = enabled }
    }

    suspend fun setBaseUrl(baseUrl: String) {
        context.localLlmServerDataStore.edit { it[stringPreferencesKey("base_url")] = baseUrl.trim() }
    }
}

data class LocalLlmServerStatus(val isReady: Boolean = false, val message: String = "Local LLM server has not been checked.")

/** Loopback-only OpenAI-compatible HTTP client; no remote API is contacted. */
class LocalLlmServerBridge {
    companion object {
        const val DEFAULT_BASE_URL = "http://127.0.0.1:8080"
        private const val CONNECT_TIMEOUT_MS = 5000
        private const val HEALTH_TIMEOUT_MS = 7000
        private const val GENERATION_TIMEOUT_MS = 120000
        @Volatile private var discoveredModelId: String = "local-model"
    }
    private val mutableStatus = kotlinx.coroutines.flow.MutableStateFlow(LocalLlmServerStatus())
    val status: kotlinx.coroutines.flow.StateFlow<LocalLlmServerStatus> = mutableStatus

    suspend fun checkHealth(baseUrl: String): Boolean = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val root = normalizeBaseUrl(baseUrl)
            connection = (URL(root + "/v1/models").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = HEALTH_TIMEOUT_MS
                doInput = true
                useCaches = false
                setRequestProperty("Accept", "application/json")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException("HTTP " + code + if (detail.isNotBlank()) ": " + detail.take(240) else "")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val models = JSONObject(body).optJSONArray("data")
            val modelId = models?.optJSONObject(0)?.optString("id").orEmpty()
            if (modelId.isNotBlank()) discoveredModelId = modelId
            mutableStatus.value = LocalLlmServerStatus(true, "Connected / Ready — GET /v1/models succeeded" + if (modelId.isNotBlank()) " (model: " + modelId + ")." else ".")
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (exception: Exception) {
            mutableStatus.value = LocalLlmServerStatus(false, "Local LLM server unavailable: " + (exception.message ?: exception.javaClass.simpleName))
            false
        } finally { connection?.disconnect() }
    }

    suspend fun generate(baseUrl: String, prompt: String, maxTokens: Int): String = withContext(Dispatchers.IO) {
        require(prompt.isNotBlank()) { "The prompt cannot be empty." }
        require(maxTokens > 0) { "Maximum token count must be positive." }
        var connection: HttpURLConnection? = null
        try {
            if (discoveredModelId == "local-model") {
                checkHealth(baseUrl)
            }
            val root = normalizeBaseUrl(baseUrl)
            connection = (URL(root + "/v1/chat/completions").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = GENERATION_TIMEOUT_MS
                doInput = true
                doOutput = true
                useCaches = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            val messages = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
            val request = JSONObject().put("model", discoveredModelId).put("messages", messages)
                .put("max_tokens", maxTokens).put("temperature", 0.7).put("stream", false)
            connection.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)); it.flush() }
            val code = connection.responseCode
            val responseText = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Local server returned HTTP " + code + ": " + responseText.take(400))
            val choices = JSONObject(responseText).optJSONArray("choices")
                ?: throw IllegalStateException("Server response did not contain choices.")
            val message = choices.optJSONObject(0)?.optJSONObject("message")
                ?: throw IllegalStateException("Server response did not contain a message.")
            val rawContent = message.opt("content")
            val output = when (rawContent) {
                is String -> rawContent
                is JSONArray -> buildString {
                    for (i in 0 until rawContent.length()) append(rawContent.optJSONObject(i)?.optString("text").orEmpty())
                }
                else -> ""
            }.trim()
            if (output.isBlank()) throw IllegalStateException("Local server returned an empty response.")
            mutableStatus.value = LocalLlmServerStatus(true, "Connected / Ready — local generation succeeded.")
            output
        } catch (exception: Exception) {
            mutableStatus.value = LocalLlmServerStatus(false, "Local LLM request failed: " + (exception.message ?: exception.javaClass.simpleName))
            throw exception
        } finally { connection?.disconnect() }
    }

    private fun normalizeBaseUrl(value: String): String {
        val root = value.trim().trimEnd('/')
        val parsed = try {
            URI(root)
        } catch (_: Exception) {
            throw IllegalArgumentException("Enter a valid local server URL.")
        }
        val host = parsed.host?.lowercase().orEmpty()
        require(parsed.scheme.equals("http", ignoreCase = true) &&
            (host == "127.0.0.1" || host == "localhost" || host == "::1")) {
            "For privacy, the local server URL must use localhost or a loopback address."
        }
        return root
    }
}
