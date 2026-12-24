package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ReviewTest {
    private val day = 86_400_000L
    private val course = Course(id = "algorithms", name = "算法")
    private val material = Material(id = "graph", title = "图", text = "广度优先遍历使用队列。", courseId = course.id, knowledge = "队列")
    private val other = Material(id = "tree", title = "树", text = "根节点没有父节点。", courseId = course.id, knowledge = "树")
    private val topic = Topic("队列", "", course.id)
    private val card = LearningCard(id = "break", materialId = material.id, courseId = course.id,
        source = material.text, question = "使用什么结构", hint = "从入队开始", task = "解释队列的作用")
    private val data = StudyData(courses = listOf(course), materials = listOf(material, other))

    @Test fun independentEvidenceMustBeSpacedAndAfterTheLastMistake() {
        val independent = Attempt("队列", "supported", "有依据", at = day, quote = material.text)
        val sameDay = independent.copy(id = "extra", at = day + 500L)
        val consulted = independent.copy(id = "consulted", at = 2 * day, consultedAnswer = true)
        val self = PracticeAttempt(courseId = course.id, topic = topic.name, questionId = "q", answer = "队列",
            outcome = "self_report", consulted = false, at = 3 * day)
        val first = data.copy(cards = listOf(card.copy(attempts = listOf(independent, sameDay, consulted))), practice = listOf(self))
        assertEquals(1, Review.mastery(first, topic).verified)
        val second = first.copy(practice = listOf(self, self.copy(id = "verified", outcome = "supported", quote = material.text)))
        assertEquals(2, Review.mastery(second, topic).verified)
        assertEquals(10 * day, Review.mastery(second, topic).dueAt)
        val mistake = Mistake(courseId = course.id, topic = topic.name, question = card.task, at = 4 * day)
        val pending = second.copy(mistakes = listOf(mistake))
        assertEquals("待巩固", Review.mastery(pending, topic).status)
        assertEquals(5 * day, Review.mastery(pending, topic).dueAt)
        assertEquals(2, Review.mastery(pending.copy(mistakes = listOf(mistake.copy(revoked = true))), topic).verified)
    }

    @Test fun fsrsScheduleOverridesLegacyMasteryStatusAndCounts() {
        val independent = Attempt("队列", "supported", "有依据", at = day, quote = material.text)
        val legacy = data.copy(cards = listOf(card.copy(attempts = listOf(independent, independent.copy(id = "again")))))
        val relearning = KnowledgeSchedule(
            KnowledgeSchedule.key(course.id, topic.name), course.id, topic.name, "Relearning",
            due = 8 * day, stability = 2.0, difficulty = 5.0, elapsedDays = 1.0, scheduledDays = 2.0,
            reps = 3, lapses = 1, lastReview = 7 * day, verifiedStreak = 0
        )
        val mastered = relearning.copy(id = KnowledgeSchedule.key(course.id, "树"), topic = "树",
            status = "Review", due = 20 * day, verifiedStreak = 2)
        val data = legacy.copy(spacedRepetition = listOf(relearning, mastered))
        val current = Review.mastery(data, topic)
        assertEquals("待巩固", current.status)
        assertEquals(0, current.verified)
        assertEquals(8 * day, current.dueAt)
        val other = Review.mastery(data, Topic("树", "", course.id))
        assertEquals("已验证巩固", other.status)
        assertEquals(2, other.verified)
        assertEquals(20 * day, other.dueAt)
    }

    @Test fun reviewRespectsRequiredAndExcludedTopicsAndReportsMissingCandidates() {
        val override = Review.generate(data, course.id, setOf("树"), setOf("队列"), 2, day)
        assertEquals(listOf("树"), override.questions.map { it.topic })
        assertTrue(override.questions.single().reason.contains("你指定必出"))
        assertEquals(other.text, override.questions.single().quote)
        val missing = Review.generate(data, course.id, setOf("不存在"), emptySet(), 1, day)
        assertEquals(setOf("不存在"), missing.missingTopics)
        assertTrue(missing.questions.isEmpty())
    }

    @Test fun autoCapturedMistakeCanBeCorrectedAndRevokedWithoutChangingTheAttempt() {
        val attempt = Attempt("栈", "retry", "应该用队列", at = day, quote = material.text, id = "failed")
        val initial = data.copy(cards = listOf(card.copy(attempts = listOf(attempt))))
        val derived = Review.mistakes(initial, course.id).single()
        assertEquals("failed", derived.id)
        assertEquals(material.text, derived.quote)
        val corrected = derived.copy(topic = "遍历", cause = "混淆访问顺序")
        val edited = initial.copy(mistakes = listOf(corrected))
        assertEquals("遍历", Review.mistakes(edited, course.id).single().topic)
        val revoked = edited.copy(mistakes = listOf(corrected.copy(revoked = true)))
        assertTrue(Review.mistakes(revoked, course.id).isEmpty())
        assertEquals(attempt, revoked.cards.single().attempts.single())
    }

    @Test fun reviewRecordsRoundTripThroughAccountSync() {
        val mistake = Mistake(courseId = course.id, topic = topic.name, question = card.task, at = day)
        val attempt = PracticeAttempt(courseId = course.id, topic = topic.name, questionId = mistake.id, answer = "队列",
            outcome = "supported", consulted = false, feedback = "正确", quote = material.text, at = day)
        val preference = TopicPreference("preference", course.id, topic.name, 2, 1)
        val saved = data.copy(mistakes = listOf(mistake), practice = listOf(attempt), topicPreferences = listOf(preference))
        assertEquals(saved, StateCodec.decode(StateCodec.encode(saved)))
        val operations = WorkspaceSync().prepare(saved)
        val changes = JSONArray(operations.map {
            JSONObject().put("kind", it.key.kind).put("entity_id", it.key.id).put("version", 1)
                .put("deleted", false).put("value", it.local)
        })
        val received = WorkspaceSync().pull(StudyData(), JSONObject().put("cursor", changes.length()).put("changes", changes))
        assertEquals(saved, received)
    }

    @Test fun replanningPreservesHistoryAndSchedulesDueTopicsWithinTheOriginalWindow() {
        val today = LocalDate.of(2026, 12, 13)
        val yesterday = today.minusDays(1).toEpochDay()
        val plan = StudyPlan(course.id, "能解释图的遍历", 25, 3, yesterday)
        val completed = PlanSession("done", course.id, "树", yesterday, 30, "读课件", completedAt = 1)
        val previous = PlanSession("previous", course.id, "树", today.toEpochDay(), 30, "再读课件")
        val mistake = Mistake(courseId = course.id, topic = "队列", question = card.task, at = day)
        val next = Review.plan(data.copy(planSessions = listOf(completed, previous), mistakes = listOf(mistake)), plan, today)
        assertEquals(completed, next.first())
        assertEquals(today.toEpochDay(), next[1].date)
        assertEquals("队列", next[1].topic)
        assertEquals(25, next[1].minutes)
        assertTrue(next[1].reason.contains("到复习时间"))
        assertEquals(today.plusDays(1).toEpochDay(), next.last().date)
    }
}
