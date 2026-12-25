package com.example.studyflow

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private fun <T> JSONArray.readItems(fn: (JSONObject) -> T): List<T> = (0 until length()).map { fn(getJSONObject(it)) }
private fun <T> List<T>.json(fn: (T) -> JSONObject) = JSONArray(map(fn))
object StateCodec {
    private fun sourceJson(ref: SourceRef) = JSONObject().put("material", ref.materialId).put("title", ref.title).put("version", ref.version)
        .put("paragraph", ref.paragraph).put("start", ref.start).put("end", ref.end).put("text", ref.text)
    private fun source(j: JSONObject) = SourceRef(j.getString("material"), j.getString("title"), j.getString("version"),
        j.getInt("paragraph"), j.getInt("start"), j.getInt("end"), j.getString("text"))
    fun encode(d: StudyData): String = JSONObject().apply {
        put("version", 5); put("selected", d.selected); put("draft", d.draft)
        put("studyOutline", d.studyOutline.json(LearningStateCodec::outline))
        put("learningIssues", d.learningIssues.json(LearningStateCodec::issue))
        put("topicProgress", d.topicProgress.json(LearningStateCodec::progress))
        put("reviewSimplifications", d.reviewSimplifications.json { s -> JSONObject()
            .put("id", s.id).put("course", s.courseId).put("topicId", s.topicId)
            .put("simplified", s.simplified).put("expanded", s.expanded)
            .put("mastered", s.mastered).put("aiVerdict", s.aiVerdict)
            .put("confirmedByUser", s.confirmedByUser).put("created", s.created)
            .put("selfLevel", s.selfLevel) })
        put("examPapers", d.examPapers.json { paper -> JSONObject()
            .put("id", paper.id).put("course", paper.courseId).put("title", paper.title)
            .put("createdAt", paper.createdAt)
            .put("sections", paper.sections.json { section -> JSONObject()
                .put("type", section.type.name).put("points", section.points)
                .put("questions", section.questions.json { question -> JSONObject()
                    .put("id", question.id).put("type", question.type.name).put("stem", question.stem)
                    .put("options", JSONArray(question.options)).put("answerIndexes", JSONArray(question.answerIndexes))
                    .put("answer", question.answer).put("explanation", question.explanation)
                    .put("topic", question.topic).put("materialId", question.materialId).put("quote", question.quote) }) })
            .put("answers", paper.answers.json { answer -> JSONObject()
                .put("questionId", answer.questionId).put("value", answer.value).put("at", answer.at) })
            .apply { paper.evaluation?.let { evaluation -> put("evaluation", JSONObject()
                .put("overall", evaluation.overall).put("at", evaluation.at)
                .put("topics", evaluation.topics.json { item -> JSONObject()
                    .put("topic", item.topic).put("level", item.level).put("feedback", item.feedback) })) } } })
        put("courses", d.courses.json { JSONObject().put("id", it.id).put("name", it.name).put("chapter", it.chapter)
            .apply { if (it.seedVersion > 0) put("seedVersion", it.seedVersion) } })
        put("materials", d.materials.json { m -> JSONObject().apply {
            put("id", m.id); put("title", m.title); put("text", m.text); put("course", m.courseId)
            put("chapter", m.chapter); put("knowledge", m.knowledge); put("knowledgeId", m.knowledgeId); put("updated", m.updated); put("archived", m.archived)
            if (m.seedHash.isNotBlank()) put("seedHash", m.seedHash)
            if (m.relatedKnowledge.isNotEmpty()) put("relatedKnowledge", JSONArray(m.relatedKnowledge))
            put("notes", m.notes.json { n -> JSONObject().put("id", n.id).put("text", n.text).put("quote", n.quote).put("checked", n.checked)
                .apply { n.source?.let { put("sourceRef", sourceJson(it)) } } })
            put("media", m.media.json { JSONObject().put("id", it.id).put("name", it.name).put("file", it.file)
                .put("type", it.type).put("checksum", it.checksum) })
        } })
        put("knowledgeCards", d.knowledgeCards.json { k -> JSONObject().apply {
            put("id", k.id); put("material", k.sourceMaterialId); put("course", k.courseId)
            put("title", k.title); put("summary", k.summary); put("points", JSONArray(k.points))
            put("topicId", k.suggestedTopicId); put("chapter", k.suggestedChapter)
            put("order", k.order); put("confirmed", k.confirmed); put("created", k.created)
        } })
        put("cards", d.cards.json { c -> JSONObject().apply {
            put("id", c.id); put("material", c.materialId); put("course", c.courseId); put("source", c.source)
            put("question", c.question); put("hint", c.hint); put("task", c.task); put("selfKnown", c.selfKnown)
            put("revoked", c.revoked); put("created", c.created)
            put("attempts", c.attempts.json { JSONObject().put("answer", it.answer).put("verdict", it.verdict).put("feedback", it.feedback)
                .put("at", it.at).put("quote", it.quote).put("consultedAnswer", it.consultedAnswer).put("id", it.id)
                .apply { if (it.assisted) put("assisted", true) } })
            put("sources", c.sources.json(::sourceJson)); put("citedSources", JSONArray(c.citedSources))
            c.taskAnswer?.let { answer -> put("taskAnswer", JSONObject().put("text", answer.text).put("explanation", answer.explanation)
                .put("citations", answer.citations.json { JSONObject().put("sourceId", it.sourceId).put("quote", it.quote) })) }
            c.answerRevealedAt?.let { put("answerRevealedAt", it) }
        } })
        put("events", d.events.takeLast(1000).json { JSONObject().put("kind", it.kind).put("target", it.target).put("at", it.at) })
        put("mistakes", d.mistakes.json { mistake -> JSONObject().put("id", mistake.id).put("course", mistake.courseId)
            .put("topic", mistake.topic).put("question", mistake.question).put("answer", mistake.wrongAnswer)
            .put("errorType", mistake.errorType).put("difficulty", mistake.difficulty).put("cause", mistake.cause)
            .put("material", mistake.materialId).put("quote", mistake.quote).put("reason", mistake.reason)
            .put("revoked", mistake.revoked).put("at", mistake.at)
            .apply {
                if (mistake.questionType.isNotBlank()) put("questionType", mistake.questionType)
                if (mistake.correctAnswer.isNotBlank()) put("correctAnswer", mistake.correctAnswer)
                if (mistake.example.isNotBlank()) put("example", mistake.example)
            } })
        put("practice", d.practice.json { item -> JSONObject().put("id", item.id).put("course", item.courseId)
            .put("topic", item.topic).put("question", item.questionId).put("answer", item.answer)
            .put("outcome", item.outcome).put("consulted", item.consulted).put("feedback", item.feedback)
            .put("quote", item.quote).put("at", item.at) })
        put("topicPreferences", d.topicPreferences.json { item -> JSONObject().put("id", item.id).put("course", item.courseId)
            .put("topic", item.topic).put("importance", item.importance).put("weakness", item.weakness) })
        put("plans", d.plans.json { item -> JSONObject().put("id", item.id).put("goal", item.goal)
            .put("minutes", item.minutes).put("days", item.days).put("start", item.start).put("scope", item.scope).apply {
                if (item.seedLevel > 0) put("seedLevel", item.seedLevel)
                if (item.seedDepth > 0) put("seedDepth", item.seedDepth)
                if (item.courseId.isNotBlank()) put("course", item.courseId)
                if (item.kind != LEARNING_PLAN) put("kind", item.kind)
            } })
        put("planSessions", d.planSessions.json { item -> JSONObject().put("id", item.id).put("course", item.courseId)
            .put("topic", item.topic).put("date", item.date).put("minutes", item.minutes).put("reason", item.reason)
            .put("completedAt", item.completedAt ?: JSONObject.NULL).put("topicId", item.topicId).apply {
                if (item.kind != LEARNING_PLAN) put("kind", item.kind)
            } })
        put("interruptions", d.interruptions.takeLast(50).json { item -> JSONObject().put("id", item.id)
            .put("at", item.at).put("response", item.response.name).put("signals", JSONArray(item.signals.map { it.name })) })
        put("tutoring", d.tutoring.json(TutoringProtocol::encode))
        put("spacedRepetition", d.spacedRepetition.json { item -> JSONObject().put("id", item.id)
            .put("course", item.courseId).put("topic", item.topic).put("status", item.status).put("due", item.due)
            .put("stability", item.stability).put("difficulty", item.difficulty).put("elapsed", item.elapsedDays)
            .put("scheduled", item.scheduledDays).put("reps", item.reps).put("lapses", item.lapses)
            .put("lastReview", item.lastReview).put("verifiedStreak", item.verifiedStreak) })
    }.toString()
    fun decode(raw: String): StudyData {
        val j = JSONObject(raw)
        require(j.optInt("version") in 1..5) { "数据版本无法读取，请保留应用数据并联系开发者。" }
        return StudyData(
            studyOutline = j.optJSONArray("studyOutline")?.readItems(LearningStateCodec::outline).orEmpty(),
            learningIssues = j.optJSONArray("learningIssues")?.readItems(LearningStateCodec::issue).orEmpty(),
            topicProgress = j.optJSONArray("topicProgress")?.readItems(LearningStateCodec::progress).orEmpty(),
            reviewSimplifications = j.optJSONArray("reviewSimplifications")?.readItems { s -> ReviewSimplification(
                s.getString("id"), s.getString("course"), s.optString("topicId"),
                s.optString("simplified"), s.optString("expanded"), s.optBoolean("mastered"),
                s.optString("aiVerdict"), s.optBoolean("confirmedByUser"), s.optLong("created"),
                s.optInt("selfLevel", 0)) }.orEmpty(),
            examPapers = j.optJSONArray("examPapers")?.readItems { paper -> SavedExamPaper(
                id = paper.getString("id"), courseId = paper.getString("course"),
                title = paper.optString("title", "期末考卷"),
                sections = paper.optJSONArray("sections")?.readItems { section -> SavedExamSection(
                    type = ExamType.valueOf(section.getString("type")), points = section.optString("points"),
                    questions = section.optJSONArray("questions")?.readItems { question -> SavedExamQuestion(
                        id = question.getString("id"), type = ExamType.valueOf(question.getString("type")),
                        stem = question.getString("stem"),
                        options = question.optJSONArray("options")?.let { a -> List(a.length(), a::getString) }.orEmpty(),
                        answerIndexes = question.optJSONArray("answerIndexes")?.let { a -> List(a.length()) { a.getInt(it) } }.orEmpty(),
                        answer = question.optString("answer"), explanation = question.optString("explanation"),
                        topic = question.optString("topic"), materialId = question.optString("materialId"),
                        quote = question.optString("quote")
                    ) }.orEmpty()
                ) }.orEmpty(),
                createdAt = paper.optLong("createdAt"),
                answers = paper.optJSONArray("answers")?.readItems { answer -> ExamAnswerRecord(
                    questionId = answer.getString("questionId"), value = answer.optString("value"),
                    at = answer.optLong("at")
                ) }.orEmpty(),
                evaluation = paper.optJSONObject("evaluation")?.let { evaluation -> ExamEvaluationRecord(
                    overall = evaluation.optString("overall"),
                    topics = evaluation.optJSONArray("topics")?.readItems { item -> ExamTopicEvaluation(
                        topic = item.optString("topic"), level = item.optInt("level"), feedback = item.optString("feedback")
                    ) }.orEmpty(),
                    at = evaluation.optLong("at")
                ) }
            ) }.orEmpty(),
            courses = j.getJSONArray("courses").readItems { Course(it.getString("id"), it.getString("name"), it.optString("chapter"), it.optInt("seedVersion")) },
            materials = j.getJSONArray("materials").readItems { m -> Material(
                id = m.getString("id"), title = m.getString("title"), text = m.getString("text"), courseId = m.optString("course"),
                chapter = m.optString("chapter"), knowledge = m.optString("knowledge"), updated = m.getLong("updated"), archived = m.optBoolean("archived"),
                notes = m.getJSONArray("notes").readItems { Note(it.getString("id"), it.getString("text"), it.getString("quote"), it.optBoolean("checked"), it.optJSONObject("sourceRef")?.let(::source)) },
                media = m.getJSONArray("media").readItems { Attachment(it.getString("id"), it.getString("name"), it.getString("file"),
                    it.getString("type"), it.optString("checksum")) }, seedHash = m.optString("seedHash", "").takeUnless { m.isNull("seedHash") }.orEmpty(),
                knowledgeId = m.optString("knowledgeId"),
                relatedKnowledge = m.optJSONArray("relatedKnowledge")?.let { names -> List(names.length(), names::getString) }.orEmpty()
            ) },
            knowledgeCards = j.optJSONArray("knowledgeCards")?.readItems { k -> KnowledgeCard(
                id = k.getString("id"), sourceMaterialId = k.getString("material"), courseId = k.optString("course"),
                title = k.getString("title"), summary = k.optString("summary"),
                points = k.optJSONArray("points")?.let { a -> List(a.length(), a::getString) } ?: emptyList(),
                suggestedTopicId = k.optString("topicId"), suggestedChapter = k.optString("chapter"),
                order = k.optInt("order", 0), confirmed = k.optBoolean("confirmed"), created = k.optLong("created", System.currentTimeMillis())
            ) }.orEmpty(),
            cards = j.getJSONArray("cards").readItems { c -> LearningCard(
                id = c.getString("id"), materialId = c.getString("material"), courseId = c.optString("course"), source = c.getString("source"),
                question = c.getString("question"), hint = c.getString("hint"), task = c.getString("task"), selfKnown = c.optBoolean("selfKnown"),
                revoked = c.optBoolean("revoked"), created = c.getLong("created"),
                attempts = c.getJSONArray("attempts").readItems { Attempt(it.getString("answer"), Evidence.verdict(it.getString("verdict")),
                    it.getString("feedback"), it.getLong("at"), it.optString("quote"), it.optBoolean("consultedAnswer"),
                    it.optString("id").ifBlank { fingerprint("${c.getString("id")}:$it") }, it.optBoolean("assisted")) },
                sources = c.optJSONArray("sources")?.readItems(::source) ?: emptyList(),
                citedSources = c.optJSONArray("citedSources")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                taskAnswer = c.optJSONObject("taskAnswer")?.let { a -> TaskAnswer(a.getString("text"), a.getString("explanation"),
                    a.getJSONArray("citations").readItems { AnswerCitation(it.getString("sourceId"), it.getString("quote")) }) },
                answerRevealedAt = if (c.has("answerRevealedAt") && !c.isNull("answerRevealedAt")) c.getLong("answerRevealedAt") else null
            ) },
            events = j.getJSONArray("events").readItems { Event(it.getString("kind"), it.getString("target"), it.getLong("at")) },
            selected = j.optString("selected"), draft = j.optString("draft"),
            mistakes = j.optJSONArray("mistakes")?.readItems { item -> Mistake(
                id = item.getString("id"), courseId = item.getString("course"), topic = item.getString("topic"),
                question = item.getString("question"), wrongAnswer = item.optString("answer"), errorType = item.optString("errorType"),
                difficulty = item.optString("difficulty"), cause = item.optString("cause"), materialId = item.optString("material"),
                quote = item.optString("quote"), reason = item.optString("reason", "手动添加"), revoked = item.optBoolean("revoked"),
                at = item.getLong("at"), questionType = item.optString("questionType", "").takeUnless { item.isNull("questionType") }.orEmpty(),
                correctAnswer = item.optString("correctAnswer"), example = item.optString("example")
            ) }.orEmpty(),
            practice = j.optJSONArray("practice")?.readItems { item -> PracticeAttempt(
                id = item.getString("id"), courseId = item.getString("course"), topic = item.getString("topic"),
                questionId = item.getString("question"), answer = item.getString("answer"),
                outcome = item.getString("outcome"), consulted = item.optBoolean("consulted"),
                feedback = item.optString("feedback"), quote = item.optString("quote"), at = item.getLong("at")
            ) }.orEmpty(),
            topicPreferences = j.optJSONArray("topicPreferences")?.readItems { item -> TopicPreference(
                item.getString("id"), item.getString("course"), item.getString("topic"), item.optInt("importance"), item.optInt("weakness")
            ) }.orEmpty(),
            plans = j.optJSONArray("plans")?.readItems { item -> StudyPlan(
                item.getString("id"), item.getString("goal"), item.getInt("minutes"), item.getInt("days"), item.getLong("start"),
                item.optInt("seedLevel"), item.optInt("seedDepth"), item.optString("scope", "全部资料"),
                item.optString("course", ""), item.optString("kind", LEARNING_PLAN).ifBlank { LEARNING_PLAN }
            ) }.orEmpty(),
            planSessions = j.optJSONArray("planSessions")?.readItems { item -> PlanSession(
                item.getString("id"), item.getString("course"), item.getString("topic"), item.getLong("date"),
                item.getInt("minutes"), item.getString("reason"), if (item.isNull("completedAt")) null else item.getLong("completedAt"),
                item.optString("topicId"), item.optString("kind", LEARNING_PLAN).ifBlank { LEARNING_PLAN }
            ) }.orEmpty(),
            interruptions = j.optJSONArray("interruptions")?.readItems { item ->
                val signals = item.getJSONArray("signals")
                InterruptionRecord(item.getString("id"), item.getLong("at"),
                    List(signals.length()) { InterruptionSignal.valueOf(signals.getString(it)) },
                    InterruptionResponse.valueOf(item.getString("response")))
            }.orEmpty(),
            tutoring = j.optJSONArray("tutoring")?.readItems(TutoringProtocol::decode).orEmpty(),
            spacedRepetition = j.optJSONArray("spacedRepetition")?.readItems { item ->
                KnowledgeSchedule(item.getString("id"), item.optString("course"), item.getString("topic"),
                    item.getString("status"), item.getLong("due"), item.getDouble("stability"), item.getDouble("difficulty"),
                    item.getDouble("elapsed"), item.getDouble("scheduled"), item.getInt("reps"), item.getInt("lapses"),
                    item.getLong("lastReview"), item.optInt("verifiedStreak"))
            }.orEmpty()
        )
    }
}
class LocalStore(context: Context) {
    private val directory = context.filesDir
    private var file = guestFile()
    private val mutex = Mutex()
    private var current = StudyData()
    private var sync = JSONObject()
    private fun guestFile() = AtomicFile(File(directory, "study-data.json"))
    private fun accountFile(session: AccountSession) = AtomicFile(File(directory, "study-account-${fingerprint("${session.endpoint}:${session.accountId}")}.json"))
    private fun read(target: AtomicFile): Pair<StudyData, JSONObject> {
        if (!target.baseFile.exists() && !File(target.baseFile.path + ".bak").exists()) return StudyData() to JSONObject()
        val raw = target.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
        return StateCodec.decode(raw) to (JSONObject(raw).optJSONObject("workspaceSync") ?: JSONObject())
    }

    suspend fun load(): StudyData = withContext(Dispatchers.IO) { mutex.withLock {
        val (data, state) = read(file)
        current = data
        sync = state
        current
    } }
    internal suspend fun selectAccount(session: AccountSession?): StudyData = withContext(Dispatchers.IO) { mutex.withLock {
        val selected = session?.let(::accountFile) ?: guestFile()
        val (data, state) = read(selected)
        file = selected
        current = data
        sync = state
        current
    } }
    internal suspend fun guestData(): StudyData = withContext(Dispatchers.IO) { mutex.withLock { read(guestFile()).first } }
    internal suspend fun syncConflicts(): List<SyncConflict> = withContext(Dispatchers.IO) { mutex.withLock {
        WorkspaceSync(sync).attention
    } }
    internal suspend fun deleteAccountCache(session: AccountSession) = withContext(Dispatchers.IO) { mutex.withLock {
        val cache = accountFile(session)
        check(cache.baseFile != file.baseFile)
        cache.delete()
    } }
    internal suspend fun syncUpdate(change: (StudyData, WorkspaceSync) -> StudyData): Pair<StudyData, List<SyncConflict>> =
        withContext(Dispatchers.IO) { mutex.withLock {
            val state = WorkspaceSync(sync)
            val data = change(current, state)
            val next = state.encode()
            persist(data, next)
            data to state.attention
        } }

    suspend fun update(change: (StudyData) -> StudyData): StudyData = withContext(Dispatchers.IO) { mutex.withLock {
        persist(change(current), sync)
    } }
    private fun persist(next: StudyData, state: JSONObject): StudyData {
        require(next.materials.sumOf { it.text.length.toLong() } <= TextCapacity.TOTAL) { "本机材料容量已达 5000000 字符，请先整理已有材料；原记录未覆盖。" }
        val raw = if (state.length() == 0) StateCodec.encode(next) else JSONObject(StateCodec.encode(next)).put("workspaceSync", state).toString()
        val output = file.startWrite()
        try { output.write(raw.toByteArray(Charsets.UTF_8)); file.finishWrite(output) }
        catch (e: Exception) { file.failWrite(output); throw e }
        current = next
        sync = state
        return next
    }
}
class SecureSettings(context: Context) {
    private val prefs = context.getSharedPreferences("private-ai-settings", Context.MODE_PRIVATE)
    private val alias = "studyflow-ai-key-v1"

    companion object {
        // 内置的按量付费 API Key：打开 App 即可直接联网整理，无需手动填写。
        // 与默认服务地址 AiSettings.STANDARD_ENDPOINT（北京地域）配套使用。
        // 用户在设置里保存自己的 Key 后会覆盖此默认值。
        private const val BUILT_IN_API_KEY =
            "sk-ws-H.XHEXILD.GTiQ.MEUCIQCxmvpxfTquKPrngpDZWYSLb16OlnKLj3OHnYIUybbIMwIgItHAyEP5tAguTgXEjtEzwVIwLlziQ9K9hZy5ZmjxgYk"
    }
    internal fun detectInterruptions(): Boolean = prefs.getBoolean("detect-interruptions", true)
    internal fun saveDetectInterruptions(enabled: Boolean) {
        check(prefs.edit().putBoolean("detect-interruptions", enabled).commit()) { "提示设置保存失败。" }
    }
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun settings() = AiSettings(prefs.getString("endpoint", null) ?: AiSettings().endpoint,
        prefs.getString("textModel", null) ?: AiSettings().textModel, prefs.getString("visionModel", null) ?: AiSettings().visionModel)
    fun apiKey(): String {
        val raw = prefs.getString("secret", null) ?: return BUILT_IN_API_KEY
        return try {
            decrypt(raw)
        } catch (_: Exception) { throw IllegalStateException("密钥无法解密，请在设置中重新填写；学习记录不受影响。") }
    }
    private fun decrypt(raw: String): String {
        val parts = raw.split(":")
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
            String(doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
        }
    }
    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val body = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(body, Base64.NO_WRAP)
    }
    internal fun accountSession(): AccountSession? = prefs.getString("account-session", null)?.let {
        AccountSession.decode(decrypt(it))
    }
    internal fun saveAccountSession(session: AccountSession?) {
        val editor = prefs.edit()
        if (session == null) editor.remove("account-session")
        else editor.putString("account-session", encrypt(session.encode()))
        check(editor.commit()) { "账号设置保存失败，请重试。" }
    }
    internal fun syncOriginals(session: AccountSession): Boolean = prefs.getBoolean(originalsKey(session), false)
    internal fun saveSyncOriginals(session: AccountSession, enabled: Boolean) {
        check(prefs.edit().putBoolean(originalsKey(session), enabled).commit())
    }
    internal fun shareDifficulty(session: AccountSession): Boolean = prefs.getBoolean(difficultyKey(session), false)
    internal fun saveShareDifficulty(session: AccountSession, enabled: Boolean) {
        check(prefs.edit().putBoolean(difficultyKey(session), enabled).commit())
    }
    private fun difficultyKey(session: AccountSession) = "share-difficulty-${fingerprint("${session.endpoint}:${session.accountId}")}"
    private fun originalsKey(session: AccountSession) = "sync-originals-${fingerprint("${session.endpoint}:${session.accountId}")}"
    // 未保存自定义 Key 时仍视为已配置（使用内置 Key），保证开箱即可联网整理。
    fun hasKey() = prefs.contains("secret") || BUILT_IN_API_KEY.isNotBlank()
    // 用户是否保存过自己的 Key（用于 UI 区分内置 Key 与自定义 Key）。
    fun hasCustomKey() = prefs.contains("secret")
    fun save(settings: AiSettings, replacement: String) {
        val editor = prefs.edit().putString("endpoint", settings.endpoint.trim().trimEnd('/'))
            .putString("textModel", settings.textModel.trim()).putString("visionModel", settings.visionModel.trim())
        if (replacement.isNotBlank()) editor.putString("secret", encrypt(replacement.trim()))
        check(editor.commit()) { "设置保存失败，请重试。" }
    }
    fun clearKey() { check(prefs.edit().remove("secret").commit()) }
}
