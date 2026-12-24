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

// A2/A3：底部三入口（学习=课程、首页、复习）为主目的地；“我的”在右上角菜单进入。
internal val mainDestinations = setOf("学习", "我的课程", "复习", "资料", "资料收集", "统计", "我的")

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
    val reviewQueue = remember(data, vm.learningDate) { ReviewQueue.build(data, vm.learningDate) }
    val recent = data.materials.find { it.id == data.selected && !it.archived }
        ?: data.materials.filter { !it.archived && it.knowledge.isNotBlank() }.maxByOrNull { it.updated }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProgressTile("已完成知识点", "${data.topicProgress.size}", Modifier.weight(1f))
            ProgressTile("还需练习", "${Evidence.pending(data.cards).size}", Modifier.weight(1f), true)
        } }
        // B1：原“高等数学”改为“课程”，点击进入二选一课程入口（B2/B3）。
        item { DesignLink("课程", "收集资料，或直接使用 APP 课程目录", StudySymbol.Book) { vm.page = "课程入口" } }
        // A5：首页明确的学习/复习入口，直达对应界面。
        item { DesignLink("学习", "进入学习首页，开始今日任务", StudySymbol.Home) { vm.page = "学习" } }
        item { DesignLink("复习", "核对知识点掌握情况，查看错题与复习计划", StudySymbol.Review) { vm.page = "复习" } }
        item { DesignLink("继续学习", recent?.knowledge?.ifBlank { recent.title } ?: "选择知识点开始学习", StudySymbol.Continue) {
            if (recent == null) {
                vm.page = "我的课程"
            } else {
                val topicId = DailyLearning.topicId(recent)
                val planId = data.planSessions.firstOrNull {
                    it.kind == LEARNING_PLAN && it.courseId == recent.courseId && it.topicId == topicId &&
                        it.date == vm.learningDate.toEpochDay() && it.completedAt == null
                }?.id.orEmpty()
                vm.openLearningFlow(recent.id, topicId, planId)
            }
        } }
        item { TodayArrangement(vm) }
        item { DesignLink("我的学习计划", "查看学习提纲与每日进度", StudySymbol.History) { vm.page = "计划总览" } }
        item {
            val queue = TodayFlowQueue.build(data, vm.learningDate)
            val planCount = queue.count { it.kind == FlowKind.PLAN }
            val reviewCount = queue.count { it.kind == FlowKind.REVIEW }
            val mistakeCount = queue.count { it.kind == FlowKind.MISTAKE }
            DesignLink("今日学习队列", "${queue.size} 项 · 任务 $planCount / 复习 $reviewCount / 错题 $mistakeCount", StudySymbol.Continue) {
                val first = queue.firstOrNull()
                if (first != null) vm.openLearningFlow(first.materialId, first.topicId, first.planSessionId, true, first.key)
                else vm.inform("今天没有待学习的内容，队列已清空。")
            }
        }
        item {
            val summary = if (reviewQueue.isEmpty()) "今日已完成" else
                "${reviewQueue.size} 项 · 到期 ${reviewQueue.count { it.kind == ReviewKind.DUE }} · 待验证 ${reviewQueue.count { it.kind == ReviewKind.PENDING }}"
            DesignLink("今日复习", summary, StudySymbol.Review) { vm.page = "复习" }
        }
        item { SectionHeading("快捷入口") }
        item { DesignLink("添加材料", "文件 · 拍照 · 录音", StudySymbol.Add, onCapture) }
        item { DesignLink("错题本", "还没弄懂 · 我的错题", StudySymbol.Library) { vm.page = "资料" } }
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

@Composable internal fun LibraryScreen(vm: StudyModel, onCapture: () -> Unit) {
    MistakesNotebook(vm)
}

@Composable private fun EmptyLibrary(searching: Boolean, title: String, detail: String, onClick: () -> Unit) {
    StudyInfoCard(Modifier.fillMaxWidth()) {
        Text(if (searching) "没有找到匹配内容" else title, style = MaterialTheme.typography.titleMedium)
        Text(if (searching) "试试其他关键词，或切换课程范围。" else detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!searching) StudyTextButton(onClick = onClick) { Text("开始添加"); StudyIcon(StudySymbol.Arrow) }
    }
}

@Composable internal fun CoursePickerScreen(vm: StudyModel, tab: String) {
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageIntro(if (tab == "学习计划") "按自己的节奏前进" else "把易错的地方，变成收获", "选择课程，查看${tab}") }
        if (vm.data.courses.isEmpty()) item {
            DesignLink("先选择一门课程", "从课程目录或自己的资料开始", StudySymbol.Book) { vm.page = "我的课程" }
        }
        items(vm.data.courses, key = Course::id) { course ->
            DesignLink(course.name, if (tab == "学习计划") "查看目标与每日任务" else "${Review.mistakes(vm.data, course.id).size} 道错题", StudySymbol.Book) {
                vm.openCourseReview(course.id, tab)
            }
        }
    }
}

@Composable internal fun StatisticsScreen(vm: StudyModel) {
    val data = vm.data
    val outline = data.studyOutline
    val completed = outline.count { DailyLearning.done(data, it.courseId, it.topicId) }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { Text("本机学习记录", style = MaterialTheme.typography.bodyMedium) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProgressTile("已完成知识点", "${data.topicProgress.size}", Modifier.weight(1f))
            ProgressTile("还需练习", "${Evidence.pending(data.cards).size}", Modifier.weight(1f), true)
        } }
        item { StudyInfoCard(Modifier.fillMaxWidth()) {
            Text("学习进度", style = MaterialTheme.typography.titleLarge)
            Text("已完成 $completed / ${outline.size} 项计划内容")
            LinearProgressIndicator(progress = { if (outline.isEmpty()) 0f else completed.toFloat() / outline.size }, modifier = Modifier.fillMaxWidth())
        } }
        item { DesignLink("还没弄懂", "${data.learningIssues.count { !it.resolved }} 个问题", StudySymbol.Review) { vm.page = "资料" } }
        item { DesignLink("学习记录与收起的资料", "回看学习过程和历史材料", StudySymbol.History) { vm.page = "记录" } }
    }
}
