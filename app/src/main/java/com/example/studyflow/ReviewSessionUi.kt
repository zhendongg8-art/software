package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal data class ReviewSessionQuestion(val item: ReviewQueueItem, val question: ReviewQuestion)
internal data class ReviewSession(val questions: List<ReviewSessionQuestion>, val skipped: Int)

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
    var checkExplain by rememberSaveable(index, question.id) { mutableIntStateOf(0) }
    var checkApply by rememberSaveable(index, question.id) { mutableIntStateOf(0) }
    var checkMistake by rememberSaveable(index, question.id) { mutableIntStateOf(0) }
    val result = vm.reviewResults[index]
    val canVerify = vm.canUseModel && question.quote.isNotBlank()
    val next = session.questions.getOrNull(index + 1)
    val checks = listOf(checkExplain, checkApply, checkMistake)
    val selfCheckComplete = checks.all { it in 1..3 }
    val selfLevel = if (selfCheckComplete) Review.combineSelfCheck(checks) else 0
    val selfRecord = vm.data.reviewSimplifications.firstOrNull {
        it.courseId == entry.item.courseId && it.topicId == Review.key(entry.item.topic)
    }

    StudyPanel("本次复习", { vm.closeReviewSession() }) {
        item {
            LinearProgressIndicator(progress = { (index + 1f) / session.questions.size },
                modifier = Modifier.fillMaxWidth())
            Text(entry.item.topic, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        }
        if (question.quote.isNotBlank()) {
            item {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .55f),
                    shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("要点", style = MaterialTheme.typography.labelMedium)
                        Text(Review.brief(question.quote, 260), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (result == null) {
                    StudyTextButton(onClick = {
                        consulted = true
                        showSource = !showSource
                    }) { Text(if (showSource) "收起完整依据" else "查看完整依据") }
                }
                if (showSource) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .35f),
                        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text("完整依据", style = MaterialTheme.typography.labelMedium)
                            Text(question.quote, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            Text(question.stem, style = MaterialTheme.typography.titleMedium)
        }
        if (result == null) {
            item {
                OutlinedTextField(answer, { answer = it.take(4000) }, modifier = Modifier.fillMaxWidth(),
                    enabled = vm.busy.isBlank(), label = { Text("写下你的答案") }, minLines = 3, maxLines = 8)
                Spacer(Modifier.height(8.dp))
                StudyButton(modifier = Modifier.fillMaxWidth(), enabled = answer.isNotBlank() && vm.busy.isBlank(), onClick = {
                    vm.savePractice(entry.item.courseId, question, answer, needsWork = false, consulted = consulted,
                        verify = canVerify, onSaved = vm::recordReviewAttempt)
                }) { Text(if (canVerify) "提交" else "记录这次练习") }
                StudyTextButton(enabled = vm.busy.isBlank(), onClick = vm::skipReviewQuestion) { Text("先跳过") }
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
                    Text("依据：${Review.brief(result.quote, 180)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (result.consulted) {
                    Text("这次看了完整依据。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (result.outcome == "self_report") {
                    Text("这次只记录了练习。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Text("掌握程度", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                SelfCheckRow("用自己的话解释核心概念", checkExplain) { checkExplain = it }
                SelfCheckRow("完成一道同类变式", checkApply) { checkApply = it }
                SelfCheckRow("指出一个易错点", checkMistake) { checkMistake = it }
                if (selfLevel in 1..3) {
                    Text("本次自评：${Review.selfLevelLabel(selfLevel)}", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
                if (selfLevel >= 2) {
                    if (selfRecord?.expanded?.isNotBlank() == true) {
                        Text(selfRecord.expanded, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (vm.canUseModel && question.quote.isNotBlank()) {
                        StudyTextButton(enabled = vm.busy.isBlank(), onClick = {
                            vm.generateReviewMaterial(entry.item.courseId, Review.key(entry.item.topic), entry.item.topic,
                                question.quote, mastered = false, confirmedByUser = true, selfLevel = selfLevel)
                        }) { Text("展开讲解") }
                    }
                }
            }
            item {
                StudyButton(modifier = Modifier.fillMaxWidth(), enabled = selfCheckComplete && vm.busy.isBlank(), onClick = {
                    vm.saveReviewSelfLevel(entry.item.courseId, Review.key(entry.item.topic), entry.item.topic, selfLevel)
                    vm.nextReviewQuestion()
                }) { Text(if (next == null) "完成复习" else "下一题") }
            }
        }
    }
}

@Composable
private fun SelfCheckRow(label: String, selected: Int, change: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1 to "能", 2 to "部分", 3 to "不能").forEach { (value, text) ->
                FilterChip(selected == value, { change(value) }, { Text(text) })
            }
        }
    }
}

private fun reviewResultTitle(attempt: PracticeAttempt): String = when {
    attempt.outcome == "supported" && attempt.consulted -> "看了依据后答对"
    attempt.outcome == "supported" -> "答对了"
    attempt.outcome == "retry" -> "还需要再练"
    attempt.outcome == "uncertain" -> "暂时无法判断"
    else -> "已记录这次练习"
}

@Composable
private fun ReviewSessionSummary(vm: StudyModel, session: ReviewSession) {
    val results = session.questions.indices.mapNotNull { vm.reviewResults[it] }
    val skipped = vm.reviewSkipped.size
    StudyPanel("本次复习", { vm.closeReviewSession() }) {
        item {
            Text("本次复习完成", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text("完成 ${results.size} 个知识点", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (skipped > 0) {
                Text("跳过 $skipped 个，仍保留在复习队列。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StudyButton(modifier = Modifier.fillMaxWidth(), onClick = { vm.closeReviewSession() }) { Text("返回复习") }
        }
    }
}
