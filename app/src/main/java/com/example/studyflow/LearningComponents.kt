package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser as VectorPathParser
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** A small shared outline family, drawn as native vectors without a font or network dependency. */
internal enum class StudySymbol(val data: String) {
    Home("M3,10 L12,3 L21,10 V20 H15 V14 H9 V20 H3 Z"),
    Library("M4,4 H9 V20 H4 Z M12,4 H16 V20 H12 Z M18,5 L21,19"),
    Chart("M4,20 V13 H8 V20 M10,20 V8 H14 V20 M16,20 V3 H20 V20"),
    Person("M8,7 A4,4 0,1 1,16,7 A4,4 0,1 1,8,7 M4,21 V18 C4,11 20,11 20,18 V21"),
    Search("M10,3 A7,7 0,1 1,10,17 A7,7 0,1 1,10,3 M15,15 L21,21"),
    Check("M5,12 L10,17 L20,6"),
    Settings("M9,3 H15 L16,6 L19,7 L21,12 L19,17 L16,18 L15,21 H9 L8,18 L5,17 L3,12 L5,7 L8,6 Z M9,12 A3,3 0,1 1,15,12 A3,3 0,1 1,9,12"),
    Back("M20,12 H4 M11,5 L4,12 L11,19"),
    Continue("M5,4 H19 V21 L12,16 L5,21 Z"),
    Text("M5,5 H19 M12,5 V19 M8,19 H16"),
    Chevron("M9,6 L15,12 L9,18"),
    Expand("M6,9 L12,15 L18,9"),
    Collapse("M6,15 L12,9 L18,15"),
    More("M12,5 V5.6 M12,11.7 V12.3 M12,18.4 V19"),
    Photo("M3,5 L21,5 L21,19 L3,19 Z M7,14 L10,11 L13,14 L16,10 L21,16 M8,9 L8,9.1"),
    Edit("M4,17 L4,20 L7,20 L19,8 L16,5 Z M14,7 L17,10"),
    Audio("M9,6 A3,3 0,0 1,15,6 V11 A3,3 0,0 1,9,11 Z M5,11 A7,7 0,0 0,19,11 M12,18 V21 M9,21 H15"),
    Add("M12,4 L12,20 M4,12 L20,12"),
    Book("M12,6 C8,3 4,4 3,5 L3,20 C6,18 9,18 12,21 C15,18 18,18 21,20 L21,5 C18,3 15,4 12,6 L12,21"),
    Review("M20,12 A8,8 0,1 1,17,6 M17,2 L17,7 L22,7 M8,12 L11,15 L16,10"),
    History("M12,4 A8,8 0,1 1,4,12 A8,8 0,0 1,12,4 M12,7 L12,12 L15,14"),
    Arrow("M4,12 L20,12 M14,6 L20,12 L14,18"),
    Help("M12,3 A9,9 0,1 1,3,12 A9,9 0,0 1,12,3 M9,9 C9,5 16,6 15,10 C15,12 12,12 12,14 M12,17 L12,17.1"),
    Cloud("M6,18 H18 A4,4 0,0 0,18,10 A6,6 0,0 0,6,11 A3.5,3.5 0,0 0,6,18 Z")
}

private val symbols = StudySymbol.entries.associateWith { symbol ->
    ImageVector.Builder(symbol.name, 24.dp, 24.dp, 24f, 24f).apply {
        addPath(VectorPathParser().parsePathString(symbol.data).toNodes(), fill = null, stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()
}

@Composable internal fun StudyIcon(symbol: StudySymbol, description: String? = null) {
    Icon(symbols.getValue(symbol), contentDescription = description, modifier = Modifier.size(22.dp))
}

@Composable internal fun LearningSectionLabel(number: String, title: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(number, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

/** Cached answers expand locally; older cards request an answer from their saved snapshot. */
@Composable internal fun TaskAnswerPanel(
    card: LearningCard,
    busy: Boolean,
    reveal: () -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit
) {
    if (!card.revoked || card.answerRevealedAt != null) {
        StudyOutlinedButton(enabled = card.answerRevealedAt != null || !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            if (expanded) onExpandedChange(false)
            else if (card.answerRevealedAt != null) onExpandedChange(true)
            else reveal()
        }) {
            StudyIcon(StudySymbol.Help)
            Spacer(Modifier.width(8.dp))
            Text(if (expanded) "收起答案" else "没懂")
        }
        if (expanded) card.taskAnswer?.let { answer ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("StudyFlow", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    SelectionContainer { Text(answer.text, style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }
    }
}
