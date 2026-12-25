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
import androidx.compose.foundation.lazy.rememberLazyListState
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

internal val reviewTabs = listOf("课程复习", "掌握度", "错题本")
private fun date(time: Long) = SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA).format(Date(time))
internal fun simpleStatus(value: String): String = when (value) {
    "已撤销" -> "已删"
    "参考后本次回答有依据", "本次验证有依据", "已有一次独立验证", "已验证巩固" -> "已练习"
    else -> "待学"
}

@Composable
fun StudyFlowApp(vm: StudyModel) {
    StudyBackdropScene { StudyFlowContent(vm) }
}

@Composable private fun StudyFlowContent(vm: StudyModel) {
    val scope = rememberCoroutineScope()
    val readingState = rememberLazyListState()
    LaunchedEffect(vm.data.selected) { readingState.scrollToItem(0) }
    LaunchedEffect(vm.activeCard) {
        if (vm.activeCard.isNotBlank() && vm.page == "材料") {
            val material = vm.material
            val index = vm.data.cards.filter { it.materialId == material?.id && !it.revoked }.indexOfFirst { it.id == vm.activeCard }
            if (material != null && index >= 0) {
                val position = 1 + material.media.size + (if (material.notes.isEmpty()) 0 else 1) + material.notes.size + index
                readingState.animateScrollToItem(position)
            }
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var photoKnowledge by remember { mutableStateOf<Material?>(null) }
    var tutoringMaterialId by remember { mutableStateOf<String?>(null) }
    var source by remember { mutableStateOf<Pair<String, String>?>(null) }
    var supportId by remember { mutableStateOf<String?>(null) }
    var supportFocus by remember { mutableStateOf<SourceRef?>(null) }
    var spokenQuestion by remember { mutableStateOf("") }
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
        if (activeMaterial != null) {
            snapshotFlow { readingState.firstVisibleItemIndex to readingState.firstVisibleItemScrollOffset }.collect { vm.readingActivity() }
        }
    }
    val learningUnobstructed = activeMaterial != null && supportId == null && capture.isEmpty() && !captureSheet &&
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
                vm.page == "复习" -> "复习"
                vm.page == "复习计划" -> "复习 · 计划"
                vm.page in reviewTabs -> "复习 · ${when (vm.page) { "课程复习" -> "复习"; "掌握度" -> "掌握度"; "错题本" -> "错题"; else -> "复习" }}"
                vm.page == "入口" || vm.page == "课程入口" -> "StudyFlow"
                vm.page == "学习" -> "StudyFlow"
                vm.page == "我的课程" -> when (vm.catalogLevel) {
                    "chapter" -> "高等数学 · 章节"
                    "collection" -> "资料收集"
                    "section" -> TongjiCatalog.chapters.firstOrNull { it.id == vm.catalogChapterId }?.title ?: "课程小节"
                    "knowledge" -> TongjiCatalog.chapters.firstOrNull { it.id == vm.catalogChapterId }?.sections
                        ?.firstOrNull { it.id == vm.catalogSectionId }?.title ?: "课程知识点"
                    else -> "课程学习"
                }
                vm.page == "资料" -> "错题本"
                vm.page == "资料收集" -> "资料收集"
                vm.page == "归纳进程" -> "归纳进程"
                vm.page == "统计" -> "学习统计"
                vm.page == "计划总览" -> "学习计划"
                vm.page == "错题总览" -> "错题本"
                vm.page == "课程详情" -> "课程学习"
                vm.page == "复习" || vm.page == "复习记录" -> "复习"
                vm.page == "我的" -> "我的"
                vm.page == "设置" -> "设置"
                vm.page == "模型设置" -> "模型设置"
                vm.page == "课程来源" -> "选择课程来源"
                vm.page == "课程目录" -> when (vm.catalogMode) {
                    "network" -> "网络课程"
                    "local" -> "APP 本地课程"
                    else -> "选择课程"
                }
                vm.page == "记录" -> "学习记录"
                else -> "StudyFlow"
            }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    if (vm.page !in mainDestinations || nestedCatalog) {
                        IconButton(onClick = vm::navigateBack) { StudyIcon(StudySymbol.Back, "返回") }
                    }
                },
                actions = {
                    
                    if (vm.page == "学习") {
                        IconButton(onClick = { vm.page = "资料" }) { StudyIcon(StudySymbol.Search, "搜索错题和问题") }
                    }
                    if (vm.page in mainDestinations) {
                        Box {
                            IconButton(onClick = { overflow = true }) { StudyIcon(StudySymbol.More, "更多选项") }
                            DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                                DropdownMenuItem(text = { Text("学习记录") }, leadingIcon = { StudyIcon(StudySymbol.History) }, onClick = { overflow = false; vm.page = "记录" })
                                DropdownMenuItem(text = { Text("我的") }, onClick = { overflow = false; vm.page = "我的" })
                            }
                        }
                    }
                }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface)) },
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (vm.loaded && !vm.fatal) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .97f), tonalElevation = 0.dp) {
                        // A2/A3：底部仅三个快捷入口——左“学习”（课程）、中“首页”、右“复习”；
                        // “我的”隐藏到右上角菜单，“资料”改由首页入口进入。
                        listOf("我的课程" to StudySymbol.Book, "学习" to StudySymbol.Home, "复习" to StudySymbol.Review).forEach { (page, icon) ->
                            val selected = vm.page == page ||
                                (page == "我的课程" && vm.page in setOf("课程详情", "课程来源", "课程目录", "入口", "计划总览", "资料收集", "归纳进程", "资料")) ||
                                (page == "学习" && vm.page in setOf("材料", "历史记录")) ||
                                (page == "复习" && vm.page in setOf("复习记录", "复习计划", "错题总览") + reviewTabs)
                            NavigationBarItem(selected = selected,
                                onClick = {
                                    if (page == "我的课程" && vm.page == "我的课程") vm.resetCourseCatalog()
                                    else vm.page = page
                                }, icon = { StudyIcon(icon) }, label = {
                                    Text(when (page) { "我的课程" -> "学习"; "学习" -> "首页"; else -> "复习" })
                                })
                        }
                    }
                }
            }
        ) { inset ->
            Column(Modifier.fillMaxSize().padding(inset), horizontalAlignment = Alignment.CenterHorizontally) {
                if (learningUnobstructed && readerId == null) {
                    InterruptionPrompt(vm) {
                        supportFocus = null
                        supportId = vm.material?.id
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
                if (vm.busy.isNotBlank()) Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(vm.busy, style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                when {
                    vm.fatal -> Column(Modifier.padding(24.dp)) { Text("数据暂时无法读取", style = MaterialTheme.typography.titleLarge); Text("请勿清除应用数据。原文件未覆盖，可重新尝试读取。"); StudyButton(onClick = vm::load) { Text("重新读取") } }
                    !vm.loaded -> CircularProgressIndicator(Modifier.padding(40.dp))
                    vm.page == "入口" -> EntryScreen(
                        onSelf = { vm.catalogMode = "self"; vm.page = "课程目录" },
                        onCourses = { vm.page = "课程来源" }
                    )
                    // B2/B3：课程二选一入口。收集资料→现有采集流程；不收集资料→仅课程目录（D1）。
                    vm.page == "课程入口" -> CourseEntryScreen(vm,
                        onCollect = {
                            draftCourse = ""; draftChapter = ""
                            vm.returnToChapterAfterCapture = false; vm.captureKnowledge = ""; vm.wholeCourseCapture = false
                            captureSheet = true
                        },
                        onCatalog = {
                            vm.catalogMode = "local"; vm.catalogOnly = true
                            vm.resetCourseCatalog(); vm.page = "我的课程"
                        }
                    )
                    vm.page == "我的" -> MyScreen(vm, onSettings = { vm.page = "模型设置" })
                    vm.page == "设置" -> SettingsHubScreen(vm, onModel = { vm.page = "模型设置" })
                    vm.page == "模型设置" -> ModelSettingsScreen(vm, onTest = vm::testConnection)
                    vm.page == "资料收集" -> CollectionScreen(vm, onOpenOriginal = { vm.openOriginalProcess(it) })
                    vm.page == "归纳进程" -> OriginalProcessScreen(vm, vm.selectedKnowledgeCardId)
                    vm.page == "资料" -> LibraryScreen(vm) {
                        draftCourse = ""; draftChapter = ""; vm.returnToChapterAfterCapture = false; vm.captureKnowledge = ""; vm.wholeCourseCapture = false; captureSheet = true
                    }
                    vm.page == "统计" -> StatisticsScreen(vm)
                    vm.page in setOf("计划总览", "学习计划") -> LearningPlanScreen(vm)
                    vm.page == "错题总览" -> CoursePickerScreen(vm, "错题本")
                    vm.page in setOf("我的课程", "课程详情") -> TongjiCourseScreen(vm) { course, chapter ->
                        draftCourse = course
                        draftChapter = chapter
                        vm.captureCourse = course; vm.captureChapter = chapter; vm.returnToChapterAfterCapture = false; vm.wholeCourseCapture = false
                        captureSheet = true
                    }
                    vm.page == "课程来源" -> TongjiCourseScreen(vm) { course, chapter -> draftCourse = course; draftChapter = chapter; vm.wholeCourseCapture = false; captureSheet = true }
                    vm.page == "课程目录" -> TongjiCourseScreen(vm) { course, chapter -> draftCourse = course; draftChapter = chapter; vm.wholeCourseCapture = false; captureSheet = true }
                    vm.page in reviewTabs -> CourseReviewScreen(vm, vm.reviewCourseId, vm.page)
                    vm.page == "复习计划" -> ReviewPlanScreen(vm)
                    vm.page == "记录" || vm.page == "历史记录" -> RecordsScreen(vm, { deleting = it })
                    vm.page == "复习" -> ReviewHomeScreen(vm)
                    vm.page == "复习记录" -> ReviewScreen(vm, { id, answer -> vm.verify(id, answer) }, { source = "本次支持时的原文快照" to it }, { reference = it })
                    vm.page == "学习" -> DashboardScreen(vm) {
                        draftCourse = ""; draftChapter = ""; vm.returnToChapterAfterCapture = false; vm.captureKnowledge = ""; vm.wholeCourseCapture = false; captureSheet = true
                    }
                    vm.page == "材料" -> run {
                        val m = vm.material
                        if (m == null) {
                            LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                item { Text("找不到这份材料", style = MaterialTheme.typography.titleMedium) }
                                item { StudyTextButton(onClick = { vm.page = "学习" }) { Text("返回学习") } }
                            }
                        } else {
                            MaterialStudyPane(vm, m, back = null) { tutoringMaterialId = m.id }
                        }
                    }
                }
            }
        }
    }
    vm.speechDraft?.let { speech ->
        SpeechReviewDialog(speech, vm, onAsk = { question ->
            vm.dismissSpeechDraft()
            spokenQuestion = question
            supportFocus = null
            supportId = speech.materialId
        }, onAnswer = { card, answer ->
            vm.dismissSpeechDraft()
            vm.verify(card.id, answer)
        })
    }
    reference?.let { ref -> SourceDialog(ref, vm, { reference = null }) {
        reference = null; readerId = ref.materialId; readerFocus = ref
    } }
    readerId?.let { id ->
        val m = vm.data.materials.find { it.id == id }
        if (m != null) ParagraphReader(m, vm, readerFocus, { readerId = null }) { ref ->
            readerId = null; supportFocus = ref; supportId = id
        }
    }
    photoKnowledge?.let { m -> PhotoKnowledgeDialog(m, vm) { photoKnowledge = null } }
    tutoringMaterialId?.let { id ->
        vm.data.materials.firstOrNull { it.id == id }?.let { m -> TutoringDialog(vm, m) { tutoringMaterialId = null } }
    }
    vm.learningFlowTarget?.let { target -> LearningFlowDialog(vm, target) { vm.closeLearningFlow() } }
    vm.reviewSession?.let { ReviewSessionDialog(vm) }
    source?.let { (title, body) -> ModalBottomSheet(onDismissRequest = { source = null }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 580.dp).verticalScroll(rememberScrollState()).padding(24.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge); Spacer(Modifier.height(18.dp)); SelectionContainer { Text(body) }; Spacer(Modifier.height(24.dp))
        }
    } }
    supportId?.let { id ->
        var question by rememberSaveable(id) { mutableStateOf(spokenQuestion) }
        LaunchedEffect(id) { spokenQuestion = "" }
        AlertDialog(onDismissRequest = { supportId = null }, title = { Text("卡在哪里了？") }, text = {
            Column { Text(supportFocus?.let { "重点：${it.label}。说说这一段卡住的位置。" } ?: "说说你不理解的概念、步骤或句子。一次只解决一个点。"); Spacer(Modifier.height(12.dp)); OutlinedTextField(question, { question = it.take(1000) }, label = { Text("我的疑问") }, minLines = 3) }
        }, confirmButton = { StudyTextButton(enabled = question.isNotBlank(), onClick = { supportId = null; vm.support(id, question, supportFocus?.let(::listOf)) }) { Text("获取一步支持") } }, dismissButton = { StudyTextButton(onClick = { supportId = null }) { Text("先自己想想") } })
    }
    deleting?.let { m -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除这份材料？") }, text = { Text("将删除「${m.title}」、引用它的要点与支持／验证记录，以及本机照片、手写和录音。其他材料中引用过它的学习记录也会删除。不可撤销。此操作不会删除云服务商按其政策留存的数据。") },
        confirmButton = { StudyTextButton(onClick = { deleting = null; vm.deleteMaterial(m.id) }) { Text("确认删除") } }, dismissButton = { StudyTextButton(onClick = { deleting = null }) { Text("保留") } }) }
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
@Composable private fun EntryScreen(onSelf: () -> Unit, onCourses: () -> Unit) {
    Column(Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(24.dp))
        Text("StudyFlow", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
        Text("从材料或课程开始", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StudyInfoCard(Modifier.fillMaxWidth().heightIn(min = 116.dp), onClick = onSelf) {
            Text("自己喂材料", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("保存资料，整理本章知识", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StudyInfoCard(Modifier.fillMaxWidth().heightIn(min = 116.dp), onClick = onCourses) {
            Text("网络课程 / APP 本地课程", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("浏览课程目录并逐章学习", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun CourseEntryScreen(vm: StudyModel, onCollect: () -> Unit, onCatalog: () -> Unit) {
    Column(Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(24.dp))
        Text("课程", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
        Text("选择开始课程学习的方式", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StudyInfoCard(Modifier.fillMaxWidth().heightIn(min = 116.dp), onClick = onCollect) {
            Text("1. 收集资料", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("输入或导入自己的学习材料，构建知识点", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StudyInfoCard(Modifier.fillMaxWidth().heightIn(min = 116.dp), onClick = onCatalog) {
            Text("2. 不收集资料", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("只浏览 APP 全部课程目录并逐级学习", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun CourseSourceScreen(vm: StudyModel) {
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(listOf("network" to "网络课程", "local" to "APP 本地课程")) { (mode, title) ->
            StudyInfoCard(Modifier.fillMaxWidth().heightIn(min = 92.dp), onClick = {
                vm.catalogMode = mode
                vm.page = "课程目录"
            }) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable private fun CourseCatalogScreen(vm: StudyModel) {
    val packs = KnowledgeCatalog.packs
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(packs, key = SeedPack::id) { pack ->
            val count = KnowledgeCatalog.units(pack).sumOf { it.chapters.size }
            StudyInfoCard(Modifier.fillMaxWidth().heightIn(min = 108.dp), onClick = { vm.openCatalogCourse(pack) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(pack.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("${KnowledgeCatalog.units(pack).size} 个单元 · $count 个章节", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StudyIcon(StudySymbol.Chevron)
                }
            }
        }
        items(vm.data.courses.filterNot { course -> packs.any { it.courseId == course.id } }, key = Course::id) { course ->
            StudyInfoCard(Modifier.fillMaxWidth().heightIn(min = 76.dp), onClick = {
                vm.selectedCourse = course.id
                vm.selectedChapter = ""
                vm.page = "课程详情"
            }) {
                Text(course.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable private fun MyScreen(vm: StudyModel, onSettings: () -> Unit) {
    // G1/G2：我的页只保留三项——我的账号、API Key 构建、我的简介；其余设置/统计/记录
    // 迁至右上角菜单与统计页，不再占用我的页。
    var editing by remember { mutableStateOf(false) }
    var showAccount by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    var endpoint by rememberSaveable(vm.settings.endpoint) { mutableStateOf(vm.settings.endpoint) }
    var identifier by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            StudyInfoCard(Modifier.fillMaxWidth(), featured = true) {
                DesignIcon(StudySymbol.Person)
                Text(vm.nickname.ifBlank { "我的学习" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                if (vm.profileInfo.isNotBlank()) Text(vm.profileInfo, style = MaterialTheme.typography.bodyMedium)
                else Text("保持好奇，按自己的节奏成长。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                StudyButton(onClick = { editing = true }) { Text("编辑简介") }
            }
        }
        item { DesignLink("我的账号", if (vm.account != null) "已连接账号，可同步学习数据" else "连接账号以同步资料与进度",
            StudySymbol.Cloud) { showAccount = true } }
        item { DesignLink("API Key 构建", if (vm.hasCustomKey) "已保存自定义密钥" else "配置服务地址与自定义密钥（留空用内置）",
            StudySymbol.Settings) { showKey = true } }
    }
    if (showAccount) AlertDialog(onDismissRequest = { showAccount = false }, title = { Text("我的账号") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (vm.account != null) {
                Text("已连接账号：${vm.account?.identifier ?: "当前账号"}", style = MaterialTheme.typography.bodyMedium)
                Text("学习资料与进度会自动同步。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(endpoint, { endpoint = it }, label = { Text("服务地址（HTTPS）") }, singleLine = true)
            OutlinedTextField(identifier, { identifier = it.take(120) }, label = { Text("账号标识") }, singleLine = true)
            OutlinedTextField(email, { email = it.take(160) }, label = { Text("邮箱（可选）") }, singleLine = true)
            OutlinedTextField(password, { password = it }, label = { Text("密码") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true)
            if (vm.busy.isNotBlank()) Text(vm.busy)
        }
    }, confirmButton = { TextButton(enabled = vm.busy.isBlank() && endpoint.isNotBlank() && identifier.isNotBlank() && password.isNotBlank(),
        onClick = { vm.signIn(endpoint.trim(), identifier.trim(), password, email.trim().ifBlank { null }); showAccount = false }) { Text("连接") } },
        dismissButton = { TextButton(onClick = { showAccount = false }) { Text("取消") } })
    if (showKey) AlertDialog(onDismissRequest = { showKey = false }, title = { Text("API Key 构建") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("可自定义模型服务地址与密钥；留空则使用内置密钥。Coding Plan（sk-sp-）密钥不可用。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(endpoint, { endpoint = it }, label = { Text("服务地址（HTTPS）") }, singleLine = true)
            OutlinedTextField(key, { key = it }, label = { Text(if (vm.hasCustomKey) "替换 API Key" else "自定义 API Key") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true)
            Text(if (vm.hasCustomKey) "已使用自定义密钥（仅保存在本设备）" else "当前使用内置密钥。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyTextButton(enabled = vm.busy.isBlank(), onClick = onSettings) { Text("更多模型设置") }
                if (vm.hasCustomKey) StudyTextButton(enabled = vm.busy.isBlank(), onClick = vm::clearKey) { Text("移除密钥") }
            }
        }
    }, confirmButton = { TextButton(enabled = vm.busy.isBlank(), onClick = {
        vm.saveSettings(AiSettings(endpoint.trim(), vm.settings.textModel, vm.settings.visionModel), key.trim()); key = ""; showKey = false
    }) { Text("保存") } }, dismissButton = { TextButton(onClick = { showKey = false }) { Text("取消") } })
    if (editing) {
        var name by remember(vm.nickname) { mutableStateOf(vm.nickname) }
        var info by remember(vm.profileInfo) { mutableStateOf(vm.profileInfo) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text("我的简介") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("昵称") }, singleLine = true)
                OutlinedTextField(info, { info = it.take(240) }, label = { Text("个人简介") }, minLines = 2, maxLines = 4)
            }
        }, confirmButton = { TextButton(onClick = { vm.saveProfile(name, info); editing = false }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } })
    }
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
    var key by remember { mutableStateOf("") }
    Column(Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (vm.account != null) {
            Text("联网整理使用当前已连接的模型服务。", style = MaterialTheme.typography.bodyMedium)
        } else {
            Text("已内置按量付费密钥，打开 App 即可直接联网整理，无需填写。如需用自己的密钥，请在下方替换（sk- 开头）。北京地域服务地址：${AiSettings.STANDARD_ENDPOINT}；新加坡地域：${AiSettings.INTERNATIONAL_ENDPOINT}。Coding Plan（sk-sp-）密钥不支持在本应用中调用模型或联网搜索。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(endpoint, { endpoint = it }, label = { Text("服务地址（HTTPS）") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(model, { model = it }, label = { Text("文本模型") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(vision, { vision = it }, label = { Text("视觉模型") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(key, { key = it }, label = { Text(if (vm.hasCustomKey) "替换 API Key" else "自定义 API Key（留空用内置）") },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Text(if (vm.hasCustomKey) "已使用你保存的密钥（仅保存在本设备）" else "当前使用内置密钥，可直接联网整理。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyButton(enabled = vm.busy.isBlank(), onClick = { vm.saveSettings(AiSettings(endpoint, model, vision), key); key = "" }) { Text("保存") }
                StudyOutlinedButton(enabled = vm.busy.isBlank() && (vm.hasKey || key.isNotBlank()), onClick = onTest) { Text("检测模型") }
            }
            if (vm.hasCustomKey) StudyTextButton(enabled = vm.busy.isBlank(), onClick = vm::clearKey) { Text("移除自定义密钥（恢复内置）") }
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
@Composable private fun NoteItem(n: Note, m: Material, vm: StudyModel, source: () -> Unit, support: () -> Unit) {
    var editing by rememberSaveable(n.id) { mutableStateOf(false) }
    var text by rememberSaveable(n.id, n.text) { mutableStateOf(n.text) }
    var more by remember(n.id) { mutableStateOf(false) }
    val valid = Evidence.validQuote(m.text, n.quote) && (n.source?.matches(m) ?: true)
    StudyInfoCard(Modifier.fillMaxWidth()) {
        Text(if (n.checked && valid) "已核对" else "待核对", color = if (n.checked && valid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
        if (editing) OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth()) else SelectionContainer { Text(n.text, style = MaterialTheme.typography.bodyLarge) }
        if (n.quote.isNotBlank()) {
            StudyTextButton(onClick = source, enabled = valid) {
                Text(if (valid) "“${n.quote}”" else "引用已失效", maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (editing) StudyTextButton(onClick = { vm.updateNote(m.id, n.id, text, false); editing = false }) { Text("保存") }
            Box {
                IconButton(onClick = { more = true }) { StudyIcon(StudySymbol.More, "要点操作") }
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    DropdownMenuItem(text = { Text(if (editing) "取消修改" else "修改") }, onClick = {
                        more = false
                        if (editing) text = n.text
                        editing = !editing
                    })
                    DropdownMenuItem(enabled = valid && !editing, text = { Text(if (n.checked) "标为待核对" else "确认已核对") }, onClick = {
                        more = false
                        vm.updateNote(m.id, n.id, n.text, !n.checked)
                    })
                    DropdownMenuItem(text = { Text("针对这条内容提问") }, onClick = { more = false; support() })
                }
            }
        }
    }
}
@Composable private fun LearningCardView(c: LearningCard, vm: StudyModel, verify: (String, String) -> Unit, source: () -> Unit, onContinue: (() -> Unit)? = null, showSource: (SourceRef) -> Unit = {}) {
    var answer by rememberSaveable(c.id) { mutableStateOf("") }
    var history by rememberSaveable(c.id) { mutableStateOf(false) }
    var answerExpanded by rememberSaveable(c.id) { mutableStateOf(false) }
    var requestedAnswer by remember(c.id) { mutableStateOf(false) }
    var more by remember(c.id) { mutableStateOf(false) }
    LaunchedEffect(c.answerRevealedAt) {
        if (requestedAnswer && c.answerRevealedAt != null) answerExpanded = true
    }
    StudyInfoCard(Modifier.fillMaxWidth(), featured = true) {
        if (answerExpanded) {
            TaskAnswerPanel(c, vm.busy.isNotBlank(), { requestedAnswer = true; vm.revealTaskAnswer(c.id) },
                expanded = true, onExpandedChange = { answerExpanded = it })
        } else {
            Text(simpleStatus(c.status), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(c.question, style = MaterialTheme.typography.titleMedium)
            SelectionContainer { Text(c.hint) }
            SelectionContainer { Text(c.task, style = MaterialTheme.typography.bodyLarge) }
            TaskAnswerPanel(c, vm.busy.isNotBlank(), { requestedAnswer = true; vm.revealTaskAnswer(c.id) },
                expanded = false, onExpandedChange = { answerExpanded = it })
            if (!c.revoked) {
                OutlinedTextField(answer, { answer = it.take(6000); vm.answerActivity(c.id, answer.isNotBlank()) },
                    label = { Text("我的回答") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 6, enabled = vm.busy.isBlank())
                StudyButton(modifier = Modifier.fillMaxWidth(), enabled = answer.isNotBlank() && vm.busy.isBlank(), onClick = { verify(c.id, answer) }) { Text("核对") }
            }
            c.attempts.lastOrNull()?.let { attempt ->
                SelectionContainer { Text(attempt.feedback) }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                IconButton(onClick = { more = true }) { StudyIcon(StudySymbol.More, "更多记录操作") }
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    c.sources.filter { it.id in c.citedSources }.forEachIndexed { index, ref ->
                        DropdownMenuItem(text = { Text(if (index == 0) "查看出处" else "出处 ${index + 1}") },
                            onClick = { more = false; showSource(ref) })
                    }
                    DropdownMenuItem(text = { Text(if (c.revoked) "恢复记录" else "移出记录") },
                        onClick = { more = false; vm.revoke(c.id, !c.revoked) })
                    if (c.attempts.isNotEmpty()) DropdownMenuItem(text = { Text(if (history) "收起作答历史" else "作答历史") },
                        onClick = { more = false; history = !history })
                    DropdownMenuItem(text = { Text("查看原文") }, onClick = { more = false; source() })
                    DropdownMenuItem(text = { Text("回到材料") }, onClick = {
                        more = false
                        vm.recordEvent("continue_clicked", c.id)
                        if (onContinue != null) onContinue() else vm.select(c.materialId)
                    })
                }
            }
            if (history) c.attempts.forEach { attempt ->
                Text("${date(attempt.at)} · ${attempt.answer}\n${attempt.feedback}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
@Composable private fun CoursesScreen(vm: StudyModel, newMaterial: (String, String) -> Unit) {
    val selected = vm.selectedCourse
    val chapter = vm.selectedChapter
    val tab = vm.courseView
    var chapterChoice by remember { mutableStateOf<SeedTopic?>(null) }
    var videoKeyword by remember { mutableStateOf<String?>(null) }
    var showGraph by remember { mutableStateOf(false) }
    var courseMore by remember { mutableStateOf(false) }
    var showSeedLearning by remember { mutableStateOf(false) }
    var seedPack by remember { mutableStateOf<SeedPack?>(null) }
    var comparisonCourse by remember { mutableStateOf("") }
    var comparisonChapter by remember { mutableStateOf("") }
    var comparisonPoints by remember { mutableStateOf<List<String>?>(null) }
    var comparisonError by remember { mutableStateOf("") }
    val pack = KnowledgeCatalog.packs.firstOrNull { it.courseId == selected }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (selected.isBlank()) {
            item { PageIntro("把学习，串成自己的路径", "课程 · 学习计划 · 章节详情") }
            item { DesignLink("我的学习计划", "查看目标，安排今天的任务", StudySymbol.History) { vm.page = "计划总览" } }
            item { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyButton(onClick = { vm.catalogMode = "network"; vm.page = "课程目录" }) { Text("网络课程") }
                StudyOutlinedButton(onClick = { vm.catalogMode = "local"; vm.page = "课程目录" }) { Text("APP 本地课程") }
            } }
            items(KnowledgeCatalog.packs, key = SeedPack::id) { available ->
                StudyInfoCard(Modifier.fillMaxWidth(), onClick = {
                    vm.catalogMode = if (vm.data.courses.any { it.id == available.courseId && it.seedVersion > 0 }) "local" else "network"
                    vm.openCatalogCourse(available)
                }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DesignIcon(StudySymbol.Book)
                        Text(available.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        StudyIcon(StudySymbol.Chevron)
                    }
                    Text("${KnowledgeCatalog.units(available).size} 个单元 · ${available.topics.size} 个知识点", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (vm.data.courses.any { it.id == available.courseId && it.seedVersion > 0 }) "APP 本地课程" else "可联网整理 · 可添加自己的资料",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(vm.data.courses.filterNot { course -> KnowledgeCatalog.packs.any { it.courseId == course.id } }, key = Course::id) { course ->
                val materials = vm.data.materials.count { it.courseId == course.id && !it.archived }
                DesignLink(course.name, "$materials 份材料", StudySymbol.Book) {
                    vm.selectedCourse = course.id; vm.selectedChapter = ""; vm.page = "课程详情"
                }
            }
        } else {
            val materials = vm.data.materials.filter { it.courseId == selected && !it.archived }
            item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StudyButton(onClick = { vm.openCourseReview(selected, "课程复习") }) { Text("课程学习") }
                if (pack == null) StudyOutlinedButton(onClick = { newMaterial(selected, chapter) }) { Text("添加材料") }
                Box {
                    IconButton(onClick = { courseMore = true }) { StudyIcon(StudySymbol.More, "课程更多操作") }
                    DropdownMenu(expanded = courseMore, onDismissRequest = { courseMore = false }) {
                        DropdownMenuItem(text = { Text("搜索学习视频") }, onClick = { courseMore = false; videoKeyword = vm.data.courses.find { it.id == selected }?.name.orEmpty() })
                        DropdownMenuItem(text = { Text("知识点关联") }, onClick = { courseMore = false; showGraph = true })
                        DropdownMenuItem(text = { Text("样卷分析") }, onClick = { courseMore = false; vm.openCourseReview(selected, "课程复习") })
                        DropdownMenuItem(text = { Text("学习计划") }, onClick = {
                            courseMore = false
                            val installed = vm.data.courses.any { it.id == selected && it.seedVersion > 0 }
                            val pack = KnowledgeCatalog.packs.firstOrNull { it.courseId == selected }
                            if (installed && pack != null) { seedPack = pack; showSeedLearning = true }
                            else vm.openCourseReview(selected, "学习计划")
                        })
                    }
                }
            } }
            if (pack != null) {
                KnowledgeCatalog.units(pack).forEach { unit ->
                    item(key = "unit-${unit.title}") { Text(unit.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                    items(unit.chapters, key = SeedTopic::id) { topic ->
                        val material = materials.firstOrNull { it.chapter == topic.name }
                        DesignLink(topic.name, if (material?.notes?.isNotEmpty() == true) "${material.notes.size} 个要点 · 继续学习" else "选择学习方式", StudySymbol.Continue) {
                            chapterChoice = topic
                        }
                    }
                }
            } else {
            item { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf("") + materials.map { it.chapter }.filter { it.isNotBlank() }.distinct()).forEach { value -> FilterChip(selected = chapter == value, onClick = { vm.selectedChapter = value }, label = { Text(value.ifBlank { "全部章节" }) }) }
            } }
            item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("材料", "知识点").forEach { name -> FilterChip(selected = tab == name, onClick = { vm.courseView = name }, label = { Text(name) }) }
            } }
            val visible = materials.filter { chapter.isBlank() || it.chapter == chapter }
            if (visible.isEmpty()) item { Text("暂无材料") }
            items(visible, key = { it.id }) { m ->
                if (tab == "材料") MaterialRow(m, vm) else if (m.knowledge.isNotBlank()) KnowledgeRow(m, vm) { videoKeyword = m.knowledge }
            }
            if (tab == "知识点" && visible.none { it.knowledge.isNotBlank() }) item { Text("暂无知识点") }
            }
        }
    }
    videoKeyword?.let { LearningVideos(vm, it) { videoKeyword = null } }
    if (showGraph && selected.isNotBlank()) CourseKnowledgeGraph(vm, selected, close = { showGraph = false }, openCourse = {
        vm.selectedCourse = it
        vm.selectedChapter = ""
        vm.courseView = "知识点"
    })
    if (showSeedLearning) SeedLearning(vm, close = { showSeedLearning = false }, initialPack = seedPack)
    chapterChoice?.let { topic ->
        val selectedPack = requireNotNull(pack)
        val chapterMaterials = vm.data.materials.filter {
            !it.archived && it.courseId == selected && (it.chapter == topic.name || it.knowledge == topic.name)
        }
        val local = chapterMaterials.firstOrNull()
        val ownMaterial = chapterMaterials.firstOrNull { it.title != "${topic.name} · 课程资料" && it.text.isNotBlank() }
        ModalBottomSheet(onDismissRequest = { chapterChoice = null }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(topic.name, style = MaterialTheme.typography.titleLarge)
                if (local != null) Text("本地章节资料已就绪", color = MaterialTheme.colorScheme.onSurfaceVariant)
                StudyButton(modifier = Modifier.fillMaxWidth(), enabled = vm.busy.isBlank(), onClick = {
                    val isLocal = vm.catalogMode == "local"
                    if (isLocal && local != null) { chapterChoice = null; vm.select(local.id) }
                    else vm.summarizeChapter(selectedPack, topic) { id -> chapterChoice = null; vm.select(id) }
                }) { Text(if (vm.catalogMode == "local" && local != null) "学习本地章节" else "联网归纳章节") }
                StudyOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    chapterChoice = null
                    vm.prepareChapterCapture(selected, topic.name)
                    newMaterial(selected, topic.name)
                }) { Text("自己添加资料") }
                if (chapterMaterials.isNotEmpty()) {
                    Text("章节资料", style = MaterialTheme.typography.titleSmall)
                    chapterMaterials.forEach { material ->
                        ListItem(headlineContent = { Text(material.title) },
                            supportingContent = { Text("${material.notes.size} 个知识点") },
                            trailingContent = { StudyIcon(StudySymbol.Chevron) },
                            modifier = Modifier.fillMaxWidth().clickable { chapterChoice = null; vm.select(material.id) })
                        material.notes.forEach { note ->
                            val planned = vm.data.planSessions.any {
                                it.id == fingerprint("chapter-plan:$selected:${note.text}")
                            }
                            ListItem(headlineContent = { Text(note.text) }, trailingContent = {
                                StudyTextButton(enabled = !planned, onClick = { vm.addChapterToPlan(selected, note.text) }) {
                                    Text(if (planned) "已加入" else "加入计划")
                                }
                            })
                        }
                    }
                }
                if (ownMaterial != null && vm.catalogMode == "network") {
                    StudyOutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = vm.busy.isBlank(), onClick = {
                        comparisonCourse = selected
                        comparisonChapter = topic.name
                        comparisonPoints = null
                        comparisonError = ""
                        chapterChoice = null
                        vm.compareChapter(selectedPack, topic, ownMaterial.id) { result ->
                            result.fold(
                                onSuccess = { comparisonPoints = it },
                                onFailure = { comparisonError = it.message ?: "对照失败，请重试。" }
                            )
                        }
                    }) { Text("对照课程资料") }
                }
            }
        }
    }
    if (comparisonCourse.isNotBlank() && comparisonChapter.isNotBlank()) {
        ModalBottomSheet(onDismissRequest = { comparisonCourse = ""; comparisonChapter = "" }) {
            val title = vm.data.courses.firstOrNull { it.id == comparisonCourse }?.name.orEmpty()
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("课程资料对照", style = MaterialTheme.typography.titleLarge)
                Text("$title · $comparisonChapter", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    comparisonPoints == null && comparisonError.isBlank() -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    comparisonError.isNotBlank() -> Text(comparisonError, color = MaterialTheme.colorScheme.error)
                    comparisonPoints.isNullOrEmpty() -> Text("没有发现新的知识点。")
                    else -> comparisonPoints.orEmpty().forEach { point ->
                        val planned = vm.data.planSessions.any {
                            it.id == fingerprint("chapter-plan:$comparisonCourse:$point")
                        }
                        ListItem(headlineContent = { Text(point) }, trailingContent = {
                            StudyTextButton(enabled = !planned, onClick = { vm.addChapterToPlan(comparisonCourse, point) }) {
                                Text(if (planned) "已加入" else "加入计划")
                            }
                        })
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
@Composable private fun KnowledgeRow(material: Material, vm: StudyModel, searchVideo: () -> Unit) {
    var expanded by remember(material.id) { mutableStateOf(false) }
    ListItem(headlineContent = { Text(material.knowledge) }, supportingContent = { Text("${material.chapter} · ${material.title}") },
        trailingContent = {
            Box {
                IconButton(onClick = { expanded = true }) { StudyIcon(StudySymbol.More, "知识点操作") }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(text = { Text("搜索相关视频") }, onClick = { expanded = false; searchVideo() })
                    DropdownMenuItem(text = { Text("打开材料") }, onClick = { expanded = false; vm.select(material.id) })
                }
            }
        }, modifier = Modifier.clickable { vm.select(material.id) })
}
@Composable private fun RecordsScreen(vm: StudyModel, delete: (Material) -> Unit) {
    var filter by rememberSaveable { mutableStateOf("全部") }
    val cards = vm.data.cards.sortedByDescending { it.created }
    val materials = vm.data.materials.sortedByDescending { it.updated }
    val visibleMaterials = if (filter == "材料" || filter == "全部") materials else emptyList()
    val visibleCards = when (filter) {
        "待学" -> cards.filter { !it.revoked && !it.verified }
        "已练习" -> cards.filter { !it.revoked && it.verified }
        "已删" -> cards.filter { it.revoked }
        "全部" -> cards
        else -> emptyList()
    }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("学习记录", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("全部", "材料", "待学", "已练习", "已删").forEach { value ->
                    FilterChip(selected = filter == value, onClick = { filter = value }, label = { Text(value) })
                }
            }
        }
        if (visibleMaterials.isNotEmpty()) {
            item { Text("材料", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            items(visibleMaterials, key = { "material-${it.id}" }) { material ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MaterialRow(material, vm)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        StudyTextButton(enabled = vm.busy.isBlank(), onClick = { vm.archive(material.id, !material.archived) }) { Text(if (material.archived) "恢复显示" else "收起资料") }
                        StudyTextButton(enabled = vm.busy.isBlank(), onClick = { delete(material) }) { Text("删除") }
                    }
                }
            }
        }
        if (visibleCards.isNotEmpty()) {
            item { Text("学习卡", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            items(visibleCards, key = { "card-${it.id}" }) { card ->
                StudyInfoCard(Modifier.fillMaxWidth(), onClick = {
                    vm.reviewFilter = when {
                        card.revoked -> "已删"
                        card.verified -> "已练习"
                        else -> "没弄懂"
                    }
                    vm.selectedReviewCardId = card.id
                    vm.page = "复习记录"
                }) {
                    Text(when {
                        card.revoked -> "已删"
                        card.verified -> "已练习"
                        else -> "待学"
                    }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(card.question, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(simpleStatus(card.status), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
@Composable private fun ReviewHomeScreen(vm: StudyModel) {
    val queue = remember(vm.data, vm.learningDate) { ReviewQueue.build(vm.data, vm.learningDate) }
    val planCount = queue.count { it.kind == ReviewKind.PLAN }
    val dueCount = queue.count { it.kind == ReviewKind.DUE }
    val mistakeCount = queue.count { it.kind == ReviewKind.MISTAKE }
    val pendingCount = queue.count { it.kind == ReviewKind.PENDING }
    val metrics = ReviewMetrics.recent(vm.data, System.currentTimeMillis())
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            StudyInfoCard(Modifier.fillMaxWidth(), featured = true) {
                Text("今日复习", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(if (queue.isEmpty()) "今天没有到期或待巩固的复习内容。"
                    else "${queue.size} 项 · 到期 $dueCount · 错题 $mistakeCount · 待验证 $pendingCount" +
                        if (planCount > 0) " · 计划 $planCount" else "",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (queue.isNotEmpty()) {
                    Text("按到期、错题和未验证内容合并，同一知识点只出现一次。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (metrics.independent > 0) {
                    Text("近 7 天独立核对 ${metrics.independent} 次 · 答对 ${metrics.correct} 次",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                StudyButton(modifier = Modifier.fillMaxWidth(), enabled = queue.isNotEmpty(), onClick = { vm.startReviewSession() }) {
                    Text("开始复习")
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyInfoCard(Modifier.weight(1f), onClick = { vm.page = "复习计划" }) {
                    Text("复习计划", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("按到期和薄弱点安排", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StudyInfoCard(Modifier.weight(1f), onClick = { vm.page = "错题总览" }) {
                    Text("错题本", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("按课程去巩固", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Text("按课程复习", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        if (vm.data.courses.isEmpty()) item {
            DesignLink("还没有复习内容", "先添加课程资料，再逐步积累验证记录", StudySymbol.Book) { vm.page = "我的课程" }
        }
        items(vm.data.courses, key = { it.id }) { course ->
            val items = queue.filter { it.courseId == course.id }
            val courseDue = items.count { it.kind == ReviewKind.DUE }
            val courseMistakes = items.count { it.kind == ReviewKind.MISTAKE || it.mistakeCount > 0 }
            val coursePending = items.count { it.kind == ReviewKind.PENDING || it.pendingCount > 0 }
            StudyInfoCard(Modifier.fillMaxWidth(), onClick = { vm.openCourseReview(course.id, "课程复习") }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(course.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    StudyIcon(StudySymbol.Arrow)
                }
                Text(if (items.isEmpty()) "今日无到期任务"
                    else "到期 $courseDue · 错题 $courseMistakes · 待验证 $coursePending",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable private fun ReviewScreen(vm: StudyModel, verify: (String, String) -> Unit, source: (String) -> Unit, showSource: (SourceRef) -> Unit) {
    var filter by remember(vm.reviewFilter) { mutableStateOf(vm.reviewFilter) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val cards = vm.data.cards.filter { when (filter) { "已验证" -> it.verified && !it.revoked; "已撤销" -> it.revoked; else -> !it.verified && !it.revoked } }.sortedByDescending { it.created }
    val selectedIndex = cards.indexOfFirst { it.id == vm.selectedReviewCardId }
    val currentIndex = if (selectedIndex >= 0) selectedIndex else index.coerceAtMost((cards.size - 1).coerceAtLeast(0))
    val current = cards.getOrNull(currentIndex)
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { Text("没弄懂的内容", style = MaterialTheme.typography.headlineSmall) }
        item { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("待学" to "没弄懂", "已练习" to "已验证", "已删" to "已撤销").forEach { (label, value) ->
                FilterChip(filter == value, { filter = value; vm.reviewFilter = value; vm.selectedReviewCardId = ""; index = 0 }, { Text(label) })
            }
        } }
        // 空列表保持留白，避免用说明性文案占据复习首屏。
        if (current != null) {
            item(key = current.id) { LearningCardView(current, vm, verify, source = { source(current.source) }, showSource = showSource) }
            item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StudyTextButton(onClick = { vm.select(current.materialId) }) { Text("返回材料") }
                StudyTextButton(enabled = cards.size > 1, onClick = {
                    vm.recordEvent("review_skipped", current.id)
                    vm.selectedReviewCardId = ""
                    index = (currentIndex + 1) % cards.size
                }) { Text("下一条 ${currentIndex + 1}/${cards.size}") }
            } }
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
            Text("要不要先解决一个小问题？", style = MaterialTheme.typography.titleSmall)
            Text(record.signals.joinToString(" · ") { it.label }, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                StudyTextButton(onClick = { vm.respondToInterruption(InterruptionResponse.HELP); help() }) { Text("获取一步支持") }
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

