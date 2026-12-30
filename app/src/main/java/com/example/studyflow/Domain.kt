package com.example.studyflow

import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()
data class Course(val id: String = newId(), val name: String, val chapter: String = "")
data class Note(val id: String = newId(), val text: String, val quote: String, val checked: Boolean = false, val source: SourceRef? = null)
data class Attachment(val id: String = newId(), val name: String, val file: String, val type: String, val checksum: String = "")
data class Material(
    val id: String = newId(), val title: String = "新材料", val text: String = "",
    val courseId: String = "", val chapter: String = "", val knowledge: String = "",
    val notes: List<Note> = emptyList(), val media: List<Attachment> = emptyList(),
    val updated: Long = System.currentTimeMillis(), val archived: Boolean = false,
    val relatedKnowledge: List<String> = emptyList(), val knowledgeId: String = "",
    /** Search text has been persisted but AI knowledge-card generation still needs retry. */
    val knowledgeBuildPending: Boolean = false,
    /** This material is a reusable local snapshot produced by the knowledge-point web search. */
    val knowledgeSearchCache: Boolean = false,
    val processedChars: Int = 0,
    val buildVersion: String = "",
    val sourceStatus: String = "user",
    /** 移入回收站的时间戳；0 表示未删除。 */
    val deletedAt: Long = 0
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
    val created: Long = System.currentTimeMillis(),
    val sources: List<SourceRef> = emptyList()
) {
    val materialIds: List<String> get() = (listOf(sourceMaterialId) + sources.map { it.materialId }).distinct()
}
data class Event(val kind: String, val target: String, val at: Long = System.currentTimeMillis())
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
    val knowledgeMerges: List<KnowledgeMerge> = emptyList(),
    val topicReviews: List<TopicReview> = emptyList(),
    val catalogSelections: List<CatalogSelection> = emptyList(),
    val searchTasks: List<SearchTask> = emptyList(),
    /** 回收站：软删除的材料与其本机素材文件，30 天内可恢复。 */
    val deletedMaterials: List<Material> = emptyList()
)

data class KnowledgeMerge(val id: String = newId(), val existingId: String, val incomingId: String,
    val title: String, val summary: String, val points: List<String>, val status: String = "pending")
data class TopicReview(val id: String, val courseId: String, val topicId: String,
    val selfKnown: Boolean, val aiConfirmed: Boolean = false, val explanation: String = "",
    val materialId: String = "", val sourceVersion: String = "")
data class CatalogSelection(val id: String, val branches: List<String>)
data class SearchTask(val id: String, val topicId: String, val phase: String = "searching",
    val materialId: String = "", val startedAt: Long = System.currentTimeMillis(), val error: String = "")
data class AiSettings(
    val endpoint: String = "https://dashscope.aliyuncs.com/compatible-mode/v1",
    val textModel: String = "qwen-plus", val visionModel: String = "qwen3-vl-plus",
    /** 每日模型用量上限（tokens），0 表示不限制。 */
    val dailyTokenBudget: Int = 200_000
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
