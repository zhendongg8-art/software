package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TutoringDialog(vm: StudyModel, material: Material, initialSessionId: String? = null, close: () -> Unit) {
    var active by rememberSaveable(material.id, initialSessionId) { mutableStateOf(initialSessionId) }
    var mode by rememberSaveable(material.id) { mutableStateOf(TutoringMode.A) }
    var question by rememberSaveable(material.id) { mutableStateOf(material.knowledge) }
    var weak by rememberSaveable(material.id) { mutableStateOf(false) }
    val history = vm.data.tutoring.filter { it.materialId == material.id && !it.learningFlow }.asReversed()
    val session = vm.data.tutoring.firstOrNull { it.id == active }
    val outstanding = vm.data.tutoring.firstOrNull { it.review != null && !it.finished && !it.learningFlow }
    if (session != null) {
        TutoringSessionPanel(vm, session, outstanding, close = { active = null })
        return
    }
    StudyPanel("选择学习方式", close) {
        if (outstanding != null) item {
            StudyButton(onClick = { active = outstanding.id }) { Text("继续待完成的答案讲解") }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TutoringMode.fourLevels.forEach { option ->
                    FilterChip(mode == option, { mode = option }, { Text(option.label) })
                }
            }
            OutlinedTextField(question, { question = it.take(1000) }, modifier = Modifier.fillMaxWidth(),
                label = { Text("要学习的内容或题目") },
                minLines = 2, maxLines = 6)
            Row {
                Checkbox(checked = weak, onCheckedChange = { weak = it })
                Text("我对这个知识点的基础较弱", Modifier.padding(top = 14.dp))
            }
            StudyButton(enabled = vm.busy.isBlank() && question.isNotBlank(), onClick = {
                vm.startTutoring(material.id, question, mode, weak) { active = it }
            }) { Text("开始学习") }
            TutoringStatus(vm)
        }
        if (history.isNotEmpty()) item { Text("本材料的学习记录", style = MaterialTheme.typography.titleMedium) }
        items(history, key = TutoringSession::id) { item ->
            ElevatedCard(onClick = { active = item.id }) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(item.question, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    val status = when {
                        item.finished -> "已完成"
                        item.review != null -> "待完成复盘"
                        else -> "进行中"
                    }
                    Text("${item.mode.label} · $status", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun TutoringSessionPanel(vm: StudyModel, session: TutoringSession, outstanding: TutoringSession?, close: () -> Unit) {
    val prompt = session.prompts.getOrNull(session.responses.size)
    var response by rememberSaveable(session.id, session.responses.size) { mutableStateOf("") }
    var hint by rememberSaveable(session.id, session.responses.size) { mutableStateOf(false) }
    var verifying by rememberSaveable(session.id) { mutableStateOf(false) }
    var confirmD by remember(session.id) { mutableStateOf(false) }
    val review = session.review
    val canReveal = session.canReviewAnswer && outstanding == null && vm.busy.isBlank()
    StudyPanel(if (review != null) "看答案讲解" else session.mode.label, close) {
        item {
            Text(session.question, style = MaterialTheme.typography.titleMedium)
            TutoringStatus(vm)
            session.responses.lastOrNull()?.let { last ->
                if (!session.finished && review == null) Text(last.feedback, style = MaterialTheme.typography.bodyMedium)
            }
            if (!session.finished && review == null) {
                StudyOutlinedButton(enabled = vm.busy.isBlank(), onClick = { vm.organizeIntoTopic(session.materialId) }) {
                    Text("归纳要点到本章节")
                }
            }
        }
        when {
            session.finished -> item {
                Text("已保存作答和复盘，可在复习记录查看。")
                review?.let {
                    Text(it.answer)
                    Text("关键考点 · ${it.keyPoint}")
                    Text("「${it.quote}」")
                }
            }
            review != null -> {
                item {
                    Text(review.answer)
                    Text("关键考点 · ${review.keyPoint}", style = MaterialTheme.typography.titleSmall)
                    Text("依据「${review.quote}」", style = MaterialTheme.typography.bodySmall)
                }
                item { TutoringVerification(vm, session, listOf("卡住或出错的原因", "用自己的话说明考点", review.parallel)) }
            }
            verifying -> item { TutoringVerification(vm, session, listOf("用自己的话解释核心概念", "给出并解决一道变式", "指出一个易错点并解释为什么")) }
            prompt != null -> item {
                Text("第 ${session.responses.size + 1} 题 · ${prompt.text}", style = MaterialTheme.typography.titleMedium)
                if (prompt.hint.isNotBlank() && session.mode != TutoringMode.A) {
                    StudyTextButton(onClick = { hint = true }) { Text("要一个提示") }
                    if (hint) Text(prompt.hint)
                }
                OutlinedTextField(response, { response = it.take(1500) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("我的作答") }, minLines = 2, maxLines = 5)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudyButton(enabled = response.isNotBlank() && vm.busy.isBlank(), onClick = {
                        vm.submitTutoring(session, response, hint)
                    }) { Text("发送作答核对") }
                    StudyTextButton(enabled = vm.busy.isBlank(), onClick = {
                        vm.submitTutoring(session, "", fromHint = false, skip = true)
                    }) { Text("跳过本题") }
                }
            }
            else -> item {
                if (session.followUps < 2) StudyOutlinedButton(enabled = vm.busy.isBlank(), onClick = {
                    vm.addTutoringFollowUp(session)
                }) { Text(if (session.mode == TutoringMode.DIAGNOSTIC) "针对没弄懂的地方追问" else "再尝试一步") }
                StudyButton(onClick = { verifying = true }, enabled = vm.busy.isBlank()) { Text("检验理解") }
            }
        }
        if (!session.finished && review == null && !verifying && session.mode != TutoringMode.DIAGNOSTIC) item {
            if (session.canReviewAnswer) StudyTextButton(onClick = { confirmD = true }, enabled = canReveal) { Text("看答案讲解") }
        }
    }
    if (confirmD) AlertDialog(onDismissRequest = { confirmD = false }, title = { Text("看答案讲解？") },
        text = { Text("会用已选资料生成参考答案。之后需要说明错因和考点，并完成同类题。待完成的任务会留在学习记录中。") },
        confirmButton = { StudyTextButton(enabled = canReveal, onClick = {
            confirmD = false
            vm.revealHomeworkReview(session)
        }) { Text("看答案讲解") } }, dismissButton = { StudyTextButton(onClick = { confirmD = false }) { Text("取消") } })
}

@Composable
private fun TutoringVerification(vm: StudyModel, session: TutoringSession, steps: List<String>) {
    var first by rememberSaveable(session.id, session.review != null) { mutableStateOf("") }
    var second by rememberSaveable(session.id, session.review != null) { mutableStateOf("") }
    var third by rememberSaveable(session.id, session.review != null) { mutableStateOf("") }
    Text(steps[0])
    OutlinedTextField(first, { first = it.take(1500) }, Modifier.fillMaxWidth(), label = { Text("第一项作答") })
    Text(steps[1])
    OutlinedTextField(second, { second = it.take(1500) }, Modifier.fillMaxWidth(), label = { Text("第二项作答") })
    Text(steps[2])
    OutlinedTextField(third, { third = it.take(1500) }, Modifier.fillMaxWidth(), label = { Text("第三项作答") })
    val answers = listOf(first, second, third)
    StudyButton(enabled = vm.busy.isBlank() && answers.all(String::isNotBlank), onClick = {
        vm.finishTutoring(session, answers)
    }) { Text("发送验证并保存") }
}

@Composable
private fun TutoringStatus(vm: StudyModel) {
    if (vm.busy.isNotBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
    vm.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
