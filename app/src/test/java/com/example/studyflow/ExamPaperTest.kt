package com.example.studyflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamPaperTest {
    @Test fun extractsSectionPointsThenAllocatesOnlyMatchingCourseQuestions() {
        val outline = ExamPaper.scan(
            """中南某校 · 样卷
                |一、单项选择题（共 10 道题，每题 2 分）
                |1. 二分查找依赖什么？
                |二、简答题
                |共 3 小题，每小题 10 分
                |三、论述题（50 分）
            """.trimMargin(), listOf("二分查找", "图"))
        assertEquals(listOf(ExamType.SINGLE, ExamType.SHORT, ExamType.ESSAY), outline.sections.map(ExamSection::type))
        assertEquals(listOf(20, 30, 50), outline.sections.map { it.points?.toInt() })
        assertEquals(listOf("二分查找"), outline.topics)
        val local = Mistake(courseId = "alg", topic = "二分查找", question = "简答：查找范围为什么会缩小？")
        val foreign = local.copy(id = newId(), courseId = "other", question = "简答：隔离用例")
        val revoked = local.copy(id = newId(), question = "简答：撤销用例", revoked = true)
        val suggestions = ExamPaper.suggest(StudyData(mistakes = listOf(local, foreign, revoked)), "alg", outline.sections, 10)
        assertEquals(listOf(2, 3, 5), suggestions.map(ExamAllocation::desired))
        assertEquals(listOf(local.question), suggestions.flatMap { it.items }.map(ExamItem::text))
        assertTrue(suggestions.last().items.isEmpty())
    }
}
