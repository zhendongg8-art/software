package com.example.studyflow

import java.util.Locale
import kotlin.math.max

data class Mistake(
    val id: String = newId(),
    val courseId: String,
    val topic: String,
    val question: String,
    val wrongAnswer: String = "",
    val errorType: String = "",
    val difficulty: String = "",
    val cause: String = "",
    val materialId: String = "",
    val quote: String = "",
    val reason: String = "手动添加",
    val revoked: Boolean = false,
    val at: Long = System.currentTimeMillis(),
    val questionType: String = "",
    val correctAnswer: String = "",
    val example: String = ""
)

data class PracticeAttempt(
    val id: String = newId(),
    val courseId: String,
    val topic: String,
    val questionId: String,
    val answer: String,
    val outcome: String,
    val consulted: Boolean,
    val feedback: String = "",
    val quote: String = "",
    val at: Long = System.currentTimeMillis()
)

data class TopicPreference(
    val id: String, val courseId: String, val topic: String,
    val importance: Int = 0, val weakness: Int = 0
)

internal const val LEARNING_PLAN = "learning"
internal const val REVIEW_PLAN = "review"

data class StudyPlan(
    val id: String,
    val goal: String,
    val minutes: Int,
    val days: Int,
    val start: Long,
    val seedLevel: Int = 0,
    val seedDepth: Int = 0,
    val scope: String = "全部资料",
    /** 学习计划沿用课程 id 作为计划 id；复习计划另存，避免覆盖学习计划。 */
    val courseId: String = "",
    val kind: String = LEARNING_PLAN
)

data class PlanSession(
    val id: String,
    val courseId: String,
    val topic: String,
    val date: Long,
    val minutes: Int,
    val reason: String,
    val completedAt: Long? = null,
    val topicId: String = "",
    val kind: String = LEARNING_PLAN
)

internal data class Topic(val name: String, val chapter: String, val courseId: String)
internal data class Mastery(
    val verified: Int, val wrong: Int, val practiced: Int, val dueAt: Long?, val reason: String,
    val statusOverride: String? = null
) {
    val status: String get() = statusOverride ?: when {
        wrong > 0 && verified == 0 -> "待巩固"
        verified >= 2 -> "已验证巩固"
        verified == 1 -> "已有一次独立验证"
        practiced > 0 -> "已有练习记录"
        else -> "待验证"
    }
}
internal data class ReviewQuestion(
    val id: String, val topic: String, val stem: String, val quote: String, val materialId: String,
    val reason: String, val score: Double
)
internal data class ReviewSet(val questions: List<ReviewQuestion>, val missingTopics: Set<String>)

internal object Review {
    private const val DAY = 86_400_000L

    fun topics(data: StudyData, courseId: String): List<Topic> {
        val tagged = data.materials.filter { it.courseId == courseId && it.knowledge.isNotBlank() }
            .map { Topic(it.knowledge.trim(), it.chapter, courseId) }
        val fromMistakes = mistakes(data, courseId).map { Topic(it.topic, "", courseId) }
        return (tagged + fromMistakes).filter { it.name.isNotBlank() }.distinctBy { key(it.name) }
    }

    fun mistakes(data: StudyData, courseId: String, includeRevoked: Boolean = false): List<Mistake> {
        val materials = data.materials.associateBy(Material::id)
        val cards = data.cards.filter { it.courseId == courseId }.associateBy(LearningCard::id)
        val automatic = cards.values.flatMap { card ->
            val material = materials[card.materialId]
            card.attempts.filter { it.verdict == "retry" }.map { attempt ->
                val source = card.sources.firstOrNull { Evidence.validQuote(it.text, attempt.quote) }
                val quote = when {
                    source != null -> attempt.quote
                    Evidence.validQuote(card.source, attempt.quote) -> attempt.quote
                    else -> card.source.take(500)
                }
                Mistake(id = attempt.id, courseId = courseId, topic = material?.knowledge.orEmpty().trim(),
                    question = card.task.ifBlank { card.question }, wrongAnswer = attempt.answer, cause = attempt.feedback,
                    materialId = source?.materialId ?: card.materialId, quote = quote,
                    reason = "这次验证提示需要再试", revoked = card.revoked, at = attempt.at)
            }
        }
        val overrides = data.mistakes.associateBy(Mistake::id)
        val inferred = automatic.map { record ->
            overrides[record.id]?.let { it.copy(revoked = it.revoked || record.revoked) } ?: record
        }
        val automaticIds = automatic.map(Mistake::id).toSet()
        val recorded = data.mistakes.filter { it.courseId == courseId && it.id !in automaticIds }
        return (inferred + recorded).filter { includeRevoked || !it.revoked }.sortedByDescending { it.at }
    }

    fun mastery(data: StudyData, topic: Topic): Mastery {
        val name = key(topic.name)
        val records = mistakes(data, topic.courseId).filter { key(it.topic) == name }
        val wrong = records.size
        val tagged = data.materials.filter { it.courseId == topic.courseId && key(it.knowledge) == name }.map { it.id }.toSet()
        val attempts = data.cards.filter { !it.revoked && it.courseId == topic.courseId && it.materialId in tagged }
            .flatMap { it.attempts }
        val practice = data.practice.filter { it.courseId == topic.courseId && key(it.topic) == name }
        val confirmed = attempts.filter { it.verdict == "supported" && !it.consultedAnswer && !it.assisted }.map(Attempt::at) +
            practice.filter { it.outcome == "supported" && !it.consulted }.map(PracticeAttempt::at)
        val latestMistake = records.maxOfOrNull { it.at } ?: 0L
        var spaced = 0
        var previous = 0L
        for (time in confirmed.filter { it > latestMistake }.sorted()) {
            if (spaced == 0 || time - previous >= DAY) {
                previous = time
                spaced++
            }
        }
        val last = max(max(confirmed.maxOrNull() ?: 0L, latestMistake), practice.maxOfOrNull { it.at } ?: 0L)
        val interval = when {
            latestMistake > 0 && spaced == 0 -> 1
            spaced >= 2 -> 7
            spaced == 1 -> 3
            else -> 1
        }
        val reason = when {
            latestMistake > 0 && spaced == 0 -> "最近有需要巩固的作答，安排次日复习"
            spaced >= 2 -> "已有间隔一天以上的独立验证，安排一周后复习"
            spaced == 1 -> "已有独立验证，安排三天后复习"
            last > 0 -> "已记录练习，安排次日复习"
            else -> "积累一次作答后计算复习时间"
        }
        val scheduleKey = KnowledgeSchedule.key(topic.courseId, topic.name)
        val schedule = data.spacedRepetition.firstOrNull { it.id == scheduleKey }
        if (schedule == null) {
            return Mastery(spaced, wrong, practice.size, last.takeIf { it > 0 }?.plus(interval * DAY), reason)
        }
        val fsrsReason = when {
            schedule.status == "Learning" -> "FSRS 正在安排新知识的学习步骤"
            schedule.status == "Relearning" -> "FSRS 根据错答安排巩固步骤"
            else -> "FSRS 根据最近验证和记忆稳定性安排复习"
        }
        // FSRS 已存在时，到期时间和掌握状态都以 FSRS 为唯一来源，避免旧兜底状态与重学状态冲突。
        val fsrsStatus = when {
            schedule.status == "Relearning" -> "待巩固"
            schedule.verifiedStreak >= 2 -> "已验证巩固"
            schedule.verifiedStreak == 1 -> "已有一次独立验证"
            schedule.reps > 0 -> "已有练习记录"
            else -> "待验证"
        }
        return Mastery(schedule.verifiedStreak, wrong, practice.size, schedule.due, fsrsReason, fsrsStatus)
    }

    fun generate(data: StudyData, courseId: String, include: Set<String>, exclude: Set<String>, count: Int, now: Long,
                 heat: Map<String, Int> = emptyMap()): ReviewSet {
        require(count in 1..20 && include.intersect(exclude).isEmpty() && include.size <= count)
        val topics = topics(data, courseId).filter { key(it.name) !in exclude }
        val topicByName = topics.associateBy { key(it.name) }
        val materials = data.materials.filter { it.courseId == courseId }.associateBy(Material::id)
        val records = mistakes(data, courseId)
        val candidates = mutableListOf<ReviewQuestion>()
        for ((name, topic) in topicByName) {
            val topicMistakes = records.filter { key(it.topic) == name }
            val mastery = mastery(data, topic)
            val overdue = mastery.dueAt?.let { ((now - it).toDouble() / (7 * DAY) + 0.5).coerceIn(0.0, 1.0) } ?: 0.0
            val preference = data.topicPreferences.firstOrNull { it.courseId == courseId && key(it.topic) == name }
            val importance = (preference?.importance ?: 0) / 2.0
            val weakness = (preference?.weakness ?: 0) / 2.0
            val heatBand = heat[KnowledgeCatalog.publicTopic(topic.name)] ?: 0
            val personalEvidence = topicMistakes.size.coerceAtMost(4) / 4.0 * 0.4 + overdue * 0.15
            val contribution = minOf(heatBand / 3.0 * 0.2, personalEvidence * 0.5)
            val score = personalEvidence + importance * 0.2 + contribution + weakness * 0.05
            val reason = buildList {
                add("错题 ${topicMistakes.size} 条")
                if (importance > 0) add("章节重要度 ${preference?.importance}")
                if (mastery.dueAt != null && now >= mastery.dueAt) add("已到复习时间")
                if (weakness > 0) add("自评薄弱")
                if (contribution > 0) add("群体难点热度")
            }.joinToString(" · ")
            topicMistakes.forEach { record ->
                candidates += ReviewQuestion(record.id, topic.name, record.question, record.quote, record.materialId, reason, score)
            }
            data.cards.filter { card ->
                !card.revoked && card.courseId == courseId && key(materials[card.materialId]?.knowledge.orEmpty()) == name &&
                    card.task.isNotBlank() && topicMistakes.none { it.question == card.task && it.materialId == card.materialId }
            }.forEach { card ->
                candidates += ReviewQuestion(card.id, topic.name, card.task, card.source, card.materialId, reason, score)
            }
            if (candidates.none { key(it.topic) == name }) {
                materials.values.firstOrNull { key(it.knowledge) == name && it.text.isNotBlank() }?.let { material ->
                    val source = LocalRetrieval().chunks(material).firstOrNull()
                    if (source != null) candidates += ReviewQuestion("material:${material.id}", topic.name,
                        "用自己的话解释「${topic.name}」，举一个例子并指出一个容易混淆的地方。",
                        source.text, material.id, reason, score)
                }
            }
        }
        val ranked = candidates.sortedWith(compareByDescending<ReviewQuestion> { it.score }.thenBy { it.id })
            .distinctBy { Triple(key(it.topic), it.stem, it.materialId) }
        val required = ranked.filter { key(it.topic) in include }.distinctBy { key(it.topic) }
            .map { it.copy(reason = "你指定必出「${it.topic}」") }
        val remaining = ranked.filter { candidate -> required.none { it.id == candidate.id } }
        return ReviewSet(required + remaining.take(count - include.size), include - required.map { key(it.topic) }.toSet())
    }

    fun key(topic: String): String = topic.trim().lowercase(Locale.ROOT)

    /** 自评结果只分三档；0 表示尚未自评。 */
    fun selfLevelLabel(level: Int): String = when (level) {
        1 -> "已掌握"
        2 -> "基本掌握"
        3 -> "还没掌握"
        else -> "还没自评"
    }

    /** 复习视频里的三项自评：1 能，2 部分能，3 还不能。 */
    fun combineSelfCheck(checks: List<Int>): Int {
        require(checks.size == 3 && checks.all { it in 1..3 }) { "请完成三项自评。" }
        return when {
            checks.all { it == 1 } -> 1
            checks.all { it == 3 } -> 3
            else -> 2
        }
    }

    /** 掌握度页优先展示用户自评；没有自评时用已有验证证据作温和映射。 */
    fun selfLevel(data: StudyData, topic: Topic): Int {
        val record = data.reviewSimplifications.firstOrNull {
            it.courseId == topic.courseId && it.topicId == key(topic.name)
        }
        if (record != null) {
            if (record.selfLevel in 1..3) return record.selfLevel
            if (record.confirmedByUser) return if (record.mastered) 1 else 3
        }
        val mastery = mastery(data, topic)
        return when {
            mastery.verified >= 2 -> 1
            mastery.wrong > 0 && mastery.verified == 0 -> 3
            mastery.verified > 0 || mastery.practiced > 0 -> 2
            else -> 0
        }
    }

    /** 复习页只露出一小段关键内容，完整依据需要用户主动展开。 */
    fun brief(text: String, limit: Int = 260): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        if (flat.length <= limit) return flat
        val cut = flat.take(limit)
        val stop = cut.lastIndexOfAny(charArrayOf('。', '；', '！', '？', '.', ';'))
        return if (stop >= limit / 2) cut.substring(0, stop + 1).trimEnd()
        else cut.trimEnd().take(limit - 1) + "…"
    }

    fun plan(data: StudyData, plan: StudyPlan, today: java.time.LocalDate): List<PlanSession> {
        require(plan.goal.isNotBlank() && plan.minutes in 10..180 && plan.days in 1..28)
        val courseId = plan.courseId.ifBlank { plan.id }
        val preserved = data.planSessions.filter {
            it.courseId == courseId && it.kind == plan.kind && (it.completedAt != null || it.date < today.toEpochDay())
        }
        val completedDays = preserved.map(PlanSession::date).toSet()
        val zone = java.time.ZoneId.systemDefault()
        val deadline = java.time.LocalDate.ofEpochDay(plan.start).plusDays(plan.days.toLong())
        val topics = topics(data, courseId)
        val evidence = topics.associateWith { mastery(data, it) }
        val scheduled = preserved.filter { it.completedAt != null && it.topic.isNotBlank() }.groupBy(PlanSession::topic)
            .mapValues { (_, sessions) -> sessions.maxOf { it.date } }.toMutableMap()
        val firstDay = maxOf(today, java.time.LocalDate.ofEpochDay(plan.start))
        val upcoming = generateSequence(firstDay) { it.plusDays(1) }.takeWhile { it < deadline }.mapNotNull { date ->
            val day = date.toEpochDay()
            if (day in completedDays) return@mapNotNull null
            val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val available = topics.filter { topic -> scheduled[topic.name]?.let { day - it >= 2 } ?: true }
            val topic = available.minWithOrNull(compareBy<Topic>(
                { if (evidence[it]?.dueAt?.let { due -> due < end } == true) 0 else 1 },
                { scheduled[it.name] ?: Long.MIN_VALUE },
                { -(evidence[it]?.wrong ?: 0) },
                { -(data.topicPreferences.firstOrNull { p -> p.courseId == courseId && key(p.topic) == key(it.name) }?.importance ?: 0) },
                { it.name }
            ))
            if (topic != null) scheduled[topic.name] = day
            val due = topic?.let { evidence[it]?.dueAt }
            val reason = when {
                topic == null && topics.isEmpty() -> "围绕学习目标整理一段资料或补充一个知识点"
                topic == null -> "整理今天的作答和错题，检查是否需要调整计划"
                due != null && due < end -> "已到复习时间。回顾错因，再完成一次独立作答"
                (evidence[topic]?.wrong ?: 0) > 0 -> "先回顾当前知识点的错误，再用自己的话说明关键步骤"
                else -> "阅读关联资料，写下解释和一个易错点"
            }
            PlanSession(fingerprint("${plan.id}:$day"), courseId, topic?.name.orEmpty(), day, plan.minutes, reason,
                topicId = topic?.let { topicIdFor(data, courseId, it.name) }.orEmpty(), kind = plan.kind)
        }.toList()
        return (preserved + upcoming).sortedBy(PlanSession::date)
    }

    /** 稳定的话题标识：同一课程内同一知识点在核对、资料简化和复习计划中使用同一 key。 */
    fun topicIdFor(data: StudyData, courseId: String, topic: String): String {
        val material = data.materials.firstOrNull {
            it.courseId == courseId && key(it.knowledge) == key(topic) && it.knowledgeId.isNotBlank()
        }
        return material?.knowledgeId?.takeIf { it.isNotBlank() } ?: key(topic)
    }

    /** 一次独立复习答对后，关闭当天的复习计划任务；学习计划不受影响。 */
    fun completeReviewPlan(data: StudyData, courseId: String, topic: String, today: java.time.LocalDate, now: Long): StudyData {
        val subject = key(topic)
        val day = today.toEpochDay()
        val sessions = data.planSessions.map { session ->
            if (session.kind == REVIEW_PLAN && session.courseId == courseId && session.date == day &&
                session.completedAt == null && (key(session.topic) == subject || session.topicId == topicIdFor(data, courseId, topic))) {
                session.copy(completedAt = now)
            } else session
        }
        return data.copy(planSessions = sessions)
    }
}
