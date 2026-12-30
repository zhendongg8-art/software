package com.example.studyflow

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.example.studyflow.ui.theme.StudyFlowTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

class CourseReviewTest {
    @get:Rule val ui = createComposeRule()

    @Test fun courseCanReviewAMistakeAndCheckInToAPlanOffline() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(base.cacheDir, "review-${newId()}").apply { mkdirs() }
        val prefs = "review-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = directory
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefs, mode)
        }
        val course = Course(name = "算法离线测试")
        val item = Mistake(courseId = course.id, topic = "队列", question = "广度优先遍历使用什么？", wrongAnswer = "栈")
        runBlocking { LocalStore(app).update { it.copy(courses = listOf(course), mistakes = listOf(item)) } }
        val models = ViewModelStore()
        val vm = StudyModel(app).also { models.put("review", it) }
        try {
            ui.setContent { StudyFlowTheme { StudyFlowApp(vm) } }
            ui.waitUntil(10000) { vm.loaded }
            ui.onNodeWithText("复习").performClick()
            ui.onNodeWithText("按课程复习").assertIsDisplayed()
            ui.onNodeWithText("课程").performClick()
            ui.waitUntil(10000) { vm.page == "我的课程" }
            ui.onNodeWithText(course.name).performClick()
            ui.onNodeWithText("课程复习").performClick()
            ui.onNodeWithText("错题", useUnmergedTree = false).performClick()
            ui.onNodeWithText(item.question).assertIsDisplayed()
            ui.onNodeWithText("出题").performClick()
            ui.onNodeWithText("必出").performClick()
            ui.onNodeWithText("生成本次复习题").performClick()
            ui.onNodeWithText("自己的作答").performScrollTo().performTextInput("使用队列")
            ui.onNodeWithText("记录自评").performScrollTo().performClick()
            ui.waitUntil(10000) { vm.data.practice.isNotEmpty() }
            assertEquals("self_report", vm.data.practice.single().outcome)
            ui.runOnIdle { vm.openCourseReview(course.id, "学习计划") }
            ui.onNodeWithText("课程学习目标").performTextInput("能解释队列的作用")
            ui.onNodeWithText("生成学习计划").performScrollTo().performClick()
            ui.waitUntil(10000) { vm.data.planSessions.isNotEmpty() }
            ui.onAllNodesWithText("完成打卡").onFirst().performScrollTo().performClick()
            ui.waitUntil(10000) { vm.data.planSessions.any { it.completedAt != null } }
        } finally {
            ui.runOnIdle { models.clear() }
            base.deleteSharedPreferences(prefs)
            directory.deleteRecursively()
        }
    }
}
