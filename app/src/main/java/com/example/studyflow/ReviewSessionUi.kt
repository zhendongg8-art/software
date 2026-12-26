package com.example.studyflow

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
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
    var selectedIndex by rememberSaveable(index, question.id) { mutableIntStateOf(-1) }
    var consulted by rememberSaveable(index, question.id) { mutableStateOf(false) }
    var usedHint by rememberSaveable(index, question.id) { mutableStateOf(false) }
    var showSource by rememberSaveable(index, question.id) { mutableStateOf(false) }
    var checkExplain by rememberSaveable(index, question.id) { mutableIntStateOf(0) }
    var checkApply by rememberSaveable(index, question.id) { mutableIntStateOf(0) }
    var checkMistake by rememberSaveable(index, question.id) { mutableIntStateOf(0) }
    val choice = vm.reviewChoices[index]
    val result = vm.reviewResults[index]
    val next = session.questions.getOrNull(index + 1)
    val checks = listOf(checkExplain, checkApply, checkMistake)
    val selfCheckComplete = checks.all { it in 1..3 }
    val selfLevel = if (selfCheckComplete) Review.combineSelfCheck(checks) else 0
    val selfRecord = vm.data.reviewSimplifications.firstOrNull {
        it.courseId == entry.item.courseId && it.topicId == Review.key(entry.item.topic)
    }
    val optionTexts = choice?.let { it.options + "我不确定" }.orEmpty()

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
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("要点", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        OriginalText(Review.brief(question.quote, 280), style = MaterialTheme.typography.bodyMedium)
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
                            OriginalText(Review.displayText(question.quote), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            InlineMathText(Review.displayText(question.stem), style = MaterialTheme.typography.titleMedium)
        }

        if (result == null) {
            if (choice == null) {
                item {
                    when {
                        vm.reviewChoiceLoading -> {
                            Text("正在准备选项…", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        vm.reviewChoiceError.isNotBlank() -> {
                            Text(vm.reviewChoiceError, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(6.dp))
                            StudyOutlinedButton(enabled = vm.busy.isBlank(), onClick = {
                                vm.prepareReviewChoice(index, entry)
                            }) { Text("重试") }
                        }
                    }
                }
            } else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        optionTexts.forEachIndexed { optionIndex, text ->
                            ReviewOptionRow(optionIndex, text, selectedIndex == optionIndex,
                                enabled = vm.busy.isBlank()) { selectedIndex = optionIndex }
                        }
                    }
                }
                if (usedHint) {
                    item {
                        Surface(color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = .6f),
                            shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("提示", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                OriginalText(Review.displayText(choice.hint), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (choice != null && !usedHint) {
                        StudyOutlinedButton(enabled = vm.busy.isBlank(), onClick = {
                            usedHint = true
                            consulted = true
                        }) { Text("给点提示") }
                    }
                    StudyTextButton(enabled = vm.busy.isBlank(), onClick = vm::skipReviewQuestion) { Text("先跳过") }
                }
            }
            if (choice != null) {
                item {
                    StudyButton(modifier = Modifier.fillMaxWidth(),
                        enabled = selectedIndex >= 0 && vm.busy.isBlank(), onClick = {
                            val chosen = choice
                            val selected = selectedIndex
                            if (selected !in optionTexts.indices) return@StudyButton
                            vm.saveReviewChoice(entry.item.courseId, question, chosen,
                                selectedIndex = selected.takeIf { it in chosen.options.indices },
                                consulted = consulted, onSaved = vm::recordReviewAttempt)
                        }) { Text("确认选择") }
                    if (vm.busy.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(vm.busy, style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        } else {
            item {
                HorizontalDivider()
                Text(reviewResultTitle(result), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (result.outcome != "supported" && choice != null) {
                    val correct = choice.options[choice.answerIndex]
                    Text("你的选择", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    InlineMathText(Review.displayText(result.answer), style = MaterialTheme.typography.bodyMedium)
                    Text("正确答案", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    InlineMathText(Review.displayText("${('A' + choice.answerIndex)}. $correct"),
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (result.feedback.isNotBlank()) {
                    Text("解析", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    OriginalText(Review.displayText(result.feedback), style = MaterialTheme.typography.bodyMedium)
                }
                if (result.quote.isNotBlank()) {
                    Text("依据", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    OriginalText(Review.brief(result.quote, 220), style = MaterialTheme.typography.bodySmall)
                }
                when {
                    result.outcome == "uncertain" -> Text("这次没有选出答案，先看解析。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    result.consulted && result.outcome == "supported" ->
                        Text("这次看了提示或完整依据，答对不计为独立验证。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    result.consulted -> Text("这次看了提示或完整依据。",
                        style = MaterialTheme.typography.bodySmall,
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
                        OriginalText(Review.displayText(selfRecord.expanded), style = MaterialTheme.typography.bodySmall)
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
private fun ReviewOptionRow(index: Int, text: String, selected: Boolean, enabled: Boolean, onSelected: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .75f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().selectable(
            selected = selected, enabled = enabled, onClick = onSelected, role = Role.RadioButton
        )
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
            Text(('A' + index).toString(), style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, end = 8.dp))
            InlineMathText(Review.displayText(text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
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
    attempt.outcome == "supported" && attempt.consulted -> "看了提示后答对"
    attempt.outcome == "supported" -> "答对了"
    attempt.outcome == "retry" -> "还需要再练"
    attempt.outcome == "uncertain" -> "没关系，先看解析"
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
