package com.example.studyflow

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun ExamPaperDialog(vm: StudyModel, courseId: String, close: () -> Unit) {
    var input by remember(courseId) { mutableStateOf("") }
    var picking by remember(courseId) { mutableStateOf(false) }
    var outline by remember(courseId) { mutableStateOf<ExamOutline?>(null) }
    var points by remember(courseId) { mutableStateOf<Map<ExamType, String>>(emptyMap()) }
    var questionCount by remember(courseId) { mutableStateOf("10") }
    var suggestions by remember(courseId) { mutableStateOf<List<ExamAllocation>?>(null) }
    var quote by remember(courseId) { mutableStateOf<ExamItem?>(null) }
    val coursesMaterials = vm.data.materials.filter { it.courseId == courseId && !it.archived && it.text.isNotBlank() }
    val seedCourse = vm.data.courses.any { it.id == courseId && it.seedVersion > 0 }
    val count = questionCount.toIntOrNull()
    val sections = points.map { (type, point) -> ExamSection(type, point.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }) }
    val validWeights = points.values.all { it.isBlank() } || sections.all { it.points != null }

    StudyPanel("样卷分析与出卷建议", close) {
        item {
            Text("使用有权处理的样卷。卷面文字仅在这台设备上分析。")
            if (coursesMaterials.isNotEmpty()) StudyTextButton(onClick = { picking = true }) { Text("选用本课程材料") }
            OutlinedTextField(input, { input = it.take(TextCapacity.MATERIAL); outline = null; suggestions = null },
                Modifier.fillMaxWidth(), label = { Text("粘贴或载入已核对的样卷文字") }, minLines = 3, maxLines = 7)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyButton(enabled = input.isNotBlank(), onClick = {
                    val result = ExamPaper.scan(input, Review.topics(vm.data, courseId).map(Topic::name))
                    outline = result
                    points = result.sections.associate { it.type to it.points?.stripTrailingZeros()?.toPlainString().orEmpty() }
                    suggestions = null
                }) { Text("提取卷面结构") }
                if (seedCourse) StudyTextButton(onClick = {
                    points = mapOf(ExamType.SINGLE to "100")
                    outline = null
                    suggestions = null
                }) { Text("用种子包题型") }
            }
        }
        outline?.let { result -> item {
            if (result.sections.isEmpty()) Text("未匹配到题型标题。可在下方手动选题型。")
            if (result.topics.isNotEmpty()) Text("命中本课程知识点 · ${result.topics.joinToString("、")}")
        } }
        item {
            Text("核对各题型的卷面总分", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ExamType.entries.forEach { type ->
                    FilterChip(type in points, {
                        points = if (type in points) points - type else points + (type to "")
                        suggestions = null
                    }, { Text(type.label) })
                }
            }
            points.forEach { (type, value) ->
                OutlinedTextField(value, { replacement ->
                    if (replacement.matches(Regex("[0-9]{0,4}(?:\\.[0-9]{0,2})?"))) {
                        points = points + (type to replacement)
                        suggestions = null
                    }
                }, label = { Text("${type.label}总分") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
            if (points.isNotEmpty() && points.values.all { it.isBlank() }) Text("各题型暂按相同分值分配。")
            if (!validWeights) Text("请填写所有已选题型的有效总分，或全部留空。")
            OutlinedTextField(questionCount, { questionCount = it.filter(Char::isDigit).take(2); suggestions = null },
                label = { Text("建议题量（1–30）") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            StudyButton(enabled = sections.isNotEmpty() && validWeights && count in 1..30, onClick = {
                suggestions = ExamPaper.suggest(vm.data, courseId, sections, requireNotNull(count))
            }) { Text("生成建议卷") }
        }
        suggestions?.let { paper ->
            item { Text("建议卷 · 依据已确认的卷面分值和本课程错题", style = MaterialTheme.typography.titleMedium) }
            items(paper, key = { it.section.type.name }) { group ->
                ElevatedCard {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${group.section.type.label} · 建议 ${group.desired} 题 · 已匹配 ${group.items.size} 题",
                            style = MaterialTheme.typography.titleSmall)
                        group.items.forEachIndexed { index, candidate ->
                            Text("${index + 1}. ${candidate.text}")
                            Text(candidate.rationale, style = MaterialTheme.typography.bodySmall)
                            if (candidate.quote.isNotBlank()) StudyTextButton(onClick = { quote = candidate }) { Text("查看题目依据") }
                        }
                        if (group.desired > group.items.size) Text("本课程还缺 ${group.desired - group.items.size} 道同题型题目。")
                    }
                }
            }
        }
    }
    if (picking) StudyPanel("选择样卷材料", { picking = false }) {
        items(coursesMaterials, key = Material::id) { material ->
            StudyTextButton(onClick = { input = material.text; outline = null; suggestions = null; picking = false }) { Text(material.title) }
        }
    }
    quote?.let { candidate -> AlertDialog(onDismissRequest = { quote = null }, title = { Text(candidate.topic.ifBlank { "题目依据" }) },
        text = { Text(candidate.quote, Modifier.heightIn(max = 290.dp).verticalScroll(rememberScrollState())) },
        confirmButton = { StudyTextButton(onClick = { quote = null }) { Text("关闭") } }) }
}
