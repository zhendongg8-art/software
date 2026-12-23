package com.example.studyflow

import java.math.BigDecimal

internal enum class ExamType(val label: String, val markers: List<String>) {
    SINGLE("单选", listOf("单项选择", "单选", "选择题")),
    MULTIPLE("多选", listOf("多项选择", "不定项选择", "多选")),
    TRUE_FALSE("判断", listOf("判断", "正误")),
    FILL("填空", listOf("填空")),
    SHORT("简答", listOf("简答", "名词解释", "辨析")),
    CALCULATION("计算／应用", listOf("计算", "应用题", "解答题", "证明", "编程")),
    ESSAY("论述", listOf("论述", "作文", "材料分析", "分析题", "写作"));

    companion object {
        private val heading = Regex("""^\s*(?:(?:第?[一二三四五六七八九十0-9]+[部分章节大题、.．）)]+)\s*)?(.{1,20})""")
        fun identify(text: String): ExamType? {
            val start = heading.find(text)?.groupValues?.get(1) ?: return null
            val nearStart = entries.flatMap { type -> type.markers.map { marker -> Triple(start.indexOf(marker), marker.length, type) } }
                .filter { it.first in 0..3 }
            return nearStart.minWithOrNull(compareBy<Triple<Int, Int, ExamType>>({ it.first }, { -it.second }))?.third
        }
    }
}

internal data class ExamSection(val type: ExamType, val points: BigDecimal?)
internal data class ExamOutline(val sections: List<ExamSection>, val topics: List<String>)
internal data class ExamItem(val text: String, val topic: String, val rationale: String, val materialId: String, val quote: String)
internal data class ExamAllocation(val section: ExamSection, val desired: Int, val items: List<ExamItem>)

internal object ExamPaper {
    private val total = Regex("""(?:共计|共|合计|总计|满分|本[大题部分]+)\s*(\d{1,4}(?:\.\d{1,2})?)\s*分""")
    private val count = Regex("""(\d{1,3})\s*(?:小题|道题|题)""")
    private val each = Regex("""每\s*(?:小题|道题|题)\s*(\d{1,3}(?:\.\d{1,2})?)\s*分""")
    private val points = Regex("""[（(：:]\s*(\d{1,4}(?:\.\d{1,2})?)\s*分""")

    fun scan(text: String, knownTopics: List<String>): ExamOutline {
        val lines = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        val sections = mutableListOf<Pair<ExamType, MutableList<String>>>()
        lines.forEach { line ->
            val type = ExamType.identify(line)
            if (type != null) sections += type to mutableListOf(line)
            else sections.lastOrNull()?.second?.add(line)
        }
        val grouped = sections.groupBy({ it.first }, { (_, lines) ->
            val header = lines.first()
            val details = lines.drop(1).firstOrNull()?.takeIf { it.startsWith("共") || it.startsWith("每") }?.let { "$header $it" } ?: header
            val declared = total.find(details)?.groupValues?.get(1)?.toBigDecimal()
            val n = count.find(details)?.groupValues?.get(1)?.toBigDecimal()
            val rate = each.find(details)?.groupValues?.get(1)?.toBigDecimal()
            (declared ?: if (n != null && rate != null) n * rate else points.find(details)?.groupValues?.get(1)?.toBigDecimal())
                ?.takeIf { it > BigDecimal.ZERO }
        })
        return ExamOutline(grouped.map { (type, scores) ->
            ExamSection(type, if (scores.any { it == null }) null else scores.filterNotNull().fold(BigDecimal.ZERO, BigDecimal::add))
        }, knownTopics.filter { it.isNotBlank() && text.contains(it, ignoreCase = true) }.distinct())
    }

    fun suggest(data: StudyData, courseId: String, sections: List<ExamSection>, count: Int): List<ExamAllocation> {
        require(count in 1..30 && sections.isNotEmpty() && sections.distinctBy(ExamSection::type).size == sections.size)
        val weights = if (sections.all { it.points != null && it.points > BigDecimal.ZERO }) sections.map { requireNotNull(it.points) }
            else List(sections.size) { BigDecimal.ONE }
        val total = weights.fold(BigDecimal.ZERO, BigDecimal::add)
        val basic = weights.map { weight -> (weight * count.toBigDecimal()).divideToIntegralValue(total).toInt() }
        val extra = weights.indices.sortedByDescending { index -> (weights[index] * count.toBigDecimal()).remainder(total) }
            .take(count - basic.sum()).toSet()
        val pack = KnowledgeCatalog.packs.firstOrNull { pack -> pack.courseId == courseId &&
            data.courses.any { it.id == courseId && it.seedVersion > 0 } }
        val mistakes = Review.mistakes(data, courseId)
        val frequency = mistakes.groupingBy { Review.key(it.topic) }.eachCount()
        val ordered = mistakes.sortedWith(compareByDescending<Mistake> { frequency[Review.key(it.topic)] ?: 0 }.thenByDescending { it.at })
        return sections.mapIndexed { index, section ->
            val limit = basic[index] + if (index in extra) 1 else 0
            val personal = ordered.filter { (ExamType.entries.firstOrNull { type -> type.name == it.questionType }
                ?: ExamType.identify(it.question)) == section.type }.map { mistake ->
                val number = frequency[Review.key(mistake.topic)] ?: 0
                val reason = if (mistake.topic.isBlank()) "来自本课程错题" else "来自本课程错题 · ${mistake.topic}有 $number 条错题"
                ExamItem(mistake.question, mistake.topic, reason, mistake.materialId, mistake.quote)
            }
            val public = if (section.type != ExamType.SINGLE) emptyList() else pack?.topics.orEmpty()
                .sortedByDescending { frequency[Review.key(it.name)] ?: 0 }.flatMap { topic ->
                    topic.questions.map { question ->
                        ExamItem(question.prompt + "\n" + question.choices.mapIndexed { i, answer -> "${'A' + i}. $answer" }.joinToString("  "),
                            topic.name, "公开知识种子包 · ${pack?.publisher}", requireNotNull(pack).materialId(topic), topic.lesson)
                    }
                }
            ExamAllocation(section, limit, (personal + public).distinctBy { Review.key(it.text) }.take(limit))
        }
    }

}
