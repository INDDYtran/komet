package de.komet.chat.llm

/**
 * Wo ein Bundle im Markt steht: die drei, auf die die App abgestimmt ist, oder die
 * zusätzlichen, die im selben Format laufen.
 */
enum class ModelTier { CORE, EXTRA }

/**
 * Local models this app knows about. All of them are LiteRT-LM `.litertlm` bundles,
 * so they run through the same Kotlin API.
 *
 * Sizes and hashes are the published values from the Hugging Face repositories
 * (`lfs.oid` is the SHA-256 of the file). Every repository below is public: the
 * gated Google bundles (e.g. `litert-community/Gemma3-1B-IT`, Gemma 3 270M,
 * Llama 3.2) answer with HTTP 401, so they are not offered here.
 */
enum class LocalModel(
    val id: String,
    val label: String,
    val fileName: String,
    val url: String,
    val approxBytes: Long,
    val sha256: String,
    val supportsVision: Boolean,
    val supportsThinking: Boolean,
    val tier: ModelTier,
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
        supportsThinking = true,
        tier = ModelTier.CORE,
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
        supportsThinking = true,
        tier = ModelTier.CORE,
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
        supportsThinking = true,
        tier = ModelTier.CORE,
        blurb = "Qwen3 0.6B · 614 MB · winzig und sehr schnell, keine Fotos",
    ),

    // --- zusätzlich: gleiches Format, andere Abstimmung -------------------------

    QWEN35(
        id = "QWEN35",
        label = "Qwen3.5",
        fileName = "Qwen3.5-0.8B_int8_gpu_composite_v0190.litertlm",
        url = "https://huggingface.co/litert-community/Qwen3.5-0.8B/resolve/main/Qwen3.5-0.8B_int8_gpu_composite_v0190.litertlm",
        approxBytes = 888_373_248L,
        sha256 = "177b57e1da0847ab7ec2d203842a74649b5745cb1903dd398b982ac6b117309d",
        supportsVision = false,
        supportsThinking = true,
        tier = ModelTier.EXTRA,
        blurb = "Qwen3.5 0.8B · 888 MB · neuere Generation als Turbo, keine Fotos",
    ),
    QWEN35VL(
        id = "QWEN35VL",
        label = "Qwen3.5 VL",
        fileName = "Qwen3.5-0.8B-VL_int8.litertlm",
        url = "https://huggingface.co/litert-community/Qwen3.5-0.8B/resolve/main/Qwen3.5-0.8B-VL_int8.litertlm",
        approxBytes = 1_303_724_032L,
        sha256 = "7413f51eafb82e7cf0b707fa506eddfc76c10433b26fa8f0dc2f051970d2feb5",
        supportsVision = true,
        supportsThinking = true,
        tier = ModelTier.EXTRA,
        blurb = "Qwen3.5 0.8B VL · 1,3 GB · klein und versteht trotzdem Fotos",
    ),
    QWEN25(
        id = "QWEN25",
        label = "Qwen2.5",
        fileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
        url = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
        approxBytes = 1_597_922_856L,
        sha256 = "c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e",
        supportsVision = false,
        supportsThinking = false,
        tier = ModelTier.EXTRA,
        blurb = "Qwen2.5 1.5B · 1,6 GB · der alte Allrounder, keine Fotos",
    ),
    LFM25(
        id = "LFM25",
        label = "LFM 2.5",
        fileName = "LFM2.5-2.6B_int4_v0200.litertlm",
        url = "https://huggingface.co/litert-community/LFM2.5-2.6B/resolve/main/LFM2.5-2.6B_int4_v0200.litertlm",
        approxBytes = 1_670_201_344L,
        sha256 = "ed0c92df29ea582624ab21680ee085acc462fe11b046a946c33cfdc5e0cabd2b",
        supportsVision = false,
        supportsThinking = false,
        tier = ModelTier.EXTRA,
        blurb = "LFM 2.5 2.6B · 1,7 GB · flott auf Deutsch, keine Fotos",
    ),
    LFM3VL(
        id = "LFM3VL",
        label = "LFM3 VL",
        fileName = "LFM3-VL-2B_int4_ctx4096.litertlm",
        url = "https://huggingface.co/litert-community/LFM3-VL-2B-LiteRT/resolve/main/LFM3-VL-2B_int4_ctx4096.litertlm",
        approxBytes = 2_071_611_643L,
        sha256 = "64d89b858df4cea27fea4ebcb3bc468e0bc6af2c2cc87db69ac9776332c451e4",
        supportsVision = true,
        supportsThinking = false,
        tier = ModelTier.EXTRA,
        blurb = "LFM3 VL 2B · 2,1 GB · Fotos, feste 4096 Kontext",
    ),
    R1(
        id = "R1",
        label = "R1 1.5B",
        fileName = "DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv4096.litertlm",
        url = "https://huggingface.co/litert-community/DeepSeek-R1-Distill-Qwen-1.5B/resolve/main/DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv4096.litertlm",
        approxBytes = 1_833_451_520L,
        sha256 = "69b35f01759eed765641ab4af589bbe98131fd2825662a086d9037409b8c1295",
        supportsVision = false,
        supportsThinking = false,
        tier = ModelTier.EXTRA,
        blurb = "DeepSeek R1 1.5B · 1,8 GB · denkt sichtbar mit, langsam, keine Fotos",
    ),
    ;

    companion object {
        fun fromId(id: String?): LocalModel? = entries.firstOrNull { it.id == id }

        val core: List<LocalModel> = entries.filter { it.tier == ModelTier.CORE }
        val extras: List<LocalModel> = entries.filter { it.tier == ModelTier.EXTRA }

        /** Auswahl im Modus-Chip: die abgestimmten Modelle plus alles Geladene. */
        fun selectable(isInstalled: (LocalModel) -> Boolean): List<LocalModel> =
            entries.filter { it.tier == ModelTier.CORE || isInstalled(it) }

        /** Fallback chain used when the wanted model is not installed. */
        fun smallestInstalled(isInstalled: (LocalModel) -> Boolean): LocalModel? =
            entries.sortedBy { it.approxBytes }.firstOrNull(isInstalled)
    }
}

/** Bundles, die technisch passen, aber ohne Hugging-Face-Konto nicht ladbar sind (HTTP 401). */
val gatedModels: List<String> = listOf(
    "Gemma 3 270M",
    "Llama 3.2 1B",
    "Llama 3.2 3B",
)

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
