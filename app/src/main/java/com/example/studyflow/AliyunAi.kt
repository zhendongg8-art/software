package com.example.studyflow

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONArray
import org.json.JSONObject

class AliyunAi {
    suspend fun chat(settings: AiSettings, key: String, system: String, input: String, image: File? = null, search: Boolean = false, maxTokens: Int = 3000,
                     onText: ((String) -> Unit)? = null, onUsage: ((Int, Int) -> Unit)? = null): String = withContext(Dispatchers.IO) {
        require(key.isNotBlank()) { "请先在设置中配置百炼 API Key。" }
        // 兼容旧版本已保存的错误配置：Coding Plan 密钥/地址在本应用中不可用。
        require(!key.trim().startsWith("sk-sp-")) {
            "当前保存的是 Coding Plan（sk-sp-）密钥，官方禁止在自定义应用中调用 API，也不支持联网搜索。请改用按量付费的 sk- 密钥。"
        }
        val base = settings.endpoint.trimEnd('/')
        val baseUrl = runCatching { URL(base) }.getOrNull()
            ?: throw IllegalStateException("服务地址无效，请检查设置。")
        require(baseUrl.protocol == "https" && baseUrl.userInfo == null && baseUrl.query == null && baseUrl.ref == null) { "服务地址须为不含账号、查询参数的 HTTPS 地址。" }
        require(baseUrl.host != URL(AiSettings.CODING_PLAN_ENDPOINT).host) {
            "当前服务地址属于 Coding Plan，不支持在本应用中调用模型或联网搜索，请改用按量付费的服务地址。"
        }
        val international = baseUrl.host == URL(AiSettings.INTERNATIONAL_ENDPOINT).host
        // 联网搜索必须用 DashScope 原生协议：只有它返回 output.search_info.search_results（可核查来源 URL）；
        // Chat Completions 不返回搜索来源，拿不到 URL，会让我方 SearchSources 校验失败。
        // 普通聊天/视觉继续用 Chat Completions，保持原行为不变。
        val endpoint = if (search) {
            val host = if (international) "dashscope-intl.aliyuncs.com" else "dashscope.aliyuncs.com"
            URL("https://$host/api/v1/services/aigc/text-generation/generation")
        } else {
            URL(base + "/chat/completions")
        }
        val model = if (image == null) settings.textModel else settings.visionModel
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", if (image == null) input else JSONArray()
                .put(JSONObject().put("type", "text").put("text", input))
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", imageData(image))))))
        val payload = if (search) {
            val options = JSONObject()
            if (international) {
                options.put("search_strategy", "agent").put("enable_source", true)
            } else {
                // turbo（速度优先，官方默认）替代 max（效果优先、检索更深、响应更慢）以缩短联网搜索耗时。
                // forced_search / enable_source / enable_citation / citation_format 不影响速度，仅保证返回可核查来源 URL。
                options.put("search_strategy", "turbo").put("forced_search", true)
                    .put("enable_source", true).put("enable_citation", true)
                    .put("citation_format", "[ref_<number>]")
            }
            JSONObject().put("model", model)
                .put("input", JSONObject().put("messages", messages))
                .put("parameters", JSONObject().put("result_format", "message")
                    .put("enable_search", true).put("search_options", options)
                    .put("temperature", 0.3).put("max_tokens", maxTokens))
        } else {
            JSONObject().put("model", model).put("messages", messages)
                .put("temperature", 0.3).put("max_tokens", maxTokens).put("stream", onText != null)
        }
        val connection = endpoint.openConnection() as HttpURLConnection
        val cancellationHook = connection.disconnectOnCancellation()
        try {
            connection.requestMethod = "POST"; connection.instanceFollowRedirects = false
            // 网络搜索可能需要较长时间，只有用户取消或连接失败时才结束请求。
            connection.connectTimeout = if (search) 0 else 15_000
            connection.readTimeout = if (search) 0 else 180_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            if (status !in 200..299) {
                val detail = runCatching {
                    connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(1200) }
                }.getOrNull().orEmpty().replace(key, "[密钥已隐藏]").replace(Regex("\\s+"), " ").take(240)
                throw IllegalStateException(when (status) {
                    401, 403 -> if (key.startsWith("sk-sp-")) "Coding Plan（sk-sp-）密钥不支持在本应用中调用 API（HTTP $status）。请改用按量付费的 sk- 密钥。"
                    else "百炼 API Key 无效、已过期、地域不匹配或没有此模型权限（HTTP $status）。请检查：①密钥是否为按量付费 sk- 密钥；②服务地址与密钥地域是否一致（北京用 dashscope.aliyuncs.com，新加坡用 dashscope-intl.aliyuncs.com）。"
                    429 -> "请求频率或额度受限，请稍后重试并检查账户额度。"
                    400, 404 -> "服务地址或模型不受当前套餐支持（HTTP $status）${detail.takeIf { it.isNotBlank() }?.let { "：$it" } ?: "，请检查设置。"}"
                    else -> "模型服务暂不可用（HTTP $status）${detail.takeIf { it.isNotBlank() }?.let { "：$it" } ?: "，本机材料已保留。"}"
                })
            }
            if (onText != null) {
                var streamUsage = 0 to 0
                var streamedChars = 0
                val streamed = buildString {
                    connection.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                        lines.filter { it.startsWith("data:") }.forEach { line ->
                            val data = line.removePrefix("data:").trim()
                            if (data != "[DONE]") {
                                runCatching { JSONObject(data).optJSONObject("usage") }.getOrNull()?.let { streamUsage = usageTokens(it) }
                                val delta = JSONObject(data).optJSONArray("choices")?.optJSONObject(0)
                                    ?.optJSONObject("delta")?.opt("content")
                                val text = when (delta) {
                                    is String -> delta
                                    is JSONArray -> buildString { for (i in 0 until delta.length()) append(delta.optJSONObject(i)?.optString("text").orEmpty()) }
                                    else -> ""
                                }
                                if (text.isNotEmpty()) {
                                    streamedChars += text.length
                                    require(streamedChars <= MAX_STREAM_CHARS) { "模型响应过大，请缩短材料后重试。" }
                                    append(text); onText(text)
                                }
                            }
                        }
                    }
                }
                require(streamed.isNotBlank()) { "模型没有返回内容，请重试。" }
                onUsage?.invoke(streamUsage.first, streamUsage.second)
                return@withContext streamed
            }
            val response = connection.inputStream.use { stream ->
                val bytes = ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) { val size = stream.read(buffer); if (size < 0) break
                    require(bytes.size() + size <= 2 * 1024 * 1024) { "模型响应过大，请缩短材料。" }; bytes.write(buffer, 0, size) }
                bytes.toString("UTF-8")
            }
            val root = JSONObject(response)
            root.optJSONObject("usage")?.let { usage -> val tokens = usageTokens(usage); onUsage?.invoke(tokens.first, tokens.second) }
            val choice = root.optJSONArray("choices")?.optJSONObject(0)
                ?: root.optJSONObject("output")?.optJSONArray("choices")?.optJSONObject(0)
                ?: error("模型返回结构无法识别，请重试。")
            require(choice.optString("finish_reason") != "length") {
                if (search) "搜索回复达到模型长度上限，请缩小本次搜索范围后重试。"
                else "回复被截断，请缩短材料后重试。"
            }
            val rawContent = choice.optJSONObject("message")?.opt("content")
                ?: choice.optJSONObject("delta")?.opt("content")
                ?: ""
            val answer = when (rawContent) {
                is String -> rawContent
                is JSONArray -> buildString {
                    for (index in 0 until rawContent.length()) {
                        val item = rawContent.optJSONObject(index)
                        append(item?.optString("text").orEmpty())
                    }
                }
                else -> rawContent.toString()
            }
            require(answer.isNotBlank()) { "模型没有返回内容，请重试。" }
            if (search) return@withContext SearchSources.withSources(root, answer)
            answer
        } catch (e: java.net.SocketTimeoutException) { throw IllegalStateException(if (search) "联网搜索连接暂时没有响应，已停止本次请求。请检查网络后重试。" else "模型连接暂时没有响应，本机材料已保留，可稍后重试。") }
        catch (e: java.io.IOException) { throw IllegalStateException("网络连接失败，本机材料已保留，请检查网络。") }
        finally { cancellationHook.cancel(); connection.disconnect() }
    }
    companion object {
        /** 流式响应的字符上限，防止异常长响应耗尽内存。 */
        private const val MAX_STREAM_CHARS = 1_000_000

        /** 兼容两种字段命名：DashScope 原生 input_tokens/output_tokens 与 OpenAI 兼容 prompt_tokens/completion_tokens。 */
        private fun usageTokens(usage: JSONObject): Pair<Int, Int> =
            usage.optInt("input_tokens", usage.optInt("prompt_tokens", 0)).coerceAtLeast(0) to
                usage.optInt("output_tokens", usage.optInt("completion_tokens", 0)).coerceAtLeast(0)

        fun json(raw: String): JSONObject {
            val clean = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            return try { JSONObject(clean) } catch (_: Exception) { throw IllegalStateException("模型未返回有效结构，原有记录未覆盖，可重试。") }
        }
        fun imageData(file: File): String {
            require(file.length() <= 25L * 1024 * 1024) { "图片需小于 25 MB。" }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "图片无法读取，请选择 JPEG 或 PNG。" }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1800) sample *= 2
            val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("图片无法解码。")
            val rotation = runCatching { when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f
            } }.getOrDefault(0f)
            val oriented = if (rotation == 0f) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotation) }, true)
            val output = ByteArrayOutputStream(); oriented.compress(Bitmap.CompressFormat.JPEG, 85, output)
            if (oriented !== bitmap) oriented.recycle(); bitmap.recycle()
            return "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
        }
    }
}
