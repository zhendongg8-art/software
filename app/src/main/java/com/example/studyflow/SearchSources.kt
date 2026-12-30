package com.example.studyflow

import org.json.JSONObject
import java.net.URI

internal object SearchSources {
    fun withSources(root: JSONObject, answer: String): String {
        val found = linkedMapOf<String, String>()
        fun collect(value: Any?) {
            when (value) {
                is org.json.JSONArray -> for (i in 0 until value.length()) collect(value.opt(i))
                is JSONObject -> {
                    val url = value.optString("url").ifBlank { value.optString("link") }
                    if (runCatching { val uri = URI(url); uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null }.getOrDefault(false)) {
                        found[url] = value.optString("title").ifBlank { value.optString("site_name") }.ifBlank { url }
                    }
                    value.keys().forEach { key -> if (key != "content") collect(value.opt(key)) }
                }
            }
        }
        collect(root.optJSONObject("search_info"))
        collect(root.optJSONObject("output")?.optJSONObject("search_info"))
        collect(root.optJSONObject("output")?.optJSONObject("search_info")?.optJSONArray("search_results"))
        collect(root.optJSONObject("search_info")?.optJSONArray("search_results"))
        collect(root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optJSONArray("annotations"))
        // 有些查询（如常识性问题）模型会直接作答、不返回来源。此时不应让整次联网搜索失败——
        // 用户看到的就是“联网搜索用不了”。保留答案并注明本次无可核查来源即可。
        if (found.isEmpty()) return answer + "\n\n（本次未返回可核查来源。）"
        return answer + "\n\n资料来源\n" + found.entries.joinToString("\n") { "${it.value}\n${it.key}" }
    }
}
