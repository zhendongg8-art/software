@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.example.studyflow

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun SourceDialog(ref: SourceRef, vm: StudyModel, close: () -> Unit, locate: () -> Unit) {
    val current = vm.data.materials.find { it.id == ref.materialId }
    val unchanged = remember(current?.text, ref) { current?.let { ref.matches(it) } == true }
    ModalBottomSheet(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().heightIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(ref.label, style = MaterialTheme.typography.titleMedium)
            Text(when { current == null -> "原材料已删除，以下为当时的引用快照。"; !unchanged -> "原文已变更，以下为当时的引用快照。"; else -> "引用与当前原文一致。" }, color = MaterialTheme.colorScheme.secondary)
            SelectionContainer { Text(ref.text) }
            if (unchanged) StudyTextButton(onClick = locate) { Text("定位当前原文段落") }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable internal fun ParagraphReader(m: Material, vm: StudyModel, initial: SourceRef?, close: () -> Unit,
                                        continueWithPassage: (SourceRef) -> Unit) {
    val paragraphs by produceState<List<SourceRef>>(emptyList(), m.id, m.text) {
        value = withContext(Dispatchers.Default) { vm.retrieval.chunks(m) }
    }
    val list = rememberLazyListState()
    LaunchedEffect(paragraphs, initial) {
        val index = paragraphs.indexOfFirst { it.id == initial?.id }
        if (index >= 0) list.scrollToItem(index)
        var previous = list.firstVisibleItemIndex
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.collect { (position, _) ->
            paragraphs.getOrNull(position)?.let {
                vm.rememberReadPosition(it)
                vm.readingActivity(backward = position < previous)
            }
            previous = position
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.92f), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(m.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    StudyTextButton(onClick = close) { Text("关闭原文") }
                }
                Text("全文 ${m.text.length} 字符 · ${paragraphs.size} 个可定位片段 · 长段落会拆分", style = MaterialTheme.typography.labelSmall)
                InterruptionPrompt(vm) {
                    paragraphs.getOrNull(list.firstVisibleItemIndex)?.let(continueWithPassage)
                }
                LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(paragraphs, key = { it.id }) { ref ->
                        Column(Modifier.fillMaxWidth().background(if (initial?.id == ref.id) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("段落 ${ref.paragraph} · 字符 ${ref.start + 1}–${ref.end}", style = MaterialTheme.typography.labelSmall)
                            SelectionContainer { Text(ref.text, style = MaterialTheme.typography.bodyLarge) }
                            StudyTextButton(enabled = vm.busy.isBlank(), onClick = { continueWithPassage(ref) }) {
                                Text("用这段原文学习")
                            }
                        }
                    }
                }
            }
        }
    }
}
