package com.example.studyflow

import java.time.LocalDate
import java.time.ZoneId

/** 复习队列的唯一来源：今日复习计划、FSRS 到期、错题和未独立验证的学习卡。 */
internal enum class ReviewKind(val label: String) {
    PLAN("今日计划"),
    DUE("到期复习"),
    MISTAKE("错题巩固"),
    PENDING("待验证")
}

internal data class ReviewQueueItem(
    val key: String,
    val courseId: String,
    val topic: String,
    val kind: ReviewKind,
    val materialId: String,
    val topicId: String,
    val reason: String,
    val dueAt: Long? = null,
    val mistakeCount: Int = 0,
    val pendingCount: Int = 0,
    val planSessionId: String = "",
    val latestAt: Long = 0L
)

internal object ReviewQueue {
    /** 一次复习会话最多生成的题目数，避免把整门课一次性塞进会话。 */
    const val SESSION_LIMIT = 20

    fun build(data: StudyData, today: LocalDate, courseId: String? = null): List<ReviewQueueItem> {
        val courseIds = if (courseId != null) listOf(courseId) else data.courses.map { it.id }.distinct()
        val endOfDay = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val day = today.toEpochDay()
        return courseIds.flatMap { id -> forCourse(data, id, day, endOfDay) }
            .sortedWith(compareBy<ReviewQueueItem> { it.kind.ordinal }
                .thenBy { it.dueAt ?: Long.MAX_VALUE }
                .thenByDescending { it.latestAt }
                .thenBy { it.topic })
    }

    private fun forCourse(data: StudyData, courseId: String, day: Long, endOfDay: Long): List<ReviewQueueItem> {
        val materials = data.materials.filter { it.courseId == courseId }
        val materialById = materials.associateBy(Material::id)
        val planByTopic = data.planSessions.filter {
            it.kind == REVIEW_PLAN && it.courseId == courseId && it.date == day &&
                it.completedAt == null && it.topic.isNotBlank()
        }.sortedBy(PlanSession::id).groupBy { Review.key(it.topic) }
        val dueByTopic = data.spacedRepetition.filter {
            it.courseId == courseId && it.topic.isNotBlank() && it.due <= endOfDay
        }.sortedBy(KnowledgeSchedule::due).groupBy { Review.key(it.topic) }
        val mistakesByTopic = Review.mistakes(data, courseId)
            .filter { it.topic.isNotBlank() }
            .groupBy { Review.key(it.topic) }
        val cardsByTopic = data.cards.filter {
            it.courseId == courseId && !it.revoked && !it.verified
        }.mapNotNull { card ->
            val material = materialById[card.materialId] ?: return@mapNotNull null
            val topic = material.knowledge.trim()
            if (topic.isBlank()) null else topic to card
        }.groupBy({ Review.key(it.first) }, { it.second })

        val keys = (planByTopic.keys + dueByTopic.keys + mistakesByTopic.keys + cardsByTopic.keys).distinct()
        return keys.mapNotNull { topicKey ->
            val plans = planByTopic[topicKey].orEmpty()
            val dues = dueByTopic[topicKey].orEmpty()
            val mistakes = mistakesByTopic[topicKey].orEmpty()
            val cards = cardsByTopic[topicKey].orEmpty()
            val material = materials.filter { Review.key(it.knowledge) == topicKey && it.text.isNotBlank() }
                .sortedBy { it.archived }.firstOrNull()
            val mistakeMaterial = mistakes.firstNotNullOfOrNull { mistake -> materialById[mistake.materialId] }
            val sourceMaterial = material ?: mistakeMaterial ?: cards.firstNotNullOfOrNull { materialById[it.materialId] }
            // 没有可出题的原文、错题或学习卡时，不把无法行动的条目放进今日队列。
            if (material == null && mistakes.isEmpty() && cards.isEmpty()) return@mapNotNull null
            val topic = material?.knowledge?.trim().orEmpty()
                .ifBlank { plans.firstOrNull()?.topic.orEmpty() }
                .ifBlank { mistakes.firstOrNull()?.topic.orEmpty() }
                .ifBlank { sourceMaterial?.knowledge?.trim().orEmpty() }
            if (topic.isBlank()) return@mapNotNull null
            val kind = when {
                plans.isNotEmpty() -> ReviewKind.PLAN
                dues.isNotEmpty() -> ReviewKind.DUE
                mistakes.isNotEmpty() -> ReviewKind.MISTAKE
                else -> ReviewKind.PENDING
            }
            val due = dues.firstOrNull()?.due
            val plan = plans.firstOrNull()
            val reason = buildList {
                if (plan != null) add("今日复习计划")
                if (due != null) add(if (due <= endOfDay) "已到复习时间" else "今天到期")
                if (mistakes.isNotEmpty()) add("错题 ${mistakes.size} 条")
                if (cards.isNotEmpty()) add("待验证 ${cards.size} 张")
            }.joinToString(" · ")
            ReviewQueueItem(
                key = "review:$courseId:$topicKey",
                courseId = courseId,
                topic = topic,
                kind = kind,
                materialId = sourceMaterial?.id.orEmpty(),
                topicId = sourceMaterial?.let(DailyLearning::topicId)
                    ?: plan?.topicId.orEmpty().ifBlank { Review.topicIdFor(data, courseId, topic) },
                reason = reason,
                dueAt = due,
                mistakeCount = mistakes.size,
                pendingCount = cards.size,
                planSessionId = plan?.id.orEmpty(),
                latestAt = listOfNotNull(
                    mistakes.maxOfOrNull(Mistake::at),
                    cards.maxOfOrNull(LearningCard::created),
                    plan?.date
                ).maxOrNull() ?: 0L
            )
        }
    }
}
