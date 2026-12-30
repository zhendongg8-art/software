@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package com.example.studyflow

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.studyflow.ui.theme.StudyFlowTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class VisualPresentationTest {
    @get:Rule val rule = createComposeRule()
    private fun screenshot(name: String) {
        rule.waitForIdle()
        Thread.sleep(160) // Allow the hardware renderer to present the frame before window capture.
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "visual-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
    }
    @Test fun systemRemoveAnimationsDisablesDecorativePressScaling() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val resolver = instrumentation.targetContext.contentResolver
        val names = listOf(Settings.Global.ANIMATOR_DURATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE)
        val previous = names.associateWith { Settings.Global.getString(resolver, it) }
        fun shell(command: String) {
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
        }
        var count = 0
        try {
            names.forEach { shell("settings put global $it 0") }
            rule.setContent { StudyFlowTheme { StudyBackdropScene {
                StudyButton(onClick = { count++ }, modifier = Modifier.padding(24.dp).testTag("system-reduced")) { Text("系统减少动态") }
            } } }
            val before = rule.onNodeWithTag("system-reduced").fetchSemanticsNode().boundsInRoot
            rule.onNodeWithTag("system-reduced").performTouchInput { down(center) }
            rule.mainClock.advanceTimeBy(200)
            assertEquals(before, rule.onNodeWithTag("system-reduced").fetchSemanticsNode().boundsInRoot)
            rule.onNodeWithTag("system-reduced").performTouchInput { up() }
            rule.runOnIdle { assertEquals(1, count) }
        } finally {
            names.forEach { name -> previous[name]?.let { shell("settings put global $name $it") } ?: shell("settings delete global $name") }
        }
    }
    @Test fun normalPressShrinksAroundCenterAndRestoresWithoutChangingAction() {
        var count = 0
        rule.setContent { StudyFlowTheme {
            CompositionLocalProvider(LocalVisualPolicy provides VisualPolicy(false)) {
                StudyButton(onClick = { count++ }, modifier = Modifier.padding(24.dp).testTag("press")) { Text("正常按压反馈") }
            }
        } }
        val before = rule.onNodeWithTag("press").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("press").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(180)
        val pressed = rule.onNodeWithTag("press").fetchSemanticsNode().boundsInRoot
        assertTrue(pressed.width < before.width)
        assertEquals(before.center.x, pressed.center.x, 1f)
        assertEquals(before.center.y, pressed.center.y, 1f)
        rule.onNodeWithText("正常按压反馈").assertIsDisplayed()
        rule.onNodeWithTag("press").performTouchInput { up() }
        rule.mainClock.advanceTimeBy(200)
        assertEquals(before, rule.onNodeWithTag("press").fetchSemanticsNode().boundsInRoot)
        rule.runOnIdle { assertEquals(1, count) }
    }
    @Test fun phoneGridPreservesOrderAndLongTitlesAndCardKeyboardActivation() {
        var clicked = ""
        var inputMode: InputModeManager? = null
        val titles = listOf("重点课程：" + "这是需要完整阅读的长标题".repeat(5), "课程二", "课程三")
        rule.setContent { StudyFlowTheme {
            val manager = LocalInputModeManager.current
            SideEffect { inputMode = manager }
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalVisualPolicy provides VisualPolicy(false)) {
                StudyBackdropScene {
                    Box(Modifier.width(320.dp)) {
                        BentoGrid(titles, key = { it }) { title, featured, modifier ->
                            StudyInfoCard(modifier.testTag(title).heightIn(min = if (featured) 150.dp else 110.dp), onClick = { clicked = title }, featured = featured) { Text(title) }
                        }
                    }
                }
            }
        } }
        val bounds = titles.map { rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        assertTrue(bounds[0].bottom <= bounds[1].top && bounds[1].bottom <= bounds[2].top)
        assertEquals(bounds[0].left, bounds[2].left, .5f)
        rule.onNodeWithText(titles.first()).assertIsDisplayed()
        rule.runOnIdle { inputMode!!.requestInputMode(InputMode.Keyboard) }
        rule.onNodeWithTag(titles.first()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        rule.onNodeWithTag(titles.first()).assertIsFocused()
        screenshot("phone-focused")
        rule.onNodeWithTag(titles.first()).performKeyInput { pressKey(Key.Enter) }
        rule.runOnIdle { assertEquals(titles.first(), clicked) }
    }
    @Test fun wideGridHasFeaturedSpanThenTwoColumnsInOriginalOrder() {
        val items = listOf("重点项目", "项目二", "项目三")
        rule.setContent { StudyFlowTheme {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalVisualPolicy provides VisualPolicy(false)) {
                StudyBackdropScene { Box(Modifier.width(800.dp)) {
                    BentoGrid(items, key = { it }) { title, featured, modifier ->
                        StudyInfoCard(modifier.testTag(title).heightIn(min = if (featured) 160.dp else 120.dp), onClick = {}, featured = featured) { Text(title) }
                    }
                } }
            }
        } }
        val first = rule.onNodeWithTag(items[0]).fetchSemanticsNode().boundsInRoot
        val second = rule.onNodeWithTag(items[1]).fetchSemanticsNode().boundsInRoot
        val third = rule.onNodeWithTag(items[2]).fetchSemanticsNode().boundsInRoot
        assertTrue(first.width > second.width * 1.9f)
        assertEquals(second.top, third.top, .5f)
        assertTrue(first.bottom <= second.top && second.right <= third.left)
        items.forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        screenshot("wide-grid")
    }
    @Test fun fallbackAndReducedMotionRetainKeyboardAndTouchControls() {
        var count = 0
        var inputMode: InputModeManager? = null
        rule.setContent { StudyFlowTheme {
            val manager = LocalInputModeManager.current
            SideEffect { inputMode = manager }
            CompositionLocalProvider(LocalVisualPolicy provides VisualPolicy(true)) {
                StudyBackdropScene {
                    StudyInfoCard(Modifier.padding(18.dp).testTag("fallback")) {
                        Text("不透明降级下正文和按钮照常可用")
                        StudyButton(onClick = { count++ }, modifier = Modifier.testTag("button")) { Text("保留原操作") }
                    }
                }
            }
        } }
        val before = rule.onNodeWithTag("button").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("button").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(120)
        val pressed = rule.onNodeWithTag("button").fetchSemanticsNode().boundsInRoot
        assertEquals(before, pressed)
        rule.onNodeWithText("保留原操作").assertIsDisplayed()
        screenshot("fallback-reduced")
        rule.onNodeWithTag("button").performTouchInput { up() }
        rule.runOnIdle { inputMode!!.requestInputMode(InputMode.Keyboard) }
        rule.onNodeWithTag("button").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        rule.onNodeWithTag("button").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        rule.runOnIdle { assertEquals(2, count) }
    }
    @Test fun mouseSpotlightDoesNotConsumeCardClickOrMoveLayout() {
        var clicked = false
        rule.setContent { StudyFlowTheme {
            CompositionLocalProvider(LocalVisualPolicy provides VisualPolicy(false)) {
                StudyBackdropScene {
                    StudyInfoCard(Modifier.padding(20.dp).fillMaxWidth().height(180.dp).testTag("hover"), onClick = { clicked = true }) { Text("聚光灯卡片") }
                }
            }
        } }
        val original = rule.onNodeWithTag("hover").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("hover").performMouseInput { enter(Offset(40f, 40f)); moveTo(Offset(160f, 80f)) }
        rule.mainClock.advanceTimeBy(200)
        assertEquals(original, rule.onNodeWithTag("hover").fetchSemanticsNode().boundsInRoot)
        screenshot("mouse-light")
        rule.onNodeWithTag("hover").performMouseInput { click() }
        rule.runOnIdle { assertTrue(clicked) }
    }
}
