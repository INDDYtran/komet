package de.komet.chat.llm

import android.util.Base64
import de.komet.chat.data.ConnectionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Talks to any OpenAI-compatible endpoint: xAI, OpenRouter, Ollama on the LAN,
 * LM Studio, vLLM. Streams `data:` lines and forwards deltas.
 */
class RemoteBackend(
    private val connection: ConnectionEntity,
    private val apiKey: String?,
    private val systemPrompt: String,
    private val temperature: Float,
    private var history: List<Turn> = emptyList(),
) : ChatBackend {

    override val supportsVision: Boolean = true

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private var activeCall: Call? = null

    override suspend fun prepare(history: List<Turn>, status: (String) -> Unit) {
        this.history = history
        status("Verbinde mit ${connection.label} …")
    }

    override fun send(prompt: String, images: List<ByteArray>): Flow<Chunk> = flow {
        val payload = JSONObject().apply {
            put("model", connection.modelId)
            put("stream", true)
            put("temperature", temperature.toDouble())
            put("messages", buildMessages(prompt, images))
        }
        val request = Request.Builder()
            .url(endpoint(connection.baseUrl))
            .post(payload.toString().toRequestBody(JSON))
            .apply { if (!apiKey.isNullOrBlank()) header("Authorization", "Bearer $apiKey") }
            .build()

        val call = client.newCall(request)
        activeCall = call
        try {
            call.execute().use { response ->
                val body = response.body
                if (!response.isSuccessful) {
                    val detail = body?.string()?.take(400) ?: ""
                    throw BackendException(
                        "HTTP ${response.code} von ${connection.label}. $detail".trim(),
                    )
                }
                if (body == null) throw BackendException("Leere Antwort von ${connection.label}.")

                body.source().use { source ->
                    while (true) {
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        if (data.isEmpty()) continue
                        parseDelta(data)?.let { (text, thought) ->
                            if (!thought.isNullOrEmpty()) emit(Chunk.Thought(thought))
                            if (!text.isNullOrEmpty()) emit(Chunk.Text(text))
                        }
                    }
                }
            }
            emit(Chunk.End)
        } catch (t: Throwable) {
            if (t is BackendException) throw t
            throw BackendException("Verbindung zu ${connection.label} fehlgeschlagen: ${t.message}")
        } finally {
            activeCall = null
        }
    }.flowOn(Dispatchers.IO)

    private fun buildMessages(prompt: String, images: List<ByteArray>): JSONArray {
        val array = JSONArray()
        if (systemPrompt.isNotBlank()) {
            array.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        history.forEach { turn ->
            array.put(JSONObject().put("role", turn.role).put("content", turn.text))
        }
        val userMessage = JSONObject().put("role", "user")
        if (images.isNotEmpty()) {
            val parts = JSONArray()
                .put(JSONObject().put("type", "text").put("text", prompt))
            images.forEach { imageBytes ->
                val dataUrl = "data:image/png;base64," + Base64.encodeToString(imageBytes, Base64.NO_WRAP)
                parts.put(
                    JSONObject().put("type", "image_url")
                        .put("image_url", JSONObject().put("url", dataUrl)),
                )
            }
            userMessage.put("content", parts)
        } else {
            userMessage.put("content", prompt)
        }
        array.put(userMessage)
        return array
    }

    private fun parseDelta(data: String): Pair<String, String?>? = runCatching {
        val json = JSONObject(data)
        val choice = json.optJSONArray("choices")?.optJSONObject(0) ?: return null
        val delta = choice.optJSONObject("delta") ?: return null
        val text = delta.optString("content", "")
        val thought = delta.optString("reasoning_content", "").takeIf { it.isNotEmpty() }
        text to thought
    }.getOrNull()

    override fun cancel() {
        runCatching { activeCall?.cancel() }
    }

    override fun close() {
        cancel()
    }

    companion object {
        private val JSON = "application/json".toMediaType()

        fun endpoint(baseUrl: String): String {
            val clean = baseUrl.trim().trimEnd('/')
            return if (clean.endsWith("/chat/completions")) clean else "$clean/chat/completions"
        }

        /** Quick reachability/credential check for the market screen. */
        suspend fun probe(connection: ConnectionEntity, apiKey: String?): Result<Long> {
            val client = OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .build()
            return runCatching {
                val root = connection.baseUrl.trim().trimEnd('/').removeSuffix("/chat/completions")
                val request = Request.Builder()
                    .url("$root/models")
                    .apply { if (!apiKey.isNullOrBlank()) header("Authorization", "Bearer $apiKey") }
                    .build()
                val started = System.currentTimeMillis()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw BackendException("HTTP ${response.code}")
                    }
                    System.currentTimeMillis() - started
                }
            }
        }
    }
}
