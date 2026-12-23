package com.example.studyflow

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.io.File

class FailureVisibilityTest {
    @get:Rule val rule = createComposeRule()
    @Test fun newSupportCardIsBroughtIntoView() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "support-location-${newId()}").apply { mkdirs() }
        val prefs = "support-location-prefs-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefs, mode)
        }
        val material = Material(title = "长材料断点定位测试", text = "学习材料段落。".repeat(200),
            notes = List(6) { Note(text = "这是较长的学习要点，用于检查页面下方的支持卡是否被看见。".repeat(12), quote = "学习材料") })
        val card = LearningCard(materialId = material.id, courseId = "", source = material.text, question = "新生成的断点提示应该可见", hint = "先看一个条件。", task = "解释这个条件。")
        runBlocking { LocalStore(app).apply { load(); update { it.copy(materials = listOf(material), cards = listOf(card), selected = material.id) } } }
        val vm = StudyModel(app)
        try {
            rule.setContent { com.example.studyflow.ui.theme.StudyFlowTheme { StudyFlowApp(vm) } }
            rule.waitUntil(10000) { vm.loaded }
            rule.runOnIdle { vm.select(material.id) }
            rule.waitUntil(10000) { vm.page == "材料" && vm.material?.id == material.id }
            rule.onNodeWithText(material.title).assertIsDisplayed()
            rule.runOnIdle { vm.activeCard = card.id }
            rule.waitForIdle()
            rule.onNodeWithText(card.question).assertIsDisplayed()
        } finally {
            base.deleteSharedPreferences(prefs); File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
    @Test fun failedSupportKeepsAnActionableErrorVisible() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "failure-test-${newId()}").apply { mkdirs() }
        val prefs = "failure-test-prefs-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefs, mode)
        }
        val material = Material(title = "支持失败测试", text = "红色节点不能与红色子节点相邻。")
        runBlocking { LocalStore(app).apply { load(); update { it.copy(materials = listOf(material), selected = material.id) } } }
        val vm = StudyModel(app)
        try {
            rule.setContent { com.example.studyflow.ui.theme.StudyFlowTheme { StudyFlowApp(vm) } }
            rule.waitUntil(10000) { vm.loaded }
            rule.runOnIdle { vm.support(material.id, "为什么不能相邻？") }
            rule.waitUntil(10000) { vm.busy.isBlank() }
            Thread.sleep(5200)
            rule.onNodeWithText("请先在设置中配置百炼 API Key。", substring = true).assertIsDisplayed()
        } finally {
            base.deleteSharedPreferences(prefs)
            File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
}
