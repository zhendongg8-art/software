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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun reviewDay(time: Long): String = SimpleDateFormat("MM月dd日", Locale.CHINA).format(Date(time))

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
    var source by remember(courseId) { mutableStateOf<Pair<String, String>?>(null) }
    var showRevoked by rememberSaveable(courseId) { mutableStateOf(false) }
    var merging by remember(courseId) { mutableStateOf<Mistake?>(null) }
    var preference by remember(courseId) { mutableStateOf<Topic?>(null) }
    var showExamPaper by remember(courseId) { mutableStateOf(false) }
    var masteryTopic by remember(courseId) { mutableStateOf<Topic?>(null) }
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
                        val dueCount = queue.count { it.kind == ReviewKind.DUE }
                        val mistakeTopics = queue.count { it.kind == ReviewKind.MISTAKE || it.mistakeCount > 0 }
                        val pendingCount = queue.count { it.kind == ReviewKind.PENDING || it.pendingCount > 0 }
                        StudyInfoCard(Modifier.fillMaxWidth(), featured = true) {
                            Text("本课程复习", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Text(if (queue.isEmpty()) "今天没有到期或待巩固的复习内容。"
                                else "${queue.size} 项 · 到期 $dueCount · 错题 $mistakeTopics · 待验证 $pendingCount",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            StudyButton(modifier = Modifier.fillMaxWidth(), enabled = queue.isNotEmpty(),
                                onClick = { vm.startReviewSession(courseId) }) { Text("开始复习") }
                        }
                    }
                    item {
                        DesignLink("复习计划",
                            plan?.let {
                                val sessions = planSessions.filter { it.date == vm.learningDate.toEpochDay() }
                                "每日 ${it.minutes} 分钟 · 今日 ${sessions.count { s -> s.completedAt == null }}/${sessions.size} 项"
                            } ?: "还没有按到期与薄弱点安排的复习计划",
                            StudySymbol.History) { vm.page = "复习计划" }
                    }
                    item {
                        StudyOutlinedButton(onClick = { showExamPaper = true }) { Text("样卷分析与出卷建议") }
                    }
                    item {
                        StudyFold("自选题组", "需要额外练习时，再按重要度、必出和排除自定义出题") {
                            PracticePanel(vm, courseId, topics) { source = it }
                        }
                    }
                }
                "掌握度" -> {
                    if (topics.isEmpty()) item {
                        Text("先为课程材料关联知识点，或在错题本添加知识点。")
                    }
                    topics.groupBy { it.chapter.ifBlank { "未分章节" } }.forEach { (chapter, entries) ->
                        item(key = "chapter:$chapter") {
                            Text(chapter, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        items(entries, key = { Review.key(it.name) }) { topic ->
                            MasteryTopicCard(vm, data, courseId, topic,
                                onCheck = { masteryTopic = topic },
                                onPreference = { preference = topic })
                        }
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
                        val topic = topics.firstOrNull { Review.key(it.name) == Review.key(mistake.topic) }
                        ElevatedCard {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text(mistake.question, style = MaterialTheme.typography.titleMedium)
                                Text(listOf(mistake.topic.ifBlank { "待关联知识点" }, mistake.errorType, mistake.difficulty, mistake.reason)
                                    .filter(String::isNotBlank).joinToString(" · "))
                                if (mistake.wrongAnswer.isNotBlank()) Text("原作答  ${mistake.wrongAnswer}")
                                if (mistake.cause.isNotBlank()) Text("错因  ${mistake.cause}")
                                if (topic != null) Text("${Review.mastery(data, topic).status} · 相关复习 ${data.practice.count {
                                    it.courseId == courseId && it.questionId == mistake.id
                                }} 次", style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (!mistake.revoked && mistake.topic.isNotBlank()) {
                                        StudyTextButton(onClick = { vm.startReviewSession(courseId, mistake.topic) }) { Text("去巩固") }
                                    }
                                    if (mistake.quote.isNotBlank() || mistake.materialId.isNotBlank())
                                        StudyTextButton(onClick = { source = mistake.materialId to mistake.quote }) { Text("出处") }
                                    StudyTextButton(onClick = { editing = mistake }) { Text("编辑") }
                                    if (!mistake.revoked && visible.count { Review.key(it.topic) == Review.key(mistake.topic) } > 1)
                                        StudyTextButton(onClick = { merging = mistake }) { Text("合并") }
                                    StudyTextButton(onClick = { vm.saveMistake(mistake.copy(revoked = !mistake.revoked)) }) {
                                        Text(if (mistake.revoked) "恢复" else "撤销")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    masteryTopic?.let { topic -> ReviewMasteryDialog(vm, courseId, topic) { masteryTopic = null } }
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
    preference?.let { topic ->
        val saved = data.topicPreferences.firstOrNull { it.courseId == courseId && Review.key(it.topic) == Review.key(topic.name) }
        var importance by remember(topic) { mutableIntStateOf(saved?.importance ?: 0) }
        var weakness by remember(topic) { mutableIntStateOf(saved?.weakness ?: 0) }
        AlertDialog(onDismissRequest = { preference = null }, title = { Text(topic.name) }, text = {
            Column {
                ReviewRating("章节重要度", listOf("未设置", "重要", "重点"), importance) { importance = it }
                ReviewRating("自评薄弱程度", listOf("未设置", "有疑问", "需巩固"), weakness) { weakness = it }
            }
        }, confirmButton = { TextButton(onClick = {
            vm.setTopicPreference(topic, importance, weakness); preference = null
        }) { Text("保存") } }, dismissButton = { TextButton(onClick = { preference = null }) { Text("取消") } })
    }
    if (showExamPaper) ExamPaperDialog(vm, courseId) { showExamPaper = false }
    source?.let { (id, quote) ->
        val material = data.materials.firstOrNull { it.id == id }
        AlertDialog(onDismissRequest = { source = null }, title = { Text(material?.title ?: "原文快照") },
            text = { Text(quote.ifBlank { "请打开材料查看原文。" }, Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { if (material != null) TextButton(onClick = { source = null; vm.select(id) }) { Text("打开材料") } },
            dismissButton = { TextButton(onClick = { source = null }) { Text("关闭") } })
    }
}

@Composable
private fun MasteryTopicCard(vm: StudyModel, data: StudyData, courseId: String, topic: Topic,
                            onCheck: () -> Unit, onPreference: () -> Unit) {
    val mastery = Review.mastery(data, topic)
    val confirmed = data.reviewSimplifications.firstOrNull {
        it.courseId == courseId && it.topicId == Review.key(topic.name) && it.confirmedByUser
    }
    StudyInfoCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(topic.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(mastery.status + (mastery.dueAt?.let { " · 下次 ${reviewDay(it)}" } ?: ""),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text("独立验证 ${mastery.verified} 次 · 错题 ${mastery.wrong} 条",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (confirmed != null) Text(if (confirmed.mastered) "已确认：只显示简化要点" else "已确认：显示详细扩展",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StudyTextButton(onClick = onCheck) { Text("核对掌握") }
            StudyTextButton(onClick = onPreference) { Text("设置重要度与自评") }
        }
    }
}

@Composable
private fun ReviewRating(label: String, options: List<String>, current: Int, change: (Int) -> Unit) {
    Text(label)
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        options.forEachIndexed { index, option -> FilterChip(current == index, { change(index) }, { Text(option) }) }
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

@Composable
private fun PracticePanel(vm: StudyModel, courseId: String, topics: List<Topic>, source: (Pair<String, String>) -> Unit) {
    var preferences by remember(courseId) { mutableStateOf(emptyMap<String, String>()) }
    var count by rememberSaveable(courseId) { mutableStateOf("5") }
    var set by remember(courseId) { mutableStateOf<ReviewSet?>(null) }
    var index by remember(courseId) { mutableIntStateOf(0) }
    val required = preferences.filterValues { it == "必出" }.keys
    val excluded = preferences.filterValues { it == "排除" }.keys
    val limit = count.toIntOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (topics.isEmpty()) Text("为课程材料或错题关联知识点后即可出题。")
        topics.forEach { topic ->
            val name = Review.key(topic.name)
            ReviewRating(topic.name, listOf("自动", "必出", "排除"),
                listOf("自动", "必出", "排除").indexOf(preferences[name] ?: "自动")) { mode ->
                preferences = preferences + (name to listOf("自动", "必出", "排除")[mode])
            }
        }
        OutlinedTextField(count, { count = it.filter(Char::isDigit).take(2) }, label = { Text("题量（1–20）") }, singleLine = true)
        if (limit != null && required.size > limit) Text("请增加题量，或减少必出知识点。")
        StudyButton(enabled = limit != null && limit in 1..20 && required.size <= limit && topics.isNotEmpty(), onClick = {
            set = Review.generate(vm.data, courseId, required, excluded, requireNotNull(limit), System.currentTimeMillis(), vm.difficultyHeat)
            index = 0
        }) { Text("生成本次复习题") }
        set?.let { result ->
            if (result.missingTopics.isNotEmpty()) Text("这些必出知识点缺少可用题目或原文：${result.missingTopics.joinToString("、")}")
            if (result.questions.isEmpty()) Text("本次没有符合要求的题目。可以调整排除项，或补充课程资料。")
            val question = result.questions.getOrNull(index)
            if (question != null) {
                key(question.id, result) {
                    var answer by remember { mutableStateOf("") }
                    var consulted by remember { mutableStateOf(false) }
                    var submitted by remember { mutableStateOf<String?>(null) }
                    val latest = vm.data.practice.lastOrNull { it.questionId == question.id && it.courseId == courseId }
                    val saved = submitted != null && latest != null && latest.id != submitted && vm.busy.isBlank()
                    HorizontalDivider()
                    Text("第 ${index + 1} / ${result.questions.size} 题 · ${question.topic}")
                    Text(question.stem, style = MaterialTheme.typography.titleMedium)
                    Text(question.reason)
                    if (question.quote.isNotBlank()) StudyTextButton(onClick = {
                        consulted = true
                        source(question.materialId to question.quote)
                    }) { Text("查看出处") }
                    OutlinedTextField(answer, { answer = it.take(4000) }, label = { Text("自己的作答") }, enabled = !saved,
                        modifier = Modifier.fillMaxWidth())
                    Text("自评会记录本次练习。独立验证会根据材料原文提供反馈。", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyTextButton(enabled = answer.isNotBlank() && !saved && vm.busy.isBlank(), onClick = {
                            submitted = latest?.id ?: ""
                            vm.savePractice(courseId, question, answer, true, consulted)
                        }) { Text("仍需巩固") }
                        StudyTextButton(enabled = answer.isNotBlank() && !saved && vm.busy.isBlank(), onClick = {
                            submitted = latest?.id ?: ""
                            vm.savePractice(courseId, question, answer, false, consulted)
                        }) { Text("记录自评") }
                        StudyTextButton(enabled = saved && index + 1 < result.questions.size, onClick = { index++ }) { Text("下一题") }
                    }
                    if (vm.canUseModel && question.quote.isNotBlank()) StudyOutlinedButton(
                        enabled = answer.isNotBlank() && !saved && vm.busy.isBlank(), onClick = {
                            submitted = latest?.id ?: ""
                            vm.savePractice(courseId, question, answer, needsWork = false, consulted = consulted, verify = true)
                        }) { Text("用原文验证作答") }
                    if (saved && latest?.feedback?.isNotBlank() == true) {
                        Text(latest.feedback)
                        if (latest.quote.isNotBlank()) Text("依据  ${latest.quote}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
