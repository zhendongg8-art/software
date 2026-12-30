package com.example.studyflow

import java.time.LocalDate
import java.time.ZoneId

/** 今日学习队列的来源：计划任务、到期复习、错题巩固。 */
internal enum class FlowKind(val label: String) {
    PLAN("今日任务"), REVIEW("到期复习"), MISTAKE("错题巩固")
}

internal data class FlowQueueItem(
    val key: String,
    val kind: FlowKind,
    val materialId: String,
    val topicId: String,
    val planSessionId: String,
    val title: String,
    val reason: String
)

/**
 * P2：把当天计划、到期复习、错题合并成一条“今日学习队列”。
 * 纯函数，便于单测；只做筛选与映射，不改动任何状态。
 * 同一知识点只出现一次，优先级：计划任务 > 到期复习 > 错题巩固。
 */
internal object TodayFlowQueue {
    fun nextAfter(data: StudyData, today: LocalDate, currentKey: String): FlowQueueItem? {
        val queue = build(data, today)
        val currentIndex = queue.indexOfFirst { it.key == currentKey }
        return if (currentIndex < 0) null else queue.drop(currentIndex + 1).firstOrNull()
    }

    /** 本轮已经打开过的条目不再作为“下一项”；全部访问过时才回退到队首，避免无处可学。 */
    fun nextPending(data: StudyData, today: LocalDate, visited: Set<String>, purpose: String = "all"): FlowQueueItem? =
        build(data, today, purpose).let { queue -> queue.firstOrNull { it.key !in visited } ?: queue.firstOrNull() }

    fun build(data: StudyData, today: LocalDate, purpose: String = "all"): List<FlowQueueItem> {
        val day = today.toEpochDay()
        val zone = ZoneId.systemDefault()
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val endOfDay = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val materials = data.materials.filter { !it.archived && it.text.isNotBlank() }

        fun materialFor(topicId: String, topic: String, courseId: String, preferred: String? = null): Material? {
            preferred?.let { id -> materials.firstOrNull { it.id == id }?.let { return it } }
            materials.firstOrNull { it.id == topicId }?.let { return it }
            materials.firstOrNull {
                DailyLearning.topicId(it) == topicId && (courseId.isBlank() || it.courseId == courseId)
            }?.let { return it }
            materials.firstOrNull {
                Review.key(it.knowledge) == Review.key(topic) && (courseId.isBlank() || it.courseId == courseId)
            }?.let { return it }
            data.studyOutline.firstOrNull {
                it.courseId == courseId && (it.topicId == topicId || Review.key(it.title) == Review.key(topic))
            }?.materialIds?.firstNotNullOfOrNull { id -> materials.firstOrNull { m -> m.id == id } }?.let { return it }
            return null
        }

        // 今天已经独立通过的学习流：对应条目不再重复出现在队列里。
        val doneFlowTargets = data.tutoring.filter {
            LearningProgress.validSession(data, it) && (purpose == "all" || it.purpose == purpose)
        }.map { it.id to it }.filter { (_, session) ->
            data.events.any { event -> event.target == session.id &&
                event.kind == "tutoring_finished" && event.at >= dayStart }
        }.map { (_, session) -> session.materialId to session.topicId }.toSet()

        fun flowDone(materialId: String, topicId: String) =
            doneFlowTargets.any { (m, t) -> m == materialId && (t.isBlank() || topicId.isBlank() || t == topicId) }

        val items = mutableListOf<FlowQueueItem>()
        val seen = mutableSetOf<String>()
        fun add(kind: FlowKind, material: Material, topicId: String, planSessionId: String, title: String, reason: String) {
            // 同一个知识点只入队一次（与来源无关），优先级由调用顺序保证：计划 > 复习 > 错题。
            if (purpose == "review" && kind == FlowKind.PLAN) return
            if (purpose == "study" && kind != FlowKind.PLAN) return
            val key = "topic:${material.courseId}:" + topicId.ifBlank { Review.key(material.knowledge.ifBlank { material.title }) }
            if (!seen.add(key)) return
            items += FlowQueueItem(key, kind, material.id, topicId, planSessionId, title, reason)
        }

        // 1. 今日计划任务（最高优先，且必须在当天完成）
        data.planSessions.filter { it.date == day && it.completedAt == null }.sortedBy { it.id }.forEach { session ->
            val topicId = session.topicId.ifBlank {
                data.studyOutline.firstOrNull {
                    it.courseId == session.courseId && Review.key(it.title) == Review.key(session.topic)
                }?.topicId.orEmpty()
            }
            val preferred = data.studyOutline.firstOrNull {
                it.courseId == session.courseId && it.topicId == topicId
            }?.materialIds?.firstOrNull()
            val material = materialFor(topicId, session.topic, session.courseId, preferred) ?: return@forEach
            if (session.purpose == "study" && DailyLearning.done(data, session.courseId, topicId)) return@forEach
            if (flowDone(material.id, topicId)) return@forEach
            add(if (session.purpose == "review") FlowKind.REVIEW else FlowKind.PLAN, material, topicId, session.id,
                session.topic.ifBlank { material.knowledge.ifBlank { material.title } }, session.reason)
        }

        // 2. 到期的间隔复习
        data.spacedRepetition.filter { it.due <= endOfDay && it.topic.isNotBlank() }.sortedBy { it.due }.forEach { schedule ->
            val topicId = data.studyOutline.firstOrNull {
                it.courseId == schedule.courseId && Review.key(it.title) == Review.key(schedule.topic)
            }?.topicId.orEmpty()
            val material = materialFor(topicId, schedule.topic, schedule.courseId) ?: return@forEach
            if (flowDone(material.id, topicId)) return@forEach
            add(FlowKind.REVIEW, material, topicId, "",
                schedule.topic, "已到复习时间，独立再答一次")
        }

        // 3. 错题巩固（同知识点只取一条，最多 10 条，避免队列过长）
        (data.courses.map { it.id } + "").flatMap { Review.mistakes(data, it) }
            .distinctBy { Review.key(it.topic) to Review.key(it.question) }
            .take(10)
            .forEach { mistake ->
                val topicId = data.studyOutline.firstOrNull {
                    it.courseId == mistake.courseId && Review.key(it.title) == Review.key(mistake.topic)
                }?.topicId.orEmpty()
                val material = materialFor(topicId, mistake.topic, mistake.courseId, mistake.materialId) ?: return@forEach
                if (flowDone(material.id, topicId)) return@forEach
                add(FlowKind.MISTAKE, material, topicId, "",
                    mistake.topic.ifBlank { material.knowledge.ifBlank { material.title } }, "错题待巩固：${mistake.cause}")
            }

        return items
    }
}
