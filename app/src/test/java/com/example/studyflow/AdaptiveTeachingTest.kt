package com.example.studyflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveTeachingTest {
    private val prompt = TutoringPrompt("导数表示什么？", "观察瞬间变化", options = listOf("瞬时变化率", "最大值", "我不确定"),
        correctChoices = listOf(0), steps = listOf(TeachingStep("观察邻近变化"), TeachingStep("联系导数定义")))

    private fun session(responses: List<TutoringResponse> = emptyList(), weakFoundation: Boolean = false) =
        TutoringSession(materialId = "m1", courseId = "math", topic = "导数", question = "导数表示什么？",
            source = "导数表示瞬时变化率。", prompts = listOf(prompt), responses = responses, weakFoundation = weakFoundation)

    private fun response(verdict: String, cause: String = "") = TutoringResponse("答案", verdict, "反馈", "", errorCause = cause)

    @Test fun wrongAnswerLowersDifficultyAndStrengthensTheHint() {
        val plan = AdaptiveTeaching.plan(session(), prompt, "最大值")
        assertEquals("concept", plan.cause)
        assertEquals("lower", plan.difficulty)
        assertEquals("strong", plan.hintStrength)
        assertEquals(4..5, plan.stepRange)
        assertEquals(20, plan.minHintLength)
        assertTrue(plan.instruction.contains("降低"))
        assertFalse(plan.autoHint)
    }

    @Test fun uncertainChoiceAndSkippedAnswerAskForASimplerExample() {
        assertEquals("uncertain", AdaptiveTeaching.plan(session(), prompt, "我不确定").cause)
        assertEquals("uncertain", AdaptiveTeaching.plan(session(), prompt, "").cause)
        assertEquals("strong", AdaptiveTeaching.plan(session(), prompt, "").hintStrength)
    }

    @Test fun knownCausesChangeTheExampleWithoutLoweringDifficulty() {
        val calculation = AdaptiveTeaching.plan(session(listOf(response("retry", "calculation"))), prompt, "最大值")
        assertEquals("calculation", calculation.cause)
        assertEquals("keep", calculation.difficulty)
        assertEquals("medium", calculation.hintStrength)
        assertEquals(3..4, calculation.stepRange)
        assertTrue(calculation.instruction.contains("代入核对"))
        val misread = AdaptiveTeaching.plan(session(listOf(response("retry", "misread"))), prompt, "最大值")
        assertEquals(2..3, misread.stepRange)
        assertTrue(misread.instruction.contains("复述题目条件"))
        val method = AdaptiveTeaching.plan(session(listOf(response("retry", "method"))), prompt, "最大值")
        assertTrue(method.instruction.contains("方法对比"))
    }

    @Test fun repeatedFailuresAndWeakFoundationOpenTheHintAutomatically() {
        assertTrue(AdaptiveTeaching.plan(session(listOf(response("retry"), response("retry"))), prompt, null).autoHint)
        assertTrue(AdaptiveTeaching.plan(session(weakFoundation = true), prompt, null).autoHint)
        assertFalse(AdaptiveTeaching.plan(session(), prompt, null).autoHint)
    }

    @Test fun correctAnswersAfterEarlierSuccessesRaiseDifficulty() {
        val plan = AdaptiveTeaching.plan(session(listOf(response("supported"))), prompt, "瞬时变化率")
        assertEquals("", plan.cause)
        assertEquals("raise", plan.difficulty)
        assertEquals("light", plan.hintStrength)
        assertEquals(2..3, plan.stepRange)
        assertEquals(0, plan.minHintLength)
    }

    @Test fun normalizeCauseKeepsLocalChecksAuthoritative() {
        assertEquals("", AdaptiveTeaching.normalizeCause("calculation", "supported", "最大值", prompt.options))
        assertEquals("", AdaptiveTeaching.normalizeCause("concept", "supported_with_hint", "瞬时变化率", prompt.options))
        assertEquals("uncertain", AdaptiveTeaching.normalizeCause("calculation", "retry", "我不确定", prompt.options))
        assertEquals("method", AdaptiveTeaching.normalizeCause("method", "retry", "最大值", prompt.options))
        assertEquals("concept", AdaptiveTeaching.normalizeCause("乱写的错因", "retry", "最大值", prompt.options))
    }

    @Test fun evaluationReadsTheErrorCauseAndTheSessionCodecKeepsIt() {
        val raw = """{"verdict":"retry","feedback":"这一步的代入还差一步。","steps":[{"text":"把 x=2 代回原式核对。"}],"quote":"","errorCause":"calculation"}"""
        assertEquals("calculation", TutoringProtocol.evaluate(raw, "答案", "导数表示瞬时变化率。").errorCause)
        val unknown = raw.replace("calculation", "unknown")
        assertEquals("", TutoringProtocol.evaluate(unknown, "答案", "导数表示瞬时变化率。").errorCause)
        val item = session(listOf(response("retry", "calculation")))
        val decoded = TutoringProtocol.decode(TutoringProtocol.encode(item))
        assertEquals("calculation", decoded.responses.single().errorCause)
        assertEquals(item, decoded)
    }

    @Test fun nextPromptFollowsThePlanAndFallsBackWhenTheModelMissesIt() {
        val twoSteps = nextRaw(2, "短提示")
        assertTrue(runCatching { TutoringProtocol.nextPrompt(twoSteps, 4..5, 20) }.isFailure)
        assertEquals(2, TutoringProtocol.nextPrompt(twoSteps)?.steps?.size)
        val adapted = nextRaw(4, "先看函数在零点两侧的符号变化，再判断单调性方向。")
        assertEquals(4, TutoringProtocol.nextPrompt(adapted, 4..5, 20)?.steps?.size)
        assertNull(TutoringProtocol.nextPrompt("""{"next":null}"""))
    }

    private fun nextRaw(steps: Int, hint: String): String {
        val board = List(steps) { """{"text":"第${it + 1}步推导","formula":"","visual":null}""" }.joinToString(",")
        return """{"next":{"steps":[$board],"text":"下一步选哪个？","hint":"$hint","interactionType":"single","options":["甲","乙","我不确定"],"correctChoices":[0],"leaksAnswer":false,"relevant":true}}"""
    }
}
