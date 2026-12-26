package com.example.studyflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewChoiceTest {
    private val source = "队列遵循先进先出。队尾入队，队首出队。"

    @Test fun parseReviewChoiceAcceptsThreeContentOptions() {
        val raw = """{
            "options": ["队首", "队尾", "中间"],
            "answerIndex": 0,
            "hint": "想想最先进入的元素从哪里离开。",
            "explanation": "队列先进先出，所以从队首出队。",
            "quote": "队尾入队，队首出队。",
            "example": "排队买票时，先排的人先买到票。"
        }"""
        val choice = ReviewChoiceProtocol.parse(raw, source)
        assertEquals(listOf("队首", "队尾", "中间"), choice.options)
        assertEquals(0, choice.answerIndex)
        assertEquals("队尾入队，队首出队。", choice.quote)
        assertEquals("排队买票时，先排的人先买到票。", choice.example)
    }

    @Test fun parseReviewChoiceRejectsInvalidShapeAndFallsBackOnCitationMismatch() {
        val raw = """{"options":["队首","队尾","中间"],"answerIndex":0,
            "hint":"提示","explanation":"解析","quote":"队尾入队，队首出队。","example":"例题"}"""
        assertTrue(runCatching {
            ReviewChoiceProtocol.parse(raw.replace("\"answerIndex\":0", "\"answerIndex\":3"), source)
        }.isFailure)
        val fallback = ReviewChoiceProtocol.parse(
            raw.replace("\"quote\":\"队尾入队，队首出队。\"", "\"quote\":\"队列后进先出\""), source)
        assertEquals(source, fallback.quote)
        assertTrue(runCatching {
            ReviewChoiceProtocol.parse(raw.replace("\"options\":[\"队首\",\"队尾\",\"中间\"]",
                "\"options\":[\"队首\",\"队尾\",\"我不确定\"]"), source)
        }.isFailure)
    }

    @Test fun dollarDelimitedInlineAndDisplayMathAreParsed() {
        val parts = splitInlineParts("设 \u0024X\u0024 和 \u0024Y\u0024。")
        assertEquals(listOf("X", "Y"), parts.filterIsInstance<InlinePart.Formula>().map { it.latex })
        val blocks = parseOriginalBlocks("前文\n\n\u0024\u0024x^2 + y^2\u0024\u0024\n\n后文")
        assertTrue(blocks.any { it is OriginalBlock.Formula && it.latex == "x^2 + y^2" })
    }

    @Test fun briefPreservesParagraphsAndDoesNotSplitInlineMath() {
        val formatted = "第一段。\n\n第二段。"
        assertEquals(formatted, Review.brief(formatted, 100))

        val math = "甲".repeat(90) + "\$x^2\$" + "乙".repeat(100)
        val clipped = Review.brief(math, 92)
        assertFalse(clipped.contains("\$x^2\$"))
        assertEquals(0, clipped.count { it == '\$' } % 2)
        assertTrue(clipped.endsWith("…"))
    }

    @Test fun briefKeepsUnclosedMathOutOfTheTruncatedPrefix() {
        val math = "甲".repeat(80) + "\\(x^2 + y^2\\)" + "乙".repeat(100)
        val clipped = Review.brief(math, 88)
        assertEquals(0, clipped.count { it == '\\' })
        assertTrue(clipped.endsWith("…"))
    }

    @Test fun displayTextConvertsBareLatexCommands() {
        val cleaned = Review.displayText("设 A = \\{1,2,3\\}，每个 x\\in A，且 A \\subseteq B。")
        assertEquals("设 A = {1,2,3}，每个 x∈ A，且 A ⊆ B。", cleaned)
    }

    @Test fun displayTextRemovesMarkdownButKeepsMath() {
        val raw = "### 一、映射\n\n> **关键** \$x\$ [ref_1]\n\n" +
            "| 名称 | 说明 |\n|---|---|\n| **单射** | \$f(x)=y\$ |\n\n---\n"
        val cleaned = Review.displayText(raw)
        assertTrue(cleaned.contains("### 一、映射"))
        assertTrue(cleaned.contains("关键 \$x\$"))
        assertTrue(cleaned.contains("名称　说明"))
        assertTrue(cleaned.contains("单射　\$f(x)=y\$"))
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("> "))
        assertFalse(cleaned.contains("[ref_"))
        assertFalse(cleaned.contains("|---"))
        assertFalse(cleaned.contains("| 名称"))
    }
}
