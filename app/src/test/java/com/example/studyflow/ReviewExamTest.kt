package com.example.studyflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ReviewExamTest {
    private val course = Course("review-exam-course", "数据结构")
    private val materials = listOf(
        Material(id = "queue-material", title = "队列", text = "队列先进先出，队尾入队、队首出队。",
            courseId = course.id, knowledge = "队列"),
        Material(id = "tree-material", title = "树", text = "树的根节点没有父节点，其余每个节点都有唯一父节点。",
            courseId = course.id, knowledge = "树"),
        Material(id = "graph-material", title = "图", text = "图由顶点和边组成，广度优先遍历使用队列。",
            courseId = course.id, knowledge = "图")
    )
    private val data = StudyData(courses = listOf(course), materials = materials)

    @Test fun sectionCountsGiveEverySectionAtLeastOneQuestion() {
        val sections = listOf(
            ExamSection(ExamType.SINGLE, BigDecimal("20")),
            ExamSection(ExamType.FILL, BigDecimal("30")),
            ExamSection(ExamType.ESSAY, BigDecimal("50"))
        )
        assertEquals(listOf(2, 3, 5), ExamPaper.counts(sections, 10))
        assertEquals(listOf(1, 1, 1), ExamPaper.counts(sections, 3))
        assertTrue(runCatching { ExamPaper.counts(sections, 2) }.isFailure)
    }

    @Test fun planCombinesRequiredTopicsWithExcludedTopicsAndSectionStructure() {
        val sections = listOf(
            ExamSection(ExamType.SINGLE, BigDecimal("20")),
            ExamSection(ExamType.SHORT, BigDecimal("30"))
        )
        val plan = ExamPaper.plan(data, course.id, sections, 4, setOf("图"), setOf("树"))
        assertEquals(listOf(2, 2), plan.counts)
        assertEquals(4, plan.slots.size)
        assertEquals(2, plan.slots.count { Review.key(it.topic) == Review.key("图") })
        assertEquals(2, plan.slots.count { Review.key(it.topic) == Review.key("队列") })
        assertTrue(plan.slots.none { Review.key(it.topic) == Review.key("树") })
        assertTrue(plan.slots.any { Review.key(it.topic) == Review.key("图") })
        assertEquals("队列先进先出，队尾入队、队首出队。", plan.sources.getValue(Review.key("队列")))
    }

    @Test fun generatedQuestionsRequireValidCitationsAndObjectiveAnswers() {
        val source = "队列先进先出，队尾入队、队首出队。"
        val raw = """{"questions":[{"slot":0,"topic":"队列","stem":"队列从哪一端出队？",
            "options":["队首","队尾","中间","任意位置"],"answerIndexes":[0],
            "answer":"","explanation":"队首出队。","quote":"队列先进先出"}]}"""
        val question = ExamPaperProtocol.parse(raw, listOf(ExamSlot(ExamType.SINGLE, "队列")), source).single()
        assertEquals(ExamType.SINGLE, question.type)
        assertEquals(listOf(0), question.answerIndexes)
        assertEquals("队首", question.answer)
        assertEquals("队列", question.topic)
        assertTrue(runCatching {
            ExamPaperProtocol.parse(raw.replace("队列先进先出", "队列后进先出"),
                listOf(ExamSlot(ExamType.SINGLE, "队列")), source)
        }.isFailure)
    }

    @Test fun evaluationCoversEveryTopicAndIgnoresExtraTopics() {
        val raw = """{"overall":"基础尚可，仍需巩固。","topics":[
            {"topic":"队列","level":1,"feedback":"能说清先进先出。"},
            {"topic":"树","level":"2","feedback":"定义熟悉。"},
            {"topic":"多余知识点","level":3,"feedback":"忽略"}]}"""
        val result = ExamPaperProtocol.evaluation(raw, listOf("队列", "树"))
        assertEquals("基础尚可，仍需巩固。", result.overall)
        assertEquals(2, result.topics.size)
        assertEquals(1, result.topics[0].level)
        assertEquals(2, result.topics[1].level)
    }

    @Test fun selfCheckAndBriefHelpersAreStable() {
        assertEquals(1, Review.combineSelfCheck(listOf(1, 1, 1)))
        assertEquals(2, Review.combineSelfCheck(listOf(1, 2, 1)))
        assertEquals(3, Review.combineSelfCheck(listOf(3, 3, 3)))
        assertTrue(Review.selfLevelLabel(0) == "还没自评")
        val topic = Topic("队列", "", course.id)
        assertEquals(0, Review.selfLevel(data, topic))
        val rated = data.copy(reviewSimplifications = listOf(ReviewSimplification(
            courseId = course.id, topicId = Review.key(topic.name), selfLevel = 2, confirmedByUser = true)))
        assertEquals(2, Review.selfLevel(rated, topic))
        assertTrue(Review.brief("队列先进先出。" + "补充".repeat(300), 100).endsWith("…"))
    }

    @Test fun examPaperGeneratedExamplesAndSelfLevelRoundTripThroughStorage() {
        val question = SavedExamQuestion(type = ExamType.SINGLE, stem = "队列从哪一端出队？",
            options = listOf("队首", "队尾", "中间", "任意位置"), answerIndexes = listOf(0), answer = "队首",
            explanation = "队首出队。", topic = "队列", materialId = "queue-material", quote = "队列先进先出")
        val paper = SavedExamPaper(courseId = course.id, sections = listOf(
            SavedExamSection(ExamType.SINGLE, "20", listOf(question))
        ), answers = listOf(ExamAnswerRecord(question.id, "0")),
            evaluation = ExamEvaluationRecord("基础尚可。", listOf(ExamTopicEvaluation("队列", 1, "能解释。"))))
        val simplification = ReviewSimplification(courseId = course.id, topicId = Review.key("队列"),
            simplified = "先进先出。", mastered = true, confirmedByUser = true, selfLevel = 1)
        val mistake = Mistake(courseId = course.id, topic = "队列", question = "队列从哪一端出队？",
            wrongAnswer = "队尾", correctAnswer = "队首", example = "例：排队买票，先来先服务。")
        val saved = StudyData(courses = listOf(course), materials = materials, mistakes = listOf(mistake),
            reviewSimplifications = listOf(simplification), examPapers = listOf(paper))
        assertEquals(saved, StateCodec.decode(StateCodec.encode(saved)))
    }
}
