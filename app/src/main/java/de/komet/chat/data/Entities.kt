package de.komet.chat.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** How a stored message is meant to be read. */
object MessageKind {
    /** A normal user or model message. */
    const val NORMAL = "normal"

    /** The hidden instruction that continues a truncated answer. */
    const val CONTINUE = "continue"

    /** Written while streaming; a leftover of this kind means the app died mid-answer. */
    const val PARTIAL = "partial"

    /** A [PARTIAL] that survived a restart: shown as "abgebrochen". */
    const val STALE = "stale"
}

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    /** "local:FAST", "local:STRONG", "local:TURBO" or "remote:<connectionId>". */
    val mode: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "messages", indices = [Index("conversationId")])
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    /** "user", "model" or "system". */
    val role: String,
    val text: String,
    /** Newline-separated absolute paths of 1–3 attachments, see ImageStore. */
    val imagePath: String? = null,
    val thinking: String? = null,
    val createdAt: Long,
    val error: Boolean = false,
    val kind: String = MessageKind.NORMAL,
)

@Entity(tableName = "connections")
data class ConnectionEntity(
    @PrimaryKey val id: String,
    val label: String,
    val baseUrl: String,
    val modelId: String,
    /** Id of the API key inside [SecretStore]; empty when the endpoint needs none. */
    val keyId: String,
    val createdAt: Long,
    val enabled: Boolean = true,
)
