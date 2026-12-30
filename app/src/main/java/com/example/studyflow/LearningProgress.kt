package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import com.example.studyflow.scheduling.Rating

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
data class TopicProgress(val id: String, val courseId: String, val topicId: String, val completedAt: Long,
                         val sourceVersion: String = "")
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
        .put("topicId", v.topicId).put("completedAt", v.completedAt).put("sourceVersion", v.sourceVersion)
    fun progress(j: JSONObject) = TopicProgress(j.getString("id"), j.getString("course"), j.getString("topicId"), j.getLong("completedAt"), j.optString("sourceVersion"))
    fun issue(v: LearningIssue) = JSONObject().put("id", v.id).put("course", v.courseId).put("topicId", v.topicId)
        .put("material", v.materialId).put("question", v.question).put("created", v.created).put("resolved", v.resolved)
    fun issue(j: JSONObject) = LearningIssue(j.getString("id"), j.getString("course"), j.optString("topicId"),
        j.getString("material"), j.getString("question"), j.getLong("created"), j.optBoolean("resolved"))
}

internal object DailyLearning {
    fun topicId(material: Material): String = material.knowledgeId.takeIf { it.isNotBlank() } ?: TongjiCatalog.find(material.knowledge)?.id
        ?: material.knowledge.takeIf { it.isNotBlank() }?.let { "custom-${fingerprint(material.courseId + ":" + it)}" }
        ?: "material-${material.id}"

    fun done(data: StudyData, courseId: String, topicId: String) = LearningProgress.mastered(data, courseId, topicId)

    /** 只有独立验证通过才会调用；不应从“我会了”或直接按钮进入。 */
    fun completeFromEvidence(data: StudyData, courseId: String, topicId: String, planSessionId: String,
                             today: LocalDate, now: Long): StudyData {
        if (topicId.isBlank()) return data
        val progress = data.topicProgress.filterNot { it.courseId == courseId && it.topicId == topicId } +
            TopicProgress(fingerprint("$courseId:$topicId"), courseId, topicId, now, LearningProgress.sourceVersion(data, courseId, topicId))
        val day = today.toEpochDay()
        val sessions = data.planSessions.map { session ->
            val matches = if (planSessionId.isNotBlank()) session.id == planSessionId
            else session.courseId == courseId && session.topicId == topicId && session.date == day
            if (matches && session.completedAt == null) session.copy(completedAt = now) else session
        }
        return data.copy(topicProgress = progress, planSessions = sessions)
    }

    fun refresh(data: StudyData, today: LocalDate): StudyData {
        val day = today.toEpochDay()
        val progress = data.topicProgress.filter { LearningProgress.validProgress(data, it) }.associateBy { it.courseId to it.topicId }
        val sessions = data.planSessions.toMutableList()
        for (plan in data.plans.filter { it.purpose == "study" }) {
            val outline = data.studyOutline.filter { it.courseId == plan.id }.sortedBy { it.order }
            if (outline.isEmpty()) continue
            val allowed = outline.map { it.topicId }.toSet()
            // Future tasks from the old scheduler are replaced when their plan has a real outline.
            sessions.removeAll { it.courseId == plan.id && it.date > day && it.completedAt == null }
            for (i in sessions.indices) {
                val session = sessions[i]
                if (session.courseId != plan.id) continue
                val entry = outline.find { it.topicId == session.topicId || (session.topicId.isBlank() && (it.title == session.topic || it.topicId == session.topic)) }
                val completed = entry?.let { progress[plan.id to it.topicId]?.completedAt }
                if (completed != null && session.completedAt == null) sessions[i] = session.copy(completedAt = completed)
            }
            val existingToday = sessions.filter { it.courseId == plan.id && it.date == day && it.topicId in allowed }
            // Today's selection stays stable as individual topics are completed.
            if (existingToday.isNotEmpty()) continue
            val remaining = outline.filterNot { progress.containsKey(plan.id to it.topicId) }
            val previous = sessions.filter { it.courseId == plan.id && it.date < day && it.completedAt == null }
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
        return ReviewPlanning.refresh(data.copy(planSessions = sessions.distinctBy { it.id }), today)
    }
}

internal object LearningProgress {
    fun topicMaterials(data: StudyData, courseId: String, topicId: String): List<Material> {
        val linked = data.studyOutline.filter { it.courseId == courseId && it.topicId == topicId }.flatMap { it.materialIds }.toSet()
        return data.materials.filter { !it.archived && it.courseId == courseId &&
            (DailyLearning.topicId(it) == topicId || it.id in linked) }
    }

    fun sourceVersion(data: StudyData, courseId: String, topicId: String) =
        fingerprint(topicMaterials(data, courseId, topicId).sortedBy { it.id }.joinToString("|") { "${it.id}:${fingerprint(it.text)}" })

    fun validProgress(data: StudyData, progress: TopicProgress): Boolean =
        if (progress.sourceVersion.isNotBlank()) progress.sourceVersion == sourceVersion(data, progress.courseId, progress.topicId)
        else topicMaterials(data, progress.courseId, progress.topicId).all { it.updated <= progress.completedAt }

    /** 教学阶段的提示不影响独立判定，只有检验阶段用过的帮助才算“被扶着通过”。 */
    fun independent(session: TutoringSession): Boolean = when {
        session.evidenceVersion >= 1 -> session.independentChecksPassed
        session.verificationStartIndex < 0 -> session.review == null && !session.receivedHint
        else -> session.review == null && !session.verificationAssisted &&
            session.hintedPrompts.none { it >= session.verificationStartIndex }
    }

    fun validSession(data: StudyData, session: TutoringSession): Boolean {
        val material = data.materials.firstOrNull { it.id == session.materialId && !it.archived } ?: return false
        return session.finished && session.resultVerdict == "supported" && independent(session) &&
            (if (session.sourceVersion.isNotBlank()) session.sourceVersion == fingerprint(material.text)
            else material.text.contains(session.source))
    }

    fun mastered(data: StudyData, courseId: String, topicId: String): Boolean {
        if (topicId.isBlank()) return false
        if (data.topicProgress.any { it.courseId == courseId && it.topicId == topicId && validProgress(data, it) }) return true
        return data.tutoring.any { session ->
            session.courseId == courseId && session.topicId == topicId && validSession(data, session)
        }
    }

    fun applyTutoringOutcome(data: StudyData, session: TutoringSession, verdict: String,
                             today: LocalDate, at: Long): StudyData {
        val topicId = session.topicId.ifBlank {
            data.materials.firstOrNull { it.id == session.materialId }?.let(DailyLearning::topicId).orEmpty()
        }
        val eligible = session.evidenceVersion >= 1 || session.review == null
        val independent = independent(session)
        val schedule = when {
            !eligible || topicId.isBlank() -> data.spacedRepetition
            verdict == "supported" -> KnowledgeSchedule.rate(data.spacedRepetition, session.courseId,
                session.topic.ifBlank { topicId }, if (independent) Rating.Good else Rating.Hard, at,
                independent = independent)
            verdict == "retry" -> KnowledgeSchedule.rate(data.spacedRepetition, session.courseId,
                session.topic.ifBlank { topicId }, Rating.Again, at, independent = false)
            else -> data.spacedRepetition
        }
        val scheduled = data.copy(spacedRepetition = schedule)
        return if (verdict == "supported" && independent && topicId.isNotBlank())
            DailyLearning.completeFromEvidence(scheduled, session.courseId, topicId, session.planSessionId, today, at)
        else scheduled
    }
}
