package com.example.studyflow

import android.app.Application
import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicReference

class MediaFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block: () -> T): T {
        val value = AtomicReference<T>(); instrumentation.runOnMainSync { value.set(block()) }; return value.get()
    }
    private suspend fun until(check: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!main(check)) { require(System.currentTimeMillis() - start < 12000) { "本地操作超时" }; delay(50) }
    }
    @Test fun handwrittenMaterialKeepsCourseAndSupplementTextAndDeletesTogether() = runBlocking {
        val base = instrumentation.targetContext
        val dir = File(base.cacheDir, "media-flow-test-${newId()}").apply { mkdirs() }
        val prefs = "media-flow-prefs-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefs, mode)
        }
        try {
            val vm = main { StudyModel(app) }; until { vm.loaded }
            main { vm.captureCourse = "course-1"; vm.captureChapter = "chapter-2"
                vm.saveInk(Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)) }
            until { vm.data.materials.size == 1 && vm.busy.isBlank() }
            val first = main { vm.material!! }
            assertEquals("course-1", first.courseId); assertEquals("chapter-2", first.chapter)
            val file = File(dir, "media/${first.media.single().file}"); assertTrue(file.isFile)
            main { vm.updateDraft("为手写补充的文字"); vm.saveDraft() }
            until { vm.material?.text == "为手写补充的文字" && vm.busy.isBlank() }
            val saved = LocalStore(app).load()
            assertEquals(1, saved.materials.size); assertEquals(first.id, saved.materials.single().id)
            assertEquals(first.media, saved.materials.single().media); assertEquals("course-1", saved.materials.single().courseId)
            main { vm.deleteMaterial(first.id) }
            until { vm.data.materials.isEmpty() && vm.busy.isBlank() }
            assertFalse(file.exists()); assertTrue(LocalStore(app).load().materials.isEmpty())
        } finally {
            File(dir, "media").listFiles()?.forEach { it.delete() }; File(dir, "media").delete()
            dir.listFiles()?.forEach { it.delete() }; dir.delete(); base.deleteSharedPreferences(prefs)
        }
    }
}
