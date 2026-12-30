package com.example.studyflow

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EncryptedBackupTest {
    private val course = Course(id = "math", name = "高等数学")
    private val material = Material(id = "m1", title = "极限", text = "两个重要极限。", courseId = course.id,
        knowledge = "极限", media = listOf(Attachment(id = "a1", name = "图", file = "a1.jpg", type = "image")))
    private val card = LearningCard(id = "c1", materialId = material.id, courseId = course.id,
        source = material.text, question = "极限是什么", hint = "", task = "说明第一个重要极限")
    private val data = StudyData(courses = listOf(course), materials = listOf(material), cards = listOf(card),
        mistakes = listOf(Mistake(id = "k1", courseId = course.id, topic = "极限", question = "求极限")))

    @Test fun sealedBackupRoundTripsWithTheSamePassphrase() {
        val bytes = EncryptedBackup.seal(data, "studyflow-口令".toCharArray())
        val restored = EncryptedBackup.open(bytes, "studyflow-口令".toCharArray())
        assertEquals(1, restored.materials.size)
        assertEquals(material.text, restored.materials.first().text)
        assertEquals(card.task, restored.cards.first().task)
        assertEquals("k1", restored.mistakes.first().id)
    }

    @Test fun wrongPassphraseAndTamperedPayloadAreRejected() {
        val bytes = EncryptedBackup.seal(data, "correct-passphrase".toCharArray())
        assertTrue(runCatching { EncryptedBackup.open(bytes, "wrong-passphrase".toCharArray()) }.isFailure)
        val tampered = bytes.copyOf()
        val marker = "payload".toByteArray(Charsets.UTF_8)
        val index = (0..tampered.size - marker.size).firstOrNull { tampered.copyOfRange(it, it + marker.size).contentEquals(marker) }
        assertTrue(index != null)
        tampered[index!! + marker.size + 4] = (tampered[index + marker.size + 4] + 1).toByte()
        assertTrue(runCatching { EncryptedBackup.open(tampered, "correct-passphrase".toCharArray()) }.isFailure)
    }

    @Test fun shortPassphraseAndForeignFilesAreRejected() {
        assertTrue(runCatching { EncryptedBackup.seal(data, "1234567".toCharArray()) }.isFailure)
        assertTrue(runCatching { EncryptedBackup.open("{}".toByteArray(), "12345678".toCharArray()) }.isFailure)
        assertTrue(runCatching { EncryptedBackup.open("not json".toByteArray(), "12345678".toCharArray()) }.isFailure)
    }

    @Test fun mergeKeepsLocalRecordsAndAddsIncomingOnes() {
        val localMaterial = material.copy(text = "本机已修改的正文")
        val incoming = data.copy(
            materials = listOf(material.copy(id = "m2", title = "导数"), localMaterial),
            cards = listOf(card.copy(id = "c2"))
        )
        val merged = BackupMerge.merge(data.copy(materials = listOf(localMaterial)), incoming)
        assertEquals(2, merged.materials.size)
        assertEquals("本机已修改的正文", merged.materials.first { it.id == "m1" }.text)
        assertTrue(merged.materials.any { it.id == "m2" })
        assertEquals(2, merged.cards.size)
        assertEquals(1, merged.mistakes.size)
    }

    @Test fun previewCountsNewMaterialsAndMissingAttachments() {
        val incoming = data.copy(materials = listOf(material, material.copy(id = "m2")))
        val preview = BackupPreview.of(data, incoming) { false }
        assertEquals(2, preview.materials)
        assertEquals(1, preview.newMaterials)
        assertEquals(2, preview.missingAttachments)
        val complete = BackupPreview.of(data, incoming) { true }
        assertEquals(0, complete.missingAttachments)
    }

    @Test fun streamingBackupCarriesAttachmentsAndVerifiesChecksums() {
        val dir = Files.createTempDirectory("studyflow-backup").toFile()
        try {
            val bytes = ByteArray(4096) { (it % 251).toByte() }
            val attachment = File(dir, "a1.jpg").apply { writeBytes(bytes) }
            val sink = ByteArrayOutputStream()
            EncryptedBackup.sealStream(data, "studyflow-口令".toCharArray(), listOf(attachment), sink)
            val landed = mutableListOf<String>()
            val restored = EncryptedBackup.openStream(sink.toByteArray().inputStream(), "studyflow-口令".toCharArray()) { name, input, size, checksum ->
                val target = File(dir, "restored-$name")
                EncryptedBackup.copyAttachment(input, target, size, checksum)
                assertTrue(target.readBytes().contentEquals(bytes))
                landed += name
            }
            assertEquals(1, restored.materials.size)
            assertEquals(material.text, restored.materials.first().text)
            assertEquals(listOf("a1.jpg"), landed)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun streamingBackupRejectsWrongPassphrase() {
        val dir = Files.createTempDirectory("studyflow-backup").toFile()
        try {
            val attachment = File(dir, "a1.jpg").apply { writeBytes(ByteArray(64) { 7 }) }
            val sink = ByteArrayOutputStream()
            EncryptedBackup.sealStream(data, "correct-passphrase".toCharArray(), listOf(attachment), sink)
            val failure = runCatching {
                EncryptedBackup.openStream(sink.toByteArray().inputStream(), "wrong-passphrase".toCharArray()) { _, _, _, _ -> }
            }
            assertTrue(failure.isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun attachmentMismatchIsRejectedAndPartialFileRemoved() {
        val dir = Files.createTempDirectory("studyflow-backup").toFile()
        try {
            val bytes = ByteArray(1024) { (it % 97).toByte() }
            val checksum = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
            val target = File(dir, "restored.jpg")
            assertTrue(runCatching { EncryptedBackup.copyAttachment(bytes.inputStream(), target, 1024, checksum) }.isSuccess)
            assertTrue(target.exists())
            val wrongChecksum = File(dir, "wrong.jpg")
            assertTrue(runCatching { EncryptedBackup.copyAttachment(bytes.inputStream(), wrongChecksum, 1024, "0".repeat(64)) }.isFailure)
            assertFalse(wrongChecksum.exists())
            val wrongSize = File(dir, "short.jpg")
            assertTrue(runCatching { EncryptedBackup.copyAttachment(bytes.inputStream(), wrongSize, 512, checksum) }.isFailure)
            assertFalse(wrongSize.exists())
            assertTrue(EncryptedBackup.verifyAttachment(bytes.inputStream(), 1024, checksum))
            assertFalse(EncryptedBackup.verifyAttachment(bytes.inputStream(), 1024, "0".repeat(64)))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun legacyBackupStillOpensThroughTheStreamReader() {
        val bytes = EncryptedBackup.seal(data, "studyflow-口令".toCharArray())
        val restored = EncryptedBackup.openStream(bytes.inputStream(), "studyflow-口令".toCharArray()) { _, _, _, _ -> }
        assertEquals(1, restored.materials.size)
        assertEquals(material.text, restored.materials.first().text)
        assertTrue(runCatching {
            EncryptedBackup.openStream(bytes.inputStream(), "another-passphrase".toCharArray()) { _, _, _, _ -> }
        }.isFailure)
    }
}
