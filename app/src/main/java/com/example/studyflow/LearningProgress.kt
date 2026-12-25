package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class StudyOutline(
    val id: String,
    val courseId: String,
    val topicId: String,
    val title: String,
    val summary: String,
    val materialIds: List<String>,
    val minutes: Int,
    val order: Int = 0
)
data class TopicProgress(val id: String, val courseId: String, val topicId: String, val completedAt: Long)
data class LearningIssue(
    val id: String = newId(), val courseId: String, val topicId: String,
    val materialId: String, val question: String, val created: Long = System.currentTimeMillis(),
    val resolved: Boolean = false
)

internal object LearningStateCodec {
    fun outline(v: StudyOutline) = JSONObject().put("id", v.id).put("course", v.courseId).put("topicId", v.topicId)
        .put("title", v.title).put("summary", v.summary).put("materials", JSONArray(v.materialIds))
        .put("minutes", v.minutes).put("order", v.order)
    fun outline(j: JSONObject) = StudyOutline(j.getString("id"), j.getString("course"), j.getString("topicId"),
        j.getString("title"), j.optString("summary"), j.getJSONArray("materials").let { a -> List(a.length(), a::getString) },
        j.getInt("minutes"), j.optInt("order", 0))
    fun progress(v: TopicProgress) = JSONObject().put("id", v.id).put("course", v.courseId)
        .put("topicId", v.topicId).put("completedAt", v.completedAt)
    fun progress(j: JSONObject) = TopicProgress(j.getString("id"), j.getString("course"), j.getString("topicId"), j.getLong("completedAt"))
    fun issue(v: LearningIssue) = JSONObject().put("id", v.id).put("course", v.courseId).put("topicId", v.topicId)
        .put("material", v.materialId).put("question", v.question).put("created", v.created).put("resolved", v.resolved)
    fun issue(j: JSONObject) = LearningIssue(j.getString("id"), j.getString("course"), j.optString("topicId"),
        j.getString("material"), j.getString("question"), j.getLong("created"), j.optBoolean("resolved"))
}

internal object DailyLearning {
    fun topicId(material: Material): String = material.knowledgeId.takeIf { it.isNotBlank() } ?: TongjiCatalog.find(material.knowledge)?.id
        ?: material.knowledge.takeIf { it.isNotBlank() }?.let { "custom-${fingerprint(material.courseId + ":" + it)}" }
        ?: "material-${material.id}"

    fun done(data: StudyData, courseId: String, topicId: String) =
        data.topicProgress.any { it.courseId == courseId && it.topicId == topicId }

    /** 只有独立验证通过才会调用；不应从“我会了”或直接按钮进入。 */
    fun completeFromEvidence(data: StudyData, courseId: String, topicId: String, planSessionId: String,
                             today: LocalDate, now: Long): StudyData {
        if (topicId.isBlank()) return data
        val progress = if (done(data, courseId, topicId)) data.topicProgress else
            data.topicProgress + TopicProgress(fingerprint("$courseId:$topicId"), courseId, topicId, now)
        val day = today.toEpochDay()
        val sessions = data.planSessions.map { session ->
            val matches = if (planSessionId.isNotBlank()) session.id == planSessionId
            else session.courseId == courseId && session.topicId == topicId && session.date == day
            if (matches && session.kind == LEARNING_PLAN && session.completedAt == null) session.copy(completedAt = now) else session
        }
        return data.copy(topicProgress = progress, planSessions = sessions)
    }

    fun refresh(data: StudyData, today: LocalDate): StudyData {
        val day = today.toEpochDay()
        val progress = data.topicProgress.associateBy { it.courseId to it.topicId }
        val sessions = data.planSessions.toMutableList()
        for (plan in data.plans) {
            if (plan.kind != LEARNING_PLAN) continue
            val outline = data.studyOutline.filter { it.courseId == plan.id }.sortedBy { it.order }
            if (outline.isEmpty()) continue
            val allowed = outline.map { it.topicId }.toSet()
            // Future tasks from the old scheduler are replaced when their plan has a real outline.
            sessions.removeAll {
                it.kind == LEARNING_PLAN && it.courseId == plan.id && it.date > day && it.completedAt == null
            }
            for (i in sessions.indices) {
                val session = sessions[i]
                if (session.kind != LEARNING_PLAN || session.courseId != plan.id) continue
                val entry = outline.find { it.topicId == session.topicId || (session.topicId.isBlank() && (it.title == session.topic || it.topicId == session.topic)) }
                val completed = entry?.let { progress[plan.id to it.topicId]?.completedAt }
                if (completed != null && session.completedAt == null) sessions[i] = session.copy(completedAt = completed)
            }
            val existingToday = sessions.filter {
                it.kind == LEARNING_PLAN && it.courseId == plan.id && it.date == day && it.topicId in allowed
            }
            // Today's selection stays stable as individual topics are completed.
            if (existingToday.isNotEmpty()) continue
            val remaining = outline.filterNot { progress.containsKey(plan.id to it.topicId) }
            val previous = sessions.filter {
                it.kind == LEARNING_PLAN && it.courseId == plan.id && it.date < day && it.completedAt == null
            }
                .sortedBy { it.date }.mapNotNull { old -> outline.find { it.topicId == old.topicId || (old.topicId.isBlank() && (it.title == old.topic || it.topicId == old.topic)) } }
                .distinctBy { it.topicId }
            val order = (previous + remaining).distinctBy { it.topicId }.filter { it.topicId in allowed && !done(data, plan.id, it.topicId) }
            var available = plan.minutes
            for (entry in order) {
                if (entry.minutes > available) break
                val carried = previous.any { it.topicId == entry.topicId }
                sessions += PlanSession("daily-${fingerprint(plan.id + ":" + day + ":" + entry.topicId)}", plan.id,
                    entry.title, day, entry.minutes, if (carried) "今日待补充" else "今日待学", topicId = entry.topicId)
                available -= entry.minutes
            }
        }
        return data.copy(planSessions = sessions.distinctBy { it.id })
    }
}
