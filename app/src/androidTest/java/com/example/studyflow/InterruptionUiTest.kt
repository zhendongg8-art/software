package com.example.studyflow

import android.app.Application
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.example.studyflow.ui.theme.StudyFlowTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import java.io.File

class InterruptionUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun aDetectedInterruptionCanBeMarkedIncorrectAndRemoved() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(base.cacheDir, "interruption-${newId()}").apply { mkdirs() }
        val prefs = "interruption-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = directory
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefs, mode)
        }
        val material = Material(title = "学习材料", text = "测试阅读行为。")
        runBlocking { LocalStore(app).update { it.copy(materials = listOf(material), selected = material.id) } }
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val vm = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory(app))[StudyModel::class.java]
        try {
            ui.setContent { StudyFlowTheme { StudyFlowApp(vm) } }
            ui.waitUntil(10_000) { vm.loaded }
            ui.runOnIdle { vm.select(material.id) }
            ui.waitUntil(10_000) { vm.page == "材料" && vm.material?.id == material.id }
            ui.runOnIdle {
                vm.learningForeground(true)
                vm.observeLearning(material.id)
                repeatReadingAndReturn(vm)
            }
            ui.onNodeWithText("要不要先解决一个小问题？").assertDoesNotExist()
            SystemClock.sleep(1100)
            ui.runOnIdle { repeatReadingAndReturn(vm) }
            ui.onNodeWithText("要不要先解决一个小问题？").assertIsDisplayed()
            ui.onNodeWithText("误判").performClick()
            ui.waitUntil(10_000) { vm.data.interruptions.singleOrNull()?.response == InterruptionResponse.INCORRECT }
            ui.onNodeWithText("要不要先解决一个小问题？").assertDoesNotExist()
            ui.runOnIdle { vm.setInterruptionDetection(false) }
            ui.waitUntil(10_000) { !vm.detectInterruptions }
            assertFalse(SecureSettings(app).detectInterruptions())
            ui.runOnIdle { vm.deleteInterruption() }
            ui.waitUntil(10_000) { vm.data.interruptions.isEmpty() }
            assertEquals(emptyList<InterruptionRecord>(), runBlocking { LocalStore(app).load().interruptions })
        } finally {
            ui.runOnIdle { owner.viewModelStore.clear() }
            base.deleteSharedPreferences(prefs)
            directory.deleteRecursively()
        }
    }

    private fun repeatReadingAndReturn(vm: StudyModel) {
        vm.readingActivity(backward = true)
        vm.learningForeground(false)
        vm.learningForeground(true)
    }
}
