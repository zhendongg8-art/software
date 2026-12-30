package com.example.studyflow

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.pow

/** Bounded numerical checks for explicitly supplied polynomial claims and expression identities. No generated code is run. */
internal object TeachingSafety {
    fun validateMath(json: JSONObject) {
        val checks = json.optJSONArray("mathChecks") ?: return
        require(checks.length() <= 12) { "数学核对条目过多。" }
        repeat(checks.length()) { index ->
            val check = checks.getJSONObject(index)
            if (check.optString("kind") == "expression") {
                validateExpression(check)
                return@repeat
            }
            val coefficients = check.getJSONArray("coefficients")
            require(coefficients.length() in 1..6)
            val values = List(coefficients.length()) { coefficients.getDouble(it) }
            val x = check.optDouble("x", 0.0)
            val from = check.optDouble("from", 0.0)
            val to = check.optDouble("to", 0.0)
            val expected = check.getDouble("expected")
            require((values + listOf(x, from, to, expected)).all { it.isFinite() && abs(it) <= 10000 })
            fun primitive(at: Double) = values.indices.sumOf { values[it] * at.pow(it + 1) / (it + 1) }
            val actual = when (check.getString("kind")) {
                "value" -> GraphCurve(values).value(x)
                "derivative" -> values.indices.drop(1).sumOf { it * values[it] * x.pow(it - 1) }
                "integral" -> primitive(to) - primitive(from)
                else -> error("数学核对类型不受支持。")
            }
            require(actual.isFinite() && abs(actual - expected) <= 1e-7 * maxOf(1.0, abs(actual))) { "多项式计算未通过数值核对，请修正。" }
        }
    }

    /** 数值代入核对：等式两边在每个代入点都必须相等。 */
    private fun validateExpression(check: JSONObject) {
        val left = check.getString("left")
        val right = check.getString("right")
        val pointsJson = check.optJSONArray("points")
        val points = if (pointsJson == null) listOf(check.optDouble("x", 0.0))
            else List(pointsJson.length()) { pointsJson.getDouble(it) }
        require(points.size in 1..5 && points.all { it.isFinite() && abs(it) <= 1000 }) { "代入点无效，请修正。" }
        points.forEach { point ->
            val actual = MathExpression.evaluate(left, point)
            val expected = MathExpression.evaluate(right, point)
            require(abs(actual - expected) <= 1e-6 * maxOf(1.0, abs(actual), abs(expected))) {
                "等式未通过数值代入核对，请修正。"
            }
        }
    }

    fun validateFormula(formula: String) {
        var depth = 0
        formula.forEachIndexed { index, char ->
            if (index == 0 || formula[index - 1] != '\\') {
                if (char == '{') depth++
                if (char == '}') depth--
                require(depth >= 0) { "公式括号不完整，请修正。" }
            }
        }
        require(depth == 0 && !formula.contains("\\includegraphics") && !formula.contains("\\href")) { "公式格式未通过核对。" }
    }

    /** Only a completely parsed and validated prompt may enter the progressive preview. */
    fun preview(raw: String): String {
        val promptsStart = raw.indexOf("\"prompts\"")
        if (promptsStart < 0) return ""
        val start = raw.indexOf('{', promptsStart)
        if (start < 0) return ""
        var depth = 0
        var quoted = false
        var escaped = false
        for (index in start until raw.length) {
            val char = raw[index]
            if (quoted) {
                if (escaped) escaped = false else if (char == '\\') escaped = true else if (char == '"') quoted = false
            } else when (char) {
                '"' -> quoted = true
                '{' -> depth++
                '}' -> if (--depth == 0) return runCatching {
                    val prompt = TutoringProtocol.prompts("{\"prompts\":[${raw.substring(start, index + 1)}]}", 1, 1).single()
                    prompt.steps.joinToString("\n\n") { listOf(it.text, it.formula).filter(String::isNotBlank).joinToString("\n") }
                }.getOrDefault("")
            }
        }
        return ""
    }
}
