package de.komet.chat.llm

import kotlin.math.max

/**
 * Decides which stored turns still fit into the model's context window.
 *
 * There is no tokenizer on the device, so the estimate is deliberately blunt:
 * ~4 characters per token for German/English prose (a bit generous, which is the safe
 * direction) plus a fixed allowance for an image and for the chat template. The point
 * is not to be exact, it is to never hand the engine more than it can hold.
 */
object HistoryBudget {

    /** Rough tokens for one image at the default visual budget (280). */
    private const val IMAGE_TOKENS = 320

    /** Per-turn overhead of the chat template (role markers, separators). */
    private const val TURN_OVERHEAD = 6

    fun estimateTokens(text: String): Int = if (text.isEmpty()) 0 else text.length / 4 + 1

    fun estimateTokens(turn: Turn): Int =
        estimateTokens(turn.text) + TURN_OVERHEAD + if (turn.imagePaths.isEmpty()) 0 else IMAGE_TOKENS

    /** Tokens left for history once output, system prompt and a safety margin are reserved. */
    fun historyBudget(systemPrompt: String): Int {
        val reserved = LocalEngine.MAX_OUTPUT_TOKENS + estimateTokens(systemPrompt) + 192
        return max(512, LocalEngine.CONTEXT_TOKENS - reserved)
    }

    data class Result(
        val kept: List<Turn>,
        val dropped: Int,
        val estimatedTokens: Int,
    ) {
        val wasTrimmed: Boolean get() = dropped > 0
    }

    /**
     * Keeps the newest turns that fit. Always keeps the most recent turn, and never
     * starts the kept history with a model turn — some chat templates reject that.
     */
    fun trim(history: List<Turn>, systemPrompt: String): Result {
        val budget = historyBudget(systemPrompt)
        var used = 0
        val kept = ArrayList<Turn>()
        var dropped = 0
        for (turn in history.asReversed()) {
            val cost = estimateTokens(turn)
            if (used + cost > budget && kept.isNotEmpty()) {
                dropped++
                continue
            }
            used += cost
            kept.add(turn)
        }
        kept.reverse()
        while (kept.isNotEmpty() && kept.first().role == "model") {
            kept.removeAt(0)
            dropped++
        }
        return Result(kept = kept, dropped = dropped, estimatedTokens = used)
    }
}
