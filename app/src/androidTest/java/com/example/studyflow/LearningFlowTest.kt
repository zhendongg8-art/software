package com.example.studyflow

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class LearningFlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun offlineMaterialCanBeCollectedAndCloudRequestCanBeCancelled() {
        val vm = ViewModelProvider(rule.activity)[StudyModel::class.java]
        rule.waitUntil(15000) { vm.loaded && vm.busy.isBlank() }
        rule.runOnIdle { vm.updateDraft("") }
        rule.onNodeWithText("添加材料").performClick()
        rule.onNodeWithText("文字").performClick()
        rule.onNodeWithText("粘贴或输入学习材料…").performTextInput("测试材料：相邻红色节点不被允许。")
        rule.onNodeWithText("仅保存").performClick()
        rule.waitUntil(10000) { vm.material != null || vm.failure != null }
        rule.runOnIdle { assertNull("保存材料失败：${vm.failure}", vm.failure) }
        rule.onNodeWithText("这里没懂").assertIsDisplayed()
        rule.onNodeWithText("整理成要点").performClick()
        rule.onNodeWithText("确认使用云端模型").assertIsDisplayed()
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("这里没懂").performClick()
        rule.onNodeWithText("我的疑问").performTextInput("为什么不能连续两个红色？")
        rule.onNodeWithText("获取一步支持").performClick()
        rule.onNodeWithText("确认使用云端模型").assertIsDisplayed()
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("这里没懂").assertIsDisplayed()
        rule.runOnIdle {
            val saved = vm.material!!
            assertTrue(saved.notes.isEmpty())
            assertTrue(vm.data.cards.none { it.materialId == saved.id })
            vm.deleteMaterial(saved.id)
        }
    }
}
