@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package com.example.studyflow

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.studyflow.ui.theme.StudyFlowTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class TaskAnswerTest {
    @get:Rule val rule = createComposeRule()
    private val base get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val material = Material(title = "旋转与长度", text = "旋转保持长度。向量（3，4）的长度为5。")
    private val ref = LocalRetrieval().chunks(material).single()
    private val answer = TaskAnswer("长度为5，旋转后仍为5。", "旋转只改变方向，不改变向量的长度。", listOf(AnswerCitation(ref.id, "旋转保持长度")))
    private fun card() = LearningCard(materialId = material.id, courseId = "", source = material.text, question = "长度会变吗？", hint = "观察旋转前后的长度。", task = "说明向量（3，4）旋转后的长度。", sources = listOf(ref), taskAnswer = answer)
    private fun rejected(block: () -> Unit) {
        var failed = false
        try { block() } catch (_: IllegalArgumentException) { failed = true } catch (_: IllegalStateException) { failed = true }
        assertTrue("不可靠的答案出处应拒绝保存", failed)
    }
    @Test fun answerRequiresRealQuoteAndSourceAndExplanation() {
        val valid = """{"text":"长度为5","explanation":"旋转保持长度","citations":[{"source":"S1","quote":"旋转保持长度"}]}"""
        val parsed = TaskAnswerProtocol.parse(JSONObject(valid), listOf(ref), material.text)
        assertEquals(ref.id, parsed.citations.single().sourceId)
        rejected { TaskAnswerProtocol.parse(JSONObject(valid.replace("S1", "S2")), listOf(ref), material.text) }
        rejected { TaskAnswerProtocol.parse(JSONObject(valid.replace("旋转保持长度\"}]", "伪造的引用\"}]")), listOf(ref), material.text) }
        rejected { TaskAnswerProtocol.parse(JSONObject(valid).put("explanation", ""), listOf(ref), material.text) }
        rejected { TaskAnswerProtocol.parse(JSONObject(valid).put("citations", org.json.JSONArray()), listOf(ref), material.text) }
        val legacy = TaskAnswerProtocol.parse(JSONObject(valid), emptyList(), material.text)
        assertEquals("", legacy.citations.single().sourceId)
        rejected { TaskAnswerProtocol.parse(JSONObject(valid), emptyList(), "已改变的快照") }
    }
    @Test fun versionTwoDefaultsAndVersionThreePreservesHiddenAndRevealedAnswers() {
        val c = card()
        val old = JSONObject(StateCodec.encode(StudyData(cards = listOf(c)))).put("version", 2)
        old.getJSONArray("cards").getJSONObject(0).remove("taskAnswer")
        val read = StateCodec.decode(old.toString()).cards.single()
        assertNull(read.taskAnswer); assertNull(read.answerRevealedAt)
        val hidden = StudyData(materials = listOf(material), cards = listOf(c))
        assertEquals(hidden, StateCodec.decode(StateCodec.encode(hidden)))
        val revealed = hidden.copy(cards = listOf(c.copy(answerRevealedAt = 1234L, attempts = listOf(Attempt("5", "supported", "有依据", consultedAnswer = true)))))
        assertEquals(revealed, StateCodec.decode(StateCodec.encode(revealed)))
        assertEquals("参考后本次回答有依据", revealed.cards.single().status)
    }
    private fun modelTest(c: LearningCard, showApp: Boolean = false, body: (StudyModel, Application) -> Unit) {
        val dir = File(base.cacheDir, "task-answer-${newId()}").apply { mkdirs() }
        val prefs = "task-answer-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefs, mode)
        }
        runBlocking { LocalStore(app).apply { load(); update { it.copy(materials = listOf(material), cards = listOf(c)) } } }
        val vm = StudyModel(app)
        try {
            if (showApp) vm.page = "复习记录"
            rule.setContent { StudyFlowTheme { if (showApp) StudyFlowApp(vm) else androidx.compose.material3.Text("答案行为检查") } }
            rule.waitUntil(10000) { vm.loaded }
            body(vm, app)
        } finally {
            base.deleteSharedPreferences(prefs)
            File(dir, "media").delete(); dir.listFiles()?.forEach { it.delete() }; dir.delete()
        }
    }
    @Test fun cachedAnswerRevealsWithoutKeyAndDoesNotCreateEvidence() = modelTest(card()) { vm, app ->
        assertFalse(vm.hasKey)
        val id = vm.data.cards.single().id
        rule.runOnIdle { vm.revealTaskAnswer(id) }
        rule.waitUntil(10000) { vm.data.cards.single().answerRevealedAt != null }
        rule.runOnIdle { vm.revealTaskAnswer(id) }
        rule.waitForIdle()
        val saved = runBlocking { LocalStore(app).load() }
        assertEquals(answer, saved.cards.single().taskAnswer)
        assertTrue(saved.cards.single().attempts.isEmpty())
        assertFalse(saved.cards.single().selfKnown); assertFalse(saved.cards.single().verified)
        assertEquals(1, saved.events.count { it.kind == "task_answer_revealed" })
        assertNull(vm.failure)
    }
    @Test fun oldCardMissingKeyKeepsTaskAndDoesNotRecordReveal() = modelTest(card().copy(taskAnswer = null)) { vm, _ ->
        rule.runOnIdle { vm.revealTaskAnswer(vm.data.cards.single().id) }
        rule.waitUntil(10000) { vm.busy.isBlank() && vm.failure != null }
        assertTrue(vm.failure!!.contains("API Key"))
        assertNull(vm.data.cards.single().answerRevealedAt)
        assertTrue(vm.data.events.none { it.kind == "task_answer_revealed" })
        assertEquals(card().task, vm.data.cards.single().task)
    }
    @Test fun revokedCardCannotRevealOrGenerateAnAnswer() = modelTest(card().copy(revoked = true)) { vm, _ ->
        rule.runOnIdle { vm.revealTaskAnswer(vm.data.cards.single().id) }
        rule.waitUntil(10000) { vm.failure != null }
        assertNull(vm.data.cards.single().answerRevealedAt)
        assertTrue(vm.data.events.isEmpty())
    }
    @Test fun reviewCardRevealsSavedAnswerInPlaceAndKeepsVerificationPending() = modelTest(card(), showApp = true) { vm, _ ->
        rule.onNodeWithText(answer.text).assertDoesNotExist()
        rule.onNodeWithText("不懂，查看这一步答案").performScrollTo().performClick()
        rule.waitUntil(10000) { vm.data.cards.single().answerRevealedAt != null }
        rule.onNodeWithText(answer.text).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("出处 1 · ${ref.label}").performScrollTo().assertIsDisplayed()
        assertFalse(vm.data.cards.single().verified)
        assertTrue(vm.data.cards.single().attempts.isEmpty())
        rule.waitForIdle(); Thread.sleep(160)
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { bitmap ->
            File(base.cacheDir, "answer-app-review.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        rule.onNodeWithText("出处 1 · ${ref.label}").performClick()
        rule.onNodeWithText("引用与当前原文一致。").assertIsDisplayed()
    }
    @Test fun narrowLargeTextAnswerIsHiddenThenKeyboardRevealedAndSourceOpens() = panel(false, 375, 650, 1.6f)
    @Test fun darkLandscapeReducedMotionKeepsAnswerAndSourceAccessible() = panel(true, 748, 360, 1.3f)
    private fun panel(dark: Boolean, width: Int, height: Int, font: Float) {
        var current by mutableStateOf(card())
        var opened: SourceRef? = null
        var inputMode: InputModeManager? = null
        rule.setContent {
            StudyFlowTheme(dark) {
                val manager = LocalInputModeManager.current
                SideEffect { inputMode = manager }
                CompositionLocalProvider(LocalDensity provides Density(1f, font), LocalVisualPolicy provides VisualPolicy(true)) {
                    StudyBackdropScene {
                        Column(Modifier.width(width.dp).height(height.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                            androidx.compose.material3.Text("当前小任务：${current.task}")
                            TaskAnswerPanel(current, false, { current = current.copy(answerRevealedAt = 1234) }, { opened = it }, {})
                        }
                    }
                }
            }
        }
        rule.onNodeWithText(answer.text).assertDoesNotExist()
        rule.runOnIdle { inputMode!!.requestInputMode(InputMode.Keyboard) }
        rule.onNodeWithText("不懂，查看这一步答案").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        rule.onNodeWithText("不懂，查看这一步答案").performKeyInput { keyDown(Key.Enter); keyUp(Key.Enter) }
        rule.onNodeWithText(answer.text).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("出处 1 · ${ref.label}").performScrollTo().performClick()
        assertEquals(ref, opened)
        rule.onNodeWithText("已查看参考答案 · 不计为验证通过。AI 生成内容仍需核对。").performScrollTo().assertIsDisplayed()
        rule.waitForIdle(); Thread.sleep(160)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        bitmap?.let { File(base.cacheDir, if (dark) "answer-dark-landscape.png" else "answer-narrow-large-text.png").outputStream().use { out -> it.compress(Bitmap.CompressFormat.PNG, 100, out) }; it.recycle() }
        rule.onNodeWithText("收起这一步答案").performScrollTo().performClick()
        rule.onNodeWithText(answer.text).assertDoesNotExist()
        assertTrue(current.attempts.isEmpty()); assertFalse(current.verified)
    }
}
