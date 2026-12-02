package de.komet.chat.llm

import kotlinx.coroutines.flow.Flow

/**
 * One already-stored turn, replayed into a fresh conversation after a model switch.
 *
 * [imagePaths] holds every attachment of that turn (1–3 images, see
 * [de.komet.chat.util.ImageStore]). The engine reads the files again when it re-seeds,
 * so a photo keeps working after a mode switch or an app restart.
 */
data class Turn(
    val role: String,
    val text: String,
    val imagePaths: List<String> = emptyList(),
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
    fun send(prompt: String, images: List<ByteArray>): Flow<Chunk>
    fun cancel()
    fun close()
}

/** Thrown when a backend cannot start (missing model, bad key, OOM). */
class BackendException(message: String) : Exception(message)
