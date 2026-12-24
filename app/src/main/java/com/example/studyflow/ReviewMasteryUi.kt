package com.example.studyflow

import androidx.compose.foundation.layout.*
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

private fun masteryDay(time: Long): String = SimpleDateFormat("MM月dd日", Locale.CHINA).format(Date(time))

@Composable
internal fun ReviewMasteryDialog(vm: StudyModel, courseId: String, topic: Topic, dismiss: () -> Unit) {
    val topicId = Review.key(topic.name)
    val record = vm.data.reviewSimplifications.firstOrNull { it.courseId == courseId && it.topicId == topicId }
    val material = vm.data.materials.filter {
        it.courseId == courseId && Review.key(it.knowledge) == Review.key(topic.name) && it.text.isNotBlank()
    }.sortedBy { it.archived }.firstOrNull()
    val source = material?.text.orEmpty()
    val mastery = Review.mastery(vm.data, topic)
    var editing by rememberSaveable(courseId, topicId) { mutableStateOf(record?.confirmedByUser != true) }
    var selfKnown by rememberSaveable(courseId, topicId) { mutableStateOf(record?.mastered == true) }
    val confirmed = if (!editing) record?.takeIf { it.confirmedByUser } else null

    AlertDialog(onDismissRequest = dismiss, title = { Text(topic.name) }, text = {
        Column(Modifier.heightIn(max = 600.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${mastery.status}${mastery.dueAt?.let { " · 下次 ${masteryDay(it)}" }.orEmpty()}",
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(mastery.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("独立验证 ${mastery.verified} 次 · 错题 ${mastery.wrong} 条", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider()
            if (confirmed != null) {
                val mastered = confirmed.mastered
                Text(if (mastered) "双方确认：已掌握" else "双方确认：还没掌握",
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (confirmed.aiVerdict.isNotBlank()) Text("AI 参考：${confirmed.aiVerdict}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (mastered) {
                    Text("后续只显示简化要点，正文不展示原文。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(confirmed.simplified.ifBlank { "简化要点尚未生成，请重新自检。" }, style = MaterialTheme.typography.bodyLarge)
                } else {
                    Text("下列材料在原文基础上扩展，并给出一个不附答案的变式。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(confirmed.expanded.ifBlank { "扩展材料尚未生成，请重新自检。" }, style = MaterialTheme.typography.bodyLarge)
                }
                StudyTextButton(onClick = { editing = true }) { Text("重新自检") }
            } else {
                Text("先自评，再让 AI 给参考判断；最终由你确认。AI 的本次判断不代表长期掌握。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!selfKnown, { selfKnown = false }, { Text("我不确定") })
                    FilterChip(selfKnown, { selfKnown = true }, { Text("我觉得熟悉") })
                }
                if (record?.aiVerdict?.isNotBlank() == true) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .55f),
                        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("AI 参考判断", style = MaterialTheme.typography.labelMedium)
                            Text(record.aiVerdict, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (source.isBlank()) {
                    Text("这个知识点没有可核对的原文，先生成或补充资料。", color = MaterialTheme.colorScheme.error)
                } else {
                    if (vm.canUseModel) {
                        StudyOutlinedButton(enabled = vm.busy.isBlank(), onClick = {
                            vm.judgeReviewMastery(courseId, topicId, topic.name, source, selfKnown)
                        }) { Text("让 AI 参考判断") }
                        Text("AI 只给参考；你点下“我已掌握”或“还没掌握”后才锁定结论。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("未连接模型，暂时无法生成简化或扩展材料。连接模型后再核对。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    StudyFold("查看原文依据", "生成简化/扩展时会使用这段原文") {
                        Text(source.take(4000), style = MaterialTheme.typography.bodySmall)
                    }
                    val hasAiReference = record?.aiVerdict?.isNotBlank() == true
                    if (!hasAiReference) Text("先让 AI 参考判断，再确认掌握结论；AI 未返回时不会锁定。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    StudyButton(modifier = Modifier.fillMaxWidth(),
                        enabled = vm.busy.isBlank() && vm.canUseModel && hasAiReference, onClick = {
                            editing = false
                            vm.generateReviewMaterial(courseId, topicId, topic.name, source, mastered = true,
                                aiVerdict = record?.aiVerdict.orEmpty(), confirmedByUser = true)
                        }) { Text("我已掌握，生成并确认简化要点") }
                    StudyOutlinedButton(modifier = Modifier.fillMaxWidth(),
                        enabled = vm.busy.isBlank() && vm.canUseModel && hasAiReference, onClick = {
                            editing = false
                            vm.generateReviewMaterial(courseId, topicId, topic.name, source, mastered = false,
                                aiVerdict = record?.aiVerdict.orEmpty(), confirmedByUser = true)
                        }) { Text("还没掌握，生成详细讲解") }
                    if (vm.busy.isNotBlank()) {
                        Text(vm.busy, style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } })
}
