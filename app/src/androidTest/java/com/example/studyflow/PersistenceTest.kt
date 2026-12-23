package com.example.studyflow

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import org.json.JSONObject

class PersistenceTest {
    @Test fun legacyVersionOneLoadsWithoutNewCitationFields() {
        val m = Material(title = "旧材料", text = "旧原文", notes = listOf(Note(text = "旧笔记", quote = "原文")))
        val c = LearningCard(materialId = m.id, courseId = "", source = m.text, question = "旧疑问", hint = "旧提示", task = "旧任务", attempts = listOf(Attempt("旧回答", "retry", "旧反馈")))
        val data = StudyData(materials = listOf(m), cards = listOf(c), selected = m.id)
        val legacy = JSONObject(StateCodec.encode(data)).put("version", 1)
        legacy.getJSONArray("materials").getJSONObject(0).getJSONArray("notes").getJSONObject(0).remove("sourceRef")
        val card = legacy.getJSONArray("cards").getJSONObject(0)
        card.remove("sources"); card.remove("citedSources"); card.getJSONArray("attempts").getJSONObject(0).remove("quote")
        assertEquals(data, StateCodec.decode(legacy.toString()))
        assertEquals(3, JSONObject(StateCodec.encode(StateCodec.decode(legacy.toString()))).getInt("version"))
    }
    @Test fun longMaterialAndSourceSnapshotsSurviveRoundTripAndEditing() {
        val m = Material(title = "长材料", text = "段落\n\n".repeat(6000) + "后半段的旋转矩阵保持长度。", courseId = "数学")
        val ref = LocalRetrieval().chunks(m).last()
        val c = LearningCard(materialId = m.id, courseId = m.courseId, source = ref.text, question = "旋转矩阵？", hint = "看长度", task = "解释长度变化", sources = listOf(ref), citedSources = listOf(ref.id),
            attempts = listOf(Attempt("不变", "supported", "有依据", quote = "保持长度")))
        val data = StudyData(materials = listOf(m.copy(text = "已修改")), cards = listOf(c))
        val read = StateCodec.decode(StateCodec.encode(data))
        assertEquals(data, read)
        assertFalse(read.cards.single().sources.single().matches(read.materials.single()))
        assertEquals(ref.text, read.cards.single().source)
    }
    @Test fun recordsAndEvidenceRoundTrip() {
        val m = Material(title = "材料", text = "真实原文", notes = listOf(Note(text = "要点", quote = "原文")), media = listOf(Attachment(name = "原图", file = "a.png", type = "image")))
        val c = LearningCard(materialId = m.id, courseId = "", source = m.text, question = "疑问", hint = "提示", task = "任务", attempts = listOf(Attempt("回答", "retry", "再想一步")))
        val d = StudyData(courses = listOf(Course(name = "文学")), materials = listOf(m), cards = listOf(c), events = listOf(Event("support_received", m.id)), selected = m.id, draft = "未提交草稿")
        assertEquals(d, StateCodec.decode(StateCodec.encode(d)))
    }
    @Test fun atomicStoreSurvivesRestartAndSerializesWrites() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "persistence-test-${newId()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) { override fun getFilesDir() = dir }
        try {
            val store = LocalStore(context); store.load()
            val m = Material(title = "离线资料", text = "原文")
            store.update { it.copy(materials = listOf(m), selected = m.id) }
            store.update { it.copy(draft = "继续编辑") }
            val loaded = LocalStore(context).load()
            assertEquals(m, loaded.materials.single()); assertEquals("继续编辑", loaded.draft)
        } finally { dir.listFiles()?.forEach { it.delete() }; dir.delete() }
    }
    @Test fun keyIsEncryptedAndNeverStoredInLearningData() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "settings-test-${newId()}"
        val context = object : ContextWrapper(base) { override fun getSharedPreferences(n: String, mode: Int) = base.getSharedPreferences(name, Context.MODE_PRIVATE) }
        val secret = "sk-synthetic-test-key-not-a-real-credential"
        try {
            val secure = SecureSettings(context); secure.save(AiSettings(), secret)
            assertEquals(secret, secure.apiKey())
            assertFalse(base.getSharedPreferences(name, 0).all.values.any { it.toString().contains(secret) })
            assertFalse(StateCodec.encode(StudyData()).contains(secret))
            secure.clearKey(); assertFalse(secure.hasKey()); assertEquals("", secure.apiKey())
        } finally { base.deleteSharedPreferences(name) }
    }
    @Test fun corruptDataIsNotOverwrittenDuringLoad() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "corrupt-test-${newId()}").apply { mkdirs() }
        val file = File(dir, "study-data.json").apply { writeText("corrupted-data") }
        val context = object : ContextWrapper(base) { override fun getFilesDir() = dir }
        try {
            var failed = false
            try { LocalStore(context).load() } catch (_: Exception) { failed = true }
            assertTrue(failed); assertEquals("corrupted-data", file.readText())
        } finally { file.delete(); dir.delete() }
    }

    @Test fun guestAndAccountCachesStaySeparateAndPendingChangesSurviveRestart() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(base.cacheDir, "workspace-test-${newId()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) { override fun getFilesDir() = directory }
        val session = AccountSession("https://example.test", "student", "account-one", "session-one", "access", "refresh")
        try {
            val store = LocalStore(context)
            val guest = Material(title = "访客资料")
            val privateCourse = Course(name = "账号课程")
            store.update { it.copy(materials = listOf(guest)) }
            assertEquals(StudyData(), store.selectAccount(session))
            store.update { it.copy(courses = listOf(privateCourse)) }
            var operation: Change? = null
            store.syncUpdate { data, sync -> data.also { operation = sync.prepare(data).single() } }

            val reopened = LocalStore(context)
            assertEquals(listOf(privateCourse), reopened.selectAccount(session).courses)
            reopened.syncUpdate { data, sync -> data.also { assertEquals(operation?.id, sync.prepare(data).single().id) } }
            assertEquals(StudyData(), reopened.selectAccount(session.copy(accountId = "account-two")))
            assertEquals(listOf(guest), reopened.selectAccount(null).materials)
            reopened.deleteAccountCache(session)
            assertEquals(StudyData(), reopened.selectAccount(session))
            assertEquals(listOf(guest), reopened.guestData().materials)
        } finally {
            directory.listFiles()?.forEach { it.delete() }
            directory.delete()
        }
    }

    @Test fun synchronizedPhotoMetadataUsesAPrivateDownloadLocationAfterRestart() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(base.cacheDir, "attachment-test-${newId()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) { override fun getFilesDir() = directory }
        val session = AccountSession("https://example.test", "student", "media", "session", "access", "refresh")
        val material = Material(id = "material", title = "课堂照片", media = listOf(
            Attachment("photo", "原图", "camera.jpg", "image", "b".repeat(64))
        ))
        try {
            val changes = org.json.JSONArray(WorkspaceSync().prepare(StudyData(materials = listOf(material))).map { operation ->
                operation.request().put("version", 1).put("deleted", false).put("value", operation.local)
            })
            val store = LocalStore(context)
            store.selectAccount(session)
            store.syncUpdate { data, sync ->
                sync.pull(data, JSONObject().put("cursor", changes.length()).put("changes", changes))
            }
            val reopened = LocalStore(context).selectAccount(session).materials.single().media.single()
            assertEquals(material.media.single().checksum, reopened.checksum)
            assertTrue(reopened.file.startsWith("synced-"))
            assertFalse(reopened.file.contains("camera.jpg"))
        } finally {
            directory.listFiles()?.forEach { it.delete() }
            directory.delete()
        }
    }
}
