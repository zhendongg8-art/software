package com.example.studyflow

import org.json.JSONObject
import java.math.BigDecimal

enum class ExamType(val label: String, val markers: List<String>) {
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
internal data class ExamSlot(val type: ExamType, val topic: String)
internal data class ExamPlan(
    val sections: List<ExamSection>, val counts: List<Int>,
    val slots: List<ExamSlot>, val sources: Map<String, String>
)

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

    /** 每个题型至少一题，再按分值比例分配余下题量。 */
    fun counts(sections: List<ExamSection>, count: Int): List<Int> {
        require(sections.isNotEmpty()) { "先选择题型和分值。" }
        require(count in 1..30) { "总题量需在 1–30 之间。" }
        require(sections.distinctBy(ExamSection::type).size == sections.size) { "题型不能重复。" }
        require(count >= sections.size) { "总题量不能少于题型数量（${sections.size} 题）。" }
        val weights = if (sections.all { it.points != null && it.points > BigDecimal.ZERO }) sections.map { requireNotNull(it.points) }
        else List(sections.size) { BigDecimal.ONE }
        val totalWeight = weights.fold(BigDecimal.ZERO, BigDecimal::add)
        val remaining = count - sections.size
        if (remaining == 0) return List(sections.size) { 1 }
        val scaled = weights.map { it.multiply(remaining.toBigDecimal()) }
        val floors = scaled.map { it.divideToIntegralValue(totalWeight).toInt() }
        val order = scaled.indices.sortedWith(compareByDescending<Int> { scaled[it].remainder(totalWeight) }.thenBy { it })
        val result = MutableList(sections.size) { 1 + floors[it] }
        var left = remaining - floors.sum()
        for (index in order) {
            if (left <= 0) break
            result[index]++
            left--
        }
        return result
    }

    private fun topicSource(data: StudyData, courseId: String, topic: Topic): String {
        val materials = data.materials.filter {
            it.courseId == courseId && it.text.isNotBlank() && Review.key(it.knowledge) == Review.key(topic.name)
        }.sortedBy { it.archived }.take(2)
        val fromMaterials = materials.map { it.text.trim().take(1800) }
        val fromMistakes = Review.mistakes(data, courseId).filter { Review.key(it.topic) == Review.key(topic.name) }.take(4)
            .flatMap { listOf(it.quote, it.correctAnswer, it.example) }
            .filter(String::isNotBlank).map { it.trim().take(900) }
        return (fromMaterials + fromMistakes).distinct().joinToString("\n\n").take(3000)
    }

    /**
     * 把“样卷结构”和“自选考点”合成一份完整卷。
     * 每个题型至少一题；必出考点优先；题量足够时覆盖全部未排除考点。
     */
    fun plan(data: StudyData, courseId: String, sections: List<ExamSection>, count: Int,
             required: Set<String>, excluded: Set<String>): ExamPlan {
        val sectionCounts = counts(sections, count)
        val requiredKeys = required.map(Review::key).toSet()
        val excludedKeys = excluded.map(Review::key).toSet()
        require(requiredKeys.intersect(excludedKeys).isEmpty()) { "必出和不考不能选同一个知识点。" }
        require(requiredKeys.size <= count) { "必出知识点不能多于总题量。" }
        val topics = Review.topics(data, courseId).filter { Review.key(it.name) !in excludedKeys }
        val sourced = topics.map { topic -> topic to topicSource(data, courseId, topic) }
            .filter { it.second.isNotBlank() }
        require(sourced.isNotEmpty()) { "这个课程还没有可用于出卷的原文。" }
        val sourceByKey = sourced.associate { Review.key(it.first.name) to it.second }
        val missingRequired = requiredKeys.filter { it !in sourceByKey }
        require(missingRequired.isEmpty()) {
            val names = missingRequired.map { key -> topics.firstOrNull { Review.key(it.name) == key }?.name ?: key }
            "这些必出知识点缺少可用原文：${names.joinToString("、")}"
        }
        val mistakeCount = Review.mistakes(data, courseId).groupingBy { Review.key(it.topic) }.eachCount()
        val masteryByKey = topics.associate { Review.key(it.name) to Review.mastery(data, it) }
        val ordered = sourced.map { it.first }.sortedWith(compareBy<Topic>(
            { if (Review.key(it.name) in requiredKeys) 0 else 1 },
            { -(mistakeCount[Review.key(it.name)] ?: 0) },
            { masteryByKey[Review.key(it.name)]?.dueAt ?: Long.MAX_VALUE },
            { it.name }
        ))
        val requiredNames = ordered.filter { Review.key(it.name) in requiredKeys }.map { it.name }
        val otherNames = ordered.filterNot { Review.key(it.name) in requiredKeys }.map { it.name }
        val initialTopics = if (count >= ordered.size) ordered.map { it.name }
        else (requiredNames + otherNames).take(count)
        val topicsForSlots = initialTopics.toMutableList()
        var cycle = 0
        while (topicsForSlots.size < count) {
            topicsForSlots += ordered[cycle % ordered.size].name
            cycle++
        }
        val slots = mutableListOf<ExamSlot>()
        var offset = 0
        sectionCounts.forEachIndexed { index, number ->
            repeat(number) { slots += ExamSlot(sections[index].type, topicsForSlots[offset++]) }
        }
        return ExamPlan(sections, sectionCounts, slots, sourceByKey)
    }

}

internal object ExamPaperProtocol {
    private fun objective(type: ExamType): Boolean =
        type == ExamType.SINGLE || type == ExamType.MULTIPLE || type == ExamType.TRUE_FALSE

    fun parse(raw: String, slots: List<ExamSlot>, source: String): List<SavedExamQuestion> {
        require(slots.isNotEmpty()) { "没有需要生成的题目。" }
        val json = AliyunAi.json(raw)
        val array = json.optJSONArray("questions") ?: throw IllegalStateException("没有生成题目，请重试。")
        require(array.length() == slots.size) { "生成题量与要求不一致，请重试。" }
        val result = arrayOfNulls<SavedExamQuestion>(slots.size)
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: throw IllegalStateException("题目格式不正确，请重试。")
            val slot = item.optInt("slot", -1)
            require(slot in slots.indices && result[slot] == null) { "生成题号不正确，请重试。" }
            val expected = slots[slot]
            val topic = item.optString("topic").trim()
            require(topic.isNotBlank() && Review.key(topic) == Review.key(expected.topic)) { "生成题目与指定知识点不一致，请重试。" }
            val stem = item.optString("stem").trim()
            require(stem.isNotBlank() && stem.length <= 2000) { "生成题目内容不合适，请重试。" }
            val explanation = item.optString("explanation").trim()
            require(explanation.isNotBlank() && explanation.length <= 2000) { "生成解析不合适，请重试。" }
            val quote = item.optString("quote").trim()
            require(quote.isNotBlank() && Evidence.validQuote(source, quote)) { "生成题目缺少可用原文依据，请重试。" }
            val options = item.optJSONArray("options")?.let { values ->
                List(values.length()) { values.optString(it).trim() }
            }.orEmpty()
            val indexes = item.optJSONArray("answerIndexes")?.let { values ->
                List(values.length()) { values.optInt(it, -1) }
            }.orEmpty()
            val answer = item.optString("answer").trim()
            if (objective(expected.type)) {
                require(options.size in 2..6 && options.all(String::isNotBlank) && options.distinct().size == options.size) {
                    "生成选项不合适，请重试。"
                }
                if (expected.type == ExamType.TRUE_FALSE) require(options.size == 2) { "判断题应为两个选项，请重试。" }
                require(indexes.isNotEmpty() && indexes.all { it in options.indices } && indexes.distinct().size == indexes.size) {
                    "生成答案不合适，请重试。"
                }
                if (expected.type == ExamType.MULTIPLE) require(indexes.size in 2..options.size) { "多选题应有多个正确选项，请重试。" }
                else require(indexes.size == 1) { "单选题只能有一个正确选项，请重试。" }
            } else {
                require(answer.isNotBlank() && answer.length <= 3000) { "生成参考答案不合适，请重试。" }
            }
            val selected = indexes.sorted()
            result[slot] = SavedExamQuestion(
                type = expected.type, stem = stem, options = if (objective(expected.type)) options else emptyList(),
                answerIndexes = if (objective(expected.type)) selected else emptyList(),
                answer = if (objective(expected.type)) selected.joinToString("；") { options.getOrElse(it) { "" } } else answer,
                explanation = explanation, topic = expected.topic, quote = quote
            )
        }
        val questions = result.filterNotNull()
        require(questions.size == slots.size && questions.map { Review.key(it.stem) }.distinct().size == questions.size) {
            "生成题目不完整或重复，请重试。"
        }
        return questions
    }

    fun evaluation(raw: String, expectedTopics: List<String>): ExamEvaluationRecord {
        val json = AliyunAi.json(raw)
        val overall = json.optString("overall").trim()
        require(overall.isNotBlank()) { "评价没有返回总体说明，请重试。" }
        val array = json.optJSONArray("topics") ?: throw IllegalStateException("评价没有返回知识点结果，请重试。")
        val parsed = mutableMapOf<String, ExamTopicEvaluation>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val topic = item.optString("topic").trim()
            val feedback = item.optString("feedback").trim()
            if (topic.isBlank() || feedback.isBlank()) continue
            val level = when (val value = item.opt("level")) {
                is Number -> value.toInt()
                is String -> when (value.trim()) {
                    "1", "已掌握" -> 1
                    "2", "基本掌握" -> 2
                    "3", "还没掌握", "未掌握", "没掌握" -> 3
                    else -> 0
                }
                else -> 0
            }
            if (level !in 1..3) continue
            parsed[Review.key(topic)] = ExamTopicEvaluation(topic, level, feedback)
        }
        val expectedKeys = expectedTopics.distinctBy(Review::key).map(Review::key)
        val picked = parsed.filterKeys { it in expectedKeys }
        require(picked.size == expectedKeys.size) { "知识点评价不完整，请重试。" }
        return ExamEvaluationRecord(overall, expectedTopics.distinctBy(Review::key).map {
            picked[Review.key(it)] ?: error("知识点评价不完整，请重试。")
        })
    }
}
