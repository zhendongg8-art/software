package com.example.studyflow

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/** Optional real-service test. The host streams a key into app-private storage, never into APK/arguments/logs. */
class CloudIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block: () -> T): T {
        val result = AtomicReference<T>()
        instrumentation.runOnMainSync { result.set(block()) }
        return result.get()
    }
    private suspend fun until(timeout: Long = 90000, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!main(condition)) { check(System.currentTimeMillis() - start < timeout) { "等待操作超时" }; delay(100) }
    }
    @Test fun realTextLearningLoopAndImageRecognition() = runBlocking {
        val context = instrumentation.targetContext
        val credential = File(context.noBackupFilesDir, "one-time-qa-key")
        assumeTrue("未提供测试凭据，跳过真实服务检查", credential.isFile)
        val key = credential.readText().trim()
        check(credential.delete())
        val vm = main { StudyModel(context.applicationContext as Application) }
        until { vm.loaded }
        main { vm.saveSettings(AiSettings(), key) }
        until { vm.hasKey && vm.message.startsWith("设置已保存") }
        val before = main { vm.data.materials.size }
        main { vm.addExample() }
        until { vm.data.materials.size == before + 1 }
        val id = main { vm.data.selected }
        main { vm.organize(id) }
        until { vm.busy.isBlank() }
        val material = main { vm.data.materials.first { it.id == id } }
        assertTrue("真实模型应返回有来源的要点", material.notes.isNotEmpty())
        assertTrue(material.notes.all { Evidence.validQuote(material.text, it.quote) })
        main { vm.support(id, "我不明白红色节点为什么不能有红色子节点，请给一步提示。") }
        until { vm.busy.isBlank() }
        val card = main { vm.data.cards.lastOrNull { it.materialId == id } }
        assertNotNull("真实模型应返回支持卡", card)
        assertTrue(card!!.hint.isNotBlank()); assertTrue(card.task.isNotBlank())
        main { vm.selfKnown(card.id, true) }
        until { vm.data.cards.first { it.id == card.id }.selfKnown }
        assertFalse(main { vm.data.cards.first { it.id == card.id }.verified })
        main { vm.verify(card.id, "红色节点的子节点必须是黑色，因此相邻的父子节点不能同时为红色。") }
        until { vm.busy.isBlank() }
        val completed = main { vm.data.cards.first { it.id == card.id } }
        assertEquals(1, completed.attempts.size)
        assertTrue(completed.attempts.single().verdict in listOf("supported", "retry", "uncertain"))
        val image = File(context.cacheDir, "qa-vision.png")
        try {
            val bitmap = Bitmap.createBitmap(900, 280, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply { drawColor(Color.WHITE); drawText("StudyFlow 2 + 3 = 5", 35f, 160f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 64f }) }
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
            val result = AliyunAi().chat(AiSettings(), key, "只转录图片里的文字，不解释。", "转录图片。", image)
            assertTrue("视觉模型应识别图片中的英文", result.contains("StudyFlow", ignoreCase = true))
        } finally { image.delete() }
        assertTrue(LocalStore(context).load().cards.any { it.id == card.id && it.attempts.size == 1 })
    }
}
