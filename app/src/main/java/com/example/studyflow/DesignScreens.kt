package com.example.studyflow

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate

internal val mainDestinations = setOf("学习", "首页", "复习", "我的")

@Composable internal fun PageIntro(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() })
        Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun SectionHeading(title: String, action: String? = null, onClick: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold)
        if (action != null) StudyTextButton(onClick = onClick) { Text(action); StudyIcon(StudySymbol.Chevron) }
    }
}

@Composable internal fun DesignIcon(symbol: StudySymbol, blue: Boolean = false) {
    Surface(shape = CircleShape, color = if (blue) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (blue) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { StudyIcon(symbol) }
    }
}

@Composable internal fun DesignLink(title: String, detail: String, symbol: StudySymbol, onClick: () -> Unit) {
    StudyInfoCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DesignIcon(symbol)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StudyIcon(StudySymbol.Chevron)
        }
    }
}

@Composable internal fun DashboardScreen(vm: StudyModel, onCapture: () -> Unit) {
    val data = vm.data
    val queue = TodayFlowQueue.build(data, vm.learningDate)
    val recent = data.materials.find { it.id == data.selected && !it.archived }
        ?: data.materials.filter { !it.archived && it.knowledge.isNotBlank() }.maxByOrNull { it.updated }
    val interrupted = data.tutoring.lastOrNull { !it.finished && data.materials.any { material -> material.id == it.materialId && !material.archived } }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProgressTile("已完成知识点", "${data.topicProgress.size}", Modifier.weight(1f))
            ProgressTile("今日待完成", "${queue.size}", Modifier.weight(1f), true)
        } }
        item { DesignLink("课程", "进入高等数学课程", StudySymbol.Book) { vm.page = "我的课程" } }
        item { DesignLink("本地资料", "按课程目录查看已保存的原文", StudySymbol.Library) { vm.page = "本地资料" } }
        item { DesignLink("继续学习", interrupted?.topic?.ifBlank { interrupted.question } ?: recent?.knowledge?.ifBlank { recent.title } ?: "选择知识点开始学习", StudySymbol.Continue) {
            if (interrupted != null) {
                vm.openTutoringTarget(interrupted.materialId, interrupted.topicId, interrupted.planSessionId)
            } else if (recent == null) {
                vm.page = "我的课程"
            } else {
                val topicId = DailyLearning.topicId(recent)
                val planId = data.planSessions.firstOrNull {
                    it.courseId == recent.courseId && it.topicId == topicId &&
                        it.date == vm.learningDate.toEpochDay() && it.completedAt == null
                }?.id.orEmpty()
                vm.openTutoringTarget(recent.id, topicId, planId)
            }
        } }
        item { TodayArrangement(vm) }
        item { DesignLink("我的学习计划", "查看学习提纲与每日进度", StudySymbol.History) { vm.page = "计划总览" } }
        item {
            val planCount = queue.count { it.kind == FlowKind.PLAN }
            val reviewCount = queue.count { it.kind == FlowKind.REVIEW }
            val mistakeCount = queue.count { it.kind == FlowKind.MISTAKE }
            DesignLink("今日学习队列", "${queue.size} 项 · 任务 $planCount / 复习 $reviewCount / 错题 $mistakeCount", StudySymbol.Continue) {
                vm.startQueue()
            }
        }
        item { DesignLink("今日复习", "${queue.size} 项内容待复习", StudySymbol.Review) { vm.page = "复习" } }
        item { SectionHeading("快捷入口") }
        item { DesignLink("添加材料", "文件 · 拍照 · 录音", StudySymbol.Add, onCapture) }
    }
}

@Composable private fun ProgressTile(label: String, value: String, modifier: Modifier, blue: Boolean = false) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = (if (blue) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer).copy(alpha = .48f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable private fun LibraryMaterialCard(material: Material, vm: StudyModel) {
    StudyInfoCard(Modifier.fillMaxWidth(), onClick = { vm.select(material.id) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            DesignIcon(if (material.media.isNotEmpty()) StudySymbol.Photo else StudySymbol.Text, blue = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(material.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(listOf(vm.data.courses.find { it.id == material.courseId }?.name ?: "收集箱", material.chapter,
                    "${material.notes.size} 个要点").filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StudyIcon(StudySymbol.Chevron)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun LibraryScreen(vm: StudyModel, onCapture: () -> Unit) {
    var selectedPoint by remember { mutableStateOf<CatalogPoint?>(null) }
    val materials = vm.data.materials.filter { it.courseId == TongjiCatalog.courseId && !it.archived }
    val chapter = TongjiCatalog.chapters.firstOrNull { it.id == vm.catalogChapterId }
    val section = chapter?.sections?.firstOrNull { it.id == vm.catalogSectionId }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("本地资料", style = MaterialTheme.typography.headlineSmall) }
        when (vm.catalogLevel) {
            "course" -> item { DesignLink("高等数学", "同济大学第七版 · ${materials.size} 份资料", StudySymbol.Book) {
                vm.catalogMode = "materials"; vm.openCatalogChapters()
            } }
            "chapter" -> catalogVolumeList(vm) { vm.openCatalogSections(it) }
            "section" -> if (chapter != null) items(chapter.sections, key = { it.id }) { sec ->
                val pointIds = sec.points.map { it.id }.toSet()
                val count = materials.count { DailyLearning.topicId(it) in pointIds }
                DesignLink(sec.title, "$count 份资料", StudySymbol.Book) { vm.openCatalogKnowledge(sec.id) }
            }
            else -> if (section != null) items(section.points, key = { it.id }) { point ->
                val count = materials.count { DailyLearning.topicId(it) == point.id }
                StudyInfoCard(Modifier.fillMaxWidth(), onClick = { if (count == 1) vm.select(materials.first { DailyLearning.topicId(it) == point.id }.id) else selectedPoint = point }) {
                    Text(point.title, style = MaterialTheme.typography.titleMedium)
                    Text("$count 份原文", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    selectedPoint?.let { point -> ModalBottomSheet(onDismissRequest = { selectedPoint = null }) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(point.title, style = MaterialTheme.typography.titleLarge)
            materials.filter { DailyLearning.topicId(it) == point.id }.forEach { material ->
                DesignLink(material.title, "打开原文", StudySymbol.Text) { selectedPoint = null; vm.select(material.id) }
            }
        }
    } }
}

@Composable private fun EmptyLibrary(searching: Boolean, title: String, detail: String, onClick: () -> Unit) {
    StudyInfoCard(Modifier.fillMaxWidth()) {
        Text(if (searching) "没有找到匹配内容" else title, style = MaterialTheme.typography.titleMedium)
        Text(if (searching) "试试其他关键词，或切换课程范围。" else detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!searching) StudyTextButton(onClick = onClick) { Text("开始添加"); StudyIcon(StudySymbol.Arrow) }
    }
}


