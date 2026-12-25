package com.example.studyflow

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 错题卡默认只露出题目摘要、错因和正确例题；原题全文、原作答和整段原文都折叠。
 * 正确例题缺失时由用户按需补全，补全后随错题保存。
 */
@Composable
internal fun MistakeCard(
    vm: StudyModel,
    mistake: Mistake,
    actions: @Composable RowScope.() -> Unit = {}
) {
    var detail by remember(mistake.id) { mutableStateOf(false) }
    var source by remember(mistake.id) { mutableStateOf(false) }
    val hasStudy = mistake.correctAnswer.isNotBlank() && mistake.example.isNotBlank()
    StudyInfoCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(mistake.topic.ifBlank { "未关联知识点" }, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (mistake.revoked) Text("已删", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(if (detail) mistake.question else MistakeSummary.question(mistake.question),
            style = MaterialTheme.typography.bodyLarge, maxLines = if (detail) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis)
        if (mistake.cause.isNotBlank()) {
            Text("错因：${Review.brief(mistake.cause, 120)}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (mistake.correctAnswer.isNotBlank()) {
            Text("正确思路", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(mistake.correctAnswer, style = MaterialTheme.typography.bodyMedium)
        }
        if (mistake.example.isNotBlank()) {
            Text("同类例题", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(mistake.example, style = MaterialTheme.typography.bodyMedium)
        }
        if (!hasStudy && !mistake.revoked) {
            StudyOutlinedButton(enabled = vm.busy.isBlank(), onClick = { vm.generateMistakeStudy(mistake) },
                modifier = Modifier.fillMaxWidth()) {
                Text("补全正确例题")
            }
        }
        if (mistake.quote.isNotBlank() || mistake.materialId.isNotBlank()) {
            StudyTextButton(onClick = { source = !source }) { Text(if (source) "收起原文依据" else "查看原文依据") }
            if (source) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .55f),
                    shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        if (mistake.quote.isNotBlank()) Text(mistake.quote, style = MaterialTheme.typography.bodySmall)
                        else Text("请打开材料查看原文。", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StudyTextButton(onClick = { detail = !detail }) { Text(if (detail) "收起详情" else "查看详情") }
            actions()
        }
        if (detail) {
            if (mistake.wrongAnswer.isNotBlank()) {
                Text("我的原作答", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(mistake.wrongAnswer, style = MaterialTheme.typography.bodyMedium)
            }
            if (mistake.errorType.isNotBlank() || mistake.difficulty.isNotBlank()) {
                Text(listOf(mistake.errorType, mistake.difficulty).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private object MistakeSummary {
    fun question(text: String): String = text.lineSequence().joinToString(" ").trim().take(160)
}
