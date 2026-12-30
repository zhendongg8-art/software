package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate

internal object ReviewPlanning {
    fun refresh(data: StudyData, today: LocalDate): StudyData {
        val day = today.toEpochDay()
        val sessions = data.planSessions.toMutableList()
        data.plans.filter { it.purpose == "review" }.forEach { plan ->
            if (sessions.any { it.courseId == plan.courseId && it.purpose == "review" && it.date == day }) return@forEach
            val outline = data.studyOutline.filter { it.courseId == plan.courseId }.sortedBy { it.order }
            val overdue = sessions.filter { it.courseId == plan.courseId && it.purpose == "review" && it.date < day && it.completedAt == null }
                .sortedBy { it.date }.map { it.topicId }
            val ordered = outline.sortedBy { entry -> data.spacedRepetition.firstOrNull {
                it.courseId == plan.courseId && Review.key(it.topic) == Review.key(entry.title)
            }?.due ?: 0L }
            val entries = (overdue.mapNotNull { id -> outline.find { it.topicId == id } } + ordered).distinctBy { it.topicId }
            var available = plan.minutes
            for (entry in entries) {
                val duration = entry.minutes.coerceIn(5, 15)
                if (duration > available) break
                sessions += PlanSession("review-${fingerprint("${plan.id}:$day:${entry.topicId}")}", plan.courseId, entry.title,
                    day, duration, if (entry.topicId in overdue) "补上之前的复习" else "今日复习", topicId = entry.topicId, purpose = "review")
                available -= duration
            }
        }
        return data.copy(planSessions = sessions)
    }
}

@Composable internal fun ReviewPlanScreen(vm: StudyModel) {
    val courseId = TongjiCatalog.courseId
    val plan = vm.data.plans.firstOrNull { it.purpose == "review" && it.courseId == courseId }
    var minutes by rememberSaveable { mutableStateOf((plan?.minutes ?: 20).toString()) }
    var days by rememberSaveable { mutableStateOf((plan?.days ?: 7).toString()) }
    val sessions = vm.data.planSessions.filter { it.courseId == courseId && it.purpose == "review" && it.date == vm.learningDate.toEpochDay() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("高等数学复习计划", style = MaterialTheme.typography.titleLarge) }
        item {
            OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, label = { Text("每日分钟数") })
            OutlinedTextField(days, { days = it.filter(Char::isDigit).take(3) }, label = { Text("计划天数") })
            StudyButton(onClick = { vm.saveReviewPlan(courseId, minutes.toIntOrNull() ?: 0, days.toIntOrNull() ?: 0) }) { Text("保存复习计划") }
        }
        if (plan != null) item { Text("目标日期 ${LocalDate.ofEpochDay(plan.start).plusDays(plan.days - 1L)}") }
        item {
            val count = sessions.count { it.completedAt != null }
            Text("今日复习 $count / ${sessions.size}")
            if (sessions.isNotEmpty()) LinearProgressIndicator(progress = { count.toFloat() / sessions.size }, modifier = Modifier.fillMaxWidth())
        }
        sessions.forEach { session -> item(key = session.id) {
            StudyInfoCard(Modifier.fillMaxWidth()) {
                Text(session.topic, style = MaterialTheme.typography.titleMedium)
                Text("${session.reason} · ${session.minutes} 分钟")
                StudyButton(enabled = session.completedAt == null, onClick = {
                    val material = LearningProgress.topicMaterials(vm.data, courseId, session.topicId).firstOrNull { it.text.isNotBlank() }
                    if (material != null) vm.openTutoringTarget(material.id, session.topicId, session.id, purpose = "review")
                    else vm.inform("请先为这个知识点准备资料。")
                }) { Text(if (session.completedAt == null) "开始复习" else "已完成") }
            }
        } }
    }
}
