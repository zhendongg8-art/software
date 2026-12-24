package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val reviewPlanDate = DateTimeFormatter.ofPattern("M月d日")

@Composable
internal fun ReviewPlanScreen(vm: StudyModel) {
    var planning by remember { mutableStateOf<Course?>(null) }
    val today = vm.learningDate
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            PageIntro("复习计划", "按到期、错题和薄弱点安排复习；计划只安排“再次提取”，不替代首次学习。")
        }
        if (vm.data.courses.isEmpty()) item {
            DesignLink("先选择一门课程", "从课程目录或自己的资料开始", StudySymbol.Book) { vm.page = "我的课程" }
        }
        items(vm.data.courses, key = { it.id }) { course ->
            val plan = vm.data.plans.firstOrNull { it.kind == REVIEW_PLAN && it.courseId == course.id }
            val sessions = vm.data.planSessions.filter {
                it.kind == REVIEW_PLAN && it.courseId == course.id
            }.sortedBy { it.date }
            val todaySessions = sessions.filter { it.date == today.toEpochDay() }
            val completed = sessions.count { it.completedAt != null }
            val queue = ReviewQueue.build(vm.data, today, course.id)
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(course.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (plan == null) {
                        Text("还没有独立的复习计划。学习计划不会被修改。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("每日 ${plan.minutes} 分钟 · 共 ${plan.days} 天 · 已完成 $completed / ${sessions.size} 项",
                            style = MaterialTheme.typography.bodyMedium)
                        if (todaySessions.isEmpty()) {
                            Text("今天这个计划没有安排复习。", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            todaySessions.forEach { session ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(session.topic.ifBlank { "整理错题与笔记" }, style = MaterialTheme.typography.titleSmall)
                                        Text(session.reason, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(if (session.completedAt != null) "已完成" else "待复习",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (session.completedAt != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        val next = sessions.firstOrNull { it.completedAt == null && it.date > today.toEpochDay() }
                        if (next != null) Text("下一次安排：${LocalDate.ofEpochDay(next.date).format(reviewPlanDate)} · ${next.topic}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyOutlinedButton(onClick = { planning = course }) {
                            Text(if (plan == null) "制定复习计划" else "调整计划")
                        }
                        StudyButton(enabled = queue.isNotEmpty(), onClick = { vm.startReviewSession(course.id) }) {
                            Text("开始今日复习")
                        }
                    }
                    if (queue.isEmpty()) Text("今天没有到期、错题或计划中的复习内容。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    planning?.let { course ->
        val plan = vm.data.plans.firstOrNull { it.kind == REVIEW_PLAN && it.courseId == course.id }
        var minutes by rememberSaveable(course.id, plan?.minutes) { mutableStateOf((plan?.minutes ?: 15).toString()) }
        var days by rememberSaveable(course.id, plan?.days) { mutableStateOf((plan?.days ?: 7).toString()) }
        AlertDialog(
            onDismissRequest = { planning = null },
            title = { Text("复习计划 · ${course.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("按到期时间、错题和薄弱点排出每日复习。已完成的历史会保留，未完成的未来安排会重新计算。")
                    OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(3) },
                        label = { Text("每日分钟数（10–180）") }, singleLine = true)
                    OutlinedTextField(days, { days = it.filter(Char::isDigit).take(2) },
                        label = { Text("计划天数（1–28）") }, singleLine = true)
                    Text("学习计划与学习提纲不会被覆盖。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = vm.busy.isBlank(), onClick = {
                    vm.generateReviewPlan(course.id, minutes.toIntOrNull() ?: 0, days.toIntOrNull() ?: 0)
                    planning = null
                }) { Text(if (plan == null) "生成计划" else "更新计划") }
            },
            dismissButton = { TextButton(onClick = { planning = null }) { Text("取消") } }
        )
    }
}
