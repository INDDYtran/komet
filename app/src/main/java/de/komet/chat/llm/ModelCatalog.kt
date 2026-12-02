package de.komet.chat.llm

/**
 * Local models this app knows about. All of them are LiteRT-LM `.litertlm` bundles,
 * so they run through the same Kotlin API.
 *
 * Sizes and speeds come from the published LiteRT-LM model cards:
 * Gemma 4 E2B ~2.58 GB (GPU decode ~52 tok/s on an S26 Ultra), Gemma 4 E4B ~3.66 GB
 * (~22 tok/s), Gemma 3 1B int4 ~529 MB (~49 tok/s).
 */
enum class LocalModel(
    val id: String,
    val label: String,
    val fileName: String,
    val url: String,
    val approxBytes: Long,
    val sha256: String,
    val supportsVision: Boolean,
    val blurb: String,
) {
    FAST(
        id = "FAST",
        label = "Fast",
        fileName = "gemma-4-E2B-it.litertlm",
        url = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
        approxBytes = 2_588_147_712L,
        sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
        supportsVision = true,
        blurb = "Gemma 4 E2B · 2,6 GB · schnell, versteht Fotos",
    ),
    STRONG(
        id = "STRONG",
        label = "Stark",
        fileName = "gemma-4-E4B-it.litertlm",
        url = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
        approxBytes = 3_659_530_240L,
        sha256 = "0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0",
        supportsVision = true,
        blurb = "Gemma 4 E4B · 3,7 GB · gründlicher, langsamer",
    ),
    ;

    companion object {
        fun fromId(id: String?): LocalModel? = entries.firstOrNull { it.id == id }
    }
}

/** A chat "mode" is either a local model or a stored API connection. */
sealed interface ModeRef {
    data class Local(val model: LocalModel) : ModeRef
    data class Remote(val connectionId: String) : ModeRef

    val key: String
        get() = when (this) {
            is Local -> "local:${model.id}"
            is Remote -> "remote:$connectionId"
        }

    companion object {
        fun parse(raw: String?): ModeRef = when {
            raw == null -> Local(LocalModel.FAST)
            raw.startsWith("remote:") -> Remote(raw.removePrefix("remote:"))
            else -> Local(LocalModel.fromId(raw.removePrefix("local:")) ?: LocalModel.FAST)
        }
    }
}

fun humanBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> String.format("%.1f GB", bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> String.format("%.0f MB", bytes / 1_000_000.0)
    else -> "${bytes / 1000} KB"
}
