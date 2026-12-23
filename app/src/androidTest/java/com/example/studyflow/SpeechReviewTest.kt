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

class SpeechReviewTest {
    @get:Rule val ui = createComposeRule()

    @Test fun correctedSpeechIsSentToTheSelectedTaskWithoutChangingTheMaterial() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "speech-review-${newId()}").apply { mkdirs() }
        val prefs = "speech-review-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = directory
            override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences(prefs, mode)
        }
        val material = Material(text = "广度优先遍历使用队列。")
        val card = LearningCard(materialId = material.id, courseId = "", source = material.text,
            question = "使用什么？", hint = "想想入队操作", task = "解释遍历顺序")
        runBlocking { LocalStore(app).update { it.copy(materials = listOf(material), cards = listOf(card)) } }
        val models = ViewModelStore()
        val vm = StudyModel(app).also { models.put("speech", it) }
        val draft = SpeechDraft(material.id, "audio-1", "speech.m4a", listOf(SpeechSegment(0, 3000, "使用栈")))
        var answer: Pair<String, String>? = null
        try {
            ui.waitUntil(10_000) { vm.loaded }
            ui.setContent { StudyFlowTheme {
                SpeechReviewDialog(draft, vm, onAsk = {}, onAnswer = { selected, text -> answer = selected.id to text })
            } }
            ui.onNodeWithText("播放 0:00–0:03").assertIsDisplayed()
            ui.onNodeWithText("校对文字 0:00–0:03").performTextReplacement("使用队列")
            ui.onNodeWithText("用校对文字作答").performScrollTo().performClick()
            ui.onNodeWithText(card.task).performScrollTo().performClick()
            ui.runOnIdle {
                assertEquals(card.id to "使用队列", answer)
                assertEquals(material.text, vm.data.materials.single().text)
                assertEquals(emptyList<Attempt>(), vm.data.cards.single().attempts)
            }
        } finally {
            ui.runOnIdle { models.clear() }
            context.deleteSharedPreferences(prefs)
            directory.deleteRecursively()
        }
    }
}
