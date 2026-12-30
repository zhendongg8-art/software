package com.example.studyflow

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp

internal enum class StudySymbol {
    Add, Arrow, Audio, Back, Book, Chevron, Cloud, Collapse, Continue, Expand,
    History, Home, Library, More, Person, Photo, Review, Search, Text
}

@Composable
internal fun StudyIcon(symbol: StudySymbol, description: String? = null) {
    val glyph = when (symbol) {
        StudySymbol.Add -> "+"
        StudySymbol.Arrow -> "→"
        StudySymbol.Audio -> "◖"
        StudySymbol.Back -> "‹"
        StudySymbol.Book -> "▤"
        StudySymbol.Chevron -> "›"
        StudySymbol.Cloud -> "☁"
        StudySymbol.Collapse -> "⌃"
        StudySymbol.Continue -> "▶"
        StudySymbol.Expand -> "⌄"
        StudySymbol.History -> "◷"
        StudySymbol.Home -> "⌂"
        StudySymbol.Library -> "▥"
        StudySymbol.More -> "⋮"
        StudySymbol.Person -> "♙"
        StudySymbol.Photo -> "▧"
        StudySymbol.Review -> "↻"
        StudySymbol.Search -> "⌕"
        StudySymbol.Text -> "≡"
    }
    Text(glyph, modifier = Modifier.clearAndSetSemantics {
        if (!description.isNullOrBlank()) contentDescription = description
    }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun LearningSectionLabel(number: String, title: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
            Text(number, modifier = Modifier, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.width(2.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun StudyPanel(title: String, close: () -> Unit, content: LazyListScope.() -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    StudyTextButton(onClick = close) { Text("返回") }
                    Text(title, style = MaterialTheme.typography.titleMedium)
                }
                HorizontalDivider()
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
            }
        }
    }
}
