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
    // D2：仅目录模式下按用户勾选的章节范围过滤（为空表示全部）。
    val scope = vm.selectedCatalogChapters
    for (volume in listOf("上册", "下册")) {
        val group = TongjiCatalog.chapters.filter { it.volume == volume && (scope.isEmpty() || it.id in scope) }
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
    // C5/C6/C7：新增资料后的“构建学习资料”入口 + 新旧知识点比对取舍。
    var showBuild by remember { mutableStateOf(false) }
    var compareMaterialId by remember { mutableStateOf("") }
    val courseId = TongjiCatalog.courseId
    val pendingCards = vm.data.knowledgeCards.filter { !it.confirmed && it.courseId == courseId }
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
        // C5：新增资料（尚未构建为知识点）后显示“构建学习资料”入口。
        val buildable = vm.data.materials.filter {
            it.courseId == courseId && !it.archived && it.text.isNotBlank() &&
                vm.data.knowledgeCards.none { card -> card.sourceMaterialId == it.id }
        }
        if (buildable.isNotEmpty()) {
            item {
                StudyOutlinedButton(onClick = { showBuild = true }) {
                    Text("构建学习资料（${buildable.size} 份待归纳）")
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
    // C5：选择待构建的资料 → 点“收集完毕”直接在目录下构建知识点（C2），随后比对新旧（C6）。
    if (showBuild) {
        val buildable = vm.data.materials.filter {
            it.courseId == courseId && !it.archived && it.text.isNotBlank() &&
                vm.data.knowledgeCards.none { card -> card.sourceMaterialId == it.id }
        }
        AlertDialog(onDismissRequest = { showBuild = false }, title = { Text("构建学习资料") }, text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (buildable.isEmpty()) Text("没有待构建的资料。")
                buildable.forEach { m ->
                    StudyTextButton(onClick = {
                        showBuild = false
                        compareMaterialId = m.id
                        vm.buildCardsFromMaterial(m.id)
                    }) { Text(m.title) }
                }
            }
        }, confirmButton = { TextButton(onClick = { showBuild = false }) { Text("关闭") } })
    }
    // C6/C7：比对新旧知识点，冲突项由用户选择保留新/旧或合并要点；无冲突已在 VM 直接归类。
    LaunchedEffect(compareMaterialId, vm.knowledgeCardMatches) {
        if (compareMaterialId.isNotBlank() && vm.knowledgeCardMatches.isEmpty() &&
            vm.data.knowledgeCards.any { it.sourceMaterialId == compareMaterialId && it.confirmed }) {
            compareMaterialId = ""
        }
    }
    if (compareMaterialId.isNotBlank() && vm.knowledgeCardMatches.isNotEmpty()) {
        AlertDialog(onDismissRequest = { }, title = { Text("新旧知识点比对") },
            text = {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("发现可能重复的知识点，请逐项取舍；相似项只保留一个。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    vm.knowledgeCardMatches.forEach { (newId, oldId) ->
                        val fresh = vm.data.knowledgeCards.firstOrNull { it.id == newId }
                        val old = vm.data.knowledgeCards.firstOrNull { it.id == oldId }
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("新：${fresh?.title.orEmpty()}", style = MaterialTheme.typography.titleSmall)
                                Text("旧：${old?.title.orEmpty()}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    StudyTextButton(onClick = { vm.resolveKnowledgeCardMatch(newId, keepNew = true, merge = false) }) { Text("保留新") }
                                    StudyTextButton(onClick = { vm.resolveKnowledgeCardMatch(newId, keepNew = false, merge = false) }) { Text("保留旧") }
                                    StudyTextButton(onClick = { vm.resolveKnowledgeCardMatch(newId, keepNew = true, merge = true) }) { Text("合并") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.finishKnowledgeComparison(compareMaterialId); compareMaterialId = "" }) { Text("完成并归入目录") } },
            dismissButton = null)
    }
    selectedPoint?.let { point ->
        val cards = vm.data.knowledgeCards.filter { it.confirmed && (it.suggestedTopicId == point.id || it.title == point.title) }.sortedBy { it.order }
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
