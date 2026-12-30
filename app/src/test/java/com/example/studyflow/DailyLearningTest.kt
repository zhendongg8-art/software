package com.example.studyflow

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DailyLearningTest {
    private val today = LocalDate.of(2026, 12, 19)
    private val course = TongjiCatalog.courseId
    private fun entry(id: String, minutes: Int = 10, title: String = id) = StudyOutline(id, course, id, title, "学习重点", listOf("m-$id"), minutes)
    private fun data(vararg outline: StudyOutline) = StudyData(plans = listOf(StudyPlan(course, "期末复习", 20, 7, today.minusDays(8).toEpochDay())), studyOutline = outline.toList())

    @Test fun codingPlanCredentialIsRejectedInsteadOfRoutingToUnsupportedApi() {
        val error = runCatching { AiSettings.forCredential(AiSettings(), "sk-sp-example") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error!!.message!!.contains("Coding Plan"))
    }

    @Test fun codingPlanEndpointIsRejectedEvenWithPayAsYouGoKey() {
        val saved = AiSettings(AiSettings.CODING_PLAN_ENDPOINT, "qwen-plus", "qwen3-vl-plus")
        val error = runCatching { AiSettings.forCredential(saved, "sk-standard") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error!!.message!!.contains("Coding Plan"))
    }

    @Test fun standardCredentialKeepsConfiguredEndpointAndModels() {
        val saved = AiSettings(AiSettings.STANDARD_ENDPOINT, "qwen-plus", "qwen3-vl-plus")
        val configured = AiSettings.forCredential(saved, "sk-standard")
        assertEquals(AiSettings.STANDARD_ENDPOINT, configured.endpoint)
        assertEquals("qwen-plus", configured.textModel)
        assertEquals("qwen3-vl-plus", configured.visionModel)
    }

    @Test fun completeOfflineDirectoryHasStableIdsAndTwoVolumes() {
        assertEquals(12, TongjiCatalog.chapters.size)
        assertEquals(7, TongjiCatalog.chapters.count { it.volume == "上册" })
        assertEquals(5, TongjiCatalog.chapters.count { it.volume == "下册" })
        assertEquals(82, TongjiCatalog.chapters.sumOf { it.sections.size })
        assertEquals(TongjiCatalog.points.size, TongjiCatalog.points.map { it.id }.distinct().size)
        assertTrue(TongjiCatalog.points.size >= 170)
        assertEquals(TongjiCatalog.points.first(), TongjiCatalog.find(TongjiCatalog.points.first().id))
    }

    @Test fun overduePlansKeepOriginalTargetAndGenerateOnlyToday() {
        val initial = data(entry("a"), entry("b"), entry("c"))
        val refreshed = DailyLearning.refresh(initial, today)
        assertEquals(initial.plans, refreshed.plans)
        assertEquals(2, refreshed.planSessions.size)
        assertTrue(refreshed.planSessions.all { it.date == today.toEpochDay() && it.topicId.isNotBlank() })
        assertEquals(refreshed, DailyLearning.refresh(refreshed, today))
    }

    @Test fun carryOverPrecedesNewContentAndRespectsBudget() {
        val initial = data(entry("new"), entry("missed", 15)).copy(planSessions = listOf(
            PlanSession("old", course, "missed", today.minusDays(1).toEpochDay(), 15, "今日待学", topicId = "missed")))
        val refreshed = DailyLearning.refresh(initial, today)
        val tasks = refreshed.planSessions.filter { it.date == today.toEpochDay() }
        assertEquals(listOf("missed"), tasks.map { it.topicId })
        assertEquals("今日待补充", tasks.single().reason)
    }

    @Test fun pointCompletionAutomaticallyCompletesAllReferencesWithoutAddingTasksToday() {
        val scheduled = DailyLearning.refresh(data(entry("a"), entry("b"), entry("c")), today)
        val marked = scheduled.copy(topicProgress = listOf(TopicProgress("p", course, "a", 100)))
        val refreshed = DailyLearning.refresh(marked, today)
        assertEquals(2, refreshed.planSessions.size)
        assertEquals(100L, refreshed.planSessions.first { it.topicId == "a" }.completedAt)
        val tomorrow = DailyLearning.refresh(refreshed, today.plusDays(1)).planSessions.filter { it.date == today.plusDays(1).toEpochDay() }
        assertEquals(listOf("b", "c"), tomorrow.map { it.topicId })
        assertEquals(listOf("今日待补充", "今日待学"), tomorrow.map { it.reason })
    }

    @Test fun completedLegacySessionDoesNotBlockNewKnowledgePointTasks() {
        val initial = data(entry("a"), entry("b")).copy(planSessions = listOf(
            PlanSession("legacy", course, "旧版章节打卡", today.toEpochDay(), 20, "旧计划", completedAt = 1L)))
        val refreshed = DailyLearning.refresh(initial, today)
        assertEquals(2, refreshed.planSessions.count { it.topicId.isNotBlank() })
        assertTrue(refreshed.planSessions.any { it.id == "legacy" && it.completedAt == 1L })
    }

    @Test fun duplicateTitlesUseStableTopicReferences() {
        val initial = DailyLearning.refresh(data(entry("a", title = "同名"), entry("b", title = "同名")), today)
        val marked = initial.copy(topicProgress = listOf(TopicProgress("p", course, "b", 99)))
        val refreshed = DailyLearning.refresh(marked, today)
        assertNull(refreshed.planSessions.first { it.topicId == "a" }.completedAt)
        assertEquals(99L, refreshed.planSessions.first { it.topicId == "b" }.completedAt)
    }

    @Test fun independentEvidenceCompletesTopicAndOnlyTheAddressedTodaysSession() {
        val scheduled = DailyLearning.refresh(data(entry("a"), entry("b")), today)
        val first = scheduled.planSessions.first { it.topicId == "a" }
        val duplicate = first.copy(id = "another-session")
        val withDuplicate = scheduled.copy(planSessions = scheduled.planSessions + duplicate)
        val next = DailyLearning.completeFromEvidence(withDuplicate, course, "a", first.id, today, 1234L)
        assertTrue(DailyLearning.done(next, course, "a"))
        assertEquals(1234L, next.planSessions.first { it.id == first.id }.completedAt)
        assertNull(next.planSessions.first { it.id == duplicate.id }.completedAt)
        assertNull(next.planSessions.first { it.topicId == "b" }.completedAt)
        val refreshed = DailyLearning.refresh(next, today)
        assertEquals(1234L, refreshed.planSessions.first { it.topicId == "a" }.completedAt)
        val tomorrow = DailyLearning.refresh(next, today.plusDays(1)).planSessions.filter { it.date == today.plusDays(1).toEpochDay() }
        assertEquals(listOf("b"), tomorrow.map { it.topicId })
    }

    @Test fun evidenceWithoutTopicIsNoOp() {
        val scheduled = DailyLearning.refresh(data(entry("a")), today)
        assertEquals(scheduled, DailyLearning.completeFromEvidence(scheduled, course, "  ", "whatever", today, 1L))
    }

    @Test fun newStateRoundTripsAndOldVersionLoadsWithoutNewCollections() {
        val point = TongjiCatalog.points.first()
        val initial = data(entry(point.id)).copy(
            materials = listOf(Material(id = "material", knowledgeId = point.id)),
            learningIssues = listOf(LearningIssue("issue", course, point.id, "material", "为什么？", 123)),
            topicProgress = listOf(TopicProgress("done", course, point.id, 456)))
        assertEquals(initial, StateCodec.decode(StateCodec.encode(initial)))
        val old = JSONObject(StateCodec.encode(initial)).put("version", 3)
        listOf("studyOutline", "learningIssues", "topicProgress").forEach { old.remove(it) }
        val decoded = StateCodec.decode(old.toString())
        assertTrue(decoded.studyOutline.isEmpty())
        assertTrue(decoded.learningIssues.isEmpty())
        assertTrue(decoded.topicProgress.isEmpty())
    }

    @Test fun directoryMigrationMergesHighMathAliasesAndPreservesUserRecords() {
        val alias = Course(id = "old-high-math", name = "高等数学（上册）")
        val ownCourse = Course(id = "my-course", name = "我的课程")
        val point = TongjiCatalog.points.first()
        val material = Material(id = "personal-material", title = "课堂笔记", text = "我记下的原文。",
            courseId = alias.id, knowledge = point.title)
        val issue = LearningIssue(courseId = alias.id, topicId = point.id, materialId = material.id,
            question = "这里为什么成立？")
        val initial = StudyData(courses = listOf(alias, ownCourse), materials = listOf(material),
            learningIssues = listOf(issue))
        val migrated = TongjiCatalog.initialize(initial)
        assertTrue(migrated.courses.any { it.id == TongjiCatalog.courseId })
        assertTrue(migrated.courses.any { it.id == ownCourse.id })
        assertTrue(migrated.courses.none { it.id == alias.id })
        assertEquals(TongjiCatalog.courseId, migrated.materials.single().courseId)
        assertEquals(point.id, migrated.materials.single().knowledgeId)
        assertEquals(TongjiCatalog.courseId, migrated.learningIssues.single().courseId)
        assertEquals(material.text, migrated.materials.single().text)
    }

    @Test fun searchRequiresProviderSourcesAndDoesNotTrustUrlsInGeneratedText() {
        val empty = JSONObject("""{"choices":[{"message":{"content":"内容 https://example.com"}}]}""")
        val plain = SearchSources.withSources(empty, "内容")
        assertTrue(plain.startsWith("内容"))
        assertTrue(plain.contains("未返回可核查来源"))
        assertFalse(plain.contains("资料来源\n"))
        val sourced = JSONObject("""{"search_info":{"search_results":[{"title":"资料","url":"https://example.com/math"}]}}""")
        assertTrue(SearchSources.withSources(sourced, "内容").contains("资料来源"))
        assertTrue(SearchSources.withSources(sourced, "内容").contains("https://example.com/math"))
    }
}
