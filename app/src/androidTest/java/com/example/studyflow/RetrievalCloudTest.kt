package com.example.studyflow

import android.app.Application
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/** Explicit real-cloud check; uses isolated synthetic materials and a private one-time credential. */
class RetrievalCloudTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block: () -> T): T {
        val result = AtomicReference<T>(); instrumentation.runOnMainSync { result.set(block()) }; return result.get()
    }
    private suspend fun until(check: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!main(check)) { check(System.currentTimeMillis() - start < 90000) { "真实检索支持请求超时" }; delay(100) }
    }
    @Test fun tailRetrievalAndApprovedReferencesReachRealModel() = runBlocking {
        val base = instrumentation.targetContext
        val credential = File(base.noBackupFilesDir, "retrieval-once-key")
        assumeTrue("未提供检索测试凭据，跳过真实服务检查", credential.exists())
        val key = credential.readText().trim(); check(credential.delete())
        val dir = File(base.cacheDir, "retrieval-cloud-${newId()}").apply { mkdirs() }
        val prefs = "retrieval-cloud-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefs, mode)
        }
        val current = Material(title = "长文尾段", courseId = "math", text = "普通课程介绍。\n\n".repeat(2500) + "旋转矩阵保持向量的长度。向量（3，4）旋转后为（-4，3），旋转前后长度均为5。")
        val supplement = Material(title = "同课程补充", courseId = "math", text = "旋转矩阵的列向量彼此正交且长度为1，因此旋转保持长度和角度。")
        val foreign = Material(title = "另一课程", courseId = "literature", text = "旋转矩阵：此段不应进入请求。")
        try {
            SecureSettings(app).save(AiSettings(), key)
            LocalStore(app).apply { load(); update { it.copy(materials = listOf(current, supplement, foreign), selected = current.id) } }
            val vm = main { StudyModel(app) }; until { vm.loaded }
            val focus = vm.materialChunks(current.id).last()
            val candidates = vm.findSources(current.id, "旋转矩阵为什么保持长度？", focus)
            assertTrue(candidates.any { it.start > 20000 && it.materialId == current.id })
            assertTrue(candidates.any { it.materialId == supplement.id })
            assertTrue(candidates.none { it.materialId == foreign.id })
            // Simulate removing the supplementary source before confirming the cloud request.
            val approved = candidates.filter { it.materialId == current.id }
            main { vm.support(current.id, "旋转矩阵作用后，向量的长度会变化吗？给一个提示让我判断。", approved) }
            until { vm.busy.isBlank() }
            assertNull("真实模型支持失败：${main { vm.failure }}", main { vm.failure })
            val card = main { vm.data.cards.single() }
            assertEquals(approved, card.sources)
            assertFalse(card.source.contains("此段不应进入请求")); assertTrue(card.citedSources.isNotEmpty())
            assertTrue(card.source.contains("旋转前后长度均为5"))
            assertNotNull("小任务答案应随学习卡一起生成", card.taskAnswer)
            assertNull(card.answerRevealedAt)
            assertFalse(card.verified)
            main { vm.revealTaskAnswer(card.id) }
            until { vm.data.cards.single().answerRevealedAt != null }
            assertTrue(main { vm.data.cards.single().attempts.isEmpty() })
            assertFalse(main { vm.data.cards.single().verified })
            assertEquals(card.taskAnswer, main { vm.data.cards.single().taskAnswer })
            main { vm.verify(card.id, "长度不变，材料给出的旋转前向量（3，4）与旋转后向量（-4，3）的长度都等于5。") }
            until { vm.busy.isBlank() }
            assertNull(main { vm.failure }); assertEquals(1, main { vm.data.cards.single().attempts.size })
            assertTrue(main { vm.data.cards.single().attempts.single().consultedAnswer })
            assertEquals(card.sources, LocalStore(app).load().cards.single().sources)
            // Migrate a pre-answer card: one explicit click requests only its original snapshot.
            LocalStore(app).apply { load(); update { d -> d.copy(cards = d.cards.map { it.copy(taskAnswer = null, answerRevealedAt = null) }) } }
            val legacyVm = main { StudyModel(app) }; until { legacyVm.loaded }
            main { legacyVm.revealTaskAnswer(card.id) }
            until { legacyVm.busy.isBlank() }
            assertNull("旧卡答案补齐失败：${main { legacyVm.failure }}", main { legacyVm.failure })
            val completed = main { legacyVm.data.cards.single() }
            assertNotNull(completed.taskAnswer); assertNotNull(completed.answerRevealedAt)
            assertEquals(card.sources, completed.sources)
            assertEquals(1, completed.attempts.size)
        } finally {
            base.deleteSharedPreferences(prefs); File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
}
