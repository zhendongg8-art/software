package com.example.studyflow

import android.app.Application
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class RetrievalUiTest {
    @get:Rule val rule = createComposeRule()
    private fun application(dir: File, prefs: String): Application {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        return object : Application() {
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefs, mode)
        }
    }
    @Test fun deletingBorrowedSourceRemovesItsEvidenceFromOtherMaterial() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "delete-source-${newId()}").apply { mkdirs() }
        val prefs = "delete-source-${newId()}"
        val app = application(dir, prefs)
        val borrowed = Material(title = "被引用的资料", text = "原文依据。", courseId = "A")
        val ref = LocalRetrieval().chunks(borrowed).single()
        val anchor = Material(title = "另一份材料", text = "当前材料。", courseId = "A", notes = listOf(Note(text = "借用要点", quote = "原文依据", source = ref)))
        val card = LearningCard(materialId = anchor.id, courseId = "A", source = ref.text, question = "依据？", hint = "提示", task = "任务", sources = listOf(ref))
        runBlocking { LocalStore(app).apply { load(); update { it.copy(materials = listOf(anchor, borrowed), cards = listOf(card)) } } }
        val vm = StudyModel(app)
        try {
            rule.setContent { androidx.compose.material3.Text("引用删除检查") }
            rule.waitUntil(10000) { vm.loaded }
            rule.runOnIdle { vm.deleteMaterial(borrowed.id) }
            rule.waitUntil(10000) { vm.data.materials.none { it.id == borrowed.id } && vm.busy.isBlank() }
            assertEquals(anchor.id, vm.data.materials.single().id)
            assertTrue(vm.data.materials.single().notes.isEmpty()); assertTrue(vm.data.cards.isEmpty())
        } finally {
            base.deleteSharedPreferences(prefs); File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
    @Test fun readerLocatesTailAndPassesExactParagraphToSupport() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "reader-${newId()}").apply { mkdirs() }
        val prefs = "reader-${newId()}"
        val vm = StudyModel(application(dir, prefs))
        val m = Material(title = "后半段定位", text = "普通介绍。\n\n".repeat(3000) + "尾部独立公式：E=mc²。")
        val focus = LocalRetrieval().chunks(m).last()
        var passed: SourceRef? = null
        try {
            rule.setContent { com.example.studyflow.ui.theme.StudyFlowTheme { ParagraphReader(m, vm, focus, {}) { passed = it } } }
            rule.waitUntil(10000) { rule.onAllNodesWithText(focus.text).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(focus.text).assertIsDisplayed()
            rule.onAllNodesWithText("就这段提问").onLast().performClick()
            assertEquals(focus, passed)
        } finally {
            base.deleteSharedPreferences(prefs); File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
    @Test fun editedSourceShowsSnapshotAndCannotPretendToLocateCurrentText() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "changed-source-${newId()}").apply { mkdirs() }
        val prefs = "changed-source-${newId()}"
        val app = application(dir, prefs)
        val original = Material(title = "原资料", text = "原始依据：速度不变。")
        val ref = LocalRetrieval().chunks(original).single()
        runBlocking { LocalStore(app).apply { load(); update { it.copy(materials = listOf(original.copy(text = "更正后的资料"))) } } }
        val vm = StudyModel(app)
        try {
            rule.setContent { com.example.studyflow.ui.theme.StudyFlowTheme { SourceDialog(ref, vm, {}) {} } }
            rule.waitUntil(10000) { vm.loaded }
            rule.onNodeWithText("原文已变更，以下为当时的引用快照。").assertIsDisplayed()
            rule.onNodeWithText(ref.text).assertIsDisplayed()
            rule.onNodeWithText("定位当前原文段落").assertDoesNotExist()
        } finally {
            base.deleteSharedPreferences(prefs); File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
    @Test fun sourceRemovalChangesSentScopeAndExcludesOtherCourse() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "retrieval-ui-${newId()}").apply { mkdirs() }
        val prefs = "retrieval-ui-${newId()}"
        val app = application(dir, prefs)
        val main = Material(title = "当前课程材料", text = "旋转矩阵保持长度。", courseId = "A")
        val related = Material(title = "同课程补充材料", text = "旋转矩阵保持角度。", courseId = "A")
        val foreign = Material(title = "不应出现的其他课程", text = "旋转矩阵说明。", courseId = "B")
        runBlocking { LocalStore(app).apply { load(); update { it.copy(materials = listOf(main, related, foreign), selected = main.id) } } }
        val vm = StudyModel(app)
        var approved: List<SourceRef>? = null
        try {
            rule.setContent { com.example.studyflow.ui.theme.StudyFlowTheme {
                CloudConsentDialog(CloudAction("support", main.id, "旋转矩阵"), vm, {}) { approved = it }
            } }
            rule.waitUntil(10000) { vm.loaded && rule.onAllNodes(isToggleable()).fetchSemanticsNodes().size == 2 }
            rule.onNodeWithText("不应出现的其他课程", substring = true).assertDoesNotExist()
            rule.onAllNodes(isToggleable())[1].performClick()
            rule.onNodeWithText("确认发送").performClick()
            rule.runOnIdle { assertEquals(1, approved!!.size); assertTrue(approved!!.all { it.materialId in listOf(main.id, related.id) }) }
            assertTrue(LocalStore(app).let { runBlocking { it.load() } }.cards.isEmpty())
        } finally {
            base.deleteSharedPreferences(prefs); File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
    @Test fun noHitDisablesCloudSendInsteadOfWideningScope() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "no-hit-${newId()}").apply { mkdirs() }
        val prefs = "no-hit-${newId()}"
        val app = application(dir, prefs)
        val m = Material(text = "文学修辞", courseId = "A")
        runBlocking { LocalStore(app).apply { load(); update { it.copy(materials = listOf(m, Material(text = "红黑树", courseId = "B")), selected = m.id) } } }
        val vm = StudyModel(app)
        try {
            rule.setContent { com.example.studyflow.ui.theme.StudyFlowTheme { CloudConsentDialog(CloudAction("support", m.id, "红黑树"), vm, {}) {} } }
            rule.waitUntil(10000) { vm.loaded && rule.onAllNodesWithText("没有匹配依据。", substring = true).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("确认发送").assertIsNotEnabled()
        } finally {
            base.deleteSharedPreferences(prefs); File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
    @Test fun paragraphFocusIsIncludedEvenForGenericQuestion() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(base.cacheDir, "focus-${newId()}").apply { mkdirs() }
        val prefs = "focus-${newId()}"
        val app = application(dir, prefs)
        val m = Material(title = "完整长文", text = "普通介绍。\n\n".repeat(3000) + "独特尾段：旋转矩阵保持长度。", courseId = "A")
        runBlocking { LocalStore(app).apply { load(); update { it.copy(materials = listOf(m), selected = m.id) } } }
        val vm = StudyModel(app)
        val focus = LocalRetrieval().chunks(m).last()
        try {
            rule.setContent { com.example.studyflow.ui.theme.StudyFlowTheme { CloudConsentDialog(CloudAction("support", m.id, "什么意思", focus = focus), vm, {}) {} } }
            rule.waitUntil(10000) { vm.loaded && rule.onAllNodesWithText("独特尾段：旋转矩阵保持长度。").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("确认发送").assertIsEnabled()
            rule.onNodeWithText("独特尾段：旋转矩阵保持长度。").assertIsDisplayed()
        } finally {
            base.deleteSharedPreferences(prefs); File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
}
