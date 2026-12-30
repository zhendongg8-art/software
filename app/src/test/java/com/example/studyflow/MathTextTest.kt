package com.example.studyflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MathTextTest {
    @Test
    fun inlineLatexDelimitersAreParsed() {
        val parts = splitInlineParts("设 $ X $ 中每个 $ x $ 都有唯一像")

        assertEquals(5, parts.size)
        assertTrue(parts.any { it == InlinePart.Formula("X") })
        assertTrue(parts.any { it == InlinePart.Formula("x") })
    }

    @Test
    fun escapedMarkdownAndSourceHeadersAreCleaned() {
        val blocks = parseOriginalBlocks(
            "[S1] 映射 · 段落 1 · 字符 1–30\n\\*\\*定义\\*\\*：设 $ X $ 是非空集合"
        )
        val renderedText = blocks.joinToString { block ->
            when (block) {
                is OriginalBlock.Heading -> block.text
                is OriginalBlock.Paragraph -> block.text
                is OriginalBlock.Bullet -> block.text
                is OriginalBlock.Numbered -> block.text
                is OriginalBlock.Formula -> block.latex
                is OriginalBlock.Table -> block.rows.flatten().joinToString()
            }
        }

        assertFalse(renderedText.contains("[S1]"))
        assertFalse(renderedText.contains("**"))
        assertTrue(renderedText.contains("定义："))
    }

    @Test
    fun malformedFormulaMarkersDoNotLeakIntoText() {
        val blocks = parseOriginalBlocks("\u0024\u0024\u0024 x + y \u0024\u0024\u0024\n> **说明**：这是一个例子 ✅")
        val renderedText = blocks.joinToString { block ->
            when (block) {
                is OriginalBlock.Heading -> block.text
                is OriginalBlock.Paragraph -> block.text
                is OriginalBlock.Bullet -> block.text
                is OriginalBlock.Numbered -> block.text
                is OriginalBlock.Formula -> block.latex
                is OriginalBlock.Table -> block.rows.flatten().joinToString()
            }
        }
        assertFalse(renderedText.contains("\u0024\u0024"))
        assertFalse(renderedText.contains("**"))
        assertFalse(renderedText.contains("✅"))
    }
}
