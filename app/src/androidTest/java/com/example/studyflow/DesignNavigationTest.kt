package com.example.studyflow

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.example.studyflow.ui.theme.StudyFlowTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Isolated records exercise the new navigation and real data presentation without touching user data. */
class DesignNavigationTest {
    @get:Rule val rule = createComposeRule()
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val fixtureId = "design-${newId()}"
    private val directory = File(base.cacheDir, fixtureId).apply { mkdirs() }
    private val models = ViewModelStore()
    private var dark by mutableStateOf(false)
    private var fontScale by mutableFloatStateOf(1f)
    private lateinit var vm: StudyModel

    private fun launch(empty: Boolean = false, reduceMotion: Boolean = true, resumeKnowledgeCard: Boolean = false) {
        val app = object : Application() {
            override fun getApplicationInfo() = base.applicationInfo
            override fun getFilesDir() = directory
            override fun getContentResolver() = base.contentResolver
            override fun getAssets() = base.assets
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(fixtureId, mode)
        }
        val now = System.currentTimeMillis()
        val first = TongjiCatalog.points[0]
        val second = TongjiCatalog.points[1]
        val math = Material(id = "math-material", title = first.title, text = "映射是两个集合之间的对应关系。", courseId = TongjiCatalog.courseId,
            chapter = first.chapter, knowledge = first.title, knowledgeId = first.id, updated = now)
        val other = Material(id = "second-material", title = second.title, text = "函数是一种特殊的映射。", courseId = TongjiCatalog.courseId,
            chapter = second.chapter, knowledge = second.title, knowledgeId = second.id, updated = now - 1000)
        val today = LocalDate.now().toEpochDay()
        val data = if (empty) StudyData() else StudyData(
            courses = listOf(Course(TongjiCatalog.courseId, "高等数学")), selected = math.id,
            materials = listOf(math, other),
            knowledgeCards = listOf(KnowledgeCard(id = "knowledge-card", sourceMaterialId = math.id,
                courseId = TongjiCatalog.courseId, title = "对应关系的判断", summary = "先找到两个集合，再判断对应关系。",
                suggestedTopicId = first.id)),
            tutoring = if (resumeKnowledgeCard) listOf(TutoringSession(id = "knowledge-session",
                materialId = math.id, courseId = math.courseId, topic = first.title, topicId = first.id,
                question = "对应关系的判断", source = math.text, boardPaused = true, boardAutoAdvance = false,
                prompts = listOf(TutoringPrompt(text = "两个集合之间建立的关系是什么？", hint = "",
                    options = listOf("对应关系", "大小关系", "不确定"), correctChoices = listOf(0),
                    steps = listOf(TeachingStep("先找出两个集合。"), TeachingStep("再看它们的对应规则。")))))) else emptyList(),
            learningIssues = listOf(LearningIssue("issue", TongjiCatalog.courseId, first.id, math.id, "为什么需要对应关系？", now)),
            mistakes = listOf(Mistake(id = "mistake", courseId = TongjiCatalog.courseId, topic = first.title, question = "这个映射为什么不是函数？", cause = "忽略唯一性")),
            plans = listOf(StudyPlan(TongjiCatalog.courseId, "复习函数", 20, 7, today - 8)),
            studyOutline = listOf(
                StudyOutline("outline-one", TongjiCatalog.courseId, first.id, first.title, "理解对应关系", listOf(math.id), 10),
                StudyOutline("outline-two", TongjiCatalog.courseId, second.id, second.title, "理解函数概念", listOf(other.id), 10)))
        runBlocking { LocalStore(app).apply { load(); update { data } } }
        rule.runOnIdle { vm = StudyModel(app); models.put("fixture", vm) }
        rule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale), LocalVisualPolicy provides VisualPolicy(reduceMotion)) {
                StudyFlowTheme(darkTheme = dark) { StudyFlowApp(vm) }
            }
        }
        rule.waitUntil(15_000) { vm.loaded || vm.fatal }
        rule.runOnIdle { assertFalse("Fixture failed to load: ${vm.message}", vm.fatal) }
        rule.waitForIdle()
        Thread.sleep(180) // Wait for the hardware-rendered frame before taking a window screenshot.
    }

    private fun nav(label: String) = rule.onNode(hasText(label) and isSelectable()).performClick()
    private fun scrollToText(text: String) {
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
    }
    private fun screenshot(name: String) {
        rule.waitForIdle()
        Thread.sleep(180)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: error("Screenshot unavailable")
        File(base.cacheDir, "design-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @After fun cleanup() {
        rule.runOnIdle { models.clear() }
        base.deleteSharedPreferences(fixtureId)
        directory.deleteRecursively()
    }

    @Test fun knowledgeCardOpensChatAndKeepsSourceAvailable() {
        launch()
        rule.runOnIdle { assertEquals("knowledge-card", vm.data.knowledgeCards.single().id) }
        rule.runOnIdle { vm.page = "资料收集" }
        rule.onNodeWithText("高等数学").performClick()
        rule.onNodeWithText("搜索知识点").performTextInput(TongjiCatalog.points.first().title)
        rule.onNode(hasText(TongjiCatalog.points.first().title) and hasClickAction() and !hasSetTextAction()).performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("对应关系的判断").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("对应关系的判断").performClick()
        rule.onNodeWithText("先找到两个集合，再判断对应关系。").assertIsDisplayed()
        rule.onNodeWithText("开始学习").assertIsDisplayed()
        rule.onNodeWithText("原文出处").performClick()
        rule.onNodeWithText("映射是两个集合之间的对应关系。").assertIsDisplayed()
        rule.onNodeWithText("返回对话").performClick()
        rule.onNodeWithText("开始学习").assertIsDisplayed()
        screenshot("knowledge-card-chat")
        rule.runOnIdle { assertTrue(vm.data.tutoring.isEmpty()) }
        rule.onNodeWithText("返回").performClick()
        rule.onNodeWithText("搜索知识点").assertIsDisplayed()
    }

    @Test fun knowledgeCardRestoresExistingConversationInDarkLargeText() {
        dark = true
        fontScale = 1.5f
        launch(resumeKnowledgeCard = true)
        rule.runOnIdle { assertEquals("knowledge-session", vm.data.tutoring.single().id) }
        rule.runOnIdle { vm.openOriginalProcess("knowledge-card") }
        rule.onNodeWithText("两个集合之间建立的关系是什么？").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("确认选择").assertIsDisplayed()
        rule.onNodeWithText("开始学习").assertDoesNotExist()
        rule.onNodeWithText("原文出处").performClick()
        rule.onNodeWithText("映射是两个集合之间的对应关系。").assertIsDisplayed()
        rule.onNodeWithText("返回对话").performClick()
        rule.runOnIdle {
            assertEquals(1, vm.data.tutoring.size)
            assertEquals("knowledge-session", vm.data.tutoring.single().id)
        }
    }

    @Test fun threeDestinationsAndTopRightProfileUseExistingRecords() {
        launch()
        rule.onAllNodes(isSelectable() and hasText("学习")).assertCountEquals(1)
        rule.onAllNodes(isSelectable() and hasText("首页")).assertCountEquals(1)
        rule.onAllNodes(isSelectable() and hasText("复习")).assertCountEquals(1)
        rule.onAllNodes(isSelectable()).assertCountEquals(3)
        val learningX = rule.onNode(isSelectable() and hasText("学习")).fetchSemanticsNode().boundsInRoot.center.x
        val homeX = rule.onNode(isSelectable() and hasText("首页")).fetchSemanticsNode().boundsInRoot.center.x
        val reviewX = rule.onNode(isSelectable() and hasText("复习")).fetchSemanticsNode().boundsInRoot.center.x
        assertTrue(learningX < homeX && homeX < reviewX)
        rule.onNode(isSelectable() and hasText("学习")).assertExists()
        rule.onNode(isSelectable() and hasText("首页")).assertExists()
        rule.onNode(isSelectable() and hasText("复习")).assertExists()
        rule.onNode(isSelectable() and hasText("资料")).assertDoesNotExist()
        rule.onNode(isSelectable() and hasText("我的")).assertDoesNotExist()
        rule.onNodeWithContentDescription("我的").performClick()
        rule.onNodeWithText("编辑资料").assertIsDisplayed()
        nav("首页")
        rule.onNodeWithText("继续学习").performScrollTo().performClick()
        rule.waitUntil { vm.tutoringTarget != null }
        rule.runOnIdle { assertEquals("math-material", vm.tutoringTarget?.materialId) }
        rule.runOnIdle { vm.closeTutoringTarget() }
        nav("学习")
        rule.onNodeWithText("高等数学").assertIsDisplayed()
        screenshot("courses")
        nav("复习")
        rule.onNodeWithText("让知识，再熟悉一点").assertIsDisplayed()
        screenshot("review")
        rule.onNodeWithContentDescription("我的").performClick()
        rule.onNodeWithText("编辑资料").assertIsDisplayed()
        rule.runOnIdle { vm.page = "资料" }
        rule.onNodeWithText("还没弄懂").assertIsDisplayed()
        rule.onNodeWithText("我的错题").assertIsDisplayed()
        screenshot("notebook")
    }

    @Test fun notebookGroupsSearchesAndResolvesExplicitQuestions() {
        launch()
        rule.runOnIdle { vm.page = "资料" }
        rule.onNodeWithText("标记已解决").performScrollTo().performClick()
        rule.waitUntil { vm.data.learningIssues.single().resolved }
        rule.onNodeWithText("查看已解决").performClick()
        rule.onNodeWithText("为什么需要对应关系？").assertExists()
        rule.onNodeWithText("已解决").assertIsNotEnabled()
        rule.onNodeWithText("我的错题").performClick()
        rule.onNodeWithText("这个映射为什么不是函数？").assertExists()
        rule.onNodeWithText("搜索问题或知识点").performTextInput("不匹配")
        rule.onNodeWithText("这个映射为什么不是函数？").assertDoesNotExist()
        rule.onNodeWithText("采集").assertDoesNotExist()
        rule.onNodeWithText("资料库").assertDoesNotExist()
    }

    @Test fun offlineDirectoryOpensPointModeAndCaptureHasExactlyThreeMethods() {
        launch()
        nav("学习")
        rule.onNodeWithText("高等数学").assertIsDisplayed()
        rule.onNodeWithText("我的学习计划").assertDoesNotExist()
        rule.onNodeWithText("第1章 函数与极限").assertDoesNotExist()
        rule.onNodeWithText("高等数学").performClick()
        rule.onNodeWithText("第1章 函数与极限").performScrollTo().performClick()
        rule.onNodeWithText("1.1 映射与函数").assertIsDisplayed()
        rule.onNodeWithText("极限的定义").assertDoesNotExist()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.onNodeWithText("第1章 函数与极限").assertIsDisplayed()
        nav("学习")
        rule.onNodeWithText("高等数学").assertIsDisplayed()
        rule.onNodeWithText("第1章 函数与极限").assertDoesNotExist()
        rule.onNodeWithText("高等数学").performClick()
        rule.onNodeWithText("第1章 函数与极限").performClick()
        rule.onNodeWithText("1.1 映射与函数").performScrollTo().performClick()
        rule.onNodeWithText("映射").assertIsDisplayed()
        rule.onNodeWithText("函数的概念").assertIsDisplayed()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.onNodeWithText("1.1 映射与函数").assertIsDisplayed()
        rule.onNodeWithText("1.1 映射与函数").performClick()
        rule.onAllNodesWithText("开始学习").onFirst().performScrollTo().performClick()
        rule.onNodeWithText("开始分步学习").assertIsDisplayed()
        rule.onNodeWithText("AI 会逐步展示讲解、公式和图示，你可以通过选项参与推导。").assertIsDisplayed()
        rule.onNodeWithText("开始分步学习").assertIsDisplayed()
        rule.onNodeWithText("先自己做").assertDoesNotExist()
        rule.onNodeWithText("学习内容或题目").assertDoesNotExist()
        rule.runOnIdle { assertEquals(2, vm.data.materials.size) }
        rule.onNodeWithText("添加自己的资料").assertDoesNotExist()
        rule.onNodeWithText("拍照").assertDoesNotExist()
        rule.onNodeWithText("录音").assertDoesNotExist()
        screenshot("capture")
    }

    @Test fun offlineTeachingDemoCoversBoardPauseAndVerificationWithoutNetwork() {
        launch(empty = true, reduceMotion = false)
        rule.onNodeWithContentDescription("更多选项").performClick()
        rule.onNodeWithText("演示分步讲题（离线）").performClick()
        rule.waitUntil { vm.demoTutoringSession != null }
        val sessionId = requireNotNull(vm.demoTutoringSession).id
        rule.onNodeWithText("函数极限").assertIsDisplayed()
        rule.onNodeWithText("读完再继续").performClick()
        rule.onNodeWithText("自动播放").assertExists()
        rule.onNodeWithText("下一步").performClick()
        rule.onNodeWithText("根据左右两侧的变化，应该怎样判断极限？").assertExists()
        rule.onNodeWithText("左右两侧趋近同一个有限值").performClick()
        rule.onNodeWithText("确认选择").performClick()
        rule.waitUntil { rule.onAllNodesWithText("掌握检验 · 1 / 3").fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle {
            assertEquals(sessionId, vm.demoTutoringSession?.id)
            assertEquals(1, vm.demoTutoringSession?.verificationStartIndex)
        }
        rule.onNodeWithText("判断函数 g(x)=2x+1 在 x=3 处的极限。").assertIsDisplayed()
    }

    @Test fun courseCollectionIsOpenedInsideTheSelectedCourse() {
        launch(empty = true)
        nav("首页")
        rule.onNodeWithText("课程").performScrollTo().performClick()
        rule.onNodeWithText("高等数学").assertIsDisplayed()
        rule.onNodeWithText("资料收集").assertDoesNotExist()
        rule.onNodeWithText("高等数学").performClick()
        rule.onNodeWithText("资料收集").performScrollTo().performClick()
        rule.onNodeWithText("文件").assertIsDisplayed()
        rule.onNodeWithText("拍照").assertIsDisplayed()
        rule.onNodeWithText("录音").assertIsDisplayed()
    }

    @Test fun independentPlanStartsScheduledLearningAndKeepsDeadline() {
        launch()
        nav("首页")
        rule.onNodeWithText("我的学习计划").performClick()
        rule.onNodeWithText("学习范围 · 全部资料").assertExists()
        rule.onNodeWithText("错题").assertDoesNotExist()
        scrollToText("已超过原计划时间，继续完成剩余内容。")
        rule.onNodeWithText("已超过原计划时间，继续完成剩余内容。").assertIsDisplayed()
        rule.onAllNodesWithText("去学习").onFirst().performScrollTo().performClick()
        rule.waitUntil { vm.tutoringTarget != null }
        rule.runOnIdle {
            assertEquals(LocalDate.now().toEpochDay() - 8, vm.data.plans.single().start)
            assertEquals(0, vm.data.topicProgress.size)
            assertTrue(vm.tutoringTarget?.planSessionId?.isNotBlank() == true)
        }
        rule.onNodeWithText("开始分步学习").assertIsDisplayed()
        rule.onNodeWithText("先自己做").assertDoesNotExist()
        rule.onNodeWithText("开始本次学习").assertDoesNotExist()
        rule.runOnIdle { vm.closeTutoringTarget() }
        screenshot("plan")
    }

    @Test fun localDocumentExtractionReadsTxtDocxPptxAndPdfInSlideOrder() {
        launch(empty = true)
        val text = File(directory, "test.txt").apply { writeText("学习资料") }
        assertEquals("学习资料", DocumentImport.extract(base, text, "txt"))
        fun archive(name: String, entries: Map<String, String>): File {
            val file = File(directory, name)
            java.util.zip.ZipOutputStream(file.outputStream()).use { zip -> entries.forEach { (path, content) ->
                zip.putNextEntry(java.util.zip.ZipEntry(path)); zip.write(content.toByteArray()); zip.closeEntry()
            } }
            return file
        }
        val docx = archive("test.docx", mapOf("word/document.xml" to "<w:document xmlns:w='urn:w'><w:p><w:r><w:t>函数与极限</w:t></w:r></w:p></w:document>"))
        assertEquals("函数与极限", DocumentImport.extract(base, docx, "docx"))
        fun slide(text: String) = "<a:root xmlns:a='urn:a'><a:p><a:r><a:t>$text</a:t></a:r></a:p></a:root>"
        val pptx = archive("test.pptx", mapOf("ppt/slides/slide10.xml" to slide("tenth"), "ppt/slides/slide2.xml" to slide("second")))
        assertEquals("second\n\ntenth", DocumentImport.extract(base, pptx, "pptx"))
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(base)
        val pdf = File(directory, "test.pdf")
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { document ->
            val page = com.tom_roush.pdfbox.pdmodel.PDPage()
            document.addPage(page)
            com.tom_roush.pdfbox.pdmodel.PDPageContentStream(document, page).use { stream ->
                stream.beginText()
                stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12f)
                stream.newLineAtOffset(30f, 700f)
                stream.showText("Calculus lesson")
                stream.endText()
            }
            document.save(pdf)
        }
        assertEquals("Calculus lesson", DocumentImport.extract(base, pdf, "pdf"))
        val source = File(base.filesDir, "media/$fixtureId.txt").apply { parentFile?.mkdirs(); writeText("通过系统文件入口导入") }
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(base, "${base.packageName}.files", source)
            rule.runOnIdle { vm.importDocument(uri) }
            rule.waitUntil(10_000) { vm.failure != null || vm.data.materials.isNotEmpty() }
            rule.runOnIdle {
                assertNull(vm.failure)
                val imported = vm.data.materials.single()
                assertEquals("通过系统文件入口导入", imported.text)
                assertEquals(TongjiCatalog.courseId, imported.courseId)
                assertEquals("document", imported.media.single().type)
                assertTrue(vm.mediaFile(imported.media.single().file)?.isFile == true)
            }
        } finally { source.delete() }
    }
}
