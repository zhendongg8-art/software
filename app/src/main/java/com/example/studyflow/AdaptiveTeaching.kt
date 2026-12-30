package com.example.studyflow

/** 下一题的教学调整：按最近错因决定例子、提示力度和板书数量。 */
internal data class TeachingPlan(
    val cause: String,
    val difficulty: String,
    val hintStrength: String,
    val stepRange: IntRange,
    val minHintLength: Int,
    val example: String,
    val autoHint: Boolean,
    val instruction: String
)

internal object AdaptiveTeaching {
    val causes = setOf("concept", "calculation", "misread", "method")

    private data class Adjust(val difficulty: String, val hintStrength: String, val steps: IntRange, val example: String)

    private val simpler = Adjust("lower", "strong", 4..5, "换一个更直观、参数更小的同类例子")
    private val deepen = Adjust("raise", "light", 2..3, "用同类变式加深一步")
    private val opening = Adjust("keep", "light", 2..5, "沿用材料中的具体例子")

    /** 错因以本地核对为准：答对不留错因，学生选“不确定/换个例子”记为 uncertain。 */
    fun normalizeCause(modelCause: String, verdict: String, answer: String, options: List<String>): String = when {
        verdict == "supported" || verdict == "supported_with_hint" -> ""
        options.any { it in answer.split("、") && (it.contains("不确定") || it.contains("换个例子")) } -> "uncertain"
        modelCause in causes -> modelCause
        else -> "concept"
    }

    /** answer 为 null 表示还没有作答，只按历史记录判断。 */
    fun plan(session: TutoringSession, prompt: TutoringPrompt?, answer: String?): TeachingPlan {
        val teaching = if (session.verificationStartIndex >= 0) session.responses.take(session.verificationStartIndex) else session.responses
        val wrong = teaching.takeLastWhile { it.verdict != "supported" && it.verdict != "supported_with_hint" }
        val options = prompt?.options.orEmpty()
        val picked = answer?.split("、")?.filter { it.isNotBlank() && it in options }.orEmpty()
        val correct = answer != null && prompt != null && picked.isNotEmpty() &&
            picked.toSet() == prompt.correctChoices.map(prompt.options::get).toSet()
        val missed = answer != null && !correct
        val uncertain = (answer != null && answer.isBlank()) || picked.any { it.contains("不确定") || it.contains("换个例子") }
        val failures = wrong.size + if (missed) 1 else 0
        val cause = when {
            missed && uncertain -> "uncertain"
            missed -> wrong.lastOrNull()?.errorCause?.takeIf(String::isNotBlank) ?: "concept"
            wrong.isNotEmpty() -> wrong.last().errorCause.ifBlank { "concept" }
            else -> ""
        }
        val adjust = when {
            session.weakFoundation -> simpler
            cause == "calculation" -> Adjust("keep", "medium", 3..4, "沿用同类例子但换一组数值，并要求学生展示代入核对")
            cause == "misread" -> Adjust("keep", "medium", 2..3, "沿用当前例子，先请学生复述题目条件再作答")
            cause == "method" -> Adjust("keep", "medium", 3..4, "给出方法对比或同类变式")
            cause.isNotBlank() -> simpler
            teaching.isNotEmpty() -> deepen
            else -> opening
        }
        val minHint = when (adjust.hintStrength) { "strong" -> 20; "medium" -> 10; else -> 0 }
        return TeachingPlan(cause, adjust.difficulty, adjust.hintStrength, adjust.steps, minHint, adjust.example,
            failures >= 2 || session.weakFoundation, instruction(cause, adjust, minHint))
    }

    private fun instruction(cause: String, adjust: Adjust, minHint: Int): String = buildString {
        append("下一题必须按学生当前理解调整：难度")
        append(when (adjust.difficulty) { "lower" -> "降低"; "raise" -> "适当提高"; else -> "保持" })
        append("；例子要求：").append(adjust.example)
        append("；板书步骤").append(adjust.steps.first).append("至").append(adjust.steps.last).append("步；提示力度")
        append(when (adjust.hintStrength) {
            "strong" -> "加强，hint 要给出关键思路和第一步"
            "medium" -> "适中，hint 给出解题方向"
            else -> "轻，hint 只点一句"
        })
        append("，hint 不少于 ").append(minHint).append(" 字。")
        append("同时按你判断的错因微调：概念不清就先用更基础的概念解释再出题；计算失误就换数值并要求代入核对；审题偏差就先请学生复述条件；方法不当就给方法对比。")
        if (cause.isNotBlank()) append("参考错因：").append(label(cause)).append("；如果你判断的错因不同，以你的判断为准。")
    }

    private fun label(cause: String): String = when (cause) {
        "concept" -> "概念不清"
        "calculation" -> "计算失误"
        "misread" -> "审题偏差"
        "method" -> "方法不当"
        "uncertain" -> "学生表示不确定或想换例子"
        else -> cause
    }
}
