package com.example.studyflow

import org.junit.Assert.*
import org.junit.Test

class EvidenceTest {
    private fun card() = LearningCard(materialId = "m1", courseId = "c1", source = "红色节点的子节点必须为黑色。", question = "为什么？", hint = "想一想相邻节点。", task = "解释相邻红色节点是否允许。")
    @Test fun selfReportNeverBecomesVerified() {
        val c = card().copy(selfKnown = true)
        assertFalse(c.verified)
        assertEquals("自评已会 · 尚未验证", c.status)
        assertEquals(listOf(c), Evidence.pending(listOf(c)))
    }
    @Test fun unsupportedCitationCannotPass() {
        assertEquals("uncertain", Evidence.checkedVerdict("supported", card().source, "红黑树从不旋转"))
        assertEquals("uncertain", Evidence.checkedVerdict("supported", card().source, ""))
    }
    @Test fun exactCitationCanSupportVerdict() {
        assertEquals("supported", Evidence.checkedVerdict("supported", card().source, "子节点必须为黑色"))
    }
    @Test fun latestAnswerControlsCurrentEvidence() {
        val c = card().copy(attempts = listOf(Attempt("回答1", "supported", "有依据"), Attempt("修正回答", "retry", "仍需复习")))
        assertFalse(c.verified)
        assertEquals(2, c.attempts.size)
    }
    @Test fun revokedCardIsExcludedAndCanBeRestored() {
        val c = card().copy(revoked = true)
        assertTrue(Evidence.pending(listOf(c)).isEmpty())
        assertEquals(1, Evidence.pending(listOf(c.copy(revoked = false))).size)
    }
    @Test fun unknownModelVerdictIsUncertain() { assertEquals("uncertain", Evidence.verdict("PASS")) }
    @Test(expected = IllegalArgumentException::class) fun blankAnswerIsRejected() { Evidence.requireAnswer("  ") }
    @Test fun sourceSnapshotSurvivesMaterialEdits() {
        val c = card()
        val original = Material(id = "m1", text = c.source)
        val edited = original.copy(text = "更正后的新材料")
        assertNotEquals(c.source, edited.text)
        assertEquals("红色节点的子节点必须为黑色。", c.source)
    }
}
