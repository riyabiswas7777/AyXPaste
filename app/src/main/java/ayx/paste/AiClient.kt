package ayx.paste

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

enum class AiMode(val trigger: String, val label: String, val systemPrompt: String) {
    IMPROVE(
        "..ai", "Improve",
        "Improve the user's text: fix grammar and spelling, make it clear and natural. " +
            "Keep the same language and meaning. Reply with only the improved text, nothing else.",
    ),
    ENGLISH(
        "..ea", "English",
        "Rewrite the user's text in natural, correct English. If it is already English, " +
            "fix grammar and make it fluent. Reply with only the English text, nothing else.",
    ),
    ROMAN_HINGLISH(
        "..ra", "Roman Hinglish",
        "Rewrite the user's text in natural Roman Hinglish (Hindi written in English letters, " +
            "the way people chat on WhatsApp). Keep the meaning. Reply with only the rewritten text, nothing else.",
    );

    companion object {
        fun fromSuffix(text: String): AiMode? =
            values().firstOrNull { text.lowercase().endsWith(it.trigger) }
    }
}

/** OpenAI-compatible chat completions call with the user's own key. */
object AiClient {

    suspend fun transform(mode: AiMode, input: String): String = withContext(Dispatchers.IO) {
        val config = ApiSettings.config.value
        require(config.hasKey) { "API key not set. Open AyX Paste > AI/API and add your key." }
        require(config.baseUrl.isNotBlank() && config.model.isNotBlank()) {
            "Base URL / model missing in AyX Paste > AI/API."
        }
        val body = JSONObject()
            .put("model", config.model)
            .put("temperature", 0.4)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", mode.systemPrompt))
                .put(JSONObject().put("role", "user").put("content", input)))

        val conn = (URL(config.baseUrl.trimEnd('/') + "/chat/completions")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            doOutput = true
        }
        OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
        val text = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        if (conn.responseCode !in 200..299) {
            val msg = runCatching {
                JSONObject(text).optJSONObject("error")?.optString("message")
            }.getOrNull()
            throw IllegalStateException(msg?.takeIf { it.isNotBlank() }
                ?: "API error HTTP ${conn.responseCode}")
        }
        val content = JSONObject(text)
            .optJSONArray("choices")?.optJSONObject(0)
            ?.optJSONObject("message")?.optString("content")?.trim().orEmpty()
        require(content.isNotEmpty()) { "Empty response from API." }
        content
    }
}
