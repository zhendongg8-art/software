@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.example.studyflow

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 折叠面板：默认收起，点击标题展开，样式与设置页的折叠方式一致。
 * 用于“使用已有资料”：展开后不与上面的学习方式并列，而是折叠区块内的内容。
 */
@Composable
internal fun StudyFold(title: String, summary: String? = null, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { expanded = !expanded }
            .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (summary != null) {
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            StudyIcon(if (expanded) StudySymbol.Collapse else StudySymbol.Expand, if (expanded) "收起$title" else "展开$title")
        }
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
        HorizontalDivider()
    }
}

/** 三张状态卡：还没弄懂 / 我的错题 / 已解决。放在每个课程目录下面。 */
@Composable
internal fun StudyStatusCards(vm: StudyModel, courseId: String, onOpen: (String) -> Unit) {
    val issues = vm.data.learningIssues.filter { it.courseId == courseId }
    val mistakes = Review.mistakes(vm.data, courseId)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusCard("还没弄懂", issues.count { !it.resolved }, Modifier.weight(1f)) { onOpen("还没弄懂") }
        StatusCard("我的错题", mistakes.size, Modifier.weight(1f)) { onOpen("我的错题") }
        StatusCard("已解决", issues.count { it.resolved }, Modifier.weight(1f)) { onOpen("已解决") }
    }
}

@Composable
private fun StatusCard(title: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    StudyInfoCard(modifier, onClick = onClick) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("$count", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
    }
}

/** 状态卡详情：还没弄懂 / 已解决 / 我的错题。 */
@Composable
internal fun StudyStatusDetail(vm: StudyModel, courseId: String, kind: String, onBack: () -> Unit, onOpenMaterial: (String) -> Unit) {
    var editing by remember { mutableStateOf<Mistake?>(null) }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyTextButton(onClick = onBack) { Text("返回") }
                Text(kind, style = MaterialTheme.typography.headlineSmall)
            }
        }
        if (kind == "我的错题") {
            val mistakes = Review.mistakes(vm.data, courseId)
            if (mistakes.isEmpty()) item { Text("还没有错题。") }
            items(mistakes, key = { it.id }) { mistake ->
                StudyInfoCard(Modifier.fillMaxWidth()) {
                    Text(mistake.question, style = MaterialTheme.typography.titleMedium)
                    if (mistake.cause.isNotBlank()) Text(mistake.cause)
                    if (mistake.topic.isNotBlank()) {
                        Text(mistake.topic, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StudyTextButton(onClick = { editing = mistake }) { Text("查看与编辑") }
                }
            }
        } else {
            val resolved = kind == "已解决"
            val entries = vm.data.learningIssues.filter { it.courseId == courseId && it.resolved == resolved }
            if (entries.isEmpty()) {
                item { Text(if (resolved) "还没有已解决的问题。" else "还没有还没弄懂的问题。") }
            }
            entries.groupBy { it.topicId }.forEach { (topic, list) ->
                item {
                    Text(TongjiCatalog.find(topic)?.title?.takeIf { it.isNotBlank() } ?: "我的问题",
                        style = MaterialTheme.typography.titleMedium)
                }
                items(list, key = { it.id }) { entry ->
                    StudyInfoCard(Modifier.fillMaxWidth()) {
                        Text(entry.question)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StudyTextButton(onClick = { onOpenMaterial(entry.materialId) }) { Text("回到学习") }
                            StudyTextButton(enabled = !entry.resolved, onClick = { vm.resolveIssue(entry.id) }) {
                                Text(if (entry.resolved) "已解决" else "标记已解决")
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { item -> EditMistake(item, { editing = null }) { vm.saveMistake(it); editing = null } }
}

/** 课程目录的根层：上册/下册 → 章。资料收集库与课程目录共用同一套层级。 */
internal fun LazyListScope.catalogVolumeList(vm: StudyModel, onChapter: (String) -> Unit) {
    for (volume in listOf("上册", "下册")) {
        val group = TongjiCatalog.chapters.filter { it.volume == volume }
        if (group.isEmpty()) continue
        item(key = "volume-$volume") { Text(volume, style = MaterialTheme.typography.titleLarge) }
        items(group, key = { it.id }) { item ->
            val pointList = item.sections.flatMap { it.points }
            val done = pointList.count { DailyLearning.done(vm.data, TongjiCatalog.courseId, it.id) }
            DesignLink(item.title, "$done / ${pointList.size} 个知识点已完成", StudySymbol.Book) { onChapter(item.id) }
        }
    }
}

/**
 * 资料收集页：只保留搜索框 + 课程名称卡片；点击课程名称卡片后显示
 * 三张状态卡（还没弄懂 / 我的错题 / 已解决）和与课程目录相同的层级目录（章 → 节 → 知识点）。
 */
@Composable
internal fun CollectionScreen(vm: StudyModel, onOpenOriginal: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var openedCourse by rememberSaveable { mutableStateOf("") }
    var statusKind by rememberSaveable { mutableStateOf("") }
    var level by rememberSaveable { mutableStateOf("chapter") }
    var chapterId by rememberSaveable { mutableStateOf("") }
    var sectionId by rememberSaveable { mutableStateOf("") }
    var openedCardId by rememberSaveable { mutableStateOf("") }
    var selectedPoint by remember { mutableStateOf<CatalogPoint?>(null) }
    val courseId = TongjiCatalog.courseId
    val chapter = TongjiCatalog.chapters.firstOrNull { it.id == chapterId }
    val section = chapter?.sections?.firstOrNull { it.id == sectionId }

    if (openedCardId.isNotBlank()) {
        OriginalProcessPane(vm, openedCardId, onBack = { openedCardId = "" })
        return
    }
    if (statusKind.isNotBlank()) {
        StudyStatusDetail(vm, courseId, statusKind, onBack = { statusKind = "" }, onOpenMaterial = { vm.select(it) })
        return
    }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("资料收集", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold) }
        item {
            OutlinedTextField(query, { query = it }, label = { Text("搜索知识点") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
        if (openedCourse.isBlank()) {
            item {
                StudyInfoCard(Modifier.fillMaxWidth(), onClick = {
                    openedCourse = courseId; level = "chapter"; chapterId = ""; sectionId = ""
                }, featured = true) {
                    Text("高等数学", style = MaterialTheme.typography.titleLarge)
                    Text("同济大学数学系 · 第七版 · 上册与下册", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("点击查看课程目录", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        } else {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudyTextButton(onClick = { openedCourse = ""; level = "chapter"; chapterId = ""; sectionId = "" }) { Text("返回") }
                    Text("高等数学", style = MaterialTheme.typography.titleLarge)
                }
            }
            item { StudyStatusCards(vm, courseId) { statusKind = it } }
            item {
                val tasks = vm.data.searchTasks
                if (tasks.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("后台搜索任务（${tasks.size}）", style = MaterialTheme.typography.titleMedium)
                    tasks.forEach { task ->
                        val point = TongjiCatalog.find(task.topicId)
                        val running = vm.searchTaskRunning(task.topicId)
                        StudyInfoCard(Modifier.fillMaxWidth()) {
                            Text(point?.title ?: task.topicId, style = MaterialTheme.typography.titleMedium)
                            Text(when {
                                running && task.materialId.isBlank() -> "正在联网搜索"
                                running -> "正文已保存，正在整理知识点"
                                task.error.isNotBlank() -> task.error
                                task.materialId.isNotBlank() -> "正文已保存，等待整理知识点"
                                else -> "等待联网搜索"
                            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (running) {
                                    StudyTextButton(onClick = { vm.cancelSearchTask(task.topicId) }) { Text("停止") }
                                } else {
                                    StudyTextButton(onClick = { vm.retrySearchTask(task.topicId) }) {
                                        Text(if (task.materialId.isBlank()) "重新搜索" else "继续整理")
                                    }
                                    StudyTextButton(onClick = { vm.dismissSearchTask(task.topicId) }) { Text("忽略") }
                                }
                            }
                        }
                    }
                }
            }
            item {
                val pending = vm.data.knowledgeMerges.filter { it.status == "pending" }
                if (pending.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("待确认的知识点合并（${pending.size}）", style = MaterialTheme.typography.titleMedium)
                    pending.forEach { proposal ->
                        val existing = vm.data.knowledgeCards.firstOrNull { it.id == proposal.existingId }
                        val incoming = vm.data.knowledgeCards.firstOrNull { it.id == proposal.incomingId }
                        StudyInfoCard(Modifier.fillMaxWidth()) {
                            Text(proposal.title, style = MaterialTheme.typography.titleMedium)
                            Text(listOfNotNull(existing?.title?.let { "已有：$it" }, incoming?.title?.let { "新资料：$it" })
                                .joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (proposal.summary.isNotBlank()) Text(proposal.summary, style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StudyTextButton(enabled = vm.busy.isBlank(), onClick = { vm.resolveKnowledgeMerge(proposal.id, true) }) {
                                    Text("合并为一条")
                                }
                                StudyTextButton(enabled = vm.busy.isBlank(), onClick = { vm.resolveKnowledgeMerge(proposal.id, false) }) {
                                    Text("保留两条")
                                }
                            }
                        }
                    }
                }
            }
            if (query.isNotBlank()) {
                val matches = TongjiCatalog.points.filter { p ->
                    p.title.contains(query, true) || p.section.contains(query, true) || p.chapter.contains(query, true)
                }
                if (matches.isEmpty()) item { Text("没有找到匹配的知识点。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(matches, key = { "s-${it.id}" }) { point ->
                    StudyInfoCard(Modifier.fillMaxWidth(), onClick = { selectedPoint = point }) {
                        Text(point.title, style = MaterialTheme.typography.titleMedium)
                        Text("${point.chapter} · ${point.section}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else when (level) {
                "chapter" -> catalogVolumeList(vm) { chapterId = it; sectionId = ""; level = "section" }
                "section" -> {
                    if (chapter == null) item { Text("找不到这个章节。") }
                    else {
                        item {
                            Text(chapter.volume, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(chapter.sections, key = { it.id }) { item ->
                            val done = item.points.count { DailyLearning.done(vm.data, TongjiCatalog.courseId, it.id) }
                            DesignLink(item.title, "$done / ${item.points.size} 个知识点已完成", StudySymbol.Book) {
                                sectionId = item.id; level = "knowledge"
                            }
                        }
                    }
                }
                else -> {
                    if (section == null) item { Text("找不到这个小节。") }
                    else {
                        item {
                            Text(chapter?.title.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(section.points, key = { it.id }) { point ->
                            StudyInfoCard(Modifier.fillMaxWidth(), onClick = { selectedPoint = point }) {
                                Text(point.title, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }
        }
    }
    selectedPoint?.let { point ->
        val cards = vm.data.knowledgeCards.filter { it.suggestedTopicId == point.id || it.title == point.title }.sortedBy { it.order }
        val materials = vm.data.materials.filter { it.courseId == courseId && DailyLearning.topicId(it) == point.id && !it.archived }
        ModalBottomSheet(onDismissRequest = { selectedPoint = null }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${point.chapter} / ${point.section} / ${point.title}", style = MaterialTheme.typography.titleMedium)
                if (cards.isEmpty() && materials.isEmpty()) {
                    Text("这个知识点还没有收集到的资料。", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                cards.forEach { c ->
                    StudyInfoCard(Modifier.fillMaxWidth(), onClick = { selectedPoint = null; openedCardId = c.id }) {
                        Text(c.title, style = MaterialTheme.typography.titleMedium)
                        if (c.summary.isNotBlank()) Text(c.summary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                materials.forEach { material ->
                    StudyInfoCard(Modifier.fillMaxWidth(), onClick = { selectedPoint = null; vm.select(material.id) }) {
                        Text(material.title, style = MaterialTheme.typography.titleMedium)
                        Text("学习资料", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 原文展示：只显示原文，供核对；可带返回按钮在课程学习界面内就地显示。 */
@Composable
internal fun OriginalProcessPane(vm: StudyModel, cardId: String, onBack: (() -> Unit)? = null) {
    val card = vm.data.knowledgeCards.firstOrNull { it.id == cardId }
    val source = card?.let { c -> vm.data.materials.firstOrNull { it.id == c.sourceMaterialId } }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onBack != null) StudyTextButton(onClick = onBack) { Text("返回") }
                Text("归纳进程", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
        }
        if (card == null || source == null) {
            item { Text("找不到这份原文，可能已被删除。", style = MaterialTheme.typography.bodyMedium) }
        } else {
            item { Text(card.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium) }
            item {
                StudyInfoCard(Modifier.fillMaxWidth()) {
                    Text("原文材料", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    OriginalText(source.text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/** 归纳进程页：纯原文展示，供核对，不放任何操作按钮。 */
@Composable
internal fun OriginalProcessScreen(vm: StudyModel, cardId: String) {
    OriginalProcessPane(vm, cardId)
}

/** 学习页：只保留原文，下面只有一个“开始学习”按钮。 */
@Composable
internal fun MaterialStudyPane(vm: StudyModel, material: Material, back: (() -> Unit)?, onStart: () -> Unit) {
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (back != null) StudyTextButton(onClick = back) { Text("返回") }
                val course = vm.data.courses.firstOrNull { it.id == material.courseId }?.name ?: "未分类材料"
                Text(listOf(course, material.chapter, material.knowledge).filter { it.isNotBlank() }.joinToString(" / "),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(material.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                StudyInfoCard(Modifier.fillMaxWidth()) {
                    LearningSectionLabel("01", "原文材料")
                    if (material.text.isBlank()) Text("这份材料还没有可用的原文。")
                    else OriginalText(material.text, style = MaterialTheme.typography.bodyLarge)
                }
                StudyButton(onClick = onStart, enabled = vm.busy.isBlank() && material.text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()) { Text("开始学习") }
            }
        }
    }
}
