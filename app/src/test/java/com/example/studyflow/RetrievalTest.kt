package com.example.studyflow

import org.junit.Assert.*
import org.junit.Test

class RetrievalTest {
    private val search = LocalRetrieval()
    @Test fun explicitlyOpenedHiddenMaterialWorksButHiddenOthersAreNotRecommended() {
        val current = Material(text = "旋转矩阵的当前材料", courseId = "A", archived = true)
        val hidden = Material(text = "旋转矩阵的隐藏材料", courseId = "A", archived = true)
        assertEquals(setOf(current.id), search.search(listOf(current, hidden), current, "旋转矩阵").map { it.materialId }.toSet())
    }
    @Test fun retrievesTailAfterOldLimitsAndPreservesAllCharacters() {
        val m = Material(text = "前置普通介绍。\n\n".repeat(3000) + "旋转矩阵保持向量长度。", courseId = "math")
        assertTrue(m.text.length > 20000)
        val chunks = search.chunks(m)
        assertTrue(chunks.all { it.matches(m) })
        assertTrue(search.search(listOf(m), m, "旋转矩阵").first().text.contains("旋转矩阵"))
        assertEquals(m.text.filterNot { it == '\n' || it == '\r' }, chunks.joinToString("") { it.text }.filterNot { it == '\n' || it == '\r' })
    }
    @Test fun sameCourseOnlyAndNoGlobalFallback() {
        val current = Material(text = "本课起点", courseId = "A")
        val same = Material(text = "红黑树旋转规则", courseId = "A")
        val other = Material(text = "红黑树旋转规则", courseId = "B")
        assertEquals(setOf(same.id), search.search(listOf(current, same, other), current, "红黑树").map { it.materialId }.toSet())
        assertTrue(search.search(listOf(current, other), current, "红黑树").isEmpty())
    }
    @Test fun unfiledDoesNotSearchOtherUnfiledMaterials() {
        val current = Material(text = "当前资料")
        assertTrue(search.search(listOf(current, Material(text = "特殊关键词")), current, "特殊关键词").isEmpty())
    }
    @Test fun focusIsPinnedWithoutKeywordMatchAndVersionChangesInvalidate() {
        val m = Material(text = "第一段\n\n第二段逻辑", courseId = "A")
        val focus = search.chunks(m).last()
        assertEquals(focus, search.search(listOf(m), m, "什么意思", focus).first())
        val edited = m.copy(text = "修正的内容")
        assertFalse(focus.matches(edited))
        assertTrue(search.search(listOf(edited), edited, "第二段").isEmpty())
    }
    @Test(expected = IllegalArgumentException::class) fun movedCourseCannotBeSentWithOldConsent() {
        val current = Material(text = "主材料", courseId = "A")
        val second = Material(text = "相关知识", courseId = "A")
        val refs = search.chunks(second)
        LocalRetrieval.validateSelection(listOf(current, second.copy(courseId = "B")), current, refs)
    }
    @Test fun selectionAndPromptOnlyContainApprovedSources() {
        val a = Material(text = "保留引用", courseId = "A")
        val b = Material(text = "移除的引用", courseId = "A")
        val selected = search.chunks(a)
        LocalRetrieval.validateSelection(listOf(a, b), a, selected)
        assertFalse(LocalRetrieval.prompt(selected).contains("移除的引用"))
    }
    @Test(expected = IllegalArgumentException::class) fun oversizedAppendFailsWithoutTruncating() {
        TextCapacity.append("原文", "a".repeat(TextCapacity.MATERIAL))
    }
    @Test fun noPageNumbersInventedAndLongParagraphSplitHasExactOffsets() {
        val m = Material(text = "汉字".repeat(900))
        assertTrue(search.chunks(m).size > 1)
        assertEquals(m.text, search.chunks(m).joinToString("") { it.text })
        assertTrue(search.chunks(m).all { it.paragraph == 1 && !it.label.contains("页") })
    }
}
