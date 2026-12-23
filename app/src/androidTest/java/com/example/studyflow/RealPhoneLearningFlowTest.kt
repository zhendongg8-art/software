package com.example.studyflow

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Opt-in real-service UI check, with isolated synthetic learning records. */
class RealPhoneLearningFlowTest {
    @get:Rule val rule = createComposeRule()
    @Test fun realSupportAndAnswerProduceVisibleResultsWithoutChangingUserMaterials() {
        assumeTrue("仅在显式真机诊断时执行", InstrumentationRegistry.getArguments().getString("phoneAiDiagnostics") == "true")
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "real-phone-flow-${newId()}").apply { mkdirs() }
        val prefs = "real-phone-flow-prefs-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefs, mode)
        }
        val current = SecureSettings(base)
        SecureSettings(app).save(current.settings(), current.apiKey())
        val material = Material(title = "临时学习闭环检查", text = "红黑树中的节点分为红色和黑色。红色节点的子节点必须为黑色，因此不能有相邻的红色父子节点。根节点为黑色。",
            notes = List(6) { Note(text = "临时长要点，只用来确认新支持卡在页面下方也能自动进入视野。".repeat(10), quote = "根节点为黑色") })
        runBlocking { LocalStore(app).apply { load(); update { it.copy(materials = listOf(material), selected = material.id) } } }
        val vm = StudyModel(app)
        try {
            rule.setContent { com.example.studyflow.ui.theme.StudyFlowTheme { StudyFlowApp(vm) } }
            rule.waitUntil(10000) { vm.loaded }
            rule.runOnIdle { vm.support(material.id, "父节点和子节点都为红色，符合这里的规则吗？请给我一个提示。") }
            rule.waitUntil(60000) { vm.busy.isBlank() }
            rule.runOnIdle { assertNull(vm.failure); assertEquals(1, vm.data.cards.size) }
            val card = vm.data.cards.single()
            rule.onNodeWithText(card.question).assertIsDisplayed()
            rule.runOnIdle { vm.verify(card.id, "不符合。材料规定红色节点的子节点必须为黑色，所以不能有相邻的红色父子节点。") }
            rule.waitUntil(60000) { vm.busy.isBlank() }
            rule.runOnIdle { assertNull(vm.failure); assertEquals(1, vm.data.cards.single().attempts.size) }
            assertTrue(vm.data.cards.single().attempts.single().feedback.isNotBlank())
        } finally {
            base.deleteSharedPreferences(prefs); File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
}
