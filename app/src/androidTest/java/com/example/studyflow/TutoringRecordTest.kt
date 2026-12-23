package com.example.studyflow

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.example.studyflow.ui.theme.StudyFlowTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class TutoringRecordTest {
    @get:Rule val ui = createComposeRule()

    @Test fun skippedQuestionIsSavedAndReloadedWithoutUnlockingDMode() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(base.cacheDir, "tutoring-test-${newId()}").apply { mkdirs() }
        val prefs = "tutoring-test-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = directory
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefs, mode)
        }
        val material = Material(title = "栈与队列", text = "队列按先来后到取出元素。", knowledge = "队列")
        val session = TutoringSession(materialId = material.id, courseId = "", topic = "队列", mode = TutoringMode.A,
            question = "说明队列的出队顺序", source = "队列按先来后到取出元素。",
            prompts = listOf(TutoringPrompt("最先取出的元素满足什么条件？", "")))
        runBlocking { LocalStore(app).update { it.copy(materials = listOf(material), tutoring = listOf(session)) } }
        val models = ViewModelStore()
        val vm = StudyModel(app).also { models.put("tutoring", it) }
        try {
            ui.waitUntil(10_000) { vm.loaded }
            ui.runOnIdle { vm.submitTutoring(session, "", fromHint = false, skip = true) }
            ui.waitUntil(10_000) { vm.data.tutoring.single().responses.size == 1 }
            assertEquals("skipped", vm.data.tutoring.single().responses.single().verdict)
            assertEquals(null, vm.data.tutoring.single().review)
            ui.runOnIdle { models.clear() }

            val restored = StudyModel(app).also { models.put("restored-tutoring", it) }
            ui.waitUntil(10_000) { restored.loaded }
            assertTrue(restored.data.tutoring.single().responses.single().feedback.isNotBlank())
            assertEquals(1, restored.data.tutoring.single().responses.size)
            assertFalse(restored.data.tutoring.single().canReviewAnswer)
            assertEquals(null, restored.data.tutoring.single().review)
        } finally {
            ui.runOnIdle { models.clear() }
            base.deleteSharedPreferences(prefs)
            directory.deleteRecursively()
        }
    }
}
