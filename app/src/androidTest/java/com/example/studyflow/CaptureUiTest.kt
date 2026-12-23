package com.example.studyflow

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CaptureUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun drawSupplementAndPlayLocalRecording() {
        val vm = ViewModelProvider(rule.activity)[StudyModel::class.java]
        rule.waitUntil(15000) { vm.loaded && vm.busy.isBlank() }
        rule.runOnIdle { vm.updateDraft("") }
        rule.onNodeWithText("添加材料").performClick()
        rule.onNodeWithText("手写").performClick()
        rule.onNodeWithContentDescription("手写画布").performTouchInput { swipe(Offset(40f, 50f), Offset(180f, 160f)) }
        rule.onNodeWithText("保存").performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithText("手写原图").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("更多材料操作").performClick()
        rule.onNodeWithText("添加材料").performClick()
        rule.onNodeWithText("文字").performClick()
        rule.onNodeWithText("粘贴或输入学习材料…").performTextInput("手写材料补充说明。")
        rule.onNodeWithText("仅保存").performClick()
        rule.waitUntil(10000) { vm.busy.isBlank() && (vm.material?.text == "手写材料补充说明。" || vm.failure != null) }
        rule.runOnIdle { assertNull("文字保存失败：${vm.failure}", vm.failure) }
        rule.onNodeWithText("这里没懂").assertIsDisplayed()
        rule.onNodeWithContentDescription("更多材料操作").performClick()
        rule.onNodeWithText("添加材料").performClick()
        rule.onNodeWithText("录音").performClick()
        rule.onNodeWithText("开始录音").performClick()
        rule.waitUntil(7000) { rule.onAllNodesWithText("0:02").fetchSemanticsNodes().isNotEmpty() || rule.onAllNodesWithText("0:03").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("停止并保存").performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithText("播放录音").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("播放录音").performScrollTo().performClick()
        rule.onNodeWithText("暂停").assertExists().performClick()
        var id = ""
        rule.runOnIdle { val m = vm.material!!; id = m.id; assertEquals("手写材料补充说明。", m.text); assertEquals(2, m.media.size); vm.deleteMaterial(m.id) }
        rule.waitUntil(10000) { vm.data.materials.none { it.id == id } }
    }
}
