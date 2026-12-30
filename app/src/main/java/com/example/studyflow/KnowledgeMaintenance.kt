package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject

internal object FeatureStateCodec {
    private fun strings(j: JSONObject, key: String) = j.optJSONArray(key)?.let { a -> List(a.length(), a::getString) }.orEmpty()
    private fun <T> rows(j: JSONObject, key: String, read: (JSONObject) -> T) =
        j.optJSONArray(key)?.let { a -> List(a.length()) { read(a.getJSONObject(it)) } }.orEmpty()

    fun encode(j: JSONObject, data: StudyData) {
        j.put("knowledgeMerges", JSONArray(data.knowledgeMerges.map { JSONObject().put("id", it.id)
            .put("existing", it.existingId).put("incoming", it.incomingId).put("title", it.title)
            .put("summary", it.summary).put("points", JSONArray(it.points)).put("status", it.status) }))
        j.put("topicReviews", JSONArray(data.topicReviews.map { JSONObject().put("id", it.id).put("course", it.courseId)
            .put("topicId", it.topicId).put("selfKnown", it.selfKnown).put("aiConfirmed", it.aiConfirmed)
            .put("explanation", it.explanation).put("material", it.materialId).put("sourceVersion", it.sourceVersion) }))
        j.put("catalogSelections", JSONArray(data.catalogSelections.map { JSONObject().put("id", it.id).put("branches", JSONArray(it.branches)) }))
        j.put("searchTasks", JSONArray(data.searchTasks.map { JSONObject().put("id", it.id).put("topicId", it.topicId)
            .put("phase", it.phase).put("material", it.materialId).put("startedAt", it.startedAt).put("error", it.error) }))
    }

    fun decode(j: JSONObject, data: StudyData) = data.copy(
        knowledgeMerges = rows(j, "knowledgeMerges") { KnowledgeMerge(it.getString("id"), it.getString("existing"),
            it.getString("incoming"), it.getString("title"), it.getString("summary"), strings(it, "points"), it.optString("status", "pending")) },
        topicReviews = rows(j, "topicReviews") { TopicReview(it.getString("id"), it.getString("course"), it.getString("topicId"),
            it.getBoolean("selfKnown"), it.optBoolean("aiConfirmed"), it.optString("explanation"), it.optString("material"), it.optString("sourceVersion")) },
        catalogSelections = rows(j, "catalogSelections") { CatalogSelection(it.getString("id"), strings(it, "branches")) },
        searchTasks = rows(j, "searchTasks") { SearchTask(it.getString("id"), it.getString("topicId"), it.getString("phase"),
            it.optString("material"), it.getLong("startedAt"), it.optString("error")) }
    )
}

/** 回收站：软删除只把材料移出学习数据，素材文件与学习证据都保留，30 天内可恢复。 */
internal object RecycleBin {
    const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000

    fun softDelete(data: StudyData, id: String, now: Long = System.currentTimeMillis()): StudyData {
        val target = data.materials.find { it.id == id } ?: error("材料不存在或已在回收站。")
        return data.copy(
            materials = data.materials.filterNot { it.id == id },
            deletedMaterials = data.deletedMaterials.filterNot { it.id == id } + target.copy(deletedAt = now),
            selected = data.selected.takeUnless { it == id }.orEmpty()
        )
    }

    fun restore(data: StudyData, id: String): StudyData {
        val target = data.deletedMaterials.find { it.id == id } ?: error("回收站里没有这份材料。")
        return data.copy(
            deletedMaterials = data.deletedMaterials.filterNot { it.id == id },
            materials = data.materials.filterNot { it.id == id } + target.copy(deletedAt = 0)
        )
    }

    /** 彻底删除：清掉材料、相关学习证据与回收站条目（本机素材文件由调用方删除）。 */
    fun purge(data: StudyData, id: String): StudyData = KnowledgeMaintenance.deleteMaterial(data, id)
        .copy(deletedMaterials = data.deletedMaterials.filterNot { it.id == id })

    fun expired(data: StudyData, now: Long = System.currentTimeMillis()): List<Material> =
        data.deletedMaterials.filter { it.deletedAt in 1..(now - RETENTION_MS) }
}

internal object KnowledgeMaintenance {
    fun mergeOutline(existing: List<StudyOutline>, incoming: List<StudyOutline>): List<StudyOutline> {
        val result = existing.toMutableList()
        incoming.forEach { entry ->
            val index = result.indexOfFirst { it.courseId == entry.courseId && it.topicId == entry.topicId }
            if (index < 0) result += entry.copy(order = (result.filter { it.courseId == entry.courseId }.maxOfOrNull { it.order } ?: -1) + 1)
            else {
                val old = result[index]
                result[index] = old.copy(materialIds = (old.materialIds + entry.materialIds).distinct(),
                    summary = listOf(old.summary, entry.summary).filter(String::isNotBlank).distinct().joinToString("\n"))
            }
        }
        return result
    }

    fun deleteMaterial(data: StudyData, id: String): StudyData {
        val remaining = data.materials.filterNot { it.id == id }.map { material ->
            material.copy(notes = material.notes.filterNot { it.source?.materialId == id })
        }
        val cards = data.knowledgeCards.mapNotNull { card ->
            val ids = card.materialIds.filterNot { it == id }
            if (ids.isEmpty()) null else card.copy(sourceMaterialId = ids.first(), sources = card.sources.filterNot { it.materialId == id })
        }
        val ids = cards.map { it.id }.toSet()
        val outline = data.studyOutline.mapNotNull { entry ->
            val materials = entry.materialIds.filterNot { it == id }
            if (materials.isEmpty()) null else entry.copy(materialIds = materials)
        }
        val result = data.copy(materials = remaining, selected = data.selected.takeUnless { it == id }.orEmpty(),
            cards = data.cards.filterNot { it.materialId == id || it.sources.any { ref -> ref.materialId == id } },
            knowledgeCards = cards, studyOutline = outline,
            tutoring = data.tutoring.filterNot { it.materialId == id },
            learningIssues = data.learningIssues.filterNot { it.materialId == id },
            mistakes = data.mistakes.filterNot { it.materialId == id },
            knowledgeMerges = data.knowledgeMerges.filter { it.existingId in ids && it.incomingId in ids },
            topicReviews = data.topicReviews.filterNot { it.materialId == id })
        val validTopics = (remaining.map { it.courseId to DailyLearning.topicId(it) } + outline.map { it.courseId to it.topicId }).toSet()
        return result.copy(topicProgress = result.topicProgress.filter { (it.courseId to it.topicId) in validTopics && LearningProgress.validProgress(result, it) },
            planSessions = result.planSessions.filter { (it.courseId to it.topicId) in validTopics || it.completedAt != null },
            spacedRepetition = result.spacedRepetition.filter { schedule -> remaining.any { it.courseId == schedule.courseId && Review.key(it.knowledge) == Review.key(schedule.topic) } },
            searchTasks = result.searchTasks.filterNot { it.materialId == id })
    }

    fun similar(a: KnowledgeCard, b: KnowledgeCard): Boolean {
        if (a.courseId != b.courseId || a.id == b.id) return false
        if (Review.key(a.title) == Review.key(b.title)) return true
        if (a.suggestedTopicId.isBlank() || a.suggestedTopicId != b.suggestedTopicId) return false
        fun pairs(text: String) = Review.key(text).windowed(2).toSet()
        val left = pairs(a.title + a.summary)
        val right = pairs(b.title + b.summary)
        return left.isNotEmpty() && left.intersect(right).size.toDouble() / (left + right).size >= .48
    }
}
