package com.example.studyflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Date
import java.util.concurrent.TimeUnit
import com.example.studyflow.scheduling.FSRS
import com.example.studyflow.scheduling.FSRSCard
import com.example.studyflow.scheduling.Rating
import com.example.studyflow.scheduling.Status

class LearningFeaturesTest {
    @Test fun seedVersionsRoundTripExistingPrivateMaterialsAndKeepEditedContentOnRemoval() {
        val pack = KnowledgeCatalog.packs.first()
        val imported = KnowledgeCatalog.import(StudyData(), pack)
        assertEquals(pack.topics.size, imported.materials.size)
        val serialized = StateCodec.decode(StateCodec.encode(imported))
        assertEquals(imported.courses, serialized.courses)
        assertEquals(imported.materials, serialized.materials)

        val original = imported.materials.first()
        val edited = original.copy(text = original.text + "\n我添加的推导。")
        val personal = Course(name = "自己的课程")
        val note = Material(title = "个人材料", text = "私有文字", courseId = personal.id)
        val privateWork = serialized.copy(courses = serialized.courses + personal,
            materials = serialized.materials.map { if (it.id == original.id) edited else it } + note)
        val removed = KnowledgeCatalog.remove(privateWork, pack)
        assertTrue(removed.materials.any { it.id == edited.id && it.text == edited.text && it.seedHash.isBlank() })
        assertTrue(removed.materials.any { it.id == note.id && it.text == note.text })
        assertEquals(0, removed.courses.first { it.id == pack.courseId }.seedVersion)
    }

    @Test fun confirmedDifficultyAndDiagnosticsStaySeparateAndScheduleFromMistakes() {
        val pack = KnowledgeCatalog.packs.first()
        val imported = KnowledgeCatalog.import(StudyData(), pack)
        val diagnostic = SeedAnswer(pack.topics.first(), 0, 0, diagnostic = true)
        val started = KnowledgeCatalog.record(imported, pack, listOf(diagnostic), 100)
        assertEquals(1, started.practice.size)
        assertEquals("self_report", started.practice.single().outcome)
        assertEquals(0, started.mistakes.size)
        val missed = SeedAnswer(pack.topics.first(), 1, 0)
        val reviewed = KnowledgeCatalog.record(started, pack, listOf(missed), 200)
        assertEquals("retry", reviewed.practice.last().outcome)
        assertEquals("二分查找", reviewed.mistakes.single().topic)

        val today = LocalDate.of(2026, 12, 14)
        val sessions = KnowledgeCatalog.schedule(reviewed, pack, StudyPlan(pack.courseId, "理解搜索", 25, 4,
            today.toEpochDay(), seedLevel = 1, seedDepth = 1), today)
        assertEquals(pack.topics.map(SeedTopic::name), sessions.map(PlanSession::topic))
        assertTrue(sessions.first().reason.contains("复习"))
        assertFalse(sessions.zipWithNext().any { (left, right) ->
            val leftTopic = pack.topics.first { it.name == left.topic }
            leftTopic.prerequisites.any { it == pack.topics.first { it.name == right.topic }.id }
        })
    }

    @Test fun graphUnifiesAliasesAndShowsSharedCoursePrerequisitesAndDependents() {
        val target = Course(id = "data-structures", name = "数据结构")
        val second = Course(id = "algorithms", name = "算法")
        val materials = listOf(
            Material(courseId = target.id, title = "图基础", text = "无向图基础", knowledge = "广度优先遍历"),
            Material(courseId = second.id, title = "搜索", text = "广度优先遍历 BFS", knowledge = "BFS")
        )
        val relations = KnowledgeCatalog.related(StudyData(courses = listOf(target, second), materials = materials), target.id)
        val bfs = relations.first()
        assertEquals("广度优先搜索", bfs.seed?.name)
        assertEquals("算法", bfs.shared.single().let { second.name })
        assertEquals(listOf("队列", "图的表示"), bfs.prerequisites.map(SeedTopic::name))
    }

    @Test fun photoCandidatesAreLocalAndExplicitAssociationsSurviveSeedRemoval() {
        val pack = KnowledgeCatalog.packs.first()
        val seeded = KnowledgeCatalog.import(StudyData(), pack)
        val ownCourse = Course(name = "课件笔记")
        val photo = Material(title = "笔记图片", text = "I use binary search on sorted arrays, and a graph adjacency list.",
            courseId = ownCourse.id, media = listOf(Attachment(name = "课件", file = "photo.jpg", type = "image")))
        val linked = KnowledgeCatalog.photoCandidates(seeded.copy(courses = seeded.courses + ownCourse,
            materials = seeded.materials + photo), photo)
        assertTrue("二分查找" in linked)
        assertTrue("图的表示" in linked)
        val confirmed = photo.copy(knowledge = "二分查找", relatedKnowledge = listOf("图的表示"))
        val data = seeded.copy(courses = seeded.courses + ownCourse, materials = seeded.materials + confirmed)
        assertEquals(listOf("图的表示"), KnowledgeCatalog.related(data, ownCourse.id).single().related)
        val removed = KnowledgeCatalog.remove(data, pack)
        assertTrue(removed.materials.any { it.id == confirmed.id && it.relatedKnowledge == confirmed.relatedKnowledge })
    }

    @Test fun captionGroupsStayBoundedAndTimeLinksKeepExistingFragments() {
        val chunks = captionSegments(listOf(SpeechSegment(1000, 7000, "first"), SpeechSegment(8000, 15000, "second"),
            SpeechSegment(50_000, 56_000, "third")))
        assertEquals(listOf(1000L to 15000L, 50_000L to 56_000L), chunks.map { it.startMs to it.endMs })
        assertEquals("second", chunks.first().text.substringAfter("first "))
        assertEquals("https://spectra.video/watch/one?autoplay=0&token=abc&start=48s#discussion",
            TimedVideoLink.withStart("https://spectra.video/watch/one?autoplay=0&start=5s&token=abc#discussion", 48_900))
        assertEquals("https://spectra.video/watch/one?autoplay=0#discussion",
            TimedVideoLink.withStart("https://spectra.video/watch/one?autoplay=0#discussion", 0))
    }

    @Test fun tutoringRequiresARealSourceQuoteAndDoesNotExposeDBeforeEligibility() {
        assertFalse(session().canReviewAnswer)
        assertTrue(session(weakFoundation = true).canReviewAnswer)
        assertTrue(session(responses = listOf(response("retry"), response("retry"))).canReviewAnswer)
        assertTrue(session(diagnosticD = true).canReviewAnswer)
        assertNull(session(mode = TutoringMode.DIAGNOSTIC, weakFoundation = true).let {
            it.takeIf(TutoringSession::canReviewAnswer)?.review
        })

        val unsupported = """{"verdict":"supported","feedback":"Great","quote":"not in source"}"""
        assertEquals("uncertain", TutoringProtocol.evaluate(unsupported, "answer", "the provided passage").verdict)
        val valid = """{"verdict":"supported","feedback":"Your explanation follows the evidence.","quote":"middle item"}"""
        assertEquals("supported", TutoringProtocol.evaluate(valid, "answer", "check the middle item then continue").verdict)
        val leaking = """{"prompts":[{"text":"Correct answer is 42","hint":"42","leaksAnswer":true,"relevant":true}]}"""
        kotlin.runCatching { TutoringProtocol.prompts(leaking, 1, 1) }.onSuccess { error("leaked answer was accepted") }
    }

    @Test fun learningFlowSessionPersistsTopicPlanAndHintEvidence() {
        val flow = session().copy(topicId = "topic-a", planSessionId = "session-a", learningFlow = true, receivedHint = true)
        assertEquals(flow, TutoringProtocol.decode(TutoringProtocol.encode(flow)))
        assertEquals(TutoringProtocol.encode(flow).toString(), TutoringProtocol.encode(
            TutoringProtocol.decode(TutoringProtocol.encode(flow))).toString())
    }

    // ---- P1：草稿、轮次、重试来源字段必须可持久化，旧数据缺字段时有默认值 ----
    @Test fun learningFlowDraftRoundAndRetrySurviveCodec() {
        val flow = session().copy(learningFlow = true, draft = "我的作答草稿", round = 3, retryOf = "prev-session")
        assertEquals(flow, TutoringProtocol.decode(TutoringProtocol.encode(flow)))
        val legacy = TutoringProtocol.encode(session()) // 旧记录没有 draft/round/retryOf
        val decoded = TutoringProtocol.decode(legacy)
        assertEquals("", decoded.draft)
        assertEquals(1, decoded.round)
        assertEquals("", decoded.retryOf)
    }

    // ---- P2：今日学习队列合并计划/到期复习/错题，同一知识点去重，独立通过后排除 ----
    @Test fun todayFlowQueueMergesPlanReviewAndMistakesAndDeduplicatesByTopic() {
        val today = LocalDate.now()
        val day = today.toEpochDay()
        val material = Material(id = "m1", title = "队列资料", text = "队列是先进先出的线性结构。",
            courseId = "c1", knowledge = "队列", knowledgeId = "topic-q")
        val outline = StudyOutline("o1", "c1", "topic-q", "队列", "先进先出", listOf("m1"), 30)
        val planSession = PlanSession("p1", "c1", "队列", day, 30, "今日待学", topicId = "topic-q")
        val schedule = KnowledgeSchedule("s1", "c1", "队列", "Review", day - 1, 5.0, 5.0, 1.0, 5.0, 2, 0, day - 6, 1)
        val mistake = Mistake(id = "mist1", courseId = "c1", topic = "队列", question = "队列的特点",
            materialId = "m1", quote = "先进先出")
        val data = StudyData(materials = listOf(material), studyOutline = listOf(outline),
            planSessions = listOf(planSession), spacedRepetition = listOf(schedule),
            mistakes = listOf(mistake), courses = listOf(Course("c1", "数据结构")))

        val queue = TodayFlowQueue.build(data, today)
        assertEquals(1, queue.size) // 三类来源指向同一知识点，只保留优先级最高的计划任务
        assertEquals(FlowKind.PLAN, queue.single().kind)
        assertEquals("topic-q", queue.single().topicId)
        assertEquals("p1", queue.single().planSessionId)

        // 独立通过的学习流写入当天事件后，该条目从队列移除。
        val flow = session().copy(learningFlow = true, materialId = "m1", topicId = "topic-q", finished = true,
            responses = listOf(response("supported")))
        val doneData = data.copy(tutoring = listOf(flow),
            events = listOf(Event("learning_flow_supported", flow.id, System.currentTimeMillis())))
        assertTrue(TodayFlowQueue.build(doneData, today).isEmpty())
    }

    @Test fun fsrsUsesTheOpenSpacedRepetitionGoldenIntervalsAndMigratesPriorLearningData() {
        val engine = FSRS()
        engine.p.w = listOf(1.14, 1.01, 5.44, 14.67, 5.3024, 1.5662, 1.2503, 0.0028,
            1.5489, 0.1763, 0.9953, 2.7473, 0.0179, 0.3105, 0.3976, 0.0, 2.0902)
        val firstReview = Date(1_669_721_400_000L)
        var choices = engine.repeat(FSRSCard(), firstReview)
        val ratings = listOf(Rating.Good, Rating.Good, Rating.Good, Rating.Good, Rating.Good, Rating.Good,
            Rating.Again, Rating.Again, Rating.Good, Rating.Good, Rating.Good, Rating.Good, Rating.Good,
            Rating.Hard, Rating.Easy, Rating.Good)
        val intervals = mutableListOf<Double>()
        val states = mutableListOf<String>()
        for (rating in ratings) {
            val result = choices.getValue(rating)
            intervals += result.card.scheduledDays
            states += result.reviewLog.status.value
            choices = engine.repeat(result.card, result.card.due)
        }
        assertEquals(listOf(0.0, 5.0, 16.0, 43.0, 106.0, 236.0, 0.0, 0.0, 12.0, 25.0,
            47.0, 85.0, 147.0, 147.0, 351.0, 551.0), intervals)
        assertEquals(listOf("New", "Learning", "Review", "Review", "Review", "Review", "Review",
            "Relearning", "Relearning", "Review", "Review", "Review", "Review", "Review", "Review", "Review"), states)

        val schedule = KnowledgeSchedule.rate(emptyList(), "course", "graph", Rating.Good,
            1_700_000_000_000L, independent = true).single()
        assertEquals(1, schedule.verifiedStreak)
        assertEquals(Status.Learning.value, schedule.status)
        val prior = StateCodec.decode(StateCodec.encode(StudyData(courses = listOf(Course(name = "Old data")))))
        assertTrue(prior.spacedRepetition.isEmpty())
        assertEquals(schedule, StateCodec.decode(StateCodec.encode(prior.copy(spacedRepetition = listOf(schedule))))
            .spacedRepetition.single())
        assertTrue(schedule.due > 1_700_000_000_000L)
        assertTrue(TimeUnit.MILLISECONDS.toDays(schedule.due - 1_700_000_000_000L) == 0L)
    }

    private fun session(
        mode: TutoringMode = TutoringMode.A,
        weakFoundation: Boolean = false,
        diagnosticD: Boolean = false,
        responses: List<TutoringResponse> = emptyList()
    ) = TutoringSession(materialId = "material", courseId = "course", topic = "queue", mode = mode, question = "queue question",
        source = "given learning passage", prompts = listOf(TutoringPrompt("Explain", "Consider a queue")),
        weakFoundation = weakFoundation, diagnosticD = diagnosticD, responses = responses)

    private fun response(verdict: String) = TutoringResponse("answer", verdict, "feedback", "quote")
}
