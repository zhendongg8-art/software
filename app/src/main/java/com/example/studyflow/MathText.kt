package com.example.studyflow

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.latex.renderer.LatexAutoWrap
import com.hrm.latex.renderer.measure.rememberLatexMeasurer
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexTheme

/** 原文的展示块：标题 / 列表项 / 编号项 / 段落 / 独立公式。 */
internal sealed interface OriginalBlock {
    data class Heading(val level: Int, val text: String) : OriginalBlock
    data class Bullet(val text: String) : OriginalBlock
    data class Numbered(val marker: String, val text: String) : OriginalBlock
    data class Paragraph(val text: String) : OriginalBlock
    data class Formula(val latex: String) : OriginalBlock
    data class Table(val rows: List<List<String>>) : OriginalBlock
}

/** 行内元素：普通文本 或 行内公式。 */
internal sealed interface InlinePart {
    data class Plain(val text: String) : InlinePart
    data class Formula(val latex: String) : InlinePart
}

private val BLOCK_FORMULA = Regex("\\$\\$([\\s\\S]+?)\\$\\$|\\\\\\[([\\s\\S]+?)\\\\\\]")
private val INLINE_FORMULA = Regex("\\$([^\\$\\n]+?)\\$|\\\\\\((.+?)\\\\\\)")
private val BULLET_LINE = Regex("^[•\\-*·●▪◦]\\s*(.*)$")
private val NUMBERED_LINE = Regex("^(\\d{1,3}[.、)）])\\s*(.+)$")
private val HEADING_HASH = Regex("^#{1,6}\\s+(.*)$")
private val HEADING_CHAPTER = Regex("^第[一二三四五六七八九十百\\d]+[章节讲篇部].*$")
private val HEADING_CN_NUM = Regex("^[一二三四五六七八九十]+[、.．]\\s*.*$")
private val HEADING_CN_PAREN = Regex("^[（(][一二三四五六七八九十]+[）)]\\s*.*$")
private val HEADING_SUB = Regex("^\\d+(?:\\.\\d+)+\\s*\\S.*$")
private val HEADING_BRACKET = Regex("^【[^】]{1,30}】$")
private val CITATION_MARKER = Regex("\\[ref_\\d+](?:\\[ref_\\d+])*")
private val SOURCE_SEGMENT_HEADER = Regex("^\\[S\\d+]\\s+.+?\\s+·\\s*段落\\s*\\d+\\s*·\\s*字符\\s*\\d+\\s*[–-]\\s*\\d+\\s*$")
private val MARKDOWN_RULE = Regex("^\\s*(?:---+|___+|\\*\\*\\*+)\\s*$")
private val TABLE_SEPARATOR = Regex("^\\s*\\|?\\s*:?-{3,}:?\\s*(?:\\|\\s*:?-{3,}:?\\s*)+\\|?\\s*$")
private val TABLE_ROW = Regex("^\\s*\\|.+\\|\\s*$")
private val SETEXT_HEADING = Regex("^\\s*(=+|-{2,})\\s*$")

/**
 * 把识别出来的原文拆分为层次化的展示块：标题、段落、项目符号、编号、独立公式。
 */
internal fun parseOriginalBlocks(text: String): List<OriginalBlock> {
    val out = mutableListOf<OriginalBlock>()
    val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val para = StringBuilder()
    fun flushPara() {
        val p = para.toString().trim()
        if (p.isNotEmpty()) out += OriginalBlock.Paragraph(cleanMarkdown(p))
        para.clear()
    }

    var i = 0
    while (i < lines.size) {
        val line = normalizeSourceText(lines[i].trim().replace(CITATION_MARKER, "").trim())
        if (SOURCE_SEGMENT_HEADER.matches(line)) {
            flushPara()
            i++
            continue
        }
        if (line.isEmpty()) {
            flushPara()
            i++
            continue
        }
        if (MARKDOWN_RULE.matches(line)) {
            flushPara()
            i++
            continue
        }
        if ((line.contains('|') || TABLE_ROW.matches(line)) && i + 1 < lines.size && TABLE_SEPARATOR.matches(lines[i + 1].trim())) {
            flushPara()
            val rows = mutableListOf(parseTableRow(line))
            i += 2
            while (i < lines.size && lines[i].contains('|') && lines[i].isNotBlank()) {
                rows += parseTableRow(lines[i])
                i++
            }
            out += OriginalBlock.Table(rows)
            continue
        }
        if (i + 1 < lines.size && SETEXT_HEADING.matches(lines[i + 1].trim())) {
            flushPara()
            out += OriginalBlock.Heading(if (lines[i + 1].trim().startsWith("=")) 1 else 2, cleanMarkdown(line))
            i += 2
            continue
        }
        // 独立公式块：整行以 $$ / \[ 开头（可能跨多行）
        if (line.startsWith("\u0024\u0024") || line.startsWith("\\[")) {
            val close = if (line.startsWith("\u0024\u0024")) "\u0024\u0024" else "\\]"
            val body = StringBuilder()
            var j = i
            var first = true
            var found = false
            while (j < lines.size) {
                val l = lines[j].trim()
                if (first) {
                    val start = if (l.startsWith("\u0024\u0024")) 2 else 2
                    if (l.length > start && l.endsWith(close)) {
                        body.append(l.substring(start, l.length - close.length).trim())
                        found = true
                        first = false
                        break
                    }
                    body.append(l.substring(start)).append('\n')
                    first = false
                } else {
                    if (l.endsWith(close)) {
                        body.append(l.substring(0, l.length - close.length).trim())
                        found = true
                        break
                    }
                    body.append(l).append('\n')
                }
                j++
            }
            if (found) {
                flushPara()
                val latex = body.toString().trim()
                if (latex.isNotEmpty()) out += OriginalBlock.Formula(latex)
                i = j + 1
                continue
            }
            // 未找到闭合则按普通段落处理
        }
        // 整行是单个行内公式 $...$ → 当作独立公式
        if (line.length > 2 && line.startsWith("\u0024") && line.endsWith("\u0024") &&
            !line.startsWith("\u0024\u0024") && line.indexOf('\u0024', 1) == line.length - 1
        ) {
            flushPara()
            out += OriginalBlock.Formula(line.substring(1, line.length - 1).trim())
            i++
            continue
        }
        val hash = HEADING_HASH.matchEntire(line)
        if (hash != null) {
            flushPara()
            out += OriginalBlock.Heading(1, cleanMarkdown(hash.groupValues[1].trim()))
            i++
            continue
        }
        if (HEADING_BRACKET.matches(line)) {
            flushPara()
            out += OriginalBlock.Heading(3, cleanMarkdown(line))
            i++
            continue
        }
        if (HEADING_CHAPTER.matches(line) && line.length <= 40) {
            flushPara()
            out += OriginalBlock.Heading(1, cleanMarkdown(line))
            i++
            continue
        }
        if (HEADING_CN_NUM.matches(line) && line.length <= 40) {
            flushPara()
            out += OriginalBlock.Heading(2, cleanMarkdown(line))
            i++
            continue
        }
        if (HEADING_CN_PAREN.matches(line) && line.length <= 40) {
            flushPara()
            out += OriginalBlock.Heading(3, cleanMarkdown(line))
            i++
            continue
        }
        if (HEADING_SUB.matches(line) && line.length <= 40) {
            flushPara()
            out += OriginalBlock.Heading(2, cleanMarkdown(line))
            i++
            continue
        }
        // 短行以冒号结尾 → 小标题
        if (line.length <= 24 && (line.endsWith("：") || line.endsWith(":")) && !line.contains('，')) {
            flushPara()
            out += OriginalBlock.Heading(3, cleanMarkdown(line))
            i++
            continue
        }
        val bullet = BULLET_LINE.matchEntire(line)
        if (bullet != null && bullet.groupValues[1].isNotBlank()) {
            flushPara()
            out += OriginalBlock.Bullet(cleanMarkdown(bullet.groupValues[1].trim()))
            i++
            continue
        }
        val numbered = NUMBERED_LINE.matchEntire(line)
        if (numbered != null && numbered.groupValues[2].isNotBlank()) {
            flushPara()
            out += OriginalBlock.Numbered(numbered.groupValues[1], cleanMarkdown(numbered.groupValues[2].trim()))
            i++
            continue
        }
        para.append(line).append('\n')
        i++
    }
    flushPara()
    return out
}

private fun parseTableRow(line: String): List<String> = line.trim().trim('|').split('|').map { cleanMarkdown(it.trim()) }

internal fun cleanMarkdown(text: String): String = normalizeSourceText(text)
    .replace(Regex("(?m)^\\s*>\\s?"), "")
    .replace(CITATION_MARKER, "")
    .replace(Regex("\\*\\*(.+?)\\*\\*")) { it.groupValues[1] }
    .replace(Regex("__(.+?)__")) { it.groupValues[1] }
    .replace(Regex("(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)")) { it.groupValues[1] }
    .replace(Regex("(?<!_)_([^_\\n]+)_(?!_)")) { it.groupValues[1] }
    .replace(Regex("~~(.+?)~~")) { it.groupValues[1] }
    .replace(Regex("`([^`]+)`")) { it.groupValues[1] }
    .replace("**", "")
    .replace("$$", "")
    .replace("✅", "")
    .replace("❌", "")
    .replace("⚠️", "")
    .replace("⚠", "")
    .replace("💡", "")
    .replace("📌", "")
    .trim()

private fun normalizeSourceText(text: String): String = text
    .replace("\\$", "$")
    .replace("\\*", "*")
    .replace("\\_", "_")
    .replace("\\`", "`")
    .replace("$$$", "$$")

/** 把一段文本按行内公式拆开。 */
internal fun splitInlineParts(text: String): List<InlinePart> {
    val parts = mutableListOf<InlinePart>()
    var last = 0
    for (m in INLINE_FORMULA.findAll(text)) {
        if (m.range.first > last) parts += InlinePart.Plain(text.substring(last, m.range.first))
        val latex = (m.groupValues.getOrNull(1)?.ifBlank { null } ?: m.groupValues.getOrNull(2) ?: "").trim()
        if (latex.isNotEmpty()) parts += InlinePart.Formula(latex)
        last = m.range.last + 1
    }
    if (last < text.length) parts += InlinePart.Plain(text.substring(last))
    if (parts.isEmpty()) parts += InlinePart.Plain(text)
    return parts
}

@Composable
private fun rememberLatexConfig(): LatexConfig {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        LatexConfig(fontSize = 17.sp, theme = LatexTheme.material3(scheme))
    }
}

/**
 * 原文展示：层次化排版（标题/列表/编号/段落）+ 公式真排版（行内与独立公式均渲染）。
 */
@Composable
internal fun OriginalText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val config = rememberLatexConfig()
    val blocks = remember(text) { parseOriginalBlocks(text) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        blocks.forEach { block ->
            when (block) {
                is OriginalBlock.Heading -> HeadingView(block)
                is OriginalBlock.Bullet -> Row(modifier = Modifier.fillMaxWidth()) {
                    Text("•", style = style, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 8.dp))
                    MathTextView(block.text, style, config, Modifier.weight(1f))
                }
                is OriginalBlock.Numbered -> Row(modifier = Modifier.fillMaxWidth()) {
                    Text(block.marker, style = style, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 8.dp))
                    MathTextView(block.text, style, config, Modifier.weight(1f))
                }
                is OriginalBlock.Paragraph -> MathTextView(block.text, style, config)
                is OriginalBlock.Formula -> FormulaBlockView(block.latex, config)
                is OriginalBlock.Table -> MarkdownTableView(block.rows, style, config)
            }
        }
    }
}

@Composable
private fun MarkdownTableView(rows: List<List<String>>, style: TextStyle, config: LatexConfig) {
    if (rows.isEmpty()) return
    val columns = rows.maxOfOrNull { it.size } ?: return
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        rows.forEachIndexed { rowIndex, row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                repeat(columns) { columnIndex ->
                    val gridColor = MaterialTheme.colorScheme.outlineVariant
                    Surface(
                        modifier = Modifier.weight(1f).border(0.5.dp, gridColor, RectangleShape),
                        color = if (rowIndex == 0) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
                    ) {
                        MathTextView(
                            row.getOrElse(columnIndex) { "" },
                            style.copy(fontWeight = if (rowIndex == 0) FontWeight.SemiBold else style.fontWeight),
                            config,
                            Modifier.padding(horizontal = 10.dp, vertical = 11.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeadingView(heading: OriginalBlock.Heading) {
    val scheme = MaterialTheme.colorScheme
    when (heading.level) {
        1 -> Text(
            heading.text,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = scheme.primary,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
        2 -> Text(
            heading.text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        )
        else -> Text(
            heading.text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 含行内公式的文本段落。 */
@Composable
private fun MathTextView(
    text: String,
    style: TextStyle,
    config: LatexConfig,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Start,
) {
    val measurer = rememberLatexMeasurer(config)
    val parts = remember(text) { splitInlineParts(text) }
    val annotated = remember(parts) {
        buildAnnotatedString {
            parts.forEachIndexed { index, part ->
                when (part) {
                    is InlinePart.Plain -> append(part.text)
                    is InlinePart.Formula -> appendInlineContent("latex_$index", part.latex)
                }
            }
        }
    }
    val inlineContent: Map<String, androidx.compose.foundation.text.InlineTextContent> = remember(parts, config, measurer) {
        buildMap {
            parts.forEachIndexed { index, part ->
                if (part is InlinePart.Formula) {
                    measurer.inlineContent(part.latex, config)?.let { put("latex_$index", it) }
                }
            }
        }
    }
    Text(
        text = annotated,
        style = style,
        inlineContent = inlineContent,
        modifier = modifier,
        textAlign = textAlign,
    )
}

/** 独立公式块（真排版，超宽可横向滚动）。 */
@Composable
private fun FormulaBlockView(latex: String, config: LatexConfig) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            LatexAutoWrap(
                latex = latex,
                modifier = Modifier.fillMaxWidth(),
                config = config,
            )
        }
    }
}
