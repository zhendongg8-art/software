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
    @Test fun stateCodecAcceptsVersionFiveWorkspaceData() {
        val decoded = StateCodec.decode("""{"version":5,"courses":[],"materials":[],"cards":[],"events":[]}""")
        assertTrue(decoded.courses.isEmpty())
        assertTrue(org.json.JSONObject(StateCodec.encode(decoded)).getInt("version") >= 5)
    }

    @Test fun searchWaitCounterHasNoArtificialDeadlineAndPendingMaterialSurvivesRestart() {
        assertEquals(0, knowledgeSearchElapsedSeconds(1, 1))
        assertEquals(12, knowledgeSearchElapsedSeconds(1, 12_001))
        assertEquals(45, knowledgeSearchElapsedSeconds(0, 45_000))
        val pending = Material(id = "searched", title = "极限", text = "已保存的搜索正文",
            courseId = TongjiCatalog.courseId, knowledgeId = "limit", knowledgeBuildPending = true)
        val decoded = StateCodec.decode(StateCodec.encode(StudyData(materials = listOf(pending))))
        assertEquals(pending, decoded.materials.single())
    }

    @Test fun photoTopicCandidatesComeOnlyFromTheBuiltInCalculusDirectory() {
        val course = Course(id = TongjiCatalog.courseId, name = TongjiCatalog.title)
        val material = Material(courseId = course.id, title = "课堂照片", text = "映射与函数的定义和性质。")
        val candidates = TopicCatalog.photoCandidates(StudyData(courses = listOf(course)), material)
        assertTrue(candidates.contains("映射"))
        assertTrue(candidates.none { it.contains("二分查找") || it.contains("中心论点") })
    }

    @Test fun topicAliasesUseTheTongjiDirectoryAndKeepTheirLocalMaterials() {
        val alias = Course(id = "old-calculus-id", name = "同济高等数学")
        val material = Material(id = "own-notes", courseId = alias.id, title = "我的课堂笔记",
            text = "映射把一个集合中的元素对应到另一个集合。", knowledge = "映射")
        val session = TutoringSession(materialId = material.id, courseId = alias.id, topic = material.knowledge,
            question = "映射是什么？", source = material.text, prompts = emptyList(), preparing = true)
        val migrated = TongjiCatalog.initialize(StudyData(courses = listOf(alias), materials = listOf(material), tutoring = listOf(session)))
        assertEquals(listOf(TongjiCatalog.courseId), migrated.courses.map(Course::id))
        assertEquals(TongjiCatalog.courseId, migrated.materials.single().courseId)
        assertEquals(TongjiCatalog.find(material.knowledge)?.id, migrated.materials.single().knowledgeId)
        assertEquals(TongjiCatalog.courseId, migrated.tutoring.single().courseId)
        assertEquals(material.text, migrated.materials.single().text)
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

        val invalidQuote = """{"verdict":"supported","feedback":"Great","steps":[{"text":"Check the stated condition."}],"quote":"not in source"}"""
        kotlin.runCatching { TutoringProtocol.evaluate(invalidQuote, "answer", "the provided passage") }
            .onSuccess { error("an unsupported citation was accepted as verified") }
        val uncertain = """{"verdict":"uncertain","feedback":"The source does not establish this.","steps":[{"text":"The supplied passage lacks a required condition."}],"quote":""}"""
        assertEquals("uncertain", TutoringProtocol.evaluate(uncertain, "answer", "the provided passage").verdict)
        val valid = """{"verdict":"supported","feedback":"Your explanation follows the evidence.","steps":[{"text":"The left and right limits agree."}],"quote":"middle item"}"""
        assertEquals("supported", TutoringProtocol.evaluate(valid, "answer", "check the middle item then continue").verdict)
        val leaking = """{"prompts":[{"steps":[{"text":"Correct answer is 42"},{"text":"42 is the result"}],"text":"Correct answer is 42","hint":"42","options":["42","other","I don't know"],"correctChoices":[0],"leaksAnswer":true,"relevant":true}]}"""
        kotlin.runCatching { TutoringProtocol.prompts(leaking, 1, 1) }.onSuccess { error("leaked answer was accepted") }
    }

    @Test fun choicePromptValidatesAnswerIndexesAndPersistsOptions() {
        val raw = """{"prompts":[{"steps":[{"text":"观察函数在邻近位置的变化。","formula":"","visual":null},{"text":"把变化率与导数定义联系起来。","formula":"","visual":null}],"text":"导数表示什么？","hint":"观察瞬间变化","interactionType":"single","options":["瞬时变化率","最大值","我不确定"],"correctChoices":[0],"leaksAnswer":false,"relevant":true}]}"""
        val prompt = TutoringProtocol.prompts(raw, 1, 1).single()
        assertEquals(listOf("瞬时变化率", "最大值", "我不确定"), prompt.options)
        assertEquals(listOf(0), prompt.correctChoices)
        assertEquals("single", prompt.interactionType)
        val item = session().copy(prompts = listOf(prompt))
        assertEquals(item, TutoringProtocol.decode(TutoringProtocol.encode(item)))
        val invalid = raw.replace("[0]", "[4]")
        kotlin.runCatching { TutoringProtocol.prompts(invalid, 1, 1) }.onSuccess { error("invalid choice index was accepted") }
        val checks = session().copy(prompts = listOf(prompt), verificationStartIndex = 0)
        assertEquals(checks, TutoringProtocol.decode(TutoringProtocol.encode(checks)))
        assertEquals(-1, TutoringProtocol.decode(TutoringProtocol.encode(session())).verificationStartIndex)
    }

    @Test fun tutoringContextMatchesTopicAndPlanInsteadOfMaterialAlone() {
        val active = session().copy(materialId = "material-a", topicId = "topic-a", planSessionId = "plan-a")
        assertTrue(active.matchesContext("material-a", "topic-a", "plan-a"))
        assertTrue(active.matchesContext("material-a", "topic-a", ""))
        assertTrue(active.copy(planSessionId = "").matchesContext("material-a", "topic-a", "plan-a"))
        assertFalse(active.matchesContext("material-a", "topic-b", "plan-a"))
        assertFalse(active.matchesContext("material-a", "topic-a", "plan-b"))
        assertFalse(active.matchesContext("material-b", "topic-a", "plan-a"))
    }

    @Test fun boardStepsAndPlaybackPositionSurviveSessionCodec() {
        val item = session().copy(
            prompts = listOf(TutoringPrompt("下一步选什么？", "想想定义", steps = listOf(
                TeachingStep("先观察函数在零点附近的变化。", "f(x)=x^2"),
                TeachingStep("再比较左右两侧的函数值。", visual = TeachingVisual.Polynomial("抛物线", listOf(0.0, 0.0, 1.0), -2.0, 2.0, 0.0, 4.0))
            ))), boardStepIndex = 1, boardPaused = true)
        val decoded = TutoringProtocol.decode(TutoringProtocol.encode(item))
        assertEquals(item.prompts, decoded.prompts)
        assertEquals(1, decoded.boardStepIndex)
        assertTrue(decoded.boardPaused)
    }

    @Test fun tutoringPromptRequiresOrderedBoardSteps() {
        val raw = """{"prompts":[{"steps":[{"text":"识别函数","formula":"f(x)=x^2","visual":null},{"text":"比较左右变化","formula":"","visual":null}],"text":"选择变化趋势","hint":"看两侧","interactionType":"single","options":["增加","减少","不确定"],"correctChoices":[0],"visual":null,"leaksAnswer":false,"relevant":true}]}"""
        val prompt = TutoringProtocol.prompts(raw, 1, 1).single()
        assertEquals(listOf("识别函数", "比较左右变化"), prompt.steps.map(TeachingStep::text))
        assertEquals("f(x)=x^2", prompt.steps.first().formula)
        val missingSteps = raw.replace(Regex("\\\"steps\\\":\\[.*?\\],"), "")
        kotlin.runCatching { TutoringProtocol.prompts(missingSteps, 1, 1) }
            .onSuccess { error("a single unstructured explanation step was accepted") }
    }

    @Test fun unifiedProgressKeepsMasteryPlanAndReviewScheduleConsistent() {
        val today = LocalDate.now()
        val material = Material(id = "progress-material", title = "函数极限", text = "左右极限相等时极限存在。",
            courseId = "course-a", knowledge = "函数极限", knowledgeId = "topic-limit")
        val plan = PlanSession("plan-today", "course-a", "函数极限", today.toEpochDay(), 20, "今日待学", topicId = "topic-limit")
        val base = StudyData(materials = listOf(material), planSessions = listOf(plan))
        val session = session().copy(materialId = material.id, courseId = material.courseId, topic = material.knowledge,
            topicId = material.knowledgeId, planSessionId = plan.id)
        val mastered = LearningProgress.applyTutoringOutcome(base, session, "supported", today, 1234L)
        assertTrue(LearningProgress.mastered(mastered, material.courseId, material.knowledgeId))
        assertEquals(1234L, mastered.planSessions.single().completedAt)
        assertEquals(1, mastered.spacedRepetition.single().verifiedStreak)

        val assisted = LearningProgress.applyTutoringOutcome(base, session.copy(receivedHint = true), "supported", today, 5678L)
        assertFalse(LearningProgress.mastered(assisted, material.courseId, material.knowledgeId))
        assertNull(assisted.planSessions.single().completedAt)
        assertEquals(0, assisted.spacedRepetition.single().verifiedStreak)

        val reviewedAnswer = LearningProgress.applyTutoringOutcome(base, session.copy(review = HomeworkReview(
            "answer", "key", "variant", "左右极限相等")), "supported", today, 9999L)
        assertFalse(LearningProgress.mastered(reviewedAnswer, material.courseId, material.knowledgeId))
        assertTrue(reviewedAnswer.spacedRepetition.isEmpty())
    }

    @Test fun coordinateBoardRejectsOutOfBoundsAndRoundTripsSafeShapes() {
        val visual = TeachingVisual.CoordinatePlane("抛物线与区间", -2.0, 2.0, -1.0, 4.0,
            curves = listOf(GraphCurve(listOf(0.0, 0.0, 1.0))),
            points = listOf(GraphPoint(1.0, 1.0, "A")),
            segments = listOf(GraphSegment(0.0, 0.0, 1.0, 1.0)),
            intervals = listOf(-1.0 to 1.0))
        val encoded = requireNotNull(TeachingVisualCodec.encode(visual))
        assertEquals(visual, TeachingVisualCodec.decode(encoded))
        val invalid = TeachingVisualCodec.decode(encoded.put("points", org.json.JSONArray().put(
            org.json.JSONObject().put("x", 3.0).put("y", 0.0).put("label", "越界"))))
        assertNull(invalid)
    }

    @Test fun offlineDemoProvidesBoardAndVerificationWithoutModelCalls() {
        val session = DemoTeachingFixture.session()
        assertTrue(session.localDemo)
        assertEquals(2, session.prompts.single().steps.size)
        assertEquals(3, DemoTeachingFixture.verificationPrompts().size)
        val correct = DemoTeachingFixture.response(session.prompts.single(), session.prompts.single().options[0], false)
        val wrong = DemoTeachingFixture.response(session.prompts.single(), session.prompts.single().options[1], false)
        assertEquals("supported", correct.verdict)
        assertEquals("retry", wrong.verdict)
        assertTrue(correct.steps.isNotEmpty())
    }

    @Test fun teachingFiguresAreValidatedRenderedFromDataAndPersisted() {
        val graph = TeachingVisual.Polynomial("y=x²", listOf(0.0, 0.0, 1.0), -2.0, 2.0, -1.0, 4.0, 1.0)
        assertEquals(4.0, graph.value(2.0), 0.00001)
        assertEquals(4.0, graph.slope(2.0), 0.00001)
        val mapping = TeachingVisual.Mapping("对应关系", listOf("1", "2"), listOf("a", "b"), listOf(0 to 1, 1 to 0))
        val item = session().copy(prompts = listOf(TutoringPrompt("任务", "提示", mapping)),
            responses = listOf(TutoringResponse("作答", "retry", "再试一步", "原文", graph)),
            hintedPrompts = listOf(0), receivedHint = true)
        assertEquals(item, TutoringProtocol.decode(TutoringProtocol.encode(item)))
        val invalid = org.json.JSONObject().put("kind", "mapping").put("caption", "bad")
            .put("left", org.json.JSONArray(listOf("x"))).put("right", org.json.JSONArray(listOf("y")))
            .put("links", org.json.JSONArray().put(org.json.JSONArray(listOf(0, 2))))
        assertNull(TeachingVisualCodec.decode(invalid))
        val badViewport = org.json.JSONObject().put("kind", "polynomial").put("caption", "bad")
            .put("coefficients", org.json.JSONArray(listOf(1, 2))).put("xMin", 2).put("xMax", 2)
            .put("yMin", 0).put("yMax", 1)
        assertNull(TeachingVisualCodec.decode(badViewport))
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

        // 通过的学习会话写入当天完成事件后，该条目从队列移除。
        val flow = session().copy(materialId = "m1", topicId = "topic-q", finished = true,
            resultVerdict = "supported", source = material.text,
            responses = listOf(response("supported")))
        val doneData = data.copy(tutoring = listOf(flow),
            events = listOf(Event("tutoring_finished", flow.id, System.currentTimeMillis())))
        assertTrue(TodayFlowQueue.build(doneData, today).isEmpty())
    }

    @Test fun todayQueueAdvancesPastFinishedFailedItemWithoutRepeatingIt() {
        val today = LocalDate.now()
        val day = today.toEpochDay()
        val first = Material(id = "m-a", title = "极限", text = "极限定义。", courseId = "c", knowledgeId = "a", knowledge = "极限")
        val second = Material(id = "m-b", title = "连续", text = "连续定义。", courseId = "c", knowledgeId = "b", knowledge = "连续")
        val data = StudyData(materials = listOf(first, second), planSessions = listOf(
            PlanSession("p-a", "c", "极限", day, 10, "今日待学", topicId = "a"),
            PlanSession("p-b", "c", "连续", day, 10, "今日待学", topicId = "b")))
        val queue = TodayFlowQueue.build(data, today)
        assertEquals(2, queue.size)
        assertEquals(queue[1], TodayFlowQueue.nextAfter(data, today, queue.first().key))
        assertNull(TodayFlowQueue.nextAfter(data, today, queue.last().key))
    }

    @Test fun queueSkipsItemsAlreadyOpenedInThisRoundAndFallsBackWhenAllVisited() {
        val today = LocalDate.now()
        val day = today.toEpochDay()
        val first = Material(id = "m-a", title = "极限", text = "极限定义。", courseId = "c", knowledgeId = "a", knowledge = "极限")
        val second = Material(id = "m-b", title = "连续", text = "连续定义。", courseId = "c", knowledgeId = "b", knowledge = "连续")
        val data = StudyData(materials = listOf(first, second), planSessions = listOf(
            PlanSession("p-a", "c", "极限", day, 10, "今日待学", topicId = "a"),
            PlanSession("p-b", "c", "连续", day, 10, "今日待学", topicId = "b")))
        val queue = TodayFlowQueue.build(data, today)
        assertEquals(queue[0], TodayFlowQueue.nextPending(data, today, emptySet()))
        assertEquals(queue[1], TodayFlowQueue.nextPending(data, today, setOf(queue[0].key)))
        assertEquals(queue[0], TodayFlowQueue.nextPending(data, today, queue.map { it.key }.toSet()))
    }

    @Test fun teachingHintsDoNotBlockIndependentVerificationButVerificationHintsDo() {
        val teaching = session().copy(verificationStartIndex = 1, hintedPrompts = listOf(0), receivedHint = true,
            responses = List(4) { response("supported") })
        assertTrue(LearningProgress.independent(teaching))
        assertTrue(teaching.independentChecksPassed)

        val assisted = teaching.copy(verificationAssisted = true)
        assertFalse(LearningProgress.independent(assisted))
        assertFalse(assisted.independentChecksPassed)

        val hintedInChecks = teaching.copy(hintedPrompts = listOf(0, 2))
        assertFalse(LearningProgress.independent(hintedInChecks))
        assertFalse(hintedInChecks.independentChecksPassed)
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
        weakFoundation: Boolean = false,
        responses: List<TutoringResponse> = emptyList()
    ) = TutoringSession(materialId = "material", courseId = "course", topic = "queue", question = "queue question",
        source = "given learning passage", prompts = listOf(TutoringPrompt("Explain", "Consider a queue")),
        weakFoundation = weakFoundation, responses = responses)

    private fun response(verdict: String) = TutoringResponse("answer", verdict, "feedback", "quote")
}
