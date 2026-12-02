package de.komet.chat.llm

import com.google.ai.edge.litertlm.Conversation
import kotlinx.coroutines.flow.Flow

class LocalBackend(
    private val engine: LocalEngine,
    private val model: LocalModel,
    private val chatKey: String,
    private val useGpu: Boolean,
    private val systemPrompt: String,
    private val temperature: Float,
    private val imageDetail: Int,
    private val thinkingTokens: Int?,
) : ChatBackend {

    override val supportsVision: Boolean = model.supportsVision

    private var conversation: Conversation? = null

    override suspend fun prepare(history: List<Turn>, status: (String) -> Unit) {
        engine.ensure(model, useGpu, status)
        status("Chat wird vorbereitet …")
        conversation = engine.conversation(
            key = chatKey,
            systemPrompt = systemPrompt,
            history = history,
            temperature = temperature,
            thinkingTokens = thinkingTokens,
        )
    }

    override fun send(prompt: String, imageBytes: ByteArray?): Flow<Chunk> {
        val target = conversation ?: throw BackendException("Chat ist nicht bereit.")
        return engine.stream(target, prompt, imageBytes, imageDetail, thinkingTokens)
    }

    override fun cancel() = engine.cancel()

    override fun close() {
        conversation = null
    }
}
