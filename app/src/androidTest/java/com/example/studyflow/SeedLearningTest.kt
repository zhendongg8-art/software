package com.example.studyflow

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.example.studyflow.ui.theme.StudyFlowTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class SeedLearningTest {
    @get:Rule val ui = createComposeRule()

    @Test fun zeroMaterialPlanRecordsVerificationAndPreservesWorkWhenSeedPackIsRemoved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "seed-test-${newId()}").apply { mkdirs() }
        val prefs = "seed-test-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = directory
            override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences(prefs, mode)
        }
        val pack = KnowledgeCatalog.packs.first()
        val other = Course(name = "算法复习")
        val material = Material(title = "自己的笔记", text = "自己整理的笔记", courseId = other.id, knowledge = "BFS")
        runBlocking { LocalStore(app).update { it.copy(courses = listOf(other), materials = listOf(material)) } }
        val models = ViewModelStore()
        val vm = StudyModel(app).also { models.put("seed", it) }
        try {
            ui.setContent { StudyFlowTheme { StudyFlowApp(vm) } }
            ui.waitUntil(10_000) { vm.loaded }
            ui.runOnIdle { vm.page = "我的课程" }
            click("零资料启动")
            click(pack.title)
            click("按目标开始学习")
            ui.onNodeWithText("学习目标").performTextInput("理解有序搜索")
            click("下一步")
            click("下一步")
            click("下一步")
            click("跳过并生成计划")
            ui.waitUntil(10_000) { vm.data.plans.any { it.id == pack.courseId } }
            assertEquals(pack.topics.size + 1, vm.data.materials.size)
            val linked = KnowledgeCatalog.related(vm.data, other.id).single()
            assertEquals(listOf("队列", "图的表示"), linked.prerequisites.map(SeedTopic::name))
            assertEquals(pack.courseId, linked.shared.single().courseId)
            click("开始今日任务")
            click("开始三题验证")
            click("序列长度是偶数")
            click("右侧")
            click("要额外保留向左检查的步骤")
            click("提交三道验证题")
            ui.waitUntil(10_000) { vm.data.practice.size == 3 }
            assertEquals("二分查找", vm.data.mistakes.single().topic)
            val firstState = vm.data.spacedRepetition.single()
            assertEquals("Learning", firstState.status)
            assertEquals(1, firstState.lapses)
            val binarySearch = pack.topics.first()
            ui.runOnIdle {
                vm.recordSeedReview(pack, listOf(SeedAnswer(binarySearch, 0, binarySearch.questions[0].correct))) {}
            }
            ui.waitUntil(10_000) { vm.data.practice.size == 4 && vm.data.spacedRepetition.single().reps == 2 }
            val recovered = vm.data.spacedRepetition.single()
            assertEquals("Learning", recovered.status)
            assertEquals(0, recovered.verifiedStreak)
            assertTrue(recovered.due > System.currentTimeMillis())
            click("返回每日计划")
            click("移除种子包")
            click("确认移除")
            ui.waitUntil(10_000) { vm.data.courses.first { it.id == pack.courseId }.seedVersion == 0 }
            assertEquals(listOf(material.id), vm.data.materials.map(Material::id))
            assertTrue(vm.data.practice.all { it.courseId == pack.courseId })
            assertEquals(recovered, vm.data.spacedRepetition.single())
        } finally {
            ui.runOnIdle { models.clear() }
            context.deleteSharedPreferences(prefs)
            directory.deleteRecursively()
        }
    }

    private fun click(label: String) {
        val node = ui.onNodeWithText(label)
        if (!node.isDisplayed()) ui.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText(label))
        node.performClick()
    }
}
