package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class ReviewSessionQuestion(val item: ReviewQueueItem, val question: ReviewQuestion)
internal data class ReviewSession(val questions: List<ReviewSessionQuestion>, val skipped: Int)

private fun reviewDay(time: Long): String = SimpleDateFormat("MM月dd日", Locale.CHINA).format(Date(time))

@Composable
internal fun ReviewSessionDialog(vm: StudyModel) {
    val session = vm.reviewSession ?: return
    if (session.questions.isEmpty()) return
    if (vm.reviewSummary) {
        ReviewSessionSummary(vm, session)
        return
    }
    val index = vm.reviewIndex.coerceIn(0, session.questions.lastIndex)
    val entry = session.questions[index]
    val question = entry.question
    var answer by rememberSaveable(index, question.id) { mutableStateOf("") }
    var consulted by rememberSaveable(index, question.id) { mutableStateOf(false) }
    var showSource by rememberSaveable(index, question.id) { mutableStateOf(false) }
    val result = vm.reviewResults[index]
    val canVerify = vm.canUseModel && question.quote.isNotBlank()
    val next = session.questions.getOrNull(index + 1)
    val due = vm.data.spacedRepetition.firstOrNull {
        it.courseId == entry.item.courseId && Review.key(it.topic) == Review.key(entry.item.topic)
    }?.due

    StudyPanel("复习 ${index + 1}/${session.questions.size}", { vm.closeReviewSession() }) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = {}, label = { Text(entry.item.kind.label) })
                Text("${entry.item.courseId.takeIf { it.isNotBlank() }?.let { id -> vm.data.courses.find { it.id == id }?.name.orEmpty() }.orEmpty()} · ${entry.item.topic}",
                    modifier = Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(entry.item.topic, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(entry.item.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (session.skipped > 0) {
                Text("另有 ${session.skipped} 项本次未纳入，仍保留在今日队列。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Text("先回忆，再核对", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(question.stem, style = MaterialTheme.typography.titleMedium)
            if (question.quote.isNotBlank()) {
                StudyTextButton(onClick = {
                    consulted = true
                    showSource = true
                }) {
                    Text(if (consulted) "已查看原文（本次不记独立掌握）" else "查看原文（会记为已参考）")
                }
                if (showSource) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .55f),
                        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text("原文依据", style = MaterialTheme.typography.labelMedium)
                            Text(question.quote, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        if (result == null) {
            item {
                OutlinedTextField(answer, { answer = it.take(4000) }, modifier = Modifier.fillMaxWidth(),
                    enabled = vm.busy.isBlank(), label = { Text("自己的作答") }, minLines = 3, maxLines = 8)
                if (consulted) Text("本次已参考原文，结果不会作为独立掌握推进复习间隔。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("核对会依据原文判断；无法判断时不会把结果算作掌握。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                StudyButton(modifier = Modifier.fillMaxWidth(), enabled = answer.isNotBlank() && vm.busy.isBlank(), onClick = {
                    if (canVerify) {
                        vm.savePractice(entry.item.courseId, question, answer, needsWork = false, consulted = consulted,
                            verify = true, onSaved = vm::recordReviewAttempt)
                    } else {
                        vm.savePractice(entry.item.courseId, question, answer, needsWork = false, consulted = consulted,
                            verify = false, onSaved = vm::recordReviewAttempt)
                    }
                }) { Text(if (canVerify) "提交并核对" else "记录自评") }
                if (canVerify) {
                    StudyTextButton(enabled = answer.isNotBlank() && vm.busy.isBlank(), onClick = {
                        vm.savePractice(entry.item.courseId, question, answer, needsWork = false, consulted = consulted,
                            verify = false, onSaved = vm::recordReviewAttempt)
                    }) { Text("AI 不可用，只用自评") }
                } else {
                    StudyTextButton(enabled = answer.isNotBlank() && vm.busy.isBlank(), onClick = {
                        vm.savePractice(entry.item.courseId, question, answer, needsWork = true, consulted = consulted,
                            verify = false, onSaved = vm::recordReviewAttempt)
                    }) { Text("标记未掌握") }
                }
                if (vm.busy.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(vm.busy, style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        } else {
            item {
                HorizontalDivider()
                Text(reviewResultTitle(result), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (result.feedback.isNotBlank()) Text(result.feedback, style = MaterialTheme.typography.bodyMedium)
                if (result.quote.isNotBlank()) {
                    Text("依据原文：${result.quote}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (result.consulted) {
                    Text("本次参考了原文，不推进独立复习间隔。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (result.outcome == "self_report") {
                    Text("自评只保留本次练习记录，不会被当作独立掌握。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (due != null && result.outcome in setOf("supported", "retry")) {
                    Text("下次复习：${reviewDay(due)}", style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(8.dp))
                StudyButton(modifier = Modifier.fillMaxWidth(), enabled = vm.busy.isBlank(), onClick = vm::nextReviewQuestion) {
                    Text(if (next == null) "查看本次总结" else "下一题")
                }
            }
        }
    }
}

private fun reviewResultTitle(attempt: PracticeAttempt): String = when (attempt.outcome) {
    "supported" -> if (attempt.consulted) "参考原文后答对" else "独立答对"
    "retry" -> "还需巩固"
    "uncertain" -> "暂时无法确定"
    else -> "已记录自评"
}

@Composable
private fun ReviewSessionSummary(vm: StudyModel, session: ReviewSession) {
    val results = session.questions.indices.mapNotNull { vm.reviewResults[it] }
    val independent = results.count { it.outcome == "supported" && !it.consulted }
    val retry = results.count { it.outcome == "retry" }
    val selfReported = results.count { it.outcome == "self_report" || it.consulted }
    val uncertain = results.count { it.outcome == "uncertain" && !it.consulted }
    StudyPanel("本次复习总结", { vm.closeReviewSession() }) {
        item {
            Text("本次复习完成", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text("本场 ${session.questions.size} 题 · 已确认 ${results.size} 题", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            StudyInfoCard(Modifier.fillMaxWidth(), featured = true) {
                Text("独立答对 $independent", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("仍需巩固 $retry · 自评/参考后 $selfReported" + if (uncertain > 0) " · 无法确定 $uncertain" else "")
            }
            Text("答对不取消未来的复习；答错会进入错题巩固并重新安排间隔。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (session.skipped > 0) Text("另有 ${session.skipped} 项仍保留在今日复习队列，可稍后继续。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            StudyButton(modifier = Modifier.fillMaxWidth(), onClick = { vm.closeReviewSession() }) { Text("返回复习") }
        }
    }
}
