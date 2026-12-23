package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun PhotoKnowledgeDialog(material: Material, vm: StudyModel, close: () -> Unit) {
    val candidates = remember(vm.data, material) { KnowledgeCatalog.photoCandidates(vm.data, material) }
    var primary by rememberSaveable(material.id) { mutableStateOf(material.knowledge) }
    var confirmed by remember(material.id) { mutableStateOf(material.relatedKnowledge.toSet()) }
    var networkKeyword by remember(material.id) { mutableStateOf<String?>(null) }
    val selected = Review.key(primary)
    val possible = ((confirmed + candidates + KnowledgeCatalog.suggestedLinks(primary)).filter { Review.key(it) != selected })
        .distinctBy(Review::key)
    AlertDialog(onDismissRequest = close, title = { Text("知识点联想") }, text = {
        Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (material.text.isBlank()) "可先识别照片并校对文字，也可直接填写知识点。"
                else "根据本机材料文字和公开知识词条匹配。")
            OutlinedTextField(primary, { primary = it.take(120) }, modifier = Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("主知识点") })
            if (candidates.isNotEmpty()) {
                Text("本机候选", style = MaterialTheme.typography.titleSmall)
                candidates.forEach { item ->
                    FilterChip(selected = Review.key(item) == selected, onClick = { primary = item }, label = { Text(item) })
                }
            }
            if (possible.isNotEmpty()) {
                Text("勾选要保存的关联", style = MaterialTheme.typography.titleSmall)
                possible.forEach { item ->
                    Row(Modifier.fillMaxWidth().toggleable(value = item in confirmed, role = Role.Checkbox, onValueChange = { checked ->
                        if (!checked) confirmed -= item
                        else if (confirmed.size < 12) confirmed += item
                    }).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = item in confirmed, onCheckedChange = null)
                        Text(item)
                    }
                }
            }
            StudyTextButton(enabled = primary.isNotBlank(), onClick = { networkKeyword = primary.trim() }) { Text("用知识点关键词联网找资料") }
        }
    }, confirmButton = {
        StudyTextButton(enabled = primary.isNotBlank() && vm.busy.isBlank(), onClick = {
            vm.savePhotoKnowledge(material, primary, confirmed.toList(), close)
        }) { Text("确认关联") }
    }, dismissButton = { StudyTextButton(onClick = close) { Text("取消") } })
    networkKeyword?.let { keyword -> LearningVideos(vm, keyword) { networkKeyword = null } }
}
