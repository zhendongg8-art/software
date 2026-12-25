package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 掌握度页只管用户自评，不再在这里触发 AI 掌握判断。 */
@Composable
internal fun ReviewSelfAssessmentDialog(vm: StudyModel, courseId: String, topic: Topic, dismiss: () -> Unit) {
    val topicId = Review.key(topic.name)
    val record = vm.data.reviewSimplifications.firstOrNull { it.courseId == courseId && it.topicId == topicId }
    var level by remember(courseId, topicId, record?.selfLevel) {
        mutableIntStateOf(record?.selfLevel?.takeIf { it in 1..3 } ?: 0)
    }
    val options = listOf(1 to "已掌握", 2 to "基本掌握", 3 to "还没掌握")
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(topic.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("这个知识点你掌握得怎么样？")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEach { (value, label) ->
                        FilterChip(level == value, { level = value }, { Text(label) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = level in 1..3, onClick = {
                vm.saveReviewSelfLevel(courseId, topicId, topic.name, level)
                dismiss()
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } }
    )
}
