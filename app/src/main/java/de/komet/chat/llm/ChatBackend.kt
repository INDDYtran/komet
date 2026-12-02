package de.komet.chat.llm

import kotlinx.coroutines.flow.Flow

/** One already-stored turn, replayed into a fresh conversation after a model switch. */
data class Turn(
    val role: String,
    val text: String,
    val hadImage: Boolean,
)

sealed interface Chunk {
    data class Text(val value: String) : Chunk
    data class Thought(val value: String) : Chunk
    data object End : Chunk
}

/**
 * Both the on-device engine and OpenAI-compatible endpoints implement this, so the
 * chat UI does not care where tokens come from.
 */
interface ChatBackend {
    val supportsVision: Boolean
    suspend fun prepare(history: List<Turn>, status: (String) -> Unit)
    fun send(prompt: String, imageBytes: ByteArray?): Flow<Chunk>
    fun cancel()
    fun close()
}

/** Thrown when a backend cannot start (missing model, bad key, OOM). */
class BackendException(message: String) : Exception(message)
