package com.example.studyflow

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun CourseReviewScreen(vm: StudyModel, courseId: String, tab: String) {
    val course = vm.data.courses.firstOrNull { it.id == courseId }
    if (course == null) {
        StudyTextButton(onClick = { vm.page = "复习" }) { Text("返回复习") }
        return
    }
    val data = vm.data
    val topics = remember(data, courseId) { Review.topics(data, courseId) }
    val queue = remember(data, courseId, vm.learningDate) { ReviewQueue.build(data, vm.learningDate, courseId) }
    var editing by remember(courseId) { mutableStateOf<Mistake?>(null) }
    var showRevoked by rememberSaveable(courseId) { mutableStateOf(false) }
    var merging by remember(courseId) { mutableStateOf<Mistake?>(null) }
    var selfTopic by remember(courseId) { mutableStateOf<Topic?>(null) }
    var query by rememberSaveable(courseId) { mutableStateOf("") }
    val allMistakes = remember(data, courseId) { Review.mistakes(data, courseId, includeRevoked = true) }
    LaunchedEffect(courseId, tab, vm.shareDifficulty) { if (tab == "课程复习" && vm.shareDifficulty) vm.refreshDifficulty() }
    val plan = data.plans.firstOrNull { it.kind == REVIEW_PLAN && it.courseId == courseId }
    val planSessions = data.planSessions.filter { it.kind == REVIEW_PLAN && it.courseId == courseId }
    Column(Modifier.widthIn(max = 850.dp).fillMaxSize()) {
        Column(Modifier.padding(start = 22.dp, top = 16.dp, end = 22.dp)) {
            Text(course.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            PrimaryTabRow(selectedTabIndex = reviewTabs.indexOf(tab).coerceAtLeast(0)) {
                reviewTabs.forEach { name ->
                    Tab(selected = tab == name, onClick = { vm.page = name }, text = {
                        Text(when (name) {
                            "课程复习" -> "复习"
                            "掌握度" -> "掌握度"
                            "错题本" -> "错题"
                            else -> name
                        }, maxLines = 1)
                    })
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (tab) {
                "课程复习" -> {
                    item {
                        StudyInfoCard(Modifier.fillMaxWidth(), featured = true) {
                            Text("本课程复习", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Text(if (queue.isEmpty()) "今天没有需要复习的内容。" else "按顺序完成本课程的知识点复习。",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            StudyButton(modifier = Modifier.fillMaxWidth(), enabled = queue.isNotEmpty(),
                                onClick = { vm.startReviewSession(courseId) }) { Text("开始复习") }
                        }
                    }
                    item {
                        DesignLink("期末考卷", "按样卷或自选考点生成一份完整试卷", StudySymbol.Text) {
                            vm.page = "期末考卷"
                        }
                    }
                    item {
                        DesignLink("复习计划",
                            plan?.let {
                                val sessions = planSessions.filter { it.date == vm.learningDate.toEpochDay() }
                                "每日 ${it.minutes} 分钟 · 今日 ${sessions.count { s -> s.completedAt == null }}/${sessions.size} 项"
                            } ?: "还没有按薄弱点安排的复习计划",
                            StudySymbol.History) { vm.page = "复习计划" }
                    }
                }
                "掌握度" -> {
                    if (topics.isEmpty()) item {
                        Text("先为课程材料关联知识点，或在错题本添加知识点。")
                    }
                    items(topics, key = { Review.key(it.name) }) { topic ->
                        MasteryTopicCard(data, topic) { selfTopic = topic }
                    }
                }
                else -> {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudyButton(onClick = { editing = Mistake(courseId = courseId, topic = "", question = "") }) { Text("添加错题") }
                            FilterChip(showRevoked, { showRevoked = !showRevoked }, { Text("已删") })
                        }
                    }
                    item {
                        OutlinedTextField(query, { query = it.take(120) }, label = { Text("搜索题目、知识点或错因") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true)
                    }
                    val visible = allMistakes.filter {
                        it.revoked == showRevoked && (query.isBlank() || (it.question + it.topic + it.cause).contains(query, true))
                    }
                    if (visible.isEmpty()) item {
                        Text(if (showRevoked) "暂无已删错题" else if (query.isBlank()) "暂无错题" else "没有匹配的错题")
                    }
                    items(visible, key = Mistake::id) { mistake ->
                        MistakeCard(vm, mistake) {
                            if (!mistake.revoked && mistake.topic.isNotBlank()) {
                                StudyTextButton(onClick = { vm.startReviewSession(courseId, mistake.topic) }) { Text("去巩固") }
                            }
                            StudyTextButton(onClick = { editing = mistake }) { Text("编辑") }
                            if (!mistake.revoked && visible.count { Review.key(it.topic) == Review.key(mistake.topic) } > 1) {
                                StudyTextButton(onClick = { merging = mistake }) { Text("合并") }
                            }
                            StudyTextButton(onClick = { vm.saveMistake(mistake.copy(revoked = !mistake.revoked)) }) {
                                Text(if (mistake.revoked) "恢复" else "撤销")
                            }
                        }
                    }
                }
            }
        }
    }
    selfTopic?.let { topic -> ReviewSelfAssessmentDialog(vm, courseId, topic) { selfTopic = null } }
    editing?.let { mistake -> EditMistake(mistake, { editing = null }) { edited -> vm.saveMistake(edited); editing = null } }
    merging?.let { primary ->
        val candidates = allMistakes.filter { !it.revoked && it.id != primary.id && Review.key(it.topic) == Review.key(primary.topic) }
        var selected by remember(primary.id) { mutableStateOf(emptySet<String>()) }
        AlertDialog(onDismissRequest = { merging = null }, title = { Text("合并同知识点错题") }, text = {
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                candidates.forEach { item -> Row {
                    Checkbox(item.id in selected, { selected = if (it) selected + item.id else selected - item.id })
                    Text(item.question, Modifier.padding(top = 12.dp))
                } }
            }
        }, confirmButton = { TextButton(enabled = selected.isNotEmpty(), onClick = {
            vm.mergeMistakes(primary, candidates.filter { it.id in selected }); merging = null
        }) { Text("合并") } }, dismissButton = { TextButton(onClick = { merging = null }) { Text("取消") } })
    }
}

@Composable
private fun MasteryTopicCard(data: StudyData, topic: Topic, onSelf: () -> Unit) {
    val level = Review.selfLevel(data, topic)
    StudyInfoCard(Modifier.fillMaxWidth()) {
        Text(topic.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(Review.selfLevelLabel(level), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
            StudyTextButton(onClick = onSelf) { Text("掌握程度") }
        }
    }
}

@Composable
internal fun EditMistake(item: Mistake, dismiss: () -> Unit, save: (Mistake) -> Unit) {
    var value by remember(item.id) { mutableStateOf(item) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(if (item.question.isBlank()) "添加错题" else "编辑错题") },
        text = { Column(Modifier.heightIn(max = 410.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value.question, { value = value.copy(question = it.take(4000)) }, label = { Text("题目") })
            OutlinedTextField(value.topic, { value = value.copy(topic = it.take(120)) }, label = { Text("知识点") })
            OutlinedTextField(value.wrongAnswer, { value = value.copy(wrongAnswer = it.take(4000)) }, label = { Text("原作答") })
            OutlinedTextField(value.errorType, { value = value.copy(errorType = it.take(80)) }, label = { Text("错误类型") })
            Text("题型", style = MaterialTheme.typography.labelMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                FilterChip(value.questionType.isBlank(), { value = value.copy(questionType = "") }, { Text("未标注") })
                ExamType.entries.forEach { type ->
                    FilterChip(value.questionType == type.name, { value = value.copy(questionType = type.name) }, { Text(type.label) })
                }
            }
            OutlinedTextField(value.difficulty, { value = value.copy(difficulty = it.take(20)) }, label = { Text("难度") })
            OutlinedTextField(value.cause, { value = value.copy(cause = it.take(4000)) }, label = { Text("错因") })
        } },
        confirmButton = { TextButton(enabled = value.question.isNotBlank(), onClick = {
            save(value.copy(question = value.question.trim(), topic = value.topic.trim()))
        }) { Text("保存") } }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
}
