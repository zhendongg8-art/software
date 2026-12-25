package com.example.studyflow

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.example.studyflow.ui.theme.StudyFlowTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.io.File

class CourseReviewTest {
    @get:Rule val ui = createComposeRule()

    @Test fun courseReviewShowsMistakeAndSavesSelfAssessmentOffline() {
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
            ui.runOnIdle { vm.openCourseReview(course.id, "课程复习") }
            ui.waitUntil(10000) { vm.page == "课程复习" }
            ui.onNodeWithText("期末考卷").assertIsDisplayed()
            ui.onNodeWithText("错题", useUnmergedTree = false).performClick()
            ui.onNodeWithText(item.question).assertIsDisplayed()
            ui.onNodeWithText("补全正确例题").assertIsDisplayed()
            ui.onNodeWithText("掌握度", useUnmergedTree = false).performClick()
            ui.onNodeWithText("掌握程度").performClick()
            ui.onNodeWithText("基本掌握").performClick()
            ui.onNodeWithText("保存").performClick()
            ui.waitUntil(10000) { vm.data.reviewSimplifications.any { it.selfLevel == 2 } }
        } finally {
            ui.runOnIdle { models.clear() }
            base.deleteSharedPreferences(prefs)
            directory.deleteRecursively()
        }
    }
}
