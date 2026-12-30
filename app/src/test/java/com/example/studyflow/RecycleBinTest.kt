package com.example.studyflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecycleBinTest {
    private val material = Material(id = "m1", title = "高数第一章", text = "极限与连续",
        media = listOf(Attachment(id = "a1", name = "p1.jpg", file = "p1.jpg", type = "image")))
    private val card = LearningCard(id = "c1", materialId = "m1", courseId = "math", source = "s",
        question = "q", hint = "h", task = "t")
    private fun data() = StudyData(materials = listOf(material), cards = listOf(card), selected = "m1")

    @Test fun softDeleteKeepsMaterialFilesAndEvidence() {
        val result = RecycleBin.softDelete(data(), "m1", now = 1_000L)
        assertTrue(result.materials.isEmpty())
        assertEquals(1, result.deletedMaterials.size)
        assertEquals(1_000L, result.deletedMaterials.first().deletedAt)
        assertEquals("p1.jpg", result.deletedMaterials.first().media.first().file)
        assertEquals(1, result.cards.size)
        assertEquals("", result.selected)
    }

    @Test fun restoreBringsMaterialBack() {
        val restored = RecycleBin.restore(RecycleBin.softDelete(data(), "m1", now = 1_000L), "m1")
        assertEquals(1, restored.materials.size)
        assertEquals(0L, restored.materials.first().deletedAt)
        assertTrue(restored.deletedMaterials.isEmpty())
    }

    @Test fun purgeRemovesMaterialAndEvidence() {
        val purged = RecycleBin.purge(RecycleBin.softDelete(data(), "m1", now = 1_000L), "m1")
        assertTrue(purged.materials.isEmpty())
        assertTrue(purged.deletedMaterials.isEmpty())
        assertTrue(purged.cards.isEmpty())
    }

    @Test fun onlyItemsPastRetentionExpire() {
        val deleted = RecycleBin.softDelete(data(), "m1", now = 1_000L)
        assertTrue(RecycleBin.expired(deleted, now = 1_000L + RecycleBin.RETENTION_MS - 1).isEmpty())
        assertEquals(1, RecycleBin.expired(deleted, now = 1_000L + RecycleBin.RETENTION_MS).size)
    }

    @Test fun codecRoundTripKeepsRecycleBinAndDropsDuplicates() {
        val deleted = RecycleBin.softDelete(data(), "m1", now = 1_000L)
        val decoded = StateCodec.decode(StateCodec.encode(deleted))
        assertEquals(1, decoded.deletedMaterials.size)
        assertEquals(1_000L, decoded.deletedMaterials.first().deletedAt)
        assertTrue(decoded.materials.isEmpty())
        val overlap = StateCodec.decode(StateCodec.encode(deleted.copy(materials = listOf(material))))
        assertTrue(overlap.deletedMaterials.isEmpty())
        assertEquals(1, overlap.materials.size)
    }
}
