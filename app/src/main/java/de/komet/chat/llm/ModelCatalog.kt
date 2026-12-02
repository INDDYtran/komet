package de.komet.chat.llm

/**
 * Local models this app knows about. All of them are LiteRT-LM `.litertlm` bundles,
 * so they run through the same Kotlin API.
 *
 * Sizes and hashes are the published values from the Hugging Face repositories
 * (`x-linked-etag` is the SHA-256 of the file). Every repository below is public: the
 * gated Google bundles (e.g. `litert-community/Gemma3-1B-IT`) cannot be downloaded
 * without an account, so [TURBO] is Qwen3 0.6B instead.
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
    TURBO(
        id = "TURBO",
        label = "Turbo",
        fileName = "Qwen3-0.6B.litertlm",
        url = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
        approxBytes = 613_722_264L,
        sha256 = "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108",
        supportsVision = false,
        blurb = "Qwen3 0.6B · 614 MB · winzig und sehr schnell, keine Fotos",
    ),
    ;

    companion object {
        fun fromId(id: String?): LocalModel? = entries.firstOrNull { it.id == id }

        /** Fallback chain used when the wanted model is not installed. */
        fun smallestInstalled(isInstalled: (LocalModel) -> Boolean): LocalModel? =
            entries.sortedBy { it.approxBytes }.firstOrNull(isInstalled)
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
