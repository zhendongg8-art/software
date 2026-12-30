package com.example.studyflow

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest
import android.util.Base64

internal const val MAX_ORIGINAL_BYTES = 25L * 1024 * 1024

/** 服务端 JSON 响应的字符上限，防止异常响应耗尽内存。 */
private const val MAX_RESPONSE_CHARS = 8 * 1024 * 1024

/** 流式模型输出的字符上限。 */
private const val MAX_STREAM_CHARS = 1_000_000

internal fun originalChecksum(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal data class AccountSession(
    val endpoint: String, val identifier: String, val accountId: String, val sessionId: String,
    val accessToken: String, val refreshToken: String
) {
    fun encode(): String = JSONObject().put("endpoint", endpoint).put("identifier", identifier)
        .put("account_id", accountId).put("session_id", sessionId)
        .put("access_token", accessToken).put("refresh_token", refreshToken).toString()

    companion object {
        fun decode(raw: String): AccountSession = JSONObject(raw).let {
            fromResponse(it.getString("endpoint"), it.getString("identifier"), it)
        }

        fun fromResponse(endpoint: String, identifier: String, response: JSONObject) = AccountSession(
            endpoint, identifier, response.getString("account_id"), response.getString("session_id"),
            response.getString("access_token"), response.getString("refresh_token")
        )
    }
}

internal data class DeviceSession(val id: String, val device: String, val current: Boolean)
internal data class SpeechSegment(val start: Long, val end: Long, val text: String)
internal data class SpeechDraft(val materialId: String, val attachmentId: String, val file: String, val segments: List<SpeechSegment>)

internal class WorkspaceApi {
    class Failure(val status: Int, message: String, val code: String = "") : IllegalStateException(message)

    suspend fun signIn(endpoint: String, identifier: String, password: String, device: String, email: String?): AccountSession {
        val url = endpoint.trim().trimEnd('/')
        val body = JSONObject().put("password", password).put("device", device).apply {
            if (email == null) put("identifier", identifier.trim())
            else put("username", identifier.trim()).put("email", email.trim())
        }
        val action = if (email == null) "login" else "register"
        return AccountSession.fromResponse(url, identifier.trim(), JSONObject(request(url, "auth/$action", body)))
    }

    suspend fun refresh(session: AccountSession): AccountSession {
        val body = JSONObject().put("refresh_token", session.refreshToken)
        return AccountSession.fromResponse(session.endpoint, session.identifier,
            JSONObject(request(session.endpoint, "auth/refresh", body)))
    }

    suspend fun sessions(session: AccountSession): List<DeviceSession> {
        val items = JSONArray(request(session.endpoint, "auth/sessions", token = session.accessToken))
        return List(items.length()) { index -> items.getJSONObject(index).let {
            DeviceSession(it.getString("id"), it.getString("device"), it.getBoolean("current"))
        } }
    }

    suspend fun revoke(session: AccountSession, target: String) {
        request(session.endpoint, "auth/revoke", JSONObject().put("session_id", target), session.accessToken)
    }

    suspend fun push(session: AccountSession, changes: List<Change>): JSONArray = JSONObject(request(session.endpoint,
        "sync/push", JSONObject().put("operations", JSONArray(changes.map(Change::request))), session.accessToken))
        .getJSONArray("results")

    suspend fun pull(session: AccountSession, cursor: Long): JSONObject = JSONObject(request(session.endpoint,
        "sync/pull", JSONObject().put("cursor", cursor).put("limit", 20), session.accessToken))

    suspend fun createHandoff(session: AccountSession, progress: JSONObject): String {
        val id = newId()
        val change = Change(EntityKey("progress", id), id, 0, "patch", progress, progress)
        check(push(session, listOf(change)).getJSONObject(0).getString("status") == "applied") { "学习位置保存失败，请重试。" }
        val response = JSONObject(request(session.endpoint, "handoff/create",
            JSONObject().put("progress_id", id), session.accessToken))
        return "${session.endpoint}/continue#${response.getString("token")}"
    }

    suspend fun claimHandoff(session: AccountSession, token: String): JSONObject = JSONObject(request(session.endpoint,
        "handoff/claim", JSONObject().put("token", token), session.accessToken)).getJSONObject("value")

    suspend fun extractDocument(session: AccountSession, file: File): String {
        val body = JSONObject().put("file", Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))
        return JSONObject(request(session.endpoint, "documents/extract", body, session.accessToken)).getString("text")
    }

    suspend fun chat(session: AccountSession, system: String, input: String, image: File?, search: Boolean = false): String {
        val body = JSONObject().put("system", system).put("input", input).put("search", search)
        if (image != null) body.put("image", withContext(Dispatchers.IO) { AliyunAi.imageData(image) })
        return JSONObject(request(session.endpoint, "ai/chat", body, session.accessToken,
            waitWithoutLimit = search)).getString("text")
    }

    suspend fun chatStream(session: AccountSession, system: String, input: String, image: File?, onText: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("system", system).put("input", input).put("stream", true)
            if (image != null) body.put("image", AliyunAi.imageData(image))
            val connection = connect(session.endpoint, "ai/chat-stream", session.accessToken)
            val cancellationHook = connection.disconnectOnCancellation()
            val output = StringBuilder()
            try {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.readTimeout = 180_000
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Accept", "text/event-stream")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                if (status !in 200..299) {
                    val detail = readError(connection.errorStream)
                    if (status == 404 || status == 405) {
                        val fallback = JSONObject(request(session.endpoint, "ai/chat", body, session.accessToken)).getString("text")
                        onText(fallback)
                        return@withContext fallback
                    }
                    val error = runCatching { JSONObject(detail) }.getOrNull()
                    val code = error?.optString("error").orEmpty()
                    throw Failure(status, error?.optString("message")?.takeIf(String::isNotBlank)
                        ?: "账号模型请求失败（HTTP $status）。", code)
                }
                connection.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.filter { it.startsWith("data:") }.forEach { line ->
                        val event = JSONObject(line.removePrefix("data:").trim())
                        if (event.has("error")) {
                            val code = event.optString("code")
                            val failureStatus = when (code) {
                                "model_quota", "provider_quota" -> 429
                                "provider_timeout" -> 504
                                else -> 502
                            }
                            throw Failure(failureStatus, event.optString("error", "账号模型请求失败。"), code)
                        }
                        val delta = event.optString("delta")
                        if (delta.isNotEmpty()) {
                            require(output.length + delta.length <= MAX_STREAM_CHARS) { "模型响应过大，请缩短材料后重试。" }
                            output.append(delta); onText(delta)
                        }
                    }
                }
                require(output.isNotBlank()) { "模型没有返回内容，请重试。" }
                output.toString()
            } finally {
                cancellationHook.cancel()
                connection.disconnect()
            }
        }

    suspend fun transcribe(session: AccountSession, file: File): List<SpeechSegment> {
        val body = withContext(Dispatchers.IO) {
            require(file.isFile && file.length() in 1..(5L * 1024 * 1024)) { "请选择不超过 5 MiB 的录音。" }
            JSONObject().put("audio", Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))
        }
        val segments = JSONObject(request(session.endpoint, "ai/transcribe", body, session.accessToken)).getJSONArray("segments")
        return List(segments.length()) { index ->
            val item = segments.getJSONObject(index)
            SpeechSegment(item.getLong("start_ms"), item.getLong("end_ms"), item.getString("text"))
        }
    }

    suspend fun searchVideos(session: AccountSession, query: String): List<LearningVideo> {
        val body = JSONObject().put("query", query)
        val items = JSONObject(request(session.endpoint, "videos/search", body, session.accessToken)).getJSONArray("videos")
        return List(items.length()) { index -> LearningVideo.fromJson(items.getJSONObject(index)) }
    }

    suspend fun videoCaptions(session: AccountSession, source: String, videoId: String): VideoCaptionTrack? {
        val body = JSONObject().put("source", source).put("video_id", videoId)
        val response = JSONObject(request(session.endpoint, "videos/captions", body, session.accessToken))
        val track = response.optJSONObject("track") ?: return null
        val cues = track.getJSONArray("cues")
        return VideoCaptionTrack(track.getString("language"), track.getBoolean("automatic"), track.getBoolean("truncated"),
            List(cues.length()) { index ->
                val cue = cues.getJSONObject(index)
                SpeechSegment(cue.getLong("start_ms"), cue.getLong("end_ms"), cue.getString("text"))
            })
    }

    suspend fun difficulty(session: AccountSession, action: String, topic: String? = null): Map<String, Int> {
        val body = JSONObject().put("action", action).apply { topic?.let { put("topic", it) } }
        val heat = JSONObject(request(session.endpoint, "difficulty", body, session.accessToken)).getJSONObject("heat")
        return heat.keys().asSequence().associateWith { heat.getInt(it).coerceIn(1, 3) }
    }

    suspend fun rankSources(session: AccountSession, query: String, refs: List<SourceRef>): List<SourceRef> {
        val payload = JSONObject().put("query", query).put("passages", JSONArray(refs.map { JSONObject().put("text", it.text) }))
        val ranks = JSONObject(request(session.endpoint, "ai/rank", payload, session.accessToken)).getJSONArray("order")
        val order = List(ranks.length(), ranks::getInt)
        require(order.size == refs.size && order.toSet() == refs.indices.toSet()) { "语义排序返回无效，原选段已保留。" }
        return order.map(refs::get)
    }

    suspend fun uploadOriginal(session: AccountSession, checksum: String, file: File) = withContext(Dispatchers.IO) {
        val size = file.length()
        require(size in 1..MAX_ORIGINAL_BYTES) { "原始素材须小于或等于 25 MiB。" }
        transfer(session, checksum) { connection ->
            connection.requestMethod = "PUT"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.setFixedLengthStreamingMode(size)
            connection.outputStream.use { output -> file.inputStream().use { it.copyTo(output) } }
            requireSuccess(connection)
            connection.inputStream.close()
        }
    }

    suspend fun downloadOriginal(session: AccountSession, entry: Attachment, target: File) = withContext(Dispatchers.IO) {
        val checksum = entry.checksum
        require(entry.id.matches(Regex("[a-zA-Z0-9_-]{1,128}")))
        val pending = File.createTempFile("original-", ".part", target.parentFile)
        try {
            transfer(session, checksum, "/${entry.id}") { connection ->
                requireSuccess(connection)
                val size = connection.contentLengthLong
                require(size in 1..MAX_ORIGINAL_BYTES) { "下载素材大小无效。" }
                val digest = MessageDigest.getInstance("SHA-256")
                val copied = DigestInputStream(connection.inputStream, digest).use { input ->
                    pending.outputStream().use { output -> input.copyTo(output) }
                }
                require(copied == size && digest.digest().joinToString("") { "%02x".format(it) } == checksum) {
                    "素材校验失败，请重试。"
                }
                check(pending.renameTo(target)) { "保存原始素材失败，请重试。" }
            }
        } finally {
            pending.delete()
        }
    }

    private fun <T> transfer(session: AccountSession, checksum: String, suffix: String = "", action: (HttpURLConnection) -> T): T {
        require(checksum.matches(Regex("[a-f0-9]{64}")))
        val connection = connect(session.endpoint, "attachments/$checksum$suffix", session.accessToken)
        try {
            return action(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun requireSuccess(connection: HttpURLConnection) {
        val status = connection.responseCode
        if (status !in 200..299) throw Failure(status, when (status) {
            401 -> "会话已到期，请重新登录。"
            404 -> "服务中找不到该原始素材。"
            413 -> "原始素材超过 25 MiB 限制。"
            else -> "素材同步失败（HTTP $status）。"
        })
    }

    private fun connect(endpoint: String, route: String, token: String?): HttpURLConnection {
        val uri = runCatching { URI(endpoint) }.getOrNull()
        require(uri != null && uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
            uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null) { "请输入有效的 HTTPS 账号服务地址。" }
        return (URI("$endpoint/api/v1/$route").toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            token?.let { setRequestProperty("Authorization", "Bearer $it") }
        }
    }

    private suspend fun request(endpoint: String, route: String, body: JSONObject? = null, token: String? = null,
                                waitWithoutLimit: Boolean = false): String =
        withContext(Dispatchers.IO) {
            val connection = connect(endpoint, route, token)
            if (waitWithoutLimit) connection.connectTimeout = 0
            val cancellationHook = connection.disconnectOnCancellation()
            try {
                if (waitWithoutLimit) connection.readTimeout = 0
                else if (route == "ai/chat" || route == "documents/extract")
                    connection.readTimeout = 180_000
                if (route == "ai/rank") connection.readTimeout = 50_000
                if (route == "ai/transcribe") connection.readTimeout = 510_000
                if (route == "videos/captions") connection.readTimeout = 70_000
                connection.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
                val status = connection.responseCode
                if (status !in 200..299) {
                    val detail = readError(connection.errorStream)
                    val code = runCatching { JSONObject(detail).optString("error") }.getOrNull().orEmpty()
                    throw Failure(status, when (status) {
                    400, 409 -> if (route.startsWith("sync/")) "同步请求被服务拒绝（HTTP $status），本机变更已保留。"
                    else if (route.startsWith("ai/") || route.startsWith("videos/")) "本次请求无法处理，请检查输入。"
                    else if (status == 409) "此用户名或邮箱已被使用。"
                    else "请检查用户名、邮箱和密码格式。用户名使用 3–32 个字母、数字或下划线，注册密码至少 12 个字符。"
                    401 -> "凭据无效或会话已到期，请重新登录。"
                    422 -> if (route == "documents/extract") "PPT 正文提取失败，请检查文件或导出为 PPTX 后重试。" else "这段录音未识别出文字。仍可回放或手动输入。"
                    429 -> "请求过于频繁，请稍后再试。"
                    502 -> when (route) {
                        "videos/search" -> "视频搜索暂不可用，请稍后重试。"
                        "videos/captions" -> "字幕暂时无法读取，请稍后重试。"
                        else -> "上游服务暂不可用。"
                    }
                    503 -> if (route == "documents/extract") "服务器需要安装 LibreOffice 才能提取旧版 PPT。" else if (route.startsWith("ai/")) "账号服务暂未配置这项模型能力，请联系服务管理员。" else "账号服务暂不可用。"
                    504 -> "模型请求超时，原记录已保留。"
                    else -> "账号服务请求失败（HTTP $status）。"
                    }, code)
                }
                connection.inputStream.use(::readResponse)
            } finally {
                cancellationHook.cancel()
                connection.disconnect()
            }
        }

    private fun readResponse(stream: InputStream): String = stream.bufferedReader(Charsets.UTF_8).use { reader ->
        val buffer = CharArray(8192)
        val text = StringBuilder()
        while (true) {
            val size = reader.read(buffer)
            if (size < 0) break
            require(text.length + size <= MAX_RESPONSE_CHARS) { "服务响应过大，请稍后重试。" }
            text.append(buffer, 0, size)
        }
        text.toString()
    }

    /** 错误响应只取前 64K 字符，避免异常服务端返回超大正文。 */
    private fun readError(stream: InputStream?): String = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
        val buffer = CharArray(8192)
        val text = StringBuilder()
        while (text.length < 64 * 1024) {
            val size = reader.read(buffer)
            if (size < 0) break
            text.append(buffer, 0, size)
        }
        text.toString()
    }.orEmpty()
}
