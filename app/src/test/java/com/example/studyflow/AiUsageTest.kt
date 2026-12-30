package com.example.studyflow

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AiUsageTest {
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now()
    private fun at(days: Long) = today.plusDays(days).atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000L

    @Test fun estimatesTokensFromCharacterCount() {
        assertEquals(0, AiUsage.estimateTokens(0))
        assertEquals(1, AiUsage.estimateTokens(1))
        assertEquals(5, AiUsage.estimateTokens(10))
        assertEquals(0, AiUsage.estimateTokens(-5))
    }

    @Test fun summarizesTodayWeekAndOperations() {
        val records = listOf(
            AiUsageRecord(at(0), "knowledge-search", 300, 300, false),
            AiUsageRecord(at(0), "knowledge-search", 50, 60, true),
            AiUsageRecord(at(-2), "review-choices", 10, 20, false),
            AiUsageRecord(at(-10), "text", 5, 5, false)
        )
        val summary = AiUsage.summarize(records, today)
        assertEquals(2, summary.todayRequests)
        assertEquals(710, summary.todayTokens)
        assertEquals(1, summary.todayEstimated)
        assertEquals(3, summary.weekRequests)
        assertEquals(740, summary.weekTokens)
        assertEquals(Triple("knowledge-search", 2, 710), summary.operations.first())
        assertEquals(3, summary.operations.size)
    }

    @Test fun emptyRecordsProduceZeroSummary() {
        val summary = AiUsage.summarize(emptyList(), today)
        assertEquals(0, summary.todayRequests)
        assertEquals(0, summary.todayTokens)
        assertEquals(0, summary.weekRequests)
        assertEquals(emptyList<Triple<String, Int, Int>>(), summary.operations)
    }
}
