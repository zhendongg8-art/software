package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import java.time.LocalDate

@Composable
internal fun CourseReviewScreen(vm: StudyModel, courseId: String, tab: String) {
    val course = vm.data.courses.firstOrNull { it.id == courseId }
    if (course == null) {
        StudyTextButton(onClick = { vm.page = "复习" }) { Text("返回复习") }
        return
    }
    val data = vm.data
    val topics = remember(data, courseId) { Review.topics(data, courseId) }
    var editing by remember(courseId) { mutableStateOf<Mistake?>(null) }
    var source by remember(courseId) { mutableStateOf<Pair<String, String>?>(null) }
    var showRevoked by rememberSaveable(courseId) { mutableStateOf(false) }
    var merging by remember(courseId) { mutableStateOf<Mistake?>(null) }
    var preference by remember(courseId) { mutableStateOf<Topic?>(null) }
    var showExamPaper by remember(courseId) { mutableStateOf(false) }
    val allMistakes = remember(data, courseId) { Review.mistakes(data, courseId, includeRevoked = true) }
    LaunchedEffect(courseId, tab, vm.shareDifficulty) { if (tab == "复习出题" && vm.shareDifficulty) vm.refreshDifficulty() }
    LazyColumn(Modifier.widthIn(max = 850.dp).fillMaxSize(), contentPadding = PaddingValues(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text(course.name, style = MaterialTheme.typography.headlineSmall)
            PrimaryTabRow(selectedTabIndex = reviewTabs.indexOf(tab).coerceAtLeast(0)) {
                reviewTabs.forEach { name ->
                    Tab(selected = tab == name, onClick = { vm.page = name }, text = {
                        Text(when (name) {
                            "错题本" -> "错题"
                            "掌握度" -> "学习进度"
                            "复习出题" -> "出题"
                            else -> "计划"
                        }, maxLines = 1)
                    })
                }
            }
        }
        when (tab) {
            "错题本" -> {
                val visible = allMistakes.filter { it.revoked == showRevoked }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyButton(onClick = { editing = Mistake(courseId = courseId, topic = "", question = "") }) { Text("添加错题") }
                        FilterChip(showRevoked, { showRevoked = !showRevoked }, { Text("已删") })
                    }
                }
                if (visible.isEmpty()) item { Text("暂无错题") }
                items(visible, key = Mistake::id) { mistake ->
                    val topic = topics.firstOrNull { Review.key(it.name) == Review.key(mistake.topic) }
                    ElevatedCard {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(mistake.question, style = MaterialTheme.typography.titleMedium)
                            Text(listOf(mistake.topic.ifBlank { "待关联知识点" }, mistake.errorType, mistake.difficulty, mistake.reason)
                                .filter(String::isNotBlank).joinToString(" · "))
                            if (mistake.wrongAnswer.isNotBlank()) Text("原作答  ${mistake.wrongAnswer}")
                            if (mistake.cause.isNotBlank()) Text("错因  ${mistake.cause}")
                            if (topic != null) Text("${simpleStatus(Review.mastery(data, topic).status)} · 相关复习 ${data.practice.count {
                                it.courseId == courseId && it.questionId == mistake.id
                            }} 次", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
            "掌握度" -> {
                if (topics.isEmpty()) item { Text("先为课程材料关联知识点，或在错题本添加知识点。") }
                items(topics, key = { Review.key(it.name) }) { topic ->
                    val material = data.materials.firstOrNull { it.courseId == courseId && it.knowledge == topic.name }
                    val done = material?.let { DailyLearning.done(data, courseId, DailyLearning.topicId(it)) } == true
                    ElevatedCard {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(topic.name, style = MaterialTheme.typography.titleMedium)
                            Text(if (done) "已完成" else "待学习")
                            StudyTextButton(onClick = { preference = topic }) { Text("设置重要度与自评") }
                        }
                    }
                }
            }
            else -> {
                item { StudyOutlinedButton(onClick = { showExamPaper = true }) { Text("样卷分析与出卷建议") } }
                item { PracticePanel(vm, courseId, topics) { source = it } }
            }
        }
    }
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
            LaunchedEffect(result) { vm.prepareReviewChoices(result.questions) }
            if (result.missingTopics.isNotEmpty()) Text("这些必出知识点缺少可用题目或原文：${result.missingTopics.joinToString("、")}")
            if (result.questions.isEmpty()) Text("本次没有符合要求的题目。可以调整排除项，或补充课程资料。")
            val question = result.questions.getOrNull(index)
            if (question != null) {
                key(question.id, result) {
                    var picked by remember(question.id) { mutableIntStateOf(-1) }
                    HorizontalDivider()
                    Text("第 ${index + 1} / ${result.questions.size} 题 · ${question.topic}")
                    OriginalText(question.stem)
                    Text(question.reason)
                    val choice = vm.reviewChoices[question.id]
                    if (choice == null) {
                        var selfAnswer by remember(question.id) { mutableStateOf("") }
                        var selfChecked by remember(question.id) { mutableStateOf(false) }
                        Text("正在后台准备选项；离线或尚未生成时可先自己作答并自评。", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(selfAnswer, { selfAnswer = it.take(600) }, label = { Text("你的答案") },
                            modifier = Modifier.fillMaxWidth(), enabled = !selfChecked)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudyOutlinedButton(enabled = selfAnswer.isNotBlank() && !selfChecked && vm.busy.isBlank(),
                                onClick = { selfChecked = true; vm.answerReviewSelfCheck(courseId, question, selfAnswer, true) }) { Text("已掌握") }
                            StudyOutlinedButton(enabled = selfAnswer.isNotBlank() && !selfChecked && vm.busy.isBlank(),
                                onClick = { selfChecked = true; vm.answerReviewSelfCheck(courseId, question, selfAnswer, false) }) { Text("还不熟") }
                        }
                        if (selfChecked) Text("已记录自评结果；选项生成后可以再作答一次。", style = MaterialTheme.typography.bodySmall)
                    } else {
                        choice.options.forEachIndexed { position, option ->
                            StudyOutlinedButton(
                                onClick = { picked = position; vm.answerReviewChoice(courseId, question, choice, position) },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = picked < 0 && vm.busy.isBlank()
                            ) { Text("${'A' + position}. $option") }
                        }
                        if (picked >= 0) {
                            val right = picked == choice.answerIndex
                            Text(if (right) "回答正确" else "回答有误，正确答案是 ${'A' + choice.answerIndex}：${choice.options[choice.answerIndex]}",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (right) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                            Text(choice.explanation)
                        }
                    }
                    StudyButton(enabled = vm.busy.isBlank(), onClick = {
                        val material = vm.data.materials.firstOrNull { it.id == question.materialId && !it.archived }
                        if (material == null) vm.inform("题目对应资料已移除，请重新选择。")
                        else vm.openTutoringTarget(material.id, DailyLearning.topicId(material),
                            initialQuestion = question.stem.take(1000), purpose = "review")
                    }) { Text("开始分步复习") }
                    if (question.quote.isNotBlank()) StudyTextButton(onClick = { source(question.materialId to question.quote) }) { Text("原文出处") }
                    StudyTextButton(enabled = index + 1 < result.questions.size, onClick = { index++ }) { Text("下一题") }

                }
            }
        }
    }
}
