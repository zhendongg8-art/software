package com.example.studyflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReviewQueueTest {
    private val today = LocalDate.of(2026, 12, 24)
    private val course = Course("queue-course", "数据结构")
    private val material = Material(
        id = "queue-material", title = "队列", text = "队列先进先出，用队尾入队、队首出队。",
        courseId = course.id, chapter = "线性表", knowledge = "队列", knowledgeId = "queue-point"
    )
    private val card = LearningCard(
        id = "queue-card", materialId = material.id, courseId = course.id,
        source = material.text, question = "队列的顺序", hint = "", task = "解释队列的先进先出"
    )
    private val mistake = Mistake(
        id = "queue-mistake", courseId = course.id, topic = "队列", question = "队列从哪一端出队？",
        cause = "混淆队首和队尾"
    )

    private fun at(hour: Int): Long =
        today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + hour * 3_600_000L

    private fun due(topic: String, time: Long) = KnowledgeSchedule(
        "due-$topic", course.id, topic, "Review", time, 4.0, 5.0, 1.0, 3.0, 2, 0, time - 86_400_000L, 1
    )

    @Test fun queueUnifiesDueMistakeAndUnverifiedCardsByTopic() {
        val data = StudyData(
            courses = listOf(course), materials = listOf(material), cards = listOf(card),
            mistakes = listOf(mistake), spacedRepetition = listOf(due("队列", at(8)))
        )
        val queue = ReviewQueue.build(data, today)
        assertEquals(1, queue.size)
        assertEquals(ReviewKind.DUE, queue.single().kind)
        assertTrue(queue.single().reason.contains("已到复习时间"))
        assertTrue(queue.single().reason.contains("错题 1 条"))
        assertTrue(queue.single().reason.contains("待验证 1 张"))
        assertEquals("queue-material", queue.single().materialId)
    }

    @Test fun futureDueSchedulesStayOutOfTodayQueue() {
        val other = Material(id = "tree-material", title = "树", text = "根节点没有父节点。",
            courseId = course.id, knowledge = "树")
        val data = StudyData(courses = listOf(course), materials = listOf(material, other),
            cards = listOf(card), spacedRepetition = listOf(due("树", at(8) + 2 * 86_400_000L)))
        val queue = ReviewQueue.build(data, today)
        assertTrue(queue.none { it.topic == "树" })
        assertTrue(queue.any { it.topic == "队列" })
    }

    @Test fun reviewPlanIsThePrimaryQueueReasonAndOnlyItsOwnSessionCompletes() {
        val reviewSession = PlanSession(
            "plan-review-1", course.id, "队列", today.toEpochDay(), 15, "今日复习计划",
            topicId = "queue-point", kind = REVIEW_PLAN
        )
        val learningSession = PlanSession(
            "plan-learning-1", course.id, "队列", today.toEpochDay(), 15, "今日学习",
            topicId = "queue-point", kind = LEARNING_PLAN
        )
        val data = StudyData(
            courses = listOf(course), materials = listOf(material), cards = listOf(card),
            planSessions = listOf(reviewSession, learningSession)
        )
        val queue = ReviewQueue.build(data, today)
        assertEquals(1, queue.size)
        assertEquals(ReviewKind.PLAN, queue.single().kind)
        assertTrue(queue.single().reason.contains("今日复习计划"))
        assertEquals(reviewSession.id, queue.single().planSessionId)

        val completed = Review.completeReviewPlan(data, course.id, "队列", today, at(10))
        assertEquals(at(10), completed.planSessions.first { it.id == reviewSession.id }.completedAt)
        val learning = completed.planSessions.first { it.id == learningSession.id }
        assertEquals(null, learning.completedAt)
        assertEquals(LEARNING_PLAN, learning.kind)
    }

    @Test fun dueWinsOverPlanClassificationButPlanRemainsAttached() {
        val planSession = PlanSession("plan-due", course.id, "队列", today.toEpochDay(), 15, "今日复习计划",
            topicId = "queue-point", kind = REVIEW_PLAN)
        val data = StudyData(courses = listOf(course), materials = listOf(material), cards = listOf(card),
            planSessions = listOf(planSession), spacedRepetition = listOf(due("队列", at(8))))
        val item = ReviewQueue.build(data, today).single()
        assertEquals(ReviewKind.DUE, item.kind)
        assertTrue(item.reason.contains("今日复习计划"))
        assertTrue(item.reason.contains("已到复习时间"))
        assertEquals(planSession.id, item.planSessionId)
    }

    @Test fun pendingCardsWithoutADueDateStillEnterTheQueue() {
        val data = StudyData(courses = listOf(course), materials = listOf(material), cards = listOf(card))
        val queue = ReviewQueue.build(data, today)
        assertEquals(ReviewKind.PENDING, queue.single().kind)
        assertTrue(queue.single().reason.contains("待验证 1 张"))
    }

    @Test fun reviewPlanPreservesHistoryAndDoesNotOverwriteLearningPlans() {
        val reviewPlan = StudyPlan(
            id = "review:${course.id}", goal = "复习队列", minutes = 15, days = 2,
            start = today.toEpochDay(), courseId = course.id, kind = REVIEW_PLAN
        )
        val learningPlan = StudyPlan(id = course.id, goal = "学习队列", minutes = 20, days = 5, start = today.toEpochDay())
        val completed = PlanSession(
            "completed", course.id, "队列", today.minusDays(1).toEpochDay(), 15, "已完成",
            completedAt = at(9), topicId = "queue-point", kind = REVIEW_PLAN
        )
        val learning = PlanSession(
            "learning", course.id, "队列", today.toEpochDay(), 20, "学习",
            topicId = "queue-point", kind = LEARNING_PLAN
        )
        val data = StudyData(
            courses = listOf(course), materials = listOf(material), cards = listOf(card),
            plans = listOf(reviewPlan, learningPlan), planSessions = listOf(completed, learning)
        )
        val sessions = Review.plan(data, reviewPlan, today)
        assertTrue(sessions.any { it.id == completed.id && it.completedAt == at(9) })
        assertTrue(sessions.none { it.id == learning.id })
        assertTrue(sessions.filter { it.completedAt == null }.all { it.kind == REVIEW_PLAN })
        assertEquals(learningPlan, data.plans.first { it.id == course.id })
        assertEquals(reviewPlan, data.plans.first { it.id == "review:${course.id}" })
    }

    @Test fun weeklyMetricsIgnoreConsultedSelfReportedAndUncertainAttempts() {
        val now = at(12)
        fun attempt(id: String, outcome: String, consulted: Boolean, time: Long) = PracticeAttempt(
            id = id, courseId = course.id, topic = "队列", questionId = "q", answer = "顺口", outcome = outcome,
            consulted = consulted, at = time
        )
        val data = StudyData(practice = listOf(
            attempt("correct", "supported", false, now - 2 * 86_400_000L),
            attempt("retry", "retry", false, now - 3 * 86_400_000L),
            attempt("consulted", "supported", true, now - 4 * 86_400_000L),
            attempt("self", "self_report", false, now - 5 * 86_400_000L),
            attempt("uncertain", "uncertain", false, now - 6 * 86_400_000L),
            attempt("old", "supported", false, now - 8 * 86_400_000L)
        ))
        val metrics = ReviewMetrics.recent(data, now)
        assertEquals(2, metrics.independent)
        assertEquals(1, metrics.correct)
    }

    @Test fun reviewPlanAndSimplificationMetadataRoundTripThroughStorage() {
        val plan = StudyPlan(
            id = "review:${course.id}", goal = "复习队列", minutes = 15, days = 2,
            start = today.toEpochDay(), courseId = course.id, kind = REVIEW_PLAN
        )
        val session = PlanSession(
            "review-session", course.id, "队列", today.toEpochDay(), 15, "今日复习",
            topicId = "queue-point", kind = REVIEW_PLAN
        )
        val simplicity = ReviewSimplification(
            id = "review-simplification", courseId = course.id, topicId = "queue",
            simplified = "先进先出。", mastered = true, aiVerdict = "熟悉", confirmedByUser = true
        )
        val data = StudyData(
            courses = listOf(course), materials = listOf(material),
            plans = listOf(plan), planSessions = listOf(session),
            reviewSimplifications = listOf(simplicity)
        )
        assertEquals(data, StateCodec.decode(StateCodec.encode(data)))
    }
}
