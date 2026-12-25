package com.example.studyflow

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.math.BigDecimal

@Composable
internal fun ExamPaperScreen(vm: StudyModel, courseId: String) {
    val course = vm.data.courses.firstOrNull { it.id == courseId }
    if (course == null) {
        LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Text("找不到这门课程。") }
            item { StudyTextButton(onClick = { vm.page = "复习" }) { Text("返回复习") } }
        }
        return
    }
    val latest = vm.data.examPapers.filter { it.courseId == courseId }.maxByOrNull { it.createdAt }
    var rebuilding by rememberSaveable(courseId) { mutableStateOf(false) }
    if (latest == null || rebuilding) {
        ExamBuilder(vm, course, latest, onCancel = if (latest == null) null else ({ rebuilding = false }),
            onGenerated = { rebuilding = false })
    } else {
        ExamPaperView(vm, latest, onNew = { rebuilding = true })
    }
}

@Composable
private fun ExamBuilder(vm: StudyModel, course: Course, latest: SavedExamPaper?,
                       onCancel: (() -> Unit)?, onGenerated: () -> Unit) {
    val topics = remember(vm.data, course.id) { Review.topics(vm.data, course.id) }
    val materials = remember(vm.data, course.id) {
        vm.data.materials.filter { it.courseId == course.id && !it.archived && it.text.isNotBlank() }
    }
    var sample by remember(course.id) { mutableStateOf("") }
    var outline by remember(course.id) { mutableStateOf<ExamOutline?>(null) }
    val points = remember(course.id) { mutableStateMapOf<ExamType, String>() }
    var count by rememberSaveable(course.id) { mutableStateOf("10") }
    var required by remember(course.id) { mutableStateOf(emptySet<String>()) }
    var excluded by remember(course.id) { mutableStateOf(emptySet<String>()) }
    var picking by remember(course.id) { mutableStateOf(false) }

    fun applyOutline(text: String) {
        val result = ExamPaper.scan(text, topics.map(Topic::name))
        outline = result
        points.clear()
        result.sections.forEach { section ->
            points[section.type] = section.points?.stripTrailingZeros()?.toPlainString().orEmpty()
        }
    }

    val sections = ExamType.entries.mapNotNull { type ->
        points[type]?.let { value -> ExamSection(type, value.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }) }
    }
    val total = count.toIntOrNull()
    val validWeights = points.values.all { it.isBlank() } || points.values.all { it.toBigDecimalOrNull()?.signum() == 1 }
    val validCount = total != null && total in 1..30
    val enoughForSections = total != null && sections.isNotEmpty() && total >= sections.size
    val requiredFits = total != null && required.size <= total
    val canGenerate = topics.isNotEmpty() && sections.isNotEmpty() && validWeights && validCount &&
        enoughForSections && requiredFits && vm.busy.isBlank()

    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            PageIntro("期末考卷", "把样卷结构和自选考点合成一份完整试卷。样卷文字只在本机分析。")
        }
        if (onCancel != null) item {
            StudyTextButton(onClick = onCancel) { Text("返回当前考卷") }
        }
        item { Text("试卷结构", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        if (materials.isNotEmpty()) item {
            StudyOutlinedButton(onClick = { picking = true }) { Text("选用本课程材料") }
        }
        item {
            OutlinedTextField(sample, {
                sample = it.take(TextCapacity.MATERIAL)
                outline = null
            }, Modifier.fillMaxWidth(), label = { Text("粘贴或载入样卷文字") }, minLines = 3, maxLines = 7)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyButton(enabled = sample.isNotBlank(), onClick = { applyOutline(sample) }) { Text("提取题型") }
                if (outline != null) Text(
                    if (outline!!.sections.isEmpty()) "未匹配到题型，可手动选择" else "已提取 ${outline!!.sections.size} 个题型",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp))
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ExamType.entries.forEach { type ->
                    FilterChip(type in points, {
                        if (type in points) points.remove(type) else points[type] = ""
                    }, { Text(type.label) })
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                points.forEach { (type, value) ->
                    OutlinedTextField(value, { replacement ->
                        if (replacement.matches(Regex("[0-9]{0,4}(?:\\.[0-9]{0,2})?"))) points[type] = replacement
                    }, label = { Text("${type.label}总分") }, singleLine = true)
                }
                OutlinedTextField(count, { count = it.filter(Char::isDigit).take(2) },
                    label = { Text("总题量（1–30）") }, singleLine = true)
                if (!validWeights) Text("各题型分值请全部填写，或全部留空。", color = MaterialTheme.colorScheme.error)
                if (sections.isNotEmpty() && total != null && total < sections.size) {
                    Text("总题量不能少于题型数量（${sections.size} 题）。", color = MaterialTheme.colorScheme.error)
                }
                if (required.isNotEmpty() && total != null && required.size > total) {
                    Text("必出知识点不能多于总题量。", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        item { HorizontalDivider() }
        item { Text("考试范围", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        item {
            Text("必出知识点会优先安排；不考的知识点不会出现。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (topics.isEmpty()) item {
            Text("这个课程还没有可出题的知识点。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(topics, key = { Review.key(it.name) }) { topic ->
            val name = topic.name
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                FilterChip(name in required, {
                    if (name in required) required = required - name
                    else { required = required + name; excluded = excluded - name }
                }, { Text("必出") })
                Spacer(Modifier.width(6.dp))
                FilterChip(name in excluded, {
                    if (name in excluded) excluded = excluded - name
                    else { excluded = excluded + name; required = required - name }
                }, { Text("不考") })
            }
        }
        if (sections.isNotEmpty() && total != null && topics.count { it.name !in excluded } > total) {
            item {
                Text("题量少于考点数时，会按错题和复习情况只覆盖部分考点。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            StudyButton(modifier = Modifier.fillMaxWidth(), enabled = canGenerate, onClick = {
                val number = requireNotNull(total)
                vm.generateExamPaper(course.id, sections, number, required, excluded) { onGenerated() }
            }) { Text("生成期末考卷") }
        }
        if (vm.busy.isNotBlank()) item {
            Text(vm.busy, style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (latest != null) item {
            StudyTextButton(onClick = onCancel ?: {}) { Text("返回当前考卷") }
        }
    }
    if (picking) StudyPanel("选择样卷材料", { picking = false }) {
        items(materials, key = Material::id) { material ->
            StudyTextButton(onClick = {
                sample = material.text
                applyOutline(material.text)
                picking = false
            }) { Text(material.title) }
        }
    }
}

@Composable
private fun ExamPaperView(vm: StudyModel, paper: SavedExamPaper, onNew: () -> Unit) {
    val questions = remember(paper.id) { paper.sections.flatMap(SavedExamSection::questions) }
    val numbers = remember(paper.id) { questions.withIndex().associate { it.value.id to it.index + 1 } }
    val answers = remember(paper.id) { mutableStateMapOf<String, String>() }
    LaunchedEffect(paper.id) {
        paper.answers.forEach { answers[it.questionId] = it.value }
    }
    val evaluation = paper.evaluation
    val allAnswered = questions.isNotEmpty() && questions.all { answers[it.id].orEmpty().isNotBlank() }
    val totalPoints = paper.sections.mapNotNull { it.points.toBigDecimalOrNull() }.fold(BigDecimal.ZERO, BigDecimal::add)
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(paper.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text("共 ${questions.size} 题" + if (totalPoints.signum() > 0) " · 满分 ${totalPoints.stripTrailingZeros().toPlainString()} 分" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StudyTextButton(enabled = vm.busy.isBlank(), onClick = onNew) { Text("重新出卷") }
            }
        }
        evaluation?.let { result ->
            item {
                StudyInfoCard(Modifier.fillMaxWidth(), featured = true) {
                    Text("本次评价", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(result.overall, style = MaterialTheme.typography.bodyMedium)
                    result.topics.forEach { item ->
                        Text("${item.topic} · ${Review.selfLevelLabel(item.level)}",
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(item.feedback, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        paper.sections.forEach { section ->
            item {
                val score = section.points.takeIf { it.isNotBlank() }?.let { " · 共 $it 分" }.orEmpty()
                Text("${section.type.label}（${section.questions.size} 题$score）",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            items(section.questions, key = SavedExamQuestion::id) { question ->
                ExamQuestionCard(question, numbers[question.id] ?: 0, answers[question.id].orEmpty(),
                    locked = evaluation != null) { value -> answers[question.id] = value }
            }
        }
        if (evaluation == null) item {
            StudyButton(modifier = Modifier.fillMaxWidth(), enabled = allAnswered && vm.busy.isBlank(), onClick = {
                vm.submitExamEvaluation(paper.id, answers.toMap())
            }) { Text("提交并评价") }
            if (!allAnswered) Text("完成全部题目后可提交。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (vm.busy.isNotBlank()) item {
            Text(vm.busy, style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ExamQuestionCard(question: SavedExamQuestion, number: Int, value: String,
                             locked: Boolean, onChange: (String) -> Unit) {
    val objective = question.answerIndexes.isNotEmpty()
    val selected = value.split(',').mapNotNull(String::toIntOrNull).filter { it in question.options.indices }.toSet()
    StudyInfoCard(Modifier.fillMaxWidth()) {
        Text("$number. ${question.stem}", style = MaterialTheme.typography.titleMedium)
        if (objective && !locked) {
            question.options.forEachIndexed { index, option ->
                val single = question.type != ExamType.MULTIPLE
                Row(Modifier.fillMaxWidth().clickable {
                    if (single) onChange(index.toString())
                    else {
                        val next = if (index in selected) selected - index else selected + index
                        onChange(next.sorted().joinToString(","))
                    }
                }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (single) RadioButton(selected = index in selected, onClick = null)
                    else Checkbox(checked = index in selected, onCheckedChange = null)
                    Text(option, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
        if (!objective && !locked) {
            OutlinedTextField(value, onChange, modifier = Modifier.fillMaxWidth(),
                label = { Text("你的答案") }, minLines = 2, maxLines = 8)
        }
        if (locked) {
            Text("你的答案：${answerText(question, value)}", style = MaterialTheme.typography.bodySmall)
            Text("参考答案：${question.answer}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary)
            if (question.explanation.isNotBlank()) Text(question.explanation, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun answerText(question: SavedExamQuestion, value: String): String {
    if (question.answerIndexes.isEmpty()) return value.ifBlank { "未作答" }
    if (value.isBlank()) return "未作答"
    val indexes = value.split(',').mapNotNull(String::toIntOrNull).filter { it in question.options.indices }
    if (indexes.isEmpty()) return "未作答"
    return indexes.sorted().joinToString("；") { index -> "${'A' + index}. ${question.options[index]}" }
}
