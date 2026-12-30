package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InterruptionDetectorTest {
    @Test fun idleReadingAloneDoesNotPromptAndAShortPauseDoesNotCount() {
        val detector = InterruptionDetector()
        detector.enter("notes", 0)
        assertNull(detector.tick(59_999))
        assertNull(detector.tick(60_000))
        assertNull(detector.tick(180_000))
        assertNull(detector.observe(InterruptionSignal.RETRY, 185_000))
        assertEquals(listOf(InterruptionSignal.PAUSE, InterruptionSignal.RETRY, InterruptionSignal.REREAD),
            detector.observe(InterruptionSignal.REREAD, 186_000))
    }

    @Test fun recentRetriesTriggerOnceAndRapidDuplicateEventsDoNotCountTwice() {
        val detector = InterruptionDetector()
        detector.enter("notes", 0)
        assertNull(detector.observe(InterruptionSignal.RETRY, 1_000))
        assertNull(detector.observe(InterruptionSignal.RETRY, 1_500))
        assertEquals(listOf(InterruptionSignal.RETRY), detector.observe(InterruptionSignal.RETRY, 2_000))
        detector.enter("other", 2_500)
        assertNull(detector.observe(InterruptionSignal.RETRY, 3_000))
        assertNull(detector.observe(InterruptionSignal.RETRY, 4_000))
        assertNull(detector.observe(InterruptionSignal.RETRY, 603_000))
        assertEquals(listOf(InterruptionSignal.RETRY), detector.observe(InterruptionSignal.RETRY, 604_000))
    }

    @Test fun priorMaterialAndExpiredSignalsDoNotContribute() {
        val detector = InterruptionDetector()
        detector.enter("notes", 1)
        assertNull(detector.observe(InterruptionSignal.RETRY, 2))
        detector.enter("other", 3)
        assertNull(detector.observe(InterruptionSignal.RETRY, 4))
        assertNull(detector.observe(InterruptionSignal.RETRY, 241_005))
        detector.enter(null, 241_006)
        assertNull(detector.observe(InterruptionSignal.REPEATED_QUESTION, 242_005))
    }

    @Test fun interruptionHistoryPersistsLocallyAndStaysOutOfAccountSync() {
        val record = InterruptionRecord(id = "local", at = 1, signals = listOf(InterruptionSignal.RETRY),
            response = InterruptionResponse.INCORRECT)
        val data = StudyData(interruptions = listOf(record))
        assertEquals(data, StateCodec.decode(StateCodec.encode(data)))
        val sync = WorkspaceSync()
        assertTrue(sync.prepare(data).isEmpty())
        val pulled = sync.pull(data, JSONObject().put("cursor", 0).put("changes", JSONArray()))
        assertEquals(listOf(record), pulled.interruptions)
    }
}
