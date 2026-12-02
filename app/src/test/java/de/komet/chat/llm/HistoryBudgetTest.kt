package de.komet.chat.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryBudgetTest {

    private fun turn(role: String, chars: Int, images: Int = 0) =
        Turn(role = role, text = "x".repeat(chars), imagePaths = List(images) { "/tmp/$it.png" })

    @Test
    fun `short history is kept untouched`() {
        val history = listOf(turn("user", 40), turn("model", 120), turn("user", 30))
        val result = HistoryBudget.trim(history, "Du bist Komet.")
        assertEquals(history, result.kept)
        assertEquals(0, result.dropped)
        assertFalse(result.wasTrimmed)
    }

    @Test
    fun `oversized history drops the oldest turns first`() {
        val history = (1..60).map { turn(if (it % 2 == 0) "model" else "user", 400) }
        val result = HistoryBudget.trim(history, "Du bist Komet.")
        assertTrue(result.wasTrimmed)
        assertTrue(result.kept.isNotEmpty())
        assertTrue(result.kept.last() == history.last())
        assertTrue(result.estimatedTokens <= HistoryBudget.historyBudget("Du bist Komet.") + 200)
        assertTrue(result.dropped > 0)
    }

    @Test
    fun `kept history never starts with a model turn`() {
        val history = (1..40).map { turn(if (it % 2 == 0) "model" else "user", 300) }
        val result = HistoryBudget.trim(history, "System")
        if (result.kept.isNotEmpty()) {
            assertEquals("user", result.kept.first().role)
        }
    }

    @Test
    fun `images cost extra tokens`() {
        val text = turn("user", 400)
        val withImage = text.copy(imagePaths = listOf("/a.png"))
        assertTrue(HistoryBudget.estimateTokens(withImage) > HistoryBudget.estimateTokens(text))
    }

    @Test
    fun `estimate never returns zero for text`() {
        assertTrue(HistoryBudget.estimateTokens("hi") > 0)
        assertEquals(0, HistoryBudget.estimateTokens(""))
    }

    @Test
    fun `single huge turn is still kept`() {
        val history = listOf(turn("user", 20_000))
        val result = HistoryBudget.trim(history, "System")
        assertEquals(1, result.kept.size)
    }
}
