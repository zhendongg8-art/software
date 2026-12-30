@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.example.studyflow

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val reviewTabs = listOf("错题本", "掌握度", "复习出题")
private fun date(time: Long) = SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA).format(Date(time))
internal fun simpleStatus(value: String): String = when (value) {
    "已撤销" -> "已删"
    "参考后本次回答有依据", "本次验证有依据", "已有一次独立验证", "已验证巩固" -> "已练习"
    else -> "待学"
}

@Composable
internal fun AiUsageDialog(records: List<AiUsageRecord>, backoffSeconds: Long, budget: Int, close: () -> Unit) {
    val summary = remember(records) { AiUsage.summarize(records, java.time.LocalDate.now()) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.ai_usage_title)) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (records.isEmpty()) Text(stringResource(R.string.ai_usage_empty))
                else {
                    Text(stringResource(R.string.ai_usage_today, summary.todayRequests, summary.todayTokens) +
                        if (summary.todayEstimated > 0) stringResource(R.string.ai_usage_today_estimated, summary.todayEstimated) else "")
                    if (budget > 0) Text(stringResource(R.string.ai_usage_budget, budget, budget * 4 / 5))
                    Text(stringResource(R.string.ai_usage_week, summary.weekRequests, summary.weekTokens))
                    summary.operations.forEach { (name, count, tokens) ->
                        Text(stringResource(R.string.ai_usage_operation, name, count, tokens), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (backoffSeconds > 0) Text(stringResource(R.string.ai_usage_backoff, backoffSeconds))
                Text(stringResource(R.string.ai_usage_footer),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { StudyTextButton(onClick = close) { Text(stringResource(R.string.action_close)) } }
    )
}

@Composable
internal fun AiPerformanceDialog(samples: List<AiPerformanceSample>, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("AI 性能诊断") },
        text = {
            if (samples.isEmpty()) Text("尚无记录。诊断只保存首字耗时、网络总耗时、解析耗时、本地保存耗时、字符数和错误类别，不保存材料正文或密钥。")
            else Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("仅保留最近 100 条耗时和错误类别，不记录学习正文或密钥。")
                samples.takeLast(30).asReversed().forEach { sample ->
                    Text(buildString {
                        append(sample.operation).append(" · 网络 ").append(sample.networkMs).append(" ms")
                        append(" · 首字 ").append(if (sample.firstByteMs == 0L) "无" else "${sample.firstByteMs} ms")
                        append(" · 解析 ").append(sample.parseMs).append(" ms")
                        if (sample.persistMs > 0) append(" · 保存 ").append(sample.persistMs).append(" ms")
                        if (sample.failureCode.isNotBlank()) append(" · ").append(sample.failureCode)
                    }, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { StudyTextButton(onClick = close) { Text("关闭") } }
    )
}

@Composable
fun StudyFlowApp(vm: StudyModel) {
    StudyBackdropScene { StudyFlowContent(vm) }
}

@Composable private fun StudyFlowContent(vm: StudyModel) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var photoKnowledge by remember { mutableStateOf<Material?>(null) }
    var tutoringMaterialId by remember { mutableStateOf<String?>(null) }
    var tutoringDemoSessionId by rememberSaveable { mutableStateOf("") }
    var showAiPerformance by rememberSaveable { mutableStateOf(false) }
    var showAiUsage by rememberSaveable { mutableStateOf(false) }
    var showBackup by rememberSaveable { mutableStateOf(false) }
    var backupPassphrase by remember { mutableStateOf("") }
    var source by remember { mutableStateOf<Pair<String, String>?>(null) }
    var reference by remember { mutableStateOf<SourceRef?>(null) }
    var readerId by remember { mutableStateOf<String?>(null) }
    var readerFocus by remember { mutableStateOf<SourceRef?>(null) }
    LaunchedEffect(vm.handoffFocus) {
        vm.handoffFocus?.let { ref ->
            readerId = ref.materialId
            readerFocus = ref
            vm.clearHandoffFocus()
        }
    }
    var deleting by remember { mutableStateOf<Material?>(null) }
    var capture by rememberSaveable { mutableStateOf("") }
    var captureSheet by rememberSaveable { mutableStateOf(false) }
    var overflow by remember { mutableStateOf(false) }
    var materialOverflow by remember { mutableStateOf(false) }
    var photoPath by rememberSaveable { mutableStateOf("") }
    var draftCourse by rememberSaveable { mutableStateOf("") }
    var draftChapter by rememberSaveable { mutableStateOf("") }
    val activeMaterial = vm.material?.takeIf { vm.page == "材料" && it.text.isNotBlank() && vm.detectInterruptions }?.id
    LaunchedEffect(activeMaterial) {
        vm.observeLearning(activeMaterial)
    }
    val learningUnobstructed = activeMaterial != null && capture.isEmpty() && !captureSheet &&
        source == null && reference == null && deleting == null && vm.busy.isBlank()
    LaunchedEffect(activeMaterial, learningUnobstructed) {
        if (learningUnobstructed) {
            vm.readingActivity()
            while (true) { delay(5_000); vm.checkLearningPause() }
        }
    }
    LaunchedEffect(vm.loaded) { if (vm.loaded) while (true) { vm.refreshToday(); delay(30_000) } }
    LaunchedEffect(draftCourse, draftChapter) { vm.captureCourse = draftCourse.ifBlank { TongjiCatalog.courseId }; vm.captureChapter = draftChapter }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importDocument) }
    val backupExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) vm.inform("已取消导出。") else vm.exportBackup(backupPassphrase.toCharArray(), uri)
    }
    val backupImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) vm.inform("已取消读取。") else vm.previewBackup(backupPassphrase.toCharArray(), uri)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::importImage) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = File(photoPath)
        if (ok && photoPath.isNotBlank()) vm.acceptPhoto(file) else if (photoPath.isNotBlank()) file.delete()
        photoPath = ""
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) capture = "audio" else vm.inform("未获得麦克风权限。其他输入方式仍可使用，可在系统设置中修改权限。")
    }
    LaunchedEffect(vm.message) { if (vm.message.isNotBlank()) { val message = vm.message; vm.inform(""); snackbar.showSnackbar(message) } }
    val nestedCatalog = vm.page == "我的课程" && vm.catalogLevel != "course"
    BackHandler(vm.page !in mainDestinations || nestedCatalog) { vm.navigateBack() }
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = { TopAppBar(title = { Text(when {
                vm.page in reviewTabs -> "复习 · ${when (vm.page) { "错题本" -> "错题"; "掌握度" -> "学习进度"; "复习出题" -> "出题"; else -> "计划" }}"
                vm.page == "学习" || vm.page == "首页" -> "StudyFlow"
                vm.page == "我的课程" -> when (vm.catalogLevel) {
                    "chapter" -> "高等数学 · 章节"
                    "collection" -> "资料收集"
                    "section" -> TongjiCatalog.chapters.firstOrNull { it.id == vm.catalogChapterId }?.title ?: "课程小节"
                    "knowledge" -> TongjiCatalog.chapters.firstOrNull { it.id == vm.catalogChapterId }?.sections
                        ?.firstOrNull { it.id == vm.catalogSectionId }?.title ?: "课程知识点"
                    else -> "课程学习"
                }
                vm.page == "资料" || vm.page == "本地资料" -> "本地资料"
                vm.page == "资料收集" -> "资料收集"
                vm.page == "归纳进程" -> "归纳进程"
                vm.page == "计划总览" -> "学习计划"
                vm.page == "课程详情" -> "课程学习"
                vm.page == "复习" -> "复习"
                vm.page == "我的" -> "我的"
                vm.page == "设置" -> "设置"
                vm.page == "模型设置" -> "模型设置"
                vm.page == "记录" -> "学习记录"
                else -> "StudyFlow"
            }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    if (vm.page !in mainDestinations || nestedCatalog) {
                        IconButton(onClick = vm::navigateBack) { StudyIcon(StudySymbol.Back, "返回") }
                    }
                },
                actions = {
                    
                    if (vm.page == "学习" || vm.page == "首页") {
                        IconButton(onClick = { vm.page = "资料" }) { StudyIcon(StudySymbol.Search, "搜索错题和问题") }
                    }
                    if (vm.page in mainDestinations || vm.page == "复习") {
                        Box {
                            IconButton(onClick = { overflow = true }) { StudyIcon(StudySymbol.More, "更多选项") }
                            DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                                DropdownMenuItem(text = { Text("学习记录") }, leadingIcon = { StudyIcon(StudySymbol.History) }, onClick = { overflow = false; vm.page = "记录" })
                                DropdownMenuItem(text = { Text("AI 性能诊断") }, onClick = { overflow = false; showAiPerformance = true })
                                DropdownMenuItem(text = { Text(stringResource(R.string.ai_usage_title)) }, onClick = { overflow = false; showAiUsage = true })
                                DropdownMenuItem(text = { Text(stringResource(R.string.backup_title)) }, onClick = { overflow = false; showBackup = true })
                                if (vm.isDebugBuild) DropdownMenuItem(text = { Text("演示分步讲题（离线）") }, onClick = {
                                    overflow = false
                                    tutoringDemoSessionId = vm.startOfflineTutoringDemo()
                                })
                            }
                        }
                    }
                    if (vm.page != "我的" && vm.page !in listOf("设置", "模型设置")) {
                        IconButton(onClick = { overflow = false; vm.page = "我的" }) {
                            StudyIcon(StudySymbol.Person, "我的")
                        }
                    }
                }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface)) },
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (vm.loaded && !vm.fatal) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .97f), tonalElevation = 0.dp) {
                        listOf("学习" to StudySymbol.Book, "首页" to StudySymbol.Home,
                            "复习" to StudySymbol.Review).forEach { (page, icon) ->
                            val selected = vm.page == page || (page == "首页" && vm.page == "学习") ||
                                (page == "学习" && vm.page in setOf("我的课程", "课程详情", "计划总览")) ||
                                (page == "复习" && vm.page in reviewTabs)
                            NavigationBarItem(selected = selected,
                                onClick = {
                                    vm.page = if (page == "学习") "我的课程" else page
                                }, icon = { StudyIcon(icon) }, label = {
                                    Text(page)
                                })
                        }
                    }
                }
            }
        ) { inset ->
            Column(Modifier.fillMaxSize().padding(inset), horizontalAlignment = Alignment.CenterHorizontally) {
                if (learningUnobstructed && readerId == null) {
                    InterruptionPrompt(vm) {
                        vm.material?.let { material -> vm.openTutoringTarget(material.id, DailyLearning.topicId(material),
                            initialQuestion = "请根据当前学习资料，用分步方式帮我继续理解。") }
                    }
                }
                vm.failure?.let { detail ->
                    Surface(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${vm.failedAction}未完成", fontWeight = FontWeight.Medium)
                            Text(detail, style = MaterialTheme.typography.bodyMedium)
                            Row {
                                if (detail.contains("401") || detail.contains("403") || detail.contains("API Key") || detail.contains("密钥")) {
                                StudyTextButton(onClick = { vm.page = "模型设置" }) { Text("打开模型设置") }
                                }
                                StudyTextButton(onClick = vm::dismissFailure) { Text("关闭提示") }
                            }
                        }
                    }
                }
                if (vm.busy.isNotBlank() || vm.knowledgeSearchStatus.stage != KnowledgeSearchStage.Idle) Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val search = vm.knowledgeSearchStatus
                    val status = when (search.stage) {
                        KnowledgeSearchStage.Searching -> "正在联网搜索 · 已等待 ${search.elapsedSeconds} 秒"
                        KnowledgeSearchStage.Summarizing -> "搜索内容已保存，正在后台整理 · 已等待 ${search.elapsedSeconds} 秒"
                        KnowledgeSearchStage.Retrying -> "正在整理已保存内容 · 已等待 ${search.elapsedSeconds} 秒"
                        KnowledgeSearchStage.SavedNeedsRetry -> "搜索内容已保存，等待整理知识点"
                        KnowledgeSearchStage.Idle -> vm.busy
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(status, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        if (search.stage == KnowledgeSearchStage.Searching || search.stage == KnowledgeSearchStage.Summarizing)
                            StudyTextButton(onClick = vm::cancelKnowledgeSearch) { Text("停止") }
                    }
                    if (search.stage != KnowledgeSearchStage.SavedNeedsRetry) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else StudyTextButton(onClick = { vm.retryKnowledgeSummarization(search.materialId, search.topicId) }) { Text("重新整理知识点") }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                when {
                    vm.fatal -> Column(Modifier.padding(24.dp)) { Text("数据暂时无法读取", style = MaterialTheme.typography.titleLarge); Text("请勿清除应用数据。原文件未覆盖，可重新尝试读取。"); StudyButton(onClick = vm::load) { Text("重新读取") } }
                    !vm.loaded -> CircularProgressIndicator(Modifier.padding(40.dp))
                    vm.page == "我的" -> MyScreen(vm, onSettings = { vm.page = "设置" }, onRecords = { vm.page = "记录" })
                    vm.page == "设置" -> SettingsHubScreen(vm, onModel = { vm.page = "模型设置" })
                    vm.page == "模型设置" -> ModelSettingsScreen(vm, onTest = vm::testConnection)
                    vm.page == "复习目录" -> TongjiCourseScreen(vm, capture = { _, _ -> vm.inform("请从学习课程中收集资料。") }, purpose = "review")
                    vm.page == "复习计划" -> ReviewPlanScreen(vm)
                    vm.page == "资料收集" -> CollectionScreen(vm, onOpenOriginal = { vm.openOriginalProcess(it) })
                    vm.page == "归纳进程" -> OriginalProcessScreen(vm, vm.selectedKnowledgeCardId)
                    vm.page == "资料" || vm.page == "本地资料" -> LibraryScreen(vm) {
                        draftCourse = ""; draftChapter = ""; vm.captureKnowledge = ""; vm.wholeCourseCapture = false; captureSheet = true
                    }
                    vm.page in setOf("计划总览", "学习计划") -> LearningPlanScreen(vm)
                    vm.page in setOf("我的课程", "课程详情") -> TongjiCourseScreen(vm) { course, chapter ->
                        draftCourse = course
                        draftChapter = chapter
                        vm.captureCourse = course; vm.captureChapter = chapter; vm.wholeCourseCapture = false
                        captureSheet = true
                    }
                    vm.page in setOf("错题本", "掌握度", "复习出题", "学习计划") -> CourseReviewScreen(vm, vm.reviewCourseId, vm.page)
                    vm.page == "记录" || vm.page == "历史记录" -> RecordsScreen(vm, { deleting = it })
                    vm.page == "复习" -> ReviewHomeScreen(vm)
                    vm.page == "学习" || vm.page == "首页" -> DashboardScreen(vm) {
                        draftCourse = ""; draftChapter = ""; vm.captureKnowledge = ""; vm.wholeCourseCapture = false; captureSheet = true
                    }
                    vm.page == "材料" -> run {
                        val m = vm.material
                        if (m == null) {
                            LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                item { Text("找不到这份材料", style = MaterialTheme.typography.titleMedium) }
                                item { StudyTextButton(onClick = { vm.page = "学习" }) { Text("返回学习") } }
                            }
                        } else {
                            Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                                if (m.courseId == TongjiCatalog.courseId && m.text.isNotBlank() && vm.data.knowledgeCards.none { it.sourceMaterialId == m.id }) {
                                    StudyButton(onClick = { vm.buildCardsFromMaterial(m.id) }, enabled = vm.busy.isBlank(), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                                        Text("收集完毕 · 构建知识点")
                                    }
                                } else if (m.courseId == TongjiCatalog.courseId && vm.data.knowledgeCards.any { it.sourceMaterialId == m.id && !it.confirmed }) {
                                    StudyButton(onClick = { vm.page = "资料收集" }, enabled = vm.busy.isBlank(), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                                        Text("查看已构建的知识点")
                                    }
                                }
                                MaterialStudyPane(vm, m, back = null) { tutoringMaterialId = m.id }
                            }
                        }
                    }
                }
            }
        }
    }
    vm.speechDraft?.let { speech -> SpeechReviewDialog(speech, vm) }
    reference?.let { ref -> SourceDialog(ref, vm, { reference = null }) {
        reference = null; readerId = ref.materialId; readerFocus = ref
    } }
    readerId?.let { id ->
        val m = vm.data.materials.find { it.id == id }
        if (m != null) ParagraphReader(m, vm, readerFocus, { readerId = null }) { ref ->
            readerId = null
            vm.openTutoringTarget(id, DailyLearning.topicId(m),
                initialQuestion = "请结合这段原文进行分步讲解：\n${ref.text}")
        }
    }
    photoKnowledge?.let { m -> PhotoKnowledgeDialog(m, vm) { photoKnowledge = null } }
    tutoringMaterialId?.let { id ->
        vm.data.materials.firstOrNull { it.id == id }?.let { m -> TutoringDialog(vm, m) { tutoringMaterialId = null } }
    }
    tutoringDemoSessionId.takeIf(String::isNotBlank)?.let { id ->
        TutoringDialog(vm, DemoTeachingFixture.material, initialSessionId = id) {
            vm.closeOfflineTutoringDemo()
            tutoringDemoSessionId = ""
        }
    }
    if (showAiPerformance) AiPerformanceDialog(vm.aiPerformanceSamples) { showAiPerformance = false }
    if (showAiUsage) AiUsageDialog(vm.aiUsageRecords, vm.modelBackoffSeconds(), vm.settings.dailyTokenBudget) { showAiUsage = false }
    if (showBackup) {
        val preview = vm.backupPreview
        AlertDialog(
            onDismissRequest = { showBackup = false; backupPassphrase = ""; vm.dismissBackupPreview() },
            title = { Text(stringResource(R.string.backup_title)) },
            text = {
                Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.backup_intro),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(backupPassphrase, { backupPassphrase = it }, label = { Text(stringResource(R.string.backup_passphrase_label)) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyButton(enabled = backupPassphrase.length >= 8 && vm.busy.isBlank(),
                            onClick = { backupExport.launch("studyflow-backup.json") }) { Text(stringResource(R.string.backup_export)) }
                        StudyOutlinedButton(enabled = backupPassphrase.length >= 8 && vm.busy.isBlank(),
                            onClick = { backupImport.launch(arrayOf("application/octet-stream", "application/json", "*/*")) }) { Text(stringResource(R.string.backup_read)) }
                    }
                    if (preview != null) {
                        Text(stringResource(R.string.backup_preview_summary, preview.courses, preview.materials,
                            preview.newMaterials, preview.cards, preview.tutoring, preview.mistakes))
                        if (vm.pendingAttachmentCount > 0) Text(stringResource(R.string.backup_pending_attachments, vm.pendingAttachmentCount))
                        if (preview.missingAttachments > 0) Text(stringResource(R.string.backup_missing_attachments, preview.missingAttachments),
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                if (preview != null) StudyTextButton(enabled = vm.busy.isBlank(), onClick = { vm.applyBackupPreview() }) { Text(stringResource(R.string.backup_apply)) }
                else StudyTextButton(onClick = { showBackup = false; backupPassphrase = "" }) { Text(stringResource(R.string.action_close)) }
            },
            dismissButton = {
                if (preview != null) StudyTextButton(onClick = { vm.dismissBackupPreview() }) { Text(stringResource(R.string.backup_dismiss)) }
            }
        )
    }
    vm.tutoringTarget?.let { target ->
        val material = vm.data.materials.firstOrNull { it.id == target.materialId }
        if (material == null) {
            StudyPanel("课程学习", close = vm::closeTutoringTarget) {
                item { Text("找不到这份学习资料，可能已经被移除。") }
            }
        } else {
            TutoringDialog(vm, material, target = target) {
                vm.closeQueueSession(target)
            }
        }
    }
    source?.let { (title, body) -> ModalBottomSheet(onDismissRequest = { source = null }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 580.dp).verticalScroll(rememberScrollState()).padding(24.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge); Spacer(Modifier.height(18.dp)); SelectionContainer { Text(body) }; Spacer(Modifier.height(24.dp))
        }
    } }
    deleting?.let { m -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.delete_material_title)) }, text = { Text(stringResource(R.string.delete_material_body, m.title)) },
        confirmButton = { StudyTextButton(onClick = { deleting = null; vm.deleteMaterial(m.id) }) { Text(stringResource(R.string.delete_material_confirm)) } }, dismissButton = { StudyTextButton(onClick = { deleting = null }) { Text(stringResource(R.string.delete_material_keep)) } }) }
    vm.pendingDocument?.let {
        AlertDialog(onDismissRequest = vm::dismissDocument, title = { Text("提取旧版 PPT 正文") },
            text = { Text("将把这份 PPT 文件上传到账号服务器提取正文，最大 5 MB。") },
            confirmButton = { StudyTextButton(onClick = vm::confirmPptImport) { Text("上传并提取") } },
            dismissButton = { StudyTextButton(onClick = vm::dismissDocument) { Text("取消") } })
    }
    when (capture) {
        "text" -> ModalBottomSheet(onDismissRequest = { capture = "" }) {
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (vm.page == "材料" && vm.material?.let { it.text.isBlank() && it.media.isNotEmpty() } == true) "补充材料文字" else "添加文字材料", style = MaterialTheme.typography.titleLarge)
                if (vm.busy.isNotBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedTextField(value = vm.draft, onValueChange = vm::updateDraft, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("粘贴或输入学习材料…") }, enabled = vm.busy.isBlank(), minLines = 5, maxLines = 12)
                if (!(vm.page == "材料" && vm.material?.let { it.text.isBlank() && it.media.isNotEmpty() } == true)) {
                    CourseChoice(vm.data.courses, draftCourse, { draftCourse = it; draftChapter = "" }, "保存到课程")
                    if (draftChapter.isNotBlank()) Text("章节：$draftChapter", style = MaterialTheme.typography.labelSmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudyOutlinedButton(modifier = Modifier.weight(1f), enabled = vm.draft.isNotBlank() && vm.busy.isBlank(), onClick = { vm.saveDraft(draftCourse, draftChapter) { capture = "" } }) { Text("仅保存") }
                    StudyButton(modifier = Modifier.weight(1f), enabled = vm.draft.isNotBlank() && vm.busy.isBlank(), onClick = {
                        vm.saveDraft(draftCourse, draftChapter) { id -> capture = ""; vm.buildCardsFromMaterial(id) }
                    }) { Text("保存并整理成卡片") }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        "photo" -> AlertDialog(onDismissRequest = { capture = "" }, title = { Text("添加图片材料") }, text = { Text("照片会保存在本机。") },
            confirmButton = { StudyTextButton(onClick = {
                capture = ""
                val file = File(vm.mediaDir, "${newId()}.jpg"); photoPath = file.path
                try { camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file)) }
                catch (_: Exception) { file.delete(); photoPath = ""; vm.inform("没有可用相机，请从相册选择图片。") }
            }) { Text("拍照") } }, dismissButton = { StudyTextButton(onClick = { capture = ""; picker.launch("image/*") }) { Text("从相册选择") } })
        "ink" -> InkDialog(vm) { capture = "" }
        "audio" -> AudioDialog(vm) { capture = "" }
    }
    if (captureSheet) ModalBottomSheet(onDismissRequest = { captureSheet = false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("添加材料", style = MaterialTheme.typography.titleLarge)
            listOf("文件" to "PDF、DOCX、TXT、PPT、PPTX", "拍照" to "拍摄或从相册选择", "录音" to "录下课堂或自己的讲解").forEachIndexed { index, (title, detail) ->
                ListItem(headlineContent = { Text(title) }, supportingContent = { Text(detail) }, leadingContent = { StudyIcon(listOf(StudySymbol.Text, StudySymbol.Photo, StudySymbol.Audio)[index]) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = vm.busy.isBlank()) {
                        captureSheet = false
                        when (title) {
                            "文件" -> documentPicker.launch(arrayOf("application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/plain", "application/vnd.ms-powerpoint", "application/vnd.openxmlformats-officedocument.presentationml.presentation"))
                            "拍照" -> capture = "photo"
                            else -> microphone.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    })
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable private fun SectionLabel(text: String) { Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge) }
@Composable private fun MyScreen(vm: StudyModel, onSettings: () -> Unit, onRecords: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var accountOpen by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            StudyInfoCard(Modifier.fillMaxWidth(), featured = true) {
                DesignIcon(StudySymbol.Person)
                Text(vm.nickname.ifBlank { "我的学习" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                if (vm.profileInfo.isNotBlank()) Text(vm.profileInfo, style = MaterialTheme.typography.bodyMedium)
                else Text("保持好奇，按自己的节奏成长。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudyButton(onClick = { editing = true }) { Text("编辑资料") }
                    StudyOutlinedButton(onClick = onSettings) { Text("设置") }
                }
            }
        }
        item { DesignLink("账号", vm.account?.accountId ?: "登录或注册同步账号", StudySymbol.Person) { accountOpen = true } }
        item { DesignLink("API Key 设置", "管理模型连接", StudySymbol.Cloud, onSettings) }
    }
    if (editing) {
        var name by remember(vm.nickname) { mutableStateOf(vm.nickname) }
        var info by remember(vm.profileInfo) { mutableStateOf(vm.profileInfo) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text("个人资料") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("昵称") }, singleLine = true)
                OutlinedTextField(info, { info = it.take(240) }, label = { Text("个人信息") }, minLines = 2, maxLines = 4)
            }
        }, confirmButton = { TextButton(onClick = { vm.saveProfile(name, info); editing = false }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } })
    }
    if (accountOpen) AccountDialog(vm, onDismiss = { accountOpen = false })
}

@Composable private fun AccountDialog(vm: StudyModel, onDismiss: () -> Unit) {
    var endpoint by rememberSaveable { mutableStateOf("https://studyflow.app") }
    var identifier by rememberSaveable { mutableStateOf(vm.account?.identifier.orEmpty()) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var registering by rememberSaveable { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (vm.account != null) "当前账号" else "账号") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (vm.account != null) {
                Text(vm.account?.accountId.orEmpty())
                Text("已连接账号，可退出登录。")
            } else {
                Text("账号服务地址")
                OutlinedTextField(endpoint, { endpoint = it }, label = { Text("HTTPS 地址") }, singleLine = true)
                OutlinedTextField(identifier, { identifier = it }, label = { Text("用户名") }, singleLine = true)
                if (registering) OutlinedTextField(email, { email = it }, label = { Text("邮箱") }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text("密码") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                StudyTextButton(onClick = { registering = !registering }) { Text(if (registering) "已有账号？登录" else "没有账号？注册") }
            }
        }
    }, confirmButton = {
        if (vm.account != null) TextButton(onClick = {
            val session = vm.account
            if (session != null) vm.revokeDevice(session.sessionId)
            onDismiss()
        }) { Text("退出登录") }
        else TextButton(enabled = identifier.isNotBlank() && password.isNotBlank() && (!registering || email.isNotBlank()), onClick = {
            vm.signIn(endpoint, identifier, password, email.takeIf { registering }); onDismiss()
        }) { Text(if (registering) "注册并登录" else "登录") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable private fun SettingsHubScreen(vm: StudyModel, onModel: () -> Unit) {
    Column(Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PageIntro("打造适合你的学习空间", "管理连接、提醒与本机资料")
        DesignLink("模型设置", "配置联网整理与图片识别", StudySymbol.Cloud, onModel)
        StudyInfoCard(Modifier.fillMaxWidth()) { SettingsFold("学习提醒") { InterruptionSettings(vm) } }
        StudyInfoCard(Modifier.fillMaxWidth()) { SettingsFold("存储与隐私") {
            Text("材料与学习记录保存在本设备。联网整理时会将当前章节资料发送给已配置的模型。",
                style = MaterialTheme.typography.bodyMedium)
        } }
    }
}

@Composable private fun ModelSettingsScreen(vm: StudyModel, onTest: () -> Unit) {
    var endpoint by rememberSaveable(vm.settings.endpoint) { mutableStateOf(vm.settings.endpoint) }
    var model by rememberSaveable(vm.settings.textModel) { mutableStateOf(vm.settings.textModel) }
    var vision by rememberSaveable(vm.settings.visionModel) { mutableStateOf(vm.settings.visionModel) }
    var budget by rememberSaveable(vm.settings.dailyTokenBudget) { mutableStateOf(vm.settings.dailyTokenBudget.toString()) }
    var key by remember { mutableStateOf("") }
    Column(Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (vm.account != null) {
            Text("联网整理使用当前已连接的模型服务。", style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(if (vm.hasKey) "已内置按量付费密钥，打开 App 即可直接联网整理，无需填写。如需用自己的密钥，请在下方替换（sk- 开头）。北京地域服务地址：${AiSettings.STANDARD_ENDPOINT}；新加坡地域：${AiSettings.INTERNATIONAL_ENDPOINT}。Coding Plan（sk-sp-）密钥不支持在本应用中调用模型或联网搜索。"
                else "当前没有可用密钥：请在下方填写自己的按量付费密钥（sk- 开头），或登录账号使用账号服务的模型通道。北京地域服务地址：${AiSettings.STANDARD_ENDPOINT}；新加坡地域：${AiSettings.INTERNATIONAL_ENDPOINT}。Coding Plan（sk-sp-）密钥不支持在本应用中调用模型或联网搜索。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(endpoint, { endpoint = it }, label = { Text("服务地址（HTTPS）") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(model, { model = it }, label = { Text("文本模型") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(vision, { vision = it }, label = { Text("视觉模型") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(key, { key = it }, label = { Text(if (vm.hasCustomKey) "替换 API Key" else "自定义 API Key（留空用内置）") },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Text(if (vm.hasCustomKey) "已使用你保存的密钥（仅保存在本设备）"
                else if (vm.hasKey) "当前使用内置密钥，可直接联网整理。" else "尚未配置密钥，联网整理与图片识别暂不可用。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyButton(enabled = vm.busy.isBlank(), onClick = { vm.saveSettings(AiSettings(endpoint, model, vision), key); key = "" }) { Text("保存") }
                StudyOutlinedButton(enabled = vm.busy.isBlank() && (vm.hasKey || key.isNotBlank()), onClick = onTest) { Text("检测模型") }
            }
            if (vm.hasCustomKey) StudyTextButton(enabled = vm.busy.isBlank(), onClick = vm::clearKey) {
                Text(if (vm.hasKey) "移除自定义密钥（恢复内置）" else "移除自定义密钥")
            }
        }
        val todayTokens = remember(vm.aiUsageRecords) { AiUsage.summarize(vm.aiUsageRecords, java.time.LocalDate.now()).todayTokens }
        Text(stringResource(R.string.budget_today_used, todayTokens),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(budget, { budget = it.filter(Char::isDigit).take(9) }, label = { Text(stringResource(R.string.budget_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
            StudyOutlinedButton(enabled = vm.busy.isBlank(), onClick = {
                vm.saveSettings(vm.settings.copy(dailyTokenBudget = budget.toIntOrNull() ?: vm.settings.dailyTokenBudget), "")
            }) { Text(stringResource(R.string.budget_save)) }
        }
        if (vm.busy.isNotBlank()) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(vm.busy) }
    }
}

@Composable private fun MaterialRow(m: Material, vm: StudyModel, modifier: Modifier = Modifier, featured: Boolean = false) {
    StudyInfoCard(modifier.fillMaxWidth().heightIn(min = if (featured) 152.dp else 132.dp), onClick = { vm.select(m.id) }, featured = featured) {
        if (featured) Text("最近学习", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(m.title, Modifier.weight(1f), style = if (featured) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            StudyIcon(StudySymbol.Arrow)
        }
        Text(m.text.take(90).ifBlank { "${m.media.size} 份原始素材" }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
        Text("${date(m.updated)} · ${vm.data.courses.find { it.id == m.courseId }?.name ?: "收集箱"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable private fun CourseChoice(courses: List<Course>, value: String, choose: (String) -> Unit, label: String = "课程") {
    var expanded by remember { mutableStateOf(false) }
    Box { StudyTextButton(onClick = { expanded = true }) { Text("$label：${courses.find { it.id == value }?.name ?: "收集箱"} ▾") }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem(text = { Text("未分类") }, onClick = { choose(""); expanded = false })
            courses.forEach { c -> DropdownMenuItem(text = { Text(c.name) }, onClick = { choose(c.id); expanded = false }) }
        }
    }
}
@Composable private fun RecordsScreen(vm: StudyModel, delete: (Material) -> Unit) {
    var filter by rememberSaveable { mutableStateOf("全部") }
    var purging by remember { mutableStateOf<Material?>(null) }
    val materials = vm.data.materials.sortedByDescending { it.updated }
    val visible = if (filter == "显示中") materials.filterNot(Material::archived) else materials
    val recycled = vm.data.deletedMaterials.sortedByDescending { it.deletedAt }
    LaunchedEffect(Unit) { vm.purgeExpiredRecycleBin() }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("学习记录", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("全部", "显示中").forEach { value ->
                    FilterChip(selected = filter == value, onClick = { filter = value }, label = { Text(value) })
                }
            }
        }
        if (visible.isEmpty()) item { Text("还没有保存的学习资料。") }
        items(visible, key = Material::id) { material ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MaterialRow(material, vm)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    StudyTextButton(enabled = vm.busy.isBlank(), onClick = { vm.archive(material.id, !material.archived) }) {
                        Text(if (material.archived) "恢复显示" else "收起资料")
                    }
                    StudyTextButton(enabled = vm.busy.isBlank(), onClick = { delete(material) }) { Text("删除") }
                }
            }
        }
        if (recycled.isNotEmpty()) {
            item {
                Text(stringResource(R.string.recycle_bin_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.recycle_bin_intro),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(recycled, key = Material::id) { material ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(material.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("删除于 ${date(material.deletedAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        StudyTextButton(enabled = vm.busy.isBlank(), onClick = { vm.restoreMaterial(material.id) }) { Text(stringResource(R.string.recycle_bin_restore)) }
                        StudyTextButton(enabled = vm.busy.isBlank(), onClick = { purging = material }) { Text(stringResource(R.string.recycle_bin_purge)) }
                    }
                }
            }
        }
    }
    purging?.let { material -> AlertDialog(onDismissRequest = { purging = null }, title = { Text(stringResource(R.string.purge_material_title)) },
        text = { Text(stringResource(R.string.purge_material_body, material.title)) },
        confirmButton = { StudyTextButton(onClick = { purging = null; vm.purgeMaterial(material.id) }) { Text(stringResource(R.string.recycle_bin_purge)) } },
        dismissButton = { StudyTextButton(onClick = { purging = null }) { Text(stringResource(R.string.action_cancel)) } }) }
}

@Composable private fun ReviewHomeScreen(vm: StudyModel) {
    val queue = TodayFlowQueue.build(vm.data, vm.learningDate, "review")
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            StudyInfoCard(Modifier.fillMaxWidth(), featured = true) {
                Text("让知识，再熟悉一点", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("今日安排 · ${queue.size} 项", color = MaterialTheme.colorScheme.onSurfaceVariant)
                StudyButton(modifier = Modifier.fillMaxWidth(), enabled = queue.isNotEmpty(), onClick = { vm.startQueue("review") }) { Text("开始复习") }
            }
        }
        item { DesignLink("复习计划", "独立安排复习时长和每日任务", StudySymbol.History) { vm.page = "复习计划" } }
        item { Text("按课程复习", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        if (vm.data.courses.isEmpty()) item {
            DesignLink("还没有复习内容", "先添加课程资料，再逐步积累复习记录", StudySymbol.Book) { vm.page = "我的课程" }
        }
        items(vm.data.courses, key = { it.id }) { course ->
            val count = Review.topics(vm.data, course.id).size
            StudyInfoCard(Modifier.fillMaxWidth(), onClick = { vm.resetCourseCatalog(); vm.page = "复习目录" }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(course.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    StudyIcon(StudySymbol.Arrow)
                }
                Text("$count 个知识点", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable private fun SettingsFold(title: String, summary: String? = null, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { expanded = !expanded }.padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StudyIcon(if (expanded) StudySymbol.Collapse else StudySymbol.Expand, if (expanded) "收起$title" else "展开$title")
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        HorizontalDivider()
    }
}

@Composable
internal fun InterruptionPrompt(vm: StudyModel, help: () -> Unit) {
    val record = vm.interruption ?: return
    if (!vm.detectInterruptions || vm.busy.isNotBlank()) return
    Surface(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(12.dp)) {
            Text("要不要继续分步学习？", style = MaterialTheme.typography.titleSmall)
            Text(record.signals.joinToString(" · ") { it.label }, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                StudyTextButton(onClick = { vm.respondToInterruption(InterruptionResponse.HELP); help() }) { Text("开始学习") }
                StudyTextButton(onClick = { vm.respondToInterruption(InterruptionResponse.SKIPPED) }) { Text("继续学习") }
                StudyTextButton(onClick = { vm.respondToInterruption(InterruptionResponse.INCORRECT) }) { Text("误判") }
            }
        }
    }
}

@Composable
private fun InterruptionSettings(vm: StudyModel) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("自动提示学习支持", Modifier.weight(1f))
        Switch(checked = vm.detectInterruptions, onCheckedChange = vm::setInterruptionDetection)
    }
    Text("根据阅读与作答操作提示学习支持。")
    if (vm.data.interruptions.isNotEmpty()) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        var clear by remember { mutableStateOf(false) }
        Row {
            StudyTextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起提示记录" else "查看提示记录") }
            StudyTextButton(onClick = { clear = true }) { Text("清空提示记录") }
        }
        if (expanded) vm.data.interruptions.asReversed().forEach { record ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${date(record.at)} · ${record.response.label}")
                    Text(record.signals.joinToString(" · ") { it.label }, style = MaterialTheme.typography.bodySmall)
                }
                StudyTextButton(onClick = { vm.deleteInterruption(record.id) }) { Text("删除记录") }
            }
        }
        if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("清空本机提示记录？") },
            confirmButton = { TextButton(onClick = { clear = false; vm.deleteInterruption() }) { Text("清空") } },
            dismissButton = { TextButton(onClick = { clear = false }) { Text("取消") } })
    }
}

