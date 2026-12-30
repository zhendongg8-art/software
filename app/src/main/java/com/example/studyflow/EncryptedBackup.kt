package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 加密备份：口令经 PBKDF2-HMAC-SHA256 派生密钥，正文用 AES-256-GCM 封装。
 * 口令与派生密钥都不写入文件、源码或命令行参数。
 */
internal object EncryptedBackup {
    private const val FORMAT = "studyflow-backup-1"
    private const val STREAM_FORMAT = "studyflow-backup-2"
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val MAX_BYTES = 64L * 1024 * 1024

    fun seal(data: StudyData, passphrase: CharArray): ByteArray {
        require(passphrase.size >= 8) { "备份口令至少 8 位。" }
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt, ITERATIONS), GCMParameterSpec(128, iv))
        val sealed = cipher.doFinal(StateCodec.encode(data).toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("format", FORMAT)
            .put("iterations", ITERATIONS)
            .put("salt", Base64.getEncoder().encodeToString(salt))
            .put("iv", Base64.getEncoder().encodeToString(iv))
            .put("payload", Base64.getEncoder().encodeToString(sealed))
            .toString().toByteArray(Charsets.UTF_8)
    }

    fun open(bytes: ByteArray, passphrase: CharArray): StudyData {
        require(bytes.size.toLong() <= MAX_BYTES) { "备份文件过大。" }
        val json = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: error("不是有效的备份文件。")
        require(json.optString("format") == FORMAT) { "备份文件版本不受支持。" }
        val iterations = json.optInt("iterations", 0)
        require(iterations in 100_000..1_000_000) { "备份文件参数无效。" }
        val salt = runCatching { Base64.getDecoder().decode(json.getString("salt")) }.getOrNull() ?: error("备份文件参数无效。")
        val iv = runCatching { Base64.getDecoder().decode(json.getString("iv")) }.getOrNull() ?: error("备份文件参数无效。")
        val payload = runCatching { Base64.getDecoder().decode(json.getString("payload")) }.getOrNull() ?: error("备份文件参数无效。")
        require(salt.size == 16 && iv.size == 12) { "备份文件参数无效。" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt, iterations), GCMParameterSpec(128, iv))
        val plain = runCatching { cipher.doFinal(payload) }.getOrNull() ?: error("口令不正确或文件已损坏。")
        return runCatching { StateCodec.decode(String(plain, Charsets.UTF_8)) }.getOrNull() ?: error("备份内容无法解析。")
    }

    /**
     * 流式备份（studyflow-backup-2）：首行是明文清单（不含口令与密钥），随后是 AES-256-GCM 加密的 ZIP，
     * 内含 data.json 与 media/ 附件。附件不进内存，可备份录音和图片。
     */
    fun sealStream(data: StudyData, passphrase: CharArray, attachments: List<File>, sink: OutputStream) {
        require(passphrase.size >= 8) { "备份口令至少 8 位。" }
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val manifest = JSONObject()
            .put("format", STREAM_FORMAT)
            .put("iterations", ITERATIONS)
            .put("salt", Base64.getEncoder().encodeToString(salt))
            .put("iv", Base64.getEncoder().encodeToString(iv))
            .put("attachments", JSONArray(attachments.map { file -> JSONObject()
                .put("file", file.name).put("size", file.length()).put("checksum", originalChecksum(file)) }))
        sink.write((manifest.toString() + "\n").toByteArray(Charsets.UTF_8))
        sink.flush()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt, ITERATIONS), GCMParameterSpec(128, iv))
        ZipOutputStream(CipherOutputStream(UncloseableOutputStream(sink), cipher)).use { zip ->
            zip.putNextEntry(ZipEntry("data.json"))
            zip.write(StateCodec.encode(data).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            attachments.forEach { file ->
                zip.putNextEntry(ZipEntry("media/${file.name}"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** 读取流式备份；遇到旧格式（studyflow-backup-1）自动回退到整份解析。attachment 回调负责落地附件。 */
    fun openStream(source: InputStream, passphrase: CharArray, attachment: (String, InputStream, Long, String) -> Unit): StudyData {
        val buffered = source.buffered()
        val prefix = ByteArrayOutputStream()
        while (prefix.size() < 64 * 1024) {
            val next = buffered.read()
            if (next < 0 || next == '\n'.code) break
            prefix.write(next)
        }
        val manifest = runCatching { JSONObject(String(prefix.toByteArray(), Charsets.UTF_8)) }.getOrNull()
        if (manifest == null || manifest.optString("format") != STREAM_FORMAT) {
            val whole = ByteArrayOutputStream().apply { write(prefix.toByteArray()); buffered.copyTo(this) }.toByteArray()
            return open(whole, passphrase)
        }
        val iterations = manifest.optInt("iterations", 0)
        require(iterations in 100_000..1_000_000) { "备份文件参数无效。" }
        val salt = runCatching { Base64.getDecoder().decode(manifest.getString("salt")) }.getOrNull() ?: error("备份文件参数无效。")
        val iv = runCatching { Base64.getDecoder().decode(manifest.getString("iv")) }.getOrNull() ?: error("备份文件参数无效。")
        require(salt.size == 16 && iv.size == 12) { "备份文件参数无效。" }
        val expected = manifest.optJSONArray("attachments")?.let { rows -> (0 until rows.length()).associate { index ->
            val row = rows.getJSONObject(index)
            row.getString("file") to (row.optLong("size") to row.optString("checksum"))
        } }.orEmpty()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt, iterations), GCMParameterSpec(128, iv))
        var restored: StudyData? = null
        ZipInputStream(CipherInputStream(UncloseableInputStream(buffered), cipher)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                when {
                    entry.name == "data.json" -> {
                        val text = zip.readBytes()
                        require(text.size.toLong() <= MAX_BYTES) { "备份文件过大。" }
                        restored = runCatching { StateCodec.decode(String(text, Charsets.UTF_8)) }.getOrNull() ?: error("备份内容无法解析。")
                    }
                    entry.name.startsWith("media/") -> {
                        val name = entry.name.removePrefix("media/")
                        require(name.isNotBlank() && !name.contains('/') && !name.contains("..")) { "备份附件名无效。" }
                        val (size, checksum) = expected[name] ?: error("备份附件清单缺失：$name")
                        attachment(name, zip, size, checksum)
                    }
                    else -> error("备份内容无法解析。")
                }
            }
        }
        return restored ?: error("备份内容无法解析。")
    }

    /** 校验附件大小与 SHA-256 后写入目标文件；不匹配则删除半成品并报错。 */
    fun copyAttachment(input: InputStream, target: File, size: Long, checksum: String) {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var total = 0L
        try {
            target.outputStream().use { output ->
                val buffer = ByteArray(65536)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= size) { "备份附件大小超出清单：${target.name}" }
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
            require(total == size) { "备份附件不完整：${target.name}" }
            require(digest.digest().joinToString("") { "%02x".format(it) } == checksum) { "备份附件校验失败：${target.name}" }
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    /** 只校验不落盘（预览阶段使用）。 */
    fun verifyAttachment(input: InputStream, size: Long, checksum: String): Boolean {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var total = 0L
        val buffer = ByteArray(65536)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > size) return false
            digest.update(buffer, 0, read)
        }
        return total == size && digest.digest().joinToString("") { "%02x".format(it) } == checksum
    }

    private class UncloseableOutputStream(private val delegate: OutputStream) : OutputStream() {
        override fun write(value: Int) = delegate.write(value)
        override fun write(buffer: ByteArray, offset: Int, length: Int) = delegate.write(buffer, offset, length)
        override fun flush() = delegate.flush()
        override fun close() = delegate.flush()
    }

    private class UncloseableInputStream(private val delegate: InputStream) : InputStream() {
        override fun read(): Int = delegate.read()
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = delegate.read(buffer, offset, length)
        override fun available(): Int = delegate.available()
        override fun close() = Unit
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(key, "AES")
    }
}

/** 恢复预览：只统计，不改动本机记录。 */
internal data class BackupPreview(
    val incoming: StudyData, val courses: Int, val materials: Int, val newMaterials: Int,
    val cards: Int, val tutoring: Int, val mistakes: Int, val missingAttachments: Int
) {
    companion object {
        fun of(current: StudyData, incoming: StudyData, attachmentExists: (String) -> Boolean): BackupPreview {
            val existing = current.materials.map(Material::id).toSet()
            val attachments = incoming.materials.flatMap { it.media }
            return BackupPreview(incoming, incoming.courses.size, incoming.materials.size,
                incoming.materials.count { it.id !in existing }, incoming.cards.size, incoming.tutoring.size,
                incoming.mistakes.size, attachments.count { !attachmentExists(it.file) })
        }
    }
}

/** 恢复按 id 合并：本机已有记录优先，备份中新增的记录补入，不删除任何本机数据。 */
internal object BackupMerge {
    fun merge(current: StudyData, incoming: StudyData): StudyData = current.copy(
        courses = (current.courses + incoming.courses).distinctBy(Course::id),
        materials = (current.materials + incoming.materials).distinctBy(Material::id),
        deletedMaterials = (current.deletedMaterials + incoming.deletedMaterials).distinctBy(Material::id)
            .filterNot { item -> (current.materials + incoming.materials).any { it.id == item.id } },
        cards = (current.cards + incoming.cards).distinctBy(LearningCard::id),
        knowledgeCards = (current.knowledgeCards + incoming.knowledgeCards).distinctBy(KnowledgeCard::id),
        mistakes = (current.mistakes + incoming.mistakes).distinctBy(Mistake::id),
        practice = (current.practice + incoming.practice).distinctBy(PracticeAttempt::id),
        topicPreferences = (current.topicPreferences + incoming.topicPreferences).distinctBy(TopicPreference::id),
        plans = (current.plans + incoming.plans).distinctBy(StudyPlan::id),
        planSessions = (current.planSessions + incoming.planSessions).distinctBy(PlanSession::id),
        interruptions = (current.interruptions + incoming.interruptions).distinctBy(InterruptionRecord::id),
        tutoring = (current.tutoring + incoming.tutoring).distinctBy(TutoringSession::id),
        spacedRepetition = (current.spacedRepetition + incoming.spacedRepetition).distinctBy(KnowledgeSchedule::id),
        studyOutline = (current.studyOutline + incoming.studyOutline).distinctBy(StudyOutline::id),
        learningIssues = (current.learningIssues + incoming.learningIssues).distinctBy(LearningIssue::id),
        topicProgress = (current.topicProgress + incoming.topicProgress).distinctBy(TopicProgress::id),
        knowledgeMerges = (current.knowledgeMerges + incoming.knowledgeMerges).distinctBy(KnowledgeMerge::id),
        topicReviews = (current.topicReviews + incoming.topicReviews).distinctBy(TopicReview::id),
        catalogSelections = (current.catalogSelections + incoming.catalogSelections).distinctBy(CatalogSelection::id),
        searchTasks = (current.searchTasks + incoming.searchTasks).distinctBy(SearchTask::id),
        events = (current.events + incoming.events).distinct().sortedBy(Event::at).takeLast(1000),
        selected = current.selected.ifBlank { incoming.selected },
        draft = current.draft.ifBlank { incoming.draft }
    )
}
