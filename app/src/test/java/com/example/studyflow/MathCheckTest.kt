package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MathCheckTest {
    private fun assertClose(expected: Double, actual: Double) =
        assertTrue("期望 $expected，实际 $actual", abs(expected - actual) <= 1e-9 * maxOf(1.0, abs(expected)))

    @Test fun evaluatesArithmeticPrecedenceAndPower() {
        assertClose(7.0, MathExpression.evaluate("1+2*3", 0.0))
        assertClose(-4.0, MathExpression.evaluate("-x^2", 2.0))
        assertClose(0.5, MathExpression.evaluate("2^-1", 0.0))
        assertClose(10.0, MathExpression.evaluate("((2+3)*2)", 0.0))
        assertClose(1.0, MathExpression.evaluate("x/x", 3.0))
    }

    @Test fun evaluatesFunctionsAndConstants() {
        assertClose(1.0, MathExpression.evaluate("sin(x)^2+cos(x)^2", 1.3))
        assertClose(2.0, MathExpression.evaluate("ln(exp(x))", 2.0))
        assertClose(3.0, MathExpression.evaluate("sqrt(x)+abs(-1)", 4.0))
        assertClose(Math.PI, MathExpression.evaluate("pi", 0.0))
        assertClose(1.0, MathExpression.evaluate("tan(x)*cos(x)/sin(x)", 0.7))
    }

    @Test fun rejectsUnsupportedOrUnsafeExpressions() {
        listOf("System.exit(1)", "x;", "eval(x)", "2**3", "1..2", "sin", "sin(x", "(1+2", "x y", "", "1/0", "1e400^1e400")
            .forEach { source ->
                val failed = runCatching { MathExpression.evaluate(source, 1.0) }.isFailure
                assertTrue("应当拒绝：$source", failed)
            }
    }

    @Test fun expressionIdentityCheckPassesOnlyWhenBothSidesMatch() {
        val ok = JSONObject().put("mathChecks", JSONArray().put(JSONObject()
            .put("kind", "expression").put("left", "(x+1)^2").put("right", "x^2+2*x+1")
            .put("points", JSONArray(listOf(-2.5, 0.0, 3.25)))))
        TeachingSafety.validateMath(ok)
        val wrong = JSONObject().put("mathChecks", JSONArray().put(JSONObject()
            .put("kind", "expression").put("left", "(x+1)^2").put("right", "x^2+2*x+2")
            .put("points", JSONArray(listOf(1.0)))))
        val failure = runCatching { TeachingSafety.validateMath(wrong) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test fun expressionCheckStillHonoursPolynomialKinds() {
        val json = JSONObject().put("mathChecks", JSONArray()
            .put(JSONObject().put("kind", "value").put("coefficients", JSONArray(listOf(0, 0, 1))).put("x", 2.0).put("expected", 4.0))
            .put(JSONObject().put("kind", "expression").put("left", "2*x").put("right", "x+x").put("points", JSONArray(listOf(1.5)))))
        TeachingSafety.validateMath(json)
        val mismatch = JSONObject().put("mathChecks", JSONArray()
            .put(JSONObject().put("kind", "value").put("coefficients", JSONArray(listOf(0, 0, 1))).put("x", 2.0).put("expected", 5.0)))
        assertTrue(runCatching { TeachingSafety.validateMath(mismatch) }.isFailure)
    }

    @Test fun choiceSetShufflesDeterministicallyAndKeepsTheCorrectOption() {
        val material = Material(id = "m", title = "极限", text = "两个重要极限之一是 sin(x)/x 当 x 趋于 0 时等于 1。")
        val question = ReviewQuestion("q1", "极限", "sin(x)/x 的极限是多少？", material.text, material.id, "错题 1 条", 1.0)
        val raw = JSONObject().put("options", JSONArray(listOf("1", "0", "不存在", "无穷大")))
            .put("answerIndex", 0).put("explanation", "第一个重要极限。").put("quote", "sin(x)/x 当 x 趋于 0 时等于 1")
        val first = ReviewChoices.parse(raw, question, material)
        val second = ReviewChoices.parse(raw, question, material)
        assertEquals(first.options, second.options)
        assertEquals(first.answerIndex, second.answerIndex)
        assertEquals("1", first.options[first.answerIndex])
        assertEquals(4, first.options.distinct().size)
    }

    @Test fun choiceSetRejectsUnusableModelOutput() {
        val material = Material(id = "m", title = "极限", text = "两个重要极限之一是 sin(x)/x 当 x 趋于 0 时等于 1。")
        val question = ReviewQuestion("q1", "极限", "sin(x)/x 的极限是多少？", "", material.id, "错题 1 条", 1.0)
        val noQuote = JSONObject().put("options", JSONArray(listOf("1", "0", "不存在", "无穷大")))
            .put("answerIndex", 0).put("explanation", "第一个重要极限。").put("quote", "资料里没有这句话")
        assertTrue(runCatching { ReviewChoices.parse(noQuote, question, material) }.isFailure)
        val duplicated = JSONObject().put("options", JSONArray(listOf("1", "1", "不存在", "无穷大")))
            .put("answerIndex", 0).put("explanation", "第一个重要极限。").put("quote", "sin(x)/x 当 x 趋于 0 时等于 1")
        assertTrue(runCatching { ReviewChoices.parse(duplicated, question, material) }.isFailure)
        val badIndex = JSONObject().put("options", JSONArray(listOf("1", "0", "不存在", "无穷大")))
            .put("answerIndex", 7).put("explanation", "第一个重要极限。").put("quote", "sin(x)/x 当 x 趋于 0 时等于 1")
        assertTrue(runCatching { ReviewChoices.parse(badIndex, question, material) }.isFailure)
    }
}
