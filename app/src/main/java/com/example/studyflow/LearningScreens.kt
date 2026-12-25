@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.example.studyflow

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/**
 * 课程学习界面：
 * - “我的课程”只显示课程名称卡片；
 * - 点击课程名称卡片进入课程目录：第一张卡片是“资料收集”，下面是三张状态卡和 上册/下册 → 章 → 节 → 知识点；
 * - “资料收集”库里是同一套层级目录，不是零散知识点；
 * - 课程学习界面里的所有跳转都留在本界面内（原文、归纳进程、状态卡、学习方式都在原地打开）。
 */
@Composable internal fun TongjiCourseScreen(vm: StudyModel, capture: (String, String) -> Unit) {
    var selected by remember { mutableStateOf<CatalogPoint?>(null) }
    var openedMaterialId by rememberSaveable { mutableStateOf("") }
    var openedCardId by rememberSaveable { mutableStateOf("") }
    var tutoringMaterialId by rememberSaveable { mutableStateOf("") }
    var tutoringSessionId by rememberSaveable { mutableStateOf("") }
    var statusKind by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val chapter = TongjiCatalog.chapters.firstOrNull { it.id == vm.catalogChapterId }
    val section = chapter?.sections?.firstOrNull { it.id == vm.catalogSectionId }
    val title = when (vm.catalogLevel) {
        "chapter" -> "课程章节"
        "collection" -> "资料收集"
        "section" -> chapter?.title ?: "课程小节"
        "knowledge" -> section?.title ?: "课程知识点"
        else -> "课程学习"
    }

    // 在界面内返回时优先收起弹层，而不是退出目录。
    if (openedMaterialId.isNotBlank() || openedCardId.isNotBlank() || statusKind.isNotBlank()) {
        BackHandler {
            if (statusKind.isNotBlank()) statusKind = ""
            else if (openedCardId.isNotBlank()) openedCardId = ""
            else openedMaterialId = ""
        }
    }

    when {
        openedMaterialId.isNotBlank() -> {
            val material = vm.data.materials.firstOrNull { it.id == openedMaterialId }
            if (material == null) {
                StudyInfoCard(Modifier.padding(24.dp)) { Text("找不到这份材料") }
            } else {
                MaterialStudyPane(vm, material, back = { openedMaterialId = "" }) {
                    tutoringMaterialId = material.id
                    tutoringSessionId = ""
                }
            }
        }
        openedCardId.isNotBlank() -> OriginalProcessPane(vm, openedCardId, onBack = { openedCardId = "" })
        statusKind.isNotBlank() -> StudyStatusDetail(vm, TongjiCatalog.courseId, statusKind,
            onBack = { statusKind = "" }, onOpenMaterial = { openedMaterialId = it })
        else -> LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Text(title, style = MaterialTheme.typography.headlineSmall) }
            when (vm.catalogLevel) {
                "course" -> {
                    item {
                        StudyInfoCard(Modifier.fillMaxWidth(), onClick = vm::openCatalogChapters, featured = true) {
                            Text("课程", style = MaterialTheme.typography.titleLarge)
                            Text("同济大学数学系 · 第七版 · 上册与下册", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("点击进入课程目录", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    // D2：仅目录模式提供章节范围勾选。
                    if (vm.catalogOnly) {
                        item {
                            var expanded by remember { mutableStateOf(false) }
                            StudyOutlinedButton(onClick = { expanded = !expanded }) { Text("选择目录范围（${if (vm.selectedCatalogChapters.isEmpty()) "全部" else "${vm.selectedCatalogChapters.size} 章"}）") }
                            if (expanded) Column {
                                TongjiCatalog.chapters.forEach { ch ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = vm.selectedCatalogChapters.isEmpty() || ch.id in vm.selectedCatalogChapters, onCheckedChange = { checked ->
                                            val current = if (vm.selectedCatalogChapters.isEmpty()) TongjiCatalog.chapters.map { it.id }.toSet() else vm.selectedCatalogChapters
                                            vm.selectedCatalogChapters = if (checked) current + ch.id else current - ch.id
                                        })
                                        Text("${ch.volume} · ${ch.title}")
                                    }
                                }
                                StudyTextButton(onClick = { vm.selectedCatalogChapters = emptySet() }) { Text("恢复全部") }
                            }
                        }
                    }
                }
                "chapter", "collection" -> {
                    if (vm.catalogLevel == "collection") {
                        item {
                            OutlinedTextField(query, { query = it }, label = { Text("搜索知识点") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true)
                        }
                    } else if (!vm.catalogOnly) {
                        item {
                            StudyInfoCard(Modifier.fillMaxWidth(), onClick = vm::openCollectionLibrary, featured = true) {
                                Text("资料收集", style = MaterialTheme.typography.titleLarge)
                                Text("${vm.data.knowledgeCards.size} 张知识点卡片 · 点击进入资料收集库",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    if (vm.catalogLevel == "collection" && query.isNotBlank()) {
                        val matches = TongjiCatalog.points.filter { p ->
                            p.title.contains(query, true) || p.section.contains(query, true) || p.chapter.contains(query, true)
                        }
                        if (matches.isEmpty()) item { Text("没有找到匹配的知识点。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        items(matches, key = { "s-${it.id}" }) { point ->
                            StudyInfoCard(Modifier.fillMaxWidth(), onClick = { selected = point }) {
                                Text(point.title, style = MaterialTheme.typography.titleMedium)
                                Text("${point.chapter} · ${point.section}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        item { StudyStatusCards(vm, TongjiCatalog.courseId) { statusKind = it } }
                        catalogVolumeList(vm) { vm.openCatalogSections(it) }
                    }
                }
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
                                vm.openCatalogKnowledge(item.id)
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
                            val done = DailyLearning.done(vm.data, TongjiCatalog.courseId, point.id)
                            StudyInfoCard(Modifier.fillMaxWidth(), onClick = { selected = point }) {
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text(point.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                    Text(if (done) "已完成" else "开始学习", color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 学习方式弹窗（四级模式选择 / 四级学习会话）。
    tutoringMaterialId.takeIf { it.isNotBlank() }?.let { id ->
        vm.data.materials.firstOrNull { it.id == id }?.let { m ->
            TutoringDialog(vm, m, initialSessionId = tutoringSessionId.ifBlank { null }) {
                tutoringMaterialId = ""
                tutoringSessionId = ""
            }
        }
    }

    selected?.let { point -> ModalBottomSheet(onDismissRequest = { selected = null }) {
        val outline = vm.data.studyOutline.filter { it.courseId == TongjiCatalog.courseId && it.topicId == point.id }.sortedBy { it.order }
        val cards = vm.data.knowledgeCards.filter { it.suggestedTopicId == point.id || it.title == point.title }.sortedBy { it.order }
        val existing = vm.data.materials.filter {
            it.courseId == TongjiCatalog.courseId && !it.archived && it.text.isNotBlank() && DailyLearning.topicId(it) != point.id
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("${point.chapter} / ${point.section} / ${point.title}", style = MaterialTheme.typography.titleMedium)
            // 上面的知识点目录：已添加知识点按顺序排列，四级学习方式放在这里。
            Text("已添加知识点 · 按顺序学习", style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
            if (outline.isEmpty() && cards.isEmpty()) {
                Text("这个知识点还没有已添加的学习内容。", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            outline.forEachIndexed { idx, o ->
                val materialId = o.materialIds.firstOrNull { id -> vm.data.materials.any { it.id == id } }
                    ?: vm.data.materials.firstOrNull { it.courseId == TongjiCatalog.courseId && DailyLearning.topicId(it) == point.id }?.id
                val done = DailyLearning.done(vm.data, TongjiCatalog.courseId, point.id)
                val planId = vm.data.planSessions.firstOrNull {
                    it.kind == LEARNING_PLAN && it.courseId == TongjiCatalog.courseId && it.topicId == point.id &&
                        it.date == vm.learningDate.toEpochDay() && it.completedAt == null
                }?.id.orEmpty()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudyTextButton(onClick = {
                        if (materialId != null) { selected = null; openedMaterialId = materialId }
                    }) { Text("${idx + 1}. ${o.title}") }
                    if (materialId != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudyButton(enabled = !done && vm.busy.isBlank(), onClick = {
                                selected = null
                                vm.openLearningFlow(materialId, point.id, planId)
                            }) { Text(if (done) "已完成" else "开始学习") }
                            StudyOutlinedButton(enabled = vm.busy.isBlank(), onClick = {
                                selected = null
                                vm.startTutoring(materialId, o.title, TutoringMode.A, false) { id ->
                                    tutoringMaterialId = materialId
                                    tutoringSessionId = id
                                }
                            }) { Text("学习诊断") }
                        }
                        StudyFold("更多学习方式", "提示、突破、完整突破等诊断档位") {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                TutoringMode.fourLevels.filter { it != TutoringMode.A }.forEach { option ->
                                    FilterChip(selected = false, onClick = {
                                        selected = null
                                        vm.startTutoring(materialId, o.title, option, false) { id ->
                                            tutoringMaterialId = materialId
                                            tutoringSessionId = id
                                        }
                                    }, label = { Text(option.label) })
                                }
                            }
                        }
                    }
                }
            }
            cards.forEach { c ->
                StudyTextButton(onClick = { selected = null; openedCardId = c.id }) { Text("· ${c.title}") }
            }
            HorizontalDivider()
            // 选择学习方式放在最下面：只保留“联网搜索知识点”和“使用已有资料”。
            // D5：有内容只走学习；D6：无内容显示联网搜索；D7：搜索入口不提供文件/拍照上传。
            val hasContent = outline.isNotEmpty() || cards.isNotEmpty()
            if (hasContent) {
                Text("继续学习", style = MaterialTheme.typography.titleLarge)
                val firstMaterialId = outline.firstNotNullOfOrNull { o ->
                    o.materialIds.firstOrNull { id -> vm.data.materials.any { it.id == id } }
                } ?: vm.data.materials.firstOrNull { it.courseId == TongjiCatalog.courseId && DailyLearning.topicId(it) == point.id }?.id
                if (firstMaterialId != null) {
                    StudyButton(enabled = vm.busy.isBlank(), onClick = {
                        selected = null
                        vm.openLearningFlow(firstMaterialId, point.id)
                    }) { Text("开始学习") }
                }
            } else {
                Text("这个知识点还没有学习内容", style = MaterialTheme.typography.titleLarge)
                StudyButton(enabled = vm.busy.isBlank(), onClick = { selected = null; vm.searchPoint(point) }) { Text("联网搜索这个知识点") }
                StudyFold("使用已有资料",
                    if (existing.isEmpty()) "没有可用的已有资料" else "从已有资料中选择（${existing.size} 份）") {
                    existing.forEach { material ->
                        StudyTextButton(enabled = vm.busy.isBlank(), onClick = {
                            selected = null
                            vm.useMaterialForPoint(point, material.id)
                        }) { Text(material.title) }
                    }
                }
            }
        }
    } }
}

@Composable internal fun TodayArrangement(vm: StudyModel, courseId: String = TongjiCatalog.courseId) {
    val today = vm.learningDate.toEpochDay()
    val sessions = vm.data.planSessions.filter {
        it.kind == LEARNING_PLAN && it.courseId == courseId && it.date == today && it.topicId.isNotBlank()
    }
    val completed = sessions.count { it.completedAt != null }
    StudyInfoCard(Modifier.fillMaxWidth()) {
        Text("今日安排", style = MaterialTheme.typography.titleLarge)
        if (sessions.isEmpty()) {
            val outline = vm.data.studyOutline.filter { it.courseId == courseId }
            Text(when {
                outline.isEmpty() -> "先生成学习提纲，安排今天的学习。"
                outline.all { DailyLearning.done(vm.data, courseId, it.topicId) } -> "所选提纲已全部完成"
                else -> "今日尚未安排任务，请检查计划设置。"
            })
        } else {
            Text(if (completed == sessions.size) "已完成" else "已完成 $completed / ${sessions.size} 项")
            LinearProgressIndicator(progress = { completed.toFloat() / sessions.size }, modifier = Modifier.fillMaxWidth())
            sessions.forEach { session ->
                ListItem(headlineContent = { Text(session.topic) }, supportingContent = {
                    Text("${session.reason} · ${session.minutes} 分钟")
                }, trailingContent = {
                    StudyTextButton(enabled = session.completedAt == null, onClick = {
                        val entry = vm.data.studyOutline.find { it.courseId == courseId && it.topicId == session.topicId }
                        val material = vm.data.materials.firstOrNull { it.courseId == courseId && DailyLearning.topicId(it) == session.topicId && !it.archived }
                            ?: entry?.materialIds?.firstNotNullOfOrNull { id -> vm.data.materials.find { it.id == id } }
                        if (material != null) vm.openLearningFlow(material.id, session.topicId, session.id)
                        else vm.inform("关联资料已移除，请重新生成提纲。")
                    }) { Text(if (session.completedAt != null) "已完成" else "去学习") }
                })
            }
        }
    }
}

@Composable internal fun LearningPlanScreen(vm: StudyModel) {
    val courseId = TongjiCatalog.courseId
    val plan = vm.data.plans.find { it.id == courseId }
    var goal by rememberSaveable { mutableStateOf(plan?.goal ?: "学习高等数学") }
    var minutes by rememberSaveable { mutableStateOf((plan?.minutes ?: 30).toString()) }
    var days by rememberSaveable { mutableStateOf((plan?.days ?: 7).toString()) }
    var scope by rememberSaveable { mutableStateOf(plan?.scope ?: "全部资料") }
    var chooseScope by remember { mutableStateOf(false) }
    var tutoringMaterialId by rememberSaveable { mutableStateOf("") }
    var tutoringSessionId by rememberSaveable { mutableStateOf("") }
    val outline = vm.data.studyOutline.filter { it.courseId == courseId }
    val done = outline.count { DailyLearning.done(vm.data, courseId, it.topicId) }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Text("高等数学 · 根据已有资料生成学习提纲", style = MaterialTheme.typography.bodyMedium) }
        item { StudyInfoCard(Modifier.fillMaxWidth()) {
            OutlinedTextField(goal, { goal = it }, label = { Text("学习目标") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, label = { Text("每日分钟数") }, modifier = Modifier.weight(1f))
                OutlinedTextField(days, { days = it.filter(Char::isDigit).take(3) }, label = { Text("计划天数") }, modifier = Modifier.weight(1f))
            }
            StudyOutlinedButton(onClick = { chooseScope = true }) { Text("学习范围 · $scope") }
            StudyButton(enabled = vm.busy.isBlank(), onClick = { vm.generateLearningPlan(courseId, goal, minutes.toIntOrNull() ?: 0, days.toIntOrNull() ?: 0, scope) }) {
                Text(if (outline.isEmpty()) "生成学习提纲" else "更新学习提纲")
            }
            if (vm.data.materials.none { it.courseId == courseId && it.text.isNotBlank() && !it.archived }) {
                Text("请先导入资料或联网获取知识点内容。")
                StudyTextButton(onClick = { vm.page = "我的课程" }) { Text("前往课程") }
            }
        } }
        if (plan != null) item { StudyInfoCard(Modifier.fillMaxWidth()) {
            Text(if (outline.isNotEmpty() && done == outline.size) "计划已完成" else "学习进度", style = MaterialTheme.typography.titleMedium)
            Text("$done / ${outline.size} 个知识点")
            LinearProgressIndicator(progress = { if (outline.isEmpty()) 0f else done.toFloat() / outline.size }, modifier = Modifier.fillMaxWidth())
            val target = LocalDate.ofEpochDay(plan.start).plusDays(plan.days.toLong() - 1)
            Text("目标日期 $target")
            if (vm.learningDate.isAfter(target) && done < outline.size) Text("已超过原计划时间，继续完成剩余内容。", color = MaterialTheme.colorScheme.error)
        } }
        item { TodayArrangement(vm, courseId) }
        item { Text("学习规划", style = MaterialTheme.typography.titleLarge) }
        if (outline.isEmpty()) item { Text("生成后将在这里显示完整提纲。") }
        items(outline, key = { it.id }) { entry ->
            val done = DailyLearning.done(vm.data, courseId, entry.topicId)
            val material = vm.data.materials.firstOrNull {
                it.id in entry.materialIds && !it.archived
            } ?: vm.data.materials.firstOrNull {
                it.courseId == courseId && DailyLearning.topicId(it) == entry.topicId && !it.archived
            }
            val planId = vm.data.planSessions.firstOrNull {
                it.kind == LEARNING_PLAN && it.courseId == courseId && it.topicId == entry.topicId &&
                    it.date == vm.learningDate.toEpochDay() && it.completedAt == null
            }?.id.orEmpty()
            StudyInfoCard(Modifier.fillMaxWidth()) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium)
                Text(entry.summary)
                Text("${entry.minutes} 分钟 · ${if (done) "已完成" else "待学习"}")
                if (material == null) {
                    Text("还没有关联可用的学习资料。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyButton(
                            enabled = !done && vm.busy.isBlank() && material.text.isNotBlank(),
                            onClick = { vm.openLearningFlow(material.id, entry.topicId, planId) }
                        ) { Text(if (done) "已完成" else "开始学习") }
                        StudyOutlinedButton(enabled = vm.busy.isBlank(), onClick = {
                            vm.startTutoring(material.id, entry.title, TutoringMode.A, false) { id ->
                                tutoringMaterialId = material.id
                                tutoringSessionId = id
                            }
                        }) { Text("学习诊断") }
                    }
                }
                StudyFold("资料来源（${entry.materialIds.size}）", "查看这条提纲引用的材料") {
                    entry.materialIds.forEach { id -> vm.data.materials.find { it.id == id }?.let { item ->
                        StudyTextButton(onClick = { vm.select(id) }) { Text(item.title) }
                    } }
                }
            }
        }
    }
    if (chooseScope) AlertDialog(onDismissRequest = { chooseScope = false }, title = { Text("学习范围") }, text = {
        androidx.compose.foundation.lazy.LazyColumn {
            items(listOf("全部资料") + vm.data.materials.filter { it.courseId == courseId && it.chapter.isNotBlank() }.map { it.chapter }.distinct()) { name ->
                StudyTextButton(onClick = { scope = name; chooseScope = false }) { Text(name) }
            }
        }
    }, confirmButton = { StudyTextButton(onClick = { chooseScope = false }) { Text("关闭") } })
    tutoringMaterialId.takeIf { it.isNotBlank() }?.let { id ->
        vm.data.materials.firstOrNull { it.id == id }?.let { material ->
            TutoringDialog(vm, material, initialSessionId = tutoringSessionId.ifBlank { null }) {
                tutoringMaterialId = ""
                tutoringSessionId = ""
            }
        }
    }
}

@Composable internal fun TopicLearningActions(vm: StudyModel, material: Material) {
    var issue by rememberSaveable(material.id) { mutableStateOf<String?>(null) }
    val topicId = DailyLearning.topicId(material)
    val done = DailyLearning.done(vm.data, material.courseId, topicId)
    val planId = vm.data.planSessions.firstOrNull {
        it.kind == LEARNING_PLAN && it.courseId == material.courseId && it.topicId == topicId &&
            it.date == vm.learningDate.toEpochDay() && it.completedAt == null
    }?.id.orEmpty()
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StudyButton(enabled = !done && vm.busy.isBlank() && material.text.isNotBlank(), onClick = {
            vm.openLearningFlow(material.id, topicId, planId)
        }) { Text(if (done) "已完成" else "开始学习") }
        StudyOutlinedButton(onClick = { issue = "" }) { Text("还没弄懂") }
    }
    if (material.text.isBlank()) Text("导入资料或联网获取内容后，开始学习。")
    else if (!done) Text("完成一次独立作答并通过核对后，这个知识点才算完成。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    issue?.let { value -> AlertDialog(onDismissRequest = { issue = null }, title = { Text("哪里还没弄懂？") }, text = {
        OutlinedTextField(value, { issue = it }, label = { Text("写下问题") })
    }, confirmButton = { StudyTextButton(enabled = value.isNotBlank(), onClick = { vm.markIssue(material, value); issue = null }) { Text("加入错题本") } },
        dismissButton = { StudyTextButton(onClick = { issue = null }) { Text("取消") } }) }
}

@Composable internal fun MistakesNotebook(vm: StudyModel) {
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("还没弄懂") }
    var editing by remember { mutableStateOf<Mistake?>(null) }
    var showResolved by rememberSaveable { mutableStateOf(false) }
    val issues = vm.data.learningIssues.filter { it.resolved == showResolved &&
        (it.question + TongjiCatalog.find(it.topicId)?.title.orEmpty()).contains(query, true) }
    val mistakes = vm.data.courses.flatMap { Review.mistakes(vm.data, it.id) }.filter { (it.question + it.topic + it.cause).contains(query, true) }
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { OutlinedTextField(query, { query = it }, label = { Text("搜索问题或知识点") }, modifier = Modifier.fillMaxWidth()) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("还没弄懂", "我的错题").forEach { name -> FilterChip(group == name, { group = name }, { Text(name) }) }
        } }
        if (group == "还没弄懂") {
            item { FilterChip(showResolved, { showResolved = !showResolved }, { Text("查看已解决") }) }
            if (issues.isEmpty()) item { Text(if (showResolved) "还没有已解决的问题" else "学习时标记还没弄懂，问题就会显示在这里。") }
            issues.groupBy { it.topicId }.forEach { (topic, entries) ->
                item { Text(TongjiCatalog.find(topic)?.title ?: vm.data.materials.find { it.id == entries.first().materialId }?.knowledge.orEmpty().ifBlank { "我的问题" }, style = MaterialTheme.typography.titleMedium) }
                items(entries, key = { it.id }) { entry -> StudyInfoCard(Modifier.fillMaxWidth()) {
                    Text(entry.question)
                    Row {
                        StudyTextButton(onClick = {
                            vm.openLearningFlow(entry.materialId, entry.topicId.ifBlank {
                                vm.data.materials.firstOrNull { it.id == entry.materialId }?.let { DailyLearning.topicId(it) }.orEmpty()
                            })
                        }) { Text("继续学习") }
                        StudyTextButton(enabled = !entry.resolved, onClick = { vm.resolveIssue(entry.id) }) { Text(if (entry.resolved) "已解决" else "标记已解决") }
                    }
                } }
            }
        } else {
            item { StudyButton(onClick = { editing = Mistake(courseId = TongjiCatalog.courseId, topic = "", question = "") }) { Text("添加错题") } }
            if (mistakes.isEmpty()) item { Text("练习中的错题和手动添加的题目会保存在这里。") }
            mistakes.groupBy { it.topic }.forEach { (topic, entries) ->
                item { Text(topic.ifBlank { "未分类错题" }, style = MaterialTheme.typography.titleMedium) }
                items(entries, key = { it.id }) { mistake ->
                    MistakeCard(vm, mistake) {
                        if (!mistake.revoked && mistake.topic.isNotBlank()) {
                            StudyTextButton(onClick = { vm.startReviewSession(mistake.courseId, mistake.topic) }) { Text("去巩固") }
                        }
                        StudyTextButton(onClick = { editing = mistake }) { Text("编辑") }
                    }
                }
            }
        }
    }
    editing?.let { item -> EditMistake(item, { editing = null }) { vm.saveMistake(it); editing = null } }
}
