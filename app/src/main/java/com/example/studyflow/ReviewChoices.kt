package com.example.studyflow

import org.json.JSONObject
import kotlin.random.Random

/** 一道复习题的单选版本：options 已按固定顺序排好，answerIndex 指向正确项。 */
internal data class ReviewChoiceSet(
    val questionId: String, val materialId: String, val version: String,
    val options: List<String>, val answerIndex: Int, val explanation: String, val quote: String
)

internal object ReviewChoices {
    const val SYSTEM = "你是高等数学命题助手。只依据给定材料为这道复习题编写单选题：1 个正确项和 3 个有迷惑性但明确错误的干扰项，干扰项不得与正确项等价，也不得出现“以上都对”之类的组合项。只返回JSON {\"options\":[\"选项文本\"],\"answerIndex\":0,\"explanation\":\"为什么正确项成立、其余错在哪里\",\"quote\":\"材料中支撑正确项的逐字原句\"}。"

    fun input(question: ReviewQuestion, material: Material): String = JSONObject()
        .put("topic", question.topic)
        .put("question", question.stem)
        .put("material", material.text.take(6000))
        .toString()

    /** 解析并校验模型返回：四个互不相同的选项、有效正确项、逐字出处；选项顺序按题目 id 固定打乱。 */
    fun parse(raw: JSONObject, question: ReviewQuestion, material: Material): ReviewChoiceSet {
        val rows = raw.getJSONArray("options")
        require(rows.length() == 4) { "选项数量不足，请重试。" }
        val options = List(rows.length()) { rows.getString(it).trim().take(200) }
        require(options.all { it.isNotBlank() } && options.distinctBy { it.lowercase() }.size == options.size) {
            "选项重复或为空，请重试。"
        }
        val answer = raw.getInt("answerIndex")
        require(answer in options.indices) { "正确项索引无效，请重试。" }
        val explanation = raw.optString("explanation").trim().take(800)
        require(explanation.isNotBlank()) { "缺少解析，请重试。" }
        val modelQuote = raw.optString("quote").trim().take(600)
        val quote = when {
            Evidence.validQuote(material.text, modelQuote) -> modelQuote
            Evidence.validQuote(material.text, question.quote.take(600)) -> question.quote.take(600)
            else -> throw IllegalArgumentException("选项缺少材料原文依据，请重试。")
        }
        val order = options.indices.toList().shuffled(Random(question.id.hashCode()))
        return ReviewChoiceSet(question.id, material.id, fingerprint(material.text), order.map { options[it] },
            order.indexOf(answer), explanation, quote)
    }
}
