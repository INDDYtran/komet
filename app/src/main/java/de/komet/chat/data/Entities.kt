package de.komet.chat.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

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
    /** "user" or "model". */
    val role: String,
    val text: String,
    val imagePath: String? = null,
    val thinking: String? = null,
    val createdAt: Long,
    val error: Boolean = false,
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
