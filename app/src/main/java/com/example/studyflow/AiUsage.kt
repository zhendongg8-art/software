package com.example.studyflow

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 一次模型请求的用量记录；estimated 为 true 表示接口未返回用量，按字符数估算。 */
internal data class AiUsageRecord(
    val at: Long, val operation: String, val inputTokens: Int, val outputTokens: Int, val estimated: Boolean
)

internal data class AiUsageSummary(
    val todayRequests: Int, val todayTokens: Int, val todayEstimated: Int,
    val weekRequests: Int, val weekTokens: Int,
    val operations: List<Triple<String, Int, Int>>
)

internal object AiUsage {
    /** 接口未返回用量时的保守估算：中文文本约两个字符一个 token。 */
    fun estimateTokens(chars: Int): Int = (chars.coerceAtLeast(0) + 1) / 2

    fun summarize(records: List<AiUsageRecord>, today: LocalDate): AiUsageSummary {
        val zone = ZoneId.systemDefault()
        fun day(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        fun tokens(record: AiUsageRecord) = record.inputTokens + record.outputTokens
        val todayRecords = records.filter { day(it.at) == today }
        val weekRecords = records.filter { !day(it.at).isBefore(today.minusDays(6)) }
        val operations = records.groupBy(AiUsageRecord::operation)
            .map { (name, rows) -> Triple(name, rows.size, rows.sumOf(::tokens)) }
            .sortedByDescending { it.second }
        return AiUsageSummary(todayRecords.size, todayRecords.sumOf(::tokens), todayRecords.count { it.estimated },
            weekRecords.size, weekRecords.sumOf(::tokens), operations)
    }
}
