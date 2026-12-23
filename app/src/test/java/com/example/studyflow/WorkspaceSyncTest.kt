package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WorkspaceSyncTest {
    private fun course(name: String) = StudyData(courses = listOf(Course(id = "course-1", name = name)))
    private fun apply(sync: WorkspaceSync, data: StudyData): StudyData {
        var current = data
        while (true) {
            val changes = sync.prepare(current)
            if (changes.isEmpty()) return current
            val results = JSONArray(changes.map { change -> JSONObject().put("operation_id", change.id).put("status", "applied")
                .put("version", change.base + 1).put("deleted", change.action == "delete")
                .put("value", change.local ?: JSONObject()) })
            current = sync.acknowledge(current, results)
        }
    }

    @Test fun outboundChangesSurviveStateSerializationAndRetryUsesSameOperationId() {
        val first = WorkspaceSync()
        val pending = first.prepare(course("Networks")).first()
        val restored = WorkspaceSync(JSONObject(first.encode().toString()))
        val changed = course("Renamed offline")
        val retry = restored.prepare(changed).single()
        assertEquals(pending.id, retry.id)
        assertEquals("Networks", retry.fields.getString("name"))
        val after = restored.acknowledge(changed, JSONArray().put(retry.result(1, retry.local!!)))
        assertEquals("Renamed offline", after.courses.single().name)
        val next = restored.prepare(after).single()
        assertNotEquals(pending.id, next.id)
        assertEquals(1L, next.base)
        assertEquals("Renamed offline", next.fields.getString("name"))
    }

    @Test fun fsrsScheduleIsIsolatedInItsOwnVersionedSyncEntity() {
        val state = KnowledgeSchedule.rate(emptyList(), "course-1", "队列", com.example.studyflow.scheduling.Rating.Good,
            1_700_000_000_000L, independent = true).single()
        val data = StudyData(spacedRepetition = listOf(state))
        val sync = WorkspaceSync()
        val plan = sync.prepare(data)
        val persisted = plan.single { it.key.kind == "knowledge_schedule" }
        assertEquals(state.id, persisted.key.id)
        assertEquals(state.topic, persisted.fields.getString("topic"))
        val loaded = WorkspaceSync(JSONObject(sync.encode().toString()))
        val retry = loaded.prepare(data).single { it.key.kind == "knowledge_schedule" }
        assertEquals(persisted.id, retry.id)
        val result = JSONArray().put(retry.result(1, retry.local!!))
        val saved = loaded.acknowledge(data, result)
        assertEquals(state, saved.spacedRepetition.single())
    }

    @Test fun pullingAConcurrentDifferentFieldEditMergesAndAdvancesTheBase() {
        val sync = WorkspaceSync()
        val base = course("Networks")
        apply(sync, base)
        val local = course("Computer networks")
        val remoteValue = JSONObject().put("id", "course-1").put("name", "Networks").put("chapter", "Introduction")
        val pulled = JSONObject().put("cursor", 2).put("has_more", false).put("changes", JSONArray().put(JSONObject()
            .put("kind", "course").put("entity_id", "course-1").put("version", 2).put("deleted", false).put("value", remoteValue)))
        val merged = sync.pull(local, pulled)
        assertEquals(Course("course-1", "Computer networks", "Introduction"), merged.courses.single())
        val retry = sync.prepare(merged).single()
        assertEquals(2L, retry.base)
        assertEquals("Computer networks", retry.fields.getString("name"))
        assertFalse(retry.fields.has("chapter"))
    }

    @Test fun sameFieldConflictCanKeepLocalOrAcceptRemoteAndRebase() {
        val sync = WorkspaceSync()
        val base = course("Networks")
        apply(sync, base)
        val local = base.copy(courses = listOf(base.courses.single().copy(name = "Computer networks")))
        val remote = Revision(3, JSONObject().put("id", "course-1").put("name", "Data networks"))
        val remotePage = JSONObject().put("cursor", 2).put("has_more", false).put("changes", JSONArray().put(JSONObject()
            .put("kind", "course").put("entity_id", "course-1").put("version", 3).put("deleted", false).put("value", remote.value)))
        sync.pull(local, remotePage)
        assertEquals("Data networks", sync.attention.single().remote.value.getString("name"))
        sync.resolve(local, sync.attention.single().key, true)
        val rebased = sync.prepare(local).first { it.key.kind == "course" }
        assertEquals(3L, rebased.base)
        assertEquals("Computer networks", rebased.fields.getString("name"))

        val other = WorkspaceSync()
        apply(other, base)
        other.pull(local, remotePage)
        val key = other.attention.single().key
        assertEquals("Data networks", other.resolve(local, key, false).courses.single().name)
    }

    private fun Change.result(version: Long, value: JSONObject) = JSONObject()
        .put("operation_id", id).put("status", "applied").put("version", version).put("deleted", false).put("value", value)

    @Test fun remoteAttachmentUsesASafeLocalNameAndPublishedSourceKeepsItsLocalFile() {
        val checksum = "a".repeat(64)
        val original = Attachment("a", "课堂照片", "photo.jpg", "image", checksum)
        val sender = StudyData(materials = listOf(Material(id = "m1", media = listOf(original))))
        val sync = WorkspaceSync()
        val operations = sync.prepare(sender)
        val attachment = operations.single { it.key.kind == "attachment" }
        assertFalse(attachment.fields.has("file"))
        val acknowledged = sync.acknowledge(sender, JSONArray(operations.map { it.result(1, it.local!!) }))
        assertEquals(original, acknowledged.materials.single().media.single())
        val changes = operations.map { change -> JSONObject().put("kind", change.key.kind).put("entity_id", change.key.id)
            .put("version", 1).put("deleted", false).put("value", change.local) }
        val receiver = WorkspaceSync()
        val loaded = receiver.pull(StudyData(), JSONObject().put("cursor", 2).put("changes", JSONArray(changes)))
        val downloaded = loaded.materials.single().media.single()
        assertEquals(checksum, downloaded.checksum)
        assertTrue(downloaded.file.matches(Regex("synced-[a-f0-9]{24}\\.media")))
        assertTrue(receiver.prepare(loaded).isEmpty())
    }

    @Test fun mediaAndLearningEvidenceAreRestoredWithoutDuplicatingAttachments() {
        val state = WorkspaceSync()
        val data = StudyData(courses = listOf(Course("c1", "Algorithms")), materials = listOf(
            Material("m1", "Lecture", "graph traversal", "c1", media = listOf(Attachment("a1", "scan.jpg", "scan.jpg", "image")))
        ), cards = listOf(LearningCard(id = "card1", materialId = "m1", courseId = "c1", source = "graph traversal",
            question = "Explain BFS", hint = "Queue", task = "What is visited first?", attempts = listOf(Attempt("A", "retry", "Try again", id = "attempt1")))))
        apply(state, data)
        val restored = WorkspaceSync(state.encode())
        val remote = data.copy(materials = data.materials.map { it.copy(title = "Updated lecture") },
            cards = data.cards.map { it.copy(attempts = it.attempts + Attempt("B", "supported", "Good", id = "attempt2")) })
        val remoteState = WorkspaceSync(state.encode())
        val remoteChanges = remoteState.prepare(remote).filter { it.key.kind in setOf("material", "attempt") }
        val page = remoteChanges.map { change ->
            JSONObject().put("kind", change.key.kind).put("entity_id", change.key.id).put("version", change.base + 1)
                .put("deleted", change.action == "delete").put("value", change.local ?: JSONObject())
        }
        val pulled = JSONObject().put("cursor", 2).put("has_more", false).put("changes", JSONArray(page))
        val result = restored.pull(data, pulled)
        assertEquals("Updated lecture", result.materials.single().title)
        assertEquals(listOf("a1"), result.materials.single().media.map(Attachment::id))
        assertEquals(setOf("attempt1", "attempt2"), result.cards.single().attempts.map(Attempt::id).toSet())
    }
}
