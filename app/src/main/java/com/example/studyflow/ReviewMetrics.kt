package com.example.studyflow

/** 只统计真实的独立核对：参考过原文、自评和模型不确定都不算独立答对。 */
internal data class ReviewMetricSnapshot(val independent: Int, val correct: Int)

internal object ReviewMetrics {
    private const val DAY = 86_400_000L

    fun recent(data: StudyData, now: Long, days: Int = 7): ReviewMetricSnapshot {
        val since = now - days.coerceAtLeast(1).toLong() * DAY
        val attempts = data.practice.filter {
            it.at in since..now && !it.consulted && it.outcome in setOf("supported", "retry")
        }
        return ReviewMetricSnapshot(attempts.size, attempts.count { it.outcome == "supported" })
    }
}
