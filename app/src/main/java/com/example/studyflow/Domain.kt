package com.example.studyflow

import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()
data class Course(val id: String = newId(), val name: String, val chapter: String = "", val seedVersion: Int = 0)
data class Note(val id: String = newId(), val text: String, val quote: String, val checked: Boolean = false, val source: SourceRef? = null)
data class Attachment(val id: String = newId(), val name: String, val file: String, val type: String, val checksum: String = "")
data class Material(
    val id: String = newId(), val title: String = "新材料", val text: String = "",
    val courseId: String = "", val chapter: String = "", val knowledge: String = "",
    val notes: List<Note> = emptyList(), val media: List<Attachment> = emptyList(),
    val updated: Long = System.currentTimeMillis(), val archived: Boolean = false, val seedHash: String = "",
    val relatedKnowledge: List<String> = emptyList(), val knowledgeId: String = ""
)
data class Attempt(
    val answer: String,
    val verdict: String,
    val feedback: String,
    val at: Long = System.currentTimeMillis(),
    val quote: String = "",
    val consultedAnswer: Boolean = false,
    val id: String = newId(),
    val assisted: Boolean = false
)
data class AnswerCitation(val sourceId: String, val quote: String)
data class TaskAnswer(val text: String, val explanation: String, val citations: List<AnswerCitation>)
data class LearningCard(
    val id: String = newId(), val materialId: String, val courseId: String,
    val source: String, val question: String, val hint: String, val task: String,
    val attempts: List<Attempt> = emptyList(), val selfKnown: Boolean = false,
    val revoked: Boolean = false, val created: Long = System.currentTimeMillis(),
    val sources: List<SourceRef> = emptyList(), val citedSources: List<String> = emptyList(),
    val taskAnswer: TaskAnswer? = null, val answerRevealedAt: Long? = null
) {
    val verified: Boolean get() = attempts.lastOrNull()?.let {
        it.verdict == "supported" && !it.consultedAnswer
    } == true
    val status: String get() = when {
        revoked -> "已撤销"
        verified -> if (attempts.last().consultedAnswer) "参考后本次回答有依据" else "本次验证有依据"
        selfKnown -> "自评已会 · 尚未验证"
        attempts.isNotEmpty() -> "需要再复习"
        else -> "待验证"
    }
}
/** 资料收集卡片：由资料自动归纳出的知识点，仅展示标题与概要，不展示原文。 */
data class KnowledgeCard(
    val id: String = newId(), val sourceMaterialId: String, val courseId: String = "",
    val title: String, val summary: String = "", val points: List<String> = emptyList(),
    val suggestedTopicId: String = "", val suggestedChapter: String = "",
    val order: Int = 0, val confirmed: Boolean = false,
    val created: Long = System.currentTimeMillis()
)
data class Event(val kind: String, val target: String, val at: Long = System.currentTimeMillis())

/**
 * F3–F5：复习时双方核对掌握程度后的处理记录。
 * mastered=true 时只展示 simplified（简化的一段话，不显示原文）；
 * mastered=false 时展示 expanded（在原文基础上的详细扩展，不越过"不代写"边界）。
 * confirmedByUser 表示用户已确认该结论，AI 判定见 aiVerdict。
 */
data class ReviewSimplification(
    val id: String = newId(), val courseId: String, val topicId: String,
    val simplified: String = "", val expanded: String = "",
    val mastered: Boolean = false, val aiVerdict: String = "",
    val confirmedByUser: Boolean = false, val created: Long = System.currentTimeMillis(),
    /** 用户自评：0 未自评，1 已掌握，2 基本掌握，3 还没掌握。 */
    val selfLevel: Int = 0
)
data class SavedExamQuestion(
    val id: String = newId(), val type: ExamType, val stem: String,
    val options: List<String> = emptyList(), val answerIndexes: List<Int> = emptyList(),
    val answer: String = "", val explanation: String = "", val topic: String = "",
    val materialId: String = "", val quote: String = ""
)
data class SavedExamSection(
    val type: ExamType, val points: String = "", val questions: List<SavedExamQuestion> = emptyList()
)
data class ExamAnswerRecord(
    val questionId: String, val value: String, val at: Long = System.currentTimeMillis()
)
data class ExamTopicEvaluation(val topic: String, val level: Int, val feedback: String)
data class ExamEvaluationRecord(
    val overall: String, val topics: List<ExamTopicEvaluation>, val at: Long = System.currentTimeMillis()
)
data class SavedExamPaper(
    val id: String = newId(), val courseId: String, val title: String = "期末考卷",
    val sections: List<SavedExamSection>, val createdAt: Long = System.currentTimeMillis(),
    val answers: List<ExamAnswerRecord> = emptyList(), val evaluation: ExamEvaluationRecord? = null
)
data class StudyData(
    val courses: List<Course> = emptyList(), val materials: List<Material> = emptyList(),
    val cards: List<LearningCard> = emptyList(), val events: List<Event> = emptyList(),
    val knowledgeCards: List<KnowledgeCard> = emptyList(),
    val selected: String = "", val draft: String = "",
    val mistakes: List<Mistake> = emptyList(), val practice: List<PracticeAttempt> = emptyList(),
    val topicPreferences: List<TopicPreference> = emptyList(),
    val plans: List<StudyPlan> = emptyList(), val planSessions: List<PlanSession> = emptyList(),
    val interruptions: List<InterruptionRecord> = emptyList(),
    val tutoring: List<TutoringSession> = emptyList(),
    val spacedRepetition: List<KnowledgeSchedule> = emptyList(),
    val studyOutline: List<StudyOutline> = emptyList(),
    val learningIssues: List<LearningIssue> = emptyList(),
    val topicProgress: List<TopicProgress> = emptyList(),
    val reviewSimplifications: List<ReviewSimplification> = emptyList(),
    val examPapers: List<SavedExamPaper> = emptyList()
)
data class AiSettings(
    val endpoint: String = "https://dashscope.aliyuncs.com/compatible-mode/v1",
    val textModel: String = "qwen-plus", val visionModel: String = "qwen3-vl-plus"
) {
    companion object {
        const val STANDARD_ENDPOINT = "https://dashscope.aliyuncs.com/compatible-mode/v1"
        const val INTERNATIONAL_ENDPOINT = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1"
        // 仅用于识别并拦截不合规配置，不再自动切换到该地址。
        const val CODING_PLAN_ENDPOINT = "https://coding.dashscope.aliyuncs.com/v1"
        const val CODING_PLAN_TEXT_MODEL = "qwen3.7-plus"

        /**
         * Coding Plan（sk-sp-）密钥只允许 Claude Code 等交互式编程工具使用，
         * 官方明确禁止在自定义应用中调用 API，且该端点不支持联网搜索。
         * 因此这里直接拒绝，并引导用户改用按量付费的 sk- 密钥。
         */
        fun forCredential(settings: AiSettings, credential: String): AiSettings {
            val key = credential.trim()
            require(!key.startsWith("sk-sp-")) {
                "Coding Plan（sk-sp-）密钥仅供 Claude Code 等编程工具使用，不支持在本应用中调用模型或联网搜索。请在百炼控制台开通按量付费，创建 sk- 开头的 API Key 后重试。"
            }
            val endpoint = settings.endpoint.trim().trimEnd('/')
            require(endpoint != CODING_PLAN_ENDPOINT) {
                "Coding Plan 服务地址不支持在本应用中调用模型或联网搜索，请改用按量付费的服务地址。"
            }
            return settings.copy(endpoint = endpoint)
        }
    }
}
object Evidence {
    fun validQuote(source: String, quote: String): Boolean = quote.isNotBlank() && source.contains(quote)
    fun verdict(raw: String): String = when (raw) {
        "supported", "retry", "uncertain" -> raw
        else -> "uncertain"
    }
    fun requireAnswer(answer: String) = require(answer.isNotBlank()) { "先写下你的解释或作答。" }
    fun checkedVerdict(raw: String, source: String, quote: String): String =
        if (raw == "supported" && !validQuote(source, quote)) "uncertain" else verdict(raw)
    fun pending(cards: List<LearningCard>) = cards.filter { !it.revoked && !it.verified }
}
