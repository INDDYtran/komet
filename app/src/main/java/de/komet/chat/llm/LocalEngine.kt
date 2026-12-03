package de.komet.chat.llm

import android.content.Context
import android.os.SystemClock
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import de.komet.chat.util.Diag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Owns the single on-device engine. Only one model fits in memory at a time, so a
 * mode switch closes the old engine before the new one is initialised.
 */
class LocalEngine(private val context: Context) {

    private val mutex = Mutex()
    private var engine: Engine? = null
    private var loadedKey: String? = null

    /** Ob das geladene Bundle Fotos annimmt; Bildteile an ein Textmodell zu geben killt den Lader. */
    private var loadedVision: Boolean = false

    private var conversation: Conversation? = null
    private var conversationKey: String? = null

    /** Bumped whenever the engine is rebuilt; stale conversations are then re-seeded. */
    @Volatile
    var generation: Int = 0
        private set

    private fun keyOf(model: LocalModel, useGpu: Boolean) = "${model.id}|${if (useGpu) "gpu" else "cpu"}"

    suspend fun ensure(model: LocalModel, useGpu: Boolean, status: (String) -> Unit): Int {
        mutex.withLock {
            if (engine != null && loadedKey == keyOf(model, useGpu)) return generation
            status(if (engine == null) "Modell wird geladen …" else "Modell wird gewechselt …")
            withContext(Dispatchers.Default) {
                closeConversationLocked()
                engine?.let { runCatching { it.close() } }
                engine = null
                loadedKey = null

                val config = EngineConfig(
                    modelPath = ModelPaths.file(context, model).absolutePath,
                    backend = if (useGpu) Backend.GPU() else Backend.CPU(threadCount = 4),
                    visionBackend = if (model.supportsVision) {
                        if (useGpu) Backend.GPU() else Backend.CPU(threadCount = 2)
                    } else {
                        null
                    },
                    maxNumTokens = CONTEXT_TOKENS,
                    maxNumImages = if (model.supportsVision) MAX_IMAGES else null,
                    cacheDir = context.cacheDir.absolutePath,
                )
                val created = try {
                    Engine(config).also { it.initialize() }
                } catch (t: Throwable) {
                    Diag.error("Engine", "Laden von ${model.label} fehlgeschlagen", t)
                    throw BackendException(
                        "Modell konnte nicht geladen werden (${t.message ?: "unbekannter Fehler"}). " +
                            "Bei 8 GB RAM hilft es, auf Fast oder Turbo zu wechseln.",
                    )
                }
                engine = created
                loadedKey = keyOf(model, useGpu)
                loadedVision = model.supportsVision
                generation++
                Diag.log(
                    "Engine",
                    "${model.label} geladen (${if (useGpu) "GPU" else "CPU"}, vision=${model.supportsVision})",
                )
            }
            return generation
        }
    }

    /**
     * Reuses the open conversation when the key matches, otherwise seeds a new one from
     * the stored history so switching modes keeps the thread going. Images are read from
     * disk again, so a photo in the history stays usable after a restart.
     */
    suspend fun conversation(
        key: String,
        systemPrompt: String,
        history: List<Turn>,
        temperature: Float,
        thinkingTokens: Int?,
    ): Conversation = mutex.withLock {
        val current = engine ?: throw BackendException("Modell ist nicht geladen.")
        conversation?.let { existing ->
            if (conversationKey == key) return existing
        }
        closeConversationLocked()

        val seeded = buildList {
            if (systemPrompt.isNotBlank()) add(Message.system(systemPrompt))
            history.takeLast(MAX_SEEDED_TURNS).forEach { turn -> add(turn.toMessage()) }
        }
        val created = try {
            current.createConversation(
                ConversationConfig(
                    initialMessages = seeded,
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = temperature.toDouble()),
                    maxOutputToken = MAX_OUTPUT_TOKENS,
                    thinkingConfig = ThinkingConfig(
                        enableThinking = thinkingTokens != null,
                        thinkingTokenBudget = thinkingTokens ?: 0,
                    ),
                ),
            )
        } catch (t: Throwable) {
            throw BackendException("Chat konnte nicht gestartet werden: ${t.message}")
        }
        conversation = created
        conversationKey = key
        created
    }

    private fun Turn.toMessage(): Message {
        val images = if (loadedVision) imagePaths.mapNotNull(::readImage).take(MAX_IMAGES) else emptyList()
        if (images.isEmpty()) {
            return when (role) {
                "model" -> Message.model(Contents.of(text))
                "system" -> Message.system(text)
                else -> Message.user(text)
            }
        }
        val parts = buildList {
            images.forEach { add(Content.ImageBytes(it)) }
            add(Content.Text(text))
        }
        val contents = Contents.of(*parts.toTypedArray())
        return when (role) {
            "model" -> Message.model(contents)
            else -> Message.user(contents)
        }
    }

    /** Reads an attachment back from disk; a missing file just drops the image. */
    private fun readImage(path: String): ByteArray? = runCatching {
        val file = File(path)
        if (!file.isFile || file.length() > MAX_IMAGE_BYTES) return null
        file.readBytes()
    }.getOrNull()

    @OptIn(ExperimentalApi::class)
    fun stream(
        target: Conversation,
        prompt: String,
        images: List<ByteArray>,
        imageDetail: Int,
        thinkingTokens: Int?,
    ): Flow<Chunk> = flow {
        ExperimentalFlags.visualTokenBudget = imageDetail

        val used = if (loadedVision) images.take(MAX_IMAGES) else emptyList()
        val contents = if (used.isNotEmpty()) {
            val parts = buildList {
                used.forEach { add(Content.ImageBytes(it)) }
                add(Content.Text(prompt))
            }
            Contents.of(*parts.toTypedArray())
        } else {
            Contents.of(prompt)
        }
        target.sendMessageAsync(
            contents,
            maxOutputToken = MAX_OUTPUT_TOKENS,
            thinkingConfig = ThinkingConfig(
                enableThinking = thinkingTokens != null,
                thinkingTokenBudget = thinkingTokens ?: 0,
            ),
        ).collect { message ->
            val thought = message.channels["thought"]
            if (!thought.isNullOrEmpty()) emit(Chunk.Thought(thought))
            val text = message.toString()
            if (text.isNotEmpty()) emit(Chunk.Text(text))
        }
        emit(Chunk.End)
    }.flowOn(Dispatchers.Default)

    fun cancel() {
        runCatching { conversation?.cancelProcess() }
    }

    /**
     * Drops the cached conversation id without touching the native handle, so the next
     * prepare() rebuilds from stored history and the old handle is closed at a safe point.
     */
    fun invalidateConversation() {
        conversationKey = null
    }

    private fun closeConversationLocked() {
        runCatching { conversation?.close() }
        conversation = null
        conversationKey = null
    }

    fun close() {
        runCatching { closeConversationLocked() }
        runCatching { engine?.close() }
        engine = null
        loadedKey = null
        loadedVision = false
    }

    /** Fill level of the KV cache, shown as the context indicator. */
    fun tokenCount(): Int? = runCatching { conversation?.getTokenCount() }.getOrNull()

    /** One-shot benchmark on a throwaway conversation; leaves the chat untouched. */
    suspend fun selfTest(model: LocalModel, useGpu: Boolean, status: (String) -> Unit): SelfTestResult {
        ensure(model, useGpu, status)
        return mutex.withLock {
            withContext(Dispatchers.Default) {
                val target = engine
                if (target == null) {
                    SelfTestResult(model.label, 0, 0, 0, "Modell nicht geladen")
                } else {
                    var convo: Conversation? = null
                    try {
                        convo = target.createConversation(
                            ConversationConfig(
                                systemInstruction = Contents.of("Antworte knapp."),
                                samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.6),
                                maxOutputToken = 96,
                                thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0),
                            ),
                        )
                        val start = SystemClock.elapsedRealtime()
                        var first = -1L
                        var chunks = 0
                        convo.sendMessageAsync(
                            Contents.of("Zähle von 1 bis 20, nur die Zahlen."),
                            maxOutputToken = 96,
                            thinkingConfig = ThinkingConfig(false, 0),
                        ).collect { message ->
                            if (message.toString().isNotEmpty()) {
                                chunks++
                                if (first < 0) first = SystemClock.elapsedRealtime()
                            }
                        }
                        val end = SystemClock.elapsedRealtime()
                        val result = SelfTestResult(
                            label = model.label,
                            ttftMs = if (first > 0) first - start else -1,
                            chunks = chunks,
                            decodeMs = if (first > 0) (end - first).coerceAtLeast(1) else (end - start),
                        )
                        Diag.log(
                            "Selbsttest",
                            "${model.label}: ${result.chunks} chunks, TTFT ${result.ttftMs} ms, " +
                                "${String.format("%.1f", result.tokPerSec)} tok/s",
                        )
                        result
                    } catch (t: Throwable) {
                        Diag.error("Selbsttest", "fehlgeschlagen", t)
                        SelfTestResult(model.label, 0, 0, 0, t.message ?: "Fehler")
                    } finally {
                        runCatching { convo?.close() }
                    }
                }
            }
        }
    }

    companion object {
        const val CONTEXT_TOKENS = 4096
        const val MAX_OUTPUT_TOKENS = 1024

        /** Vision budget of the runtime; more pages than this do not fit one prompt. */
        const val MAX_IMAGES = 3

        private const val MAX_SEEDED_TURNS = 40
        private const val MAX_IMAGE_BYTES = 12L * 1024 * 1024
    }
}

data class SelfTestResult(
    val label: String,
    val ttftMs: Long,
    val chunks: Int,
    val decodeMs: Long,
    val error: String? = null,
) {
    val tokPerSec: Double
        get() = if (decodeMs > 0) chunks * 1000.0 / decodeMs else 0.0
}

private object ModelPaths {
    fun file(context: Context, model: LocalModel) =
        java.io.File(java.io.File(context.filesDir, "models"), model.fileName)
}
