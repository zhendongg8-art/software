package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun flowDate(time: Long): String = SimpleDateFormat("MM月dd日", Locale.CHINA).format(Date(time))

/**
 * 一条完整学习流：原文依据 -> 独立作答（可要提示）-> 核对反馈 -> 证据与复习。
 * P1：作答草稿持久化、步骤进度、完整结果页、失败/提示后同类变式重试。
 * P2：从今日学习队列进入时，完成后可继续下一项。
 * 只有未使用提示且被判为 supported 的作答才写入知识点完成并闭合当天任务。
 */
@Composable
internal fun LearningFlowDialog(vm: StudyModel, target: LearningFlowTarget, close: () -> Unit) {
    val material = vm.data.materials.firstOrNull { it.id == target.materialId }
    val matching = vm.data.tutoring.filter {
        it.learningFlow && it.materialId == target.materialId &&
            (target.topicId.isBlank() || it.topicId == target.topicId) &&
            (target.planSessionId.isBlank() || it.planSessionId == target.planSessionId)
    }
    val latest = matching.lastOrNull()
    var active by rememberSaveable(target.materialId, target.topicId, target.planSessionId) {
        mutableStateOf(latest?.id.orEmpty())
    }
    val session = matching.firstOrNull { it.id == active } ?: latest
    val topicKey = target.topicId.ifBlank { session?.topicId.orEmpty() }
    val topicTitle = vm.data.studyOutline.firstOrNull {
        it.courseId == material?.courseId && it.topicId == topicKey
    }?.title?.takeIf { it.isNotBlank() }
        ?: TongjiCatalog.find(topicKey)?.title
        ?: material?.let { it.knowledge.ifBlank { it.title } }.orEmpty().ifBlank { "本次学习" }

    // 草稿以会话中的持久化文本为准；本地输入只作即时回显。
    var response by rememberSaveable(session?.id) { mutableStateOf(session?.draft.orEmpty()) }
    LaunchedEffect(session?.id) { response = session?.draft.orEmpty() }

    LaunchedEffect(target.materialId, target.topicId, target.planSessionId) {
        if (latest == null && material != null && material.text.isNotBlank()) {
            vm.startLearningFlow(target.materialId, target.topicId, target.planSessionId) { active = it }
        }
    }

    // P2：队列模式下的下一项
    val queue = remember(target.queueKey, vm.data.tutoring.size, vm.data.topicProgress.size) {
        if (target.fromQueue) TodayFlowQueue.build(vm.data, vm.learningDate) else emptyList()
    }
    val currentQueueIndex = queue.indexOfFirst { it.key == target.queueKey }
    val nextItem = queue.getOrNull(currentQueueIndex + 1)

    StudyPanel("本次学习", close) {
        item {
            Text(topicTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (session != null && session.round > 1) {
                Text("第 ${session.round} 轮 · 同类变式验证", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
            if (target.fromQueue && currentQueueIndex >= 0) {
                Text("今日学习队列 · 第 ${currentQueueIndex + 1}/${queue.size} 项",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (session == null) {
                if (material == null) {
                    Text("找不到这份学习材料，可能在别处已经删除。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (material.text.isBlank()) {
                    Text("这份材料还没有可学习的正文。请先识别图片或补充文字，再开始学习。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (vm.busy.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(vm.busy, style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Text("还没有生成本次学习任务。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    StudyButton(enabled = vm.busy.isBlank(), onClick = {
                        vm.startLearningFlow(target.materialId, target.topicId, target.planSessionId) { active = it }
                    }) { Text("开始本次学习") }
                }
            }
        }

        if (session != null && !session.finished) {
            // P1：步骤进度条（原文 -> 作答 -> 核对）
            item {
                val step = if (session.receivedHint) 2 else 1
                LinearProgressIndicator(progress = { step / 3f }, modifier = Modifier.fillMaxWidth())
                Text("步骤 ${step + 1}/3 · ${if (session.receivedHint) "已看提示，作答后需再独立验证" else "独立作答"}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Text("先独立作答；需要时再展开提示。只有不看提示答对，才会完成今天这项任务。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                StudyFold("查看原文依据", "本次学习只依据这些材料段落") {
                    SelectionContainer { Text(session.source, style = MaterialTheme.typography.bodySmall) }
                }
            }
            val prompt = session.prompts.firstOrNull()
            if (prompt == null) {
                item { Text("本次学习任务缺少题目，请关闭后重新开始。", color = MaterialTheme.colorScheme.error) }
            } else {
                item {
                    Text("检验任务", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(prompt.text, style = MaterialTheme.typography.titleMedium)
                }
                if (session.receivedHint && prompt.hint.isNotBlank()) {
                    item {
                        Text("提示（已使用，本次不计为独立答对）", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary)
                        Text(prompt.hint, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                item {
                    OutlinedTextField(response, {
                        response = it.take(1500)
                        vm.saveFlowDraft(session, response)
                    }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("我的理解或作答（1–1500 字）") }, minLines = 3, maxLines = 8)
                    if (!session.receivedHint && prompt.hint.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        StudyOutlinedButton(enabled = vm.busy.isBlank(), onClick = {
                            vm.showLearningHint(session)
                        }) { Text("要一个提示（会记录为使用提示）") }
                    }
                    Spacer(Modifier.height(8.dp))
                    StudyButton(enabled = response.isNotBlank() && vm.busy.isBlank(), onClick = {
                        vm.submitLearningFlow(session, response, session.receivedHint)
                    }) { Text("提交本次作答") }
                }
            }
        }

        // P1：完整结果页——展示每轮作答、反馈、引用、证据状态、复习日期与下一步
        session?.takeIf { it.finished }?.let { finished ->
            val last = finished.responses.lastOrNull()
            val independent = last?.verdict == "supported" && !finished.receivedHint
            val assisted = last?.verdict == "supported_with_hint" ||
                (last?.verdict == "supported" && finished.receivedHint)
            val verdictTitle = when {
                independent -> "本次学习通过：独立答对"
                assisted -> "看了提示后答对：还需独立验证"
                last?.verdict == "retry" -> "本次还没有通过"
                else -> "暂时无法判断是否掌握"
            }
            item {
                Text(verdictTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (finished.receivedHint) {
                    Text("已记录本次使用了提示，不记为独立掌握。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // 每轮作答记录
            finished.responses.forEachIndexed { index, attempt ->
                item {
                    Text("第 ${index + 1} 轮作答", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    Text(attempt.feedback, style = MaterialTheme.typography.bodyMedium)
                    if (attempt.quote.isNotBlank()) {
                        Text("依据原文：「${attempt.quote}」", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (attempt.answer.isNotBlank()) {
                        Text("你的作答：${attempt.answer.take(500)}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            val schedule = vm.data.spacedRepetition.firstOrNull {
                it.courseId == finished.courseId && it.topic == finished.topic
            }
            if (schedule != null) {
                item {
                    Text("下次复习：${flowDate(schedule.due)}（已写入复习队列）", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
            item {
                StudyFold("再看原文依据", "本次学习用到的材料段落") {
                    SelectionContainer { Text(finished.source, style = MaterialTheme.typography.bodySmall) }
                }
            }
            if (independent) {
                item {
                    val today = vm.learningDate.toEpochDay()
                    val planDone = vm.data.planSessions.any {
                        it.kind == LEARNING_PLAN && it.courseId == finished.courseId && it.topicId == finished.topicId &&
                            it.date == today && it.completedAt != null
                    }
                    Text(if (planDone) "今日任务已标记完成，证据卡和复习安排已保存。"
                        else "学习证据卡和复习安排已保存。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (nextItem != null) {
                        StudyButton(enabled = vm.busy.isBlank(), onClick = {
                            vm.openLearningFlow(nextItem.materialId, nextItem.topicId,
                                nextItem.planSessionId, true, nextItem.key)
                            active = ""
                            response = ""
                        }) { Text("下一项：${nextItem.title}") }
                    }
                    StudyTextButton(onClick = close) { Text("完成，返回") }
                }
            } else {
                item {
                    Text(if (assisted) "提示后答对不计为独立掌握，今日任务仍待完成。" else "本次作答未通过，今日任务仍待完成。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyButton(enabled = vm.busy.isBlank(), onClick = {
                            vm.retryLearningFlow(finished) { newId -> active = newId; response = "" }
                        }) { Text("同类变式再试一次") }
                        StudyTextButton(onClick = close) { Text("稍后再学") }
                    }
                }
            }
        }
        vm.failure?.let { detail ->
            item {
                Text("${vm.failedAction}未完成：$detail", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
