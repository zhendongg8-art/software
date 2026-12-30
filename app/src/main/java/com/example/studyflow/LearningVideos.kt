package com.example.studyflow

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.net.URI
import java.net.URLDecoder
import javax.net.ssl.HttpsURLConnection

internal data class LearningVideo(
    val title: String, val source: String, val url: String, val embed: String?, val thumbnail: String?, val duration: Int?,
    val captionId: String?
) {
    companion object {
        fun fromJson(item: JSONObject) = LearningVideo(item.getString("title"), item.getString("source"),
            item.getString("url"), item.optString("embed", "").takeUnless { item.isNull("embed") || it.isBlank() },
            item.optString("thumbnail", "").takeUnless { item.isNull("thumbnail") || it.isBlank() },
            item.optInt("duration", -1).takeIf { it >= 0 },
            item.optString("caption_id", "").takeUnless { item.isNull("caption_id") || it.isBlank() })
    }
}

private data class PlaybackRequest(val video: LearningVideo, val segment: VideoStudySegment? = null)

@Composable
internal fun LearningVideos(vm: StudyModel, keyword: String, close: () -> Unit) {
    var query by rememberSaveable(keyword) { mutableStateOf(keyword.take(120)) }
    var results by remember(keyword) { mutableStateOf<List<LearningVideo>?>(null) }
    var failure by remember(keyword) { mutableStateOf<String?>(null) }
    var busy by remember(keyword) { mutableStateOf(false) }
    var playing by remember(keyword) { mutableStateOf<PlaybackRequest?>(null) }
    var studying by remember(keyword) { mutableStateOf<Pair<LearningVideo, String>?>(null) }
    var searchedQuery by remember(keyword) { mutableStateOf(query) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val account = vm.account
    if (account == null) {
        AlertDialog(onDismissRequest = close, title = { Text("联网视频") },
            text = { Text("请在「设置与连接」登录后搜索视频。") },
            confirmButton = { TextButton(onClick = { close(); vm.page = "设置与连接" }) { Text("去登录") } },
            dismissButton = { TextButton(onClick = close) { Text("关闭") } })
        return
    }
    fun search() {
        if (busy || query.isBlank()) return
        val keywords = query.trim()
        busy = true
        failure = null
        results = null
        scope.launch {
            try {
                results = vm.findLearningVideos(keywords).distinctBy(LearningVideo::url)
                searchedQuery = keywords
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = (error as? WorkspaceApi.Failure)?.message ?: "网络连接失败，请重试。"
            } finally {
                busy = false
            }
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.92f), shape = MaterialTheme.shapes.large) {
            LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(Modifier.fillMaxWidth()) {
                        Text("联网视频", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        StudyTextButton(onClick = close) { Text("关闭") }
                    }
                    OutlinedTextField(query, { query = it.take(120) }, label = { Text("课程或知识点关键词") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }))
                    Text("仅将此处关键词发送给视频搜索服务。", style = MaterialTheme.typography.bodySmall)
                    StudyButton(onClick = ::search, enabled = query.isNotBlank() && !busy) { Text("搜索视频") }
                }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                failure?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                if (results?.isEmpty() == true) item { Text("没有匹配的视频，可以换一组关键词。") }
                items(results.orEmpty(), key = LearningVideo::url) { video ->
                    ElevatedCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            VideoThumbnail(video.thumbnail)
                            Text(video.title, style = MaterialTheme.typography.titleMedium)
                            Text(video.source + (video.duration?.let { " · ${it / 60}分${it % 60}秒" } ?: ""),
                                style = MaterialTheme.typography.bodySmall)
                            Row {
                                if (validEmbed(video)) StudyTextButton(onClick = { playing = PlaybackRequest(video) }) { Text("应用内播放") }
                                StudyTextButton(onClick = { if (!openOriginal(context, video.url)) vm.inform("无法打开视频来源。") }) { Text("打开原站") }
                            }
                            if (video.captionId != null) StudyTextButton(onClick = { studying = video to searchedQuery }) { Text("字幕与讲解") }
                        }
                    }
                }
            }
        }
    }
    studying?.let { (video, topic) ->
        VideoStudyDialog(video, topic, vm, close = { studying = null }, play = { playing = PlaybackRequest(video, it) },
            open = { if (!openOriginal(context, timedAddress(video.url, it))) vm.inform("无法打开视频来源。") })
    }
    playing?.let { request ->
        VideoPlayback(request, close = { playing = null }, original = {
            if (!openOriginal(context, timedAddress(request.video.url, request.segment?.startMs ?: 0))) vm.inform("无法打开视频来源。")
        })
    }
}

@Composable
private fun VideoThumbnail(url: String?) {
    val bitmap by produceState<ImageBitmap?>(null, url) {
        value = null
        if (url == null) return@produceState
        val uri = Uri.parse(url)
        if (uri.scheme != "https" || uri.host != "sepiasearch.org" || uri.userInfo != null ||
            uri.port !in listOf(-1, 443) || uri.path?.startsWith("/images-proxy/") != true) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(url).openConnection() as HttpsURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                try {
                    if (connection.responseCode != 200) return@runCatching null
                    val limit = 512 * 1024
                    val bytes = connection.inputStream.use { input ->
                        val output = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        while (true) {
                            val size = input.read(chunk)
                            if (size < 0) break
                            if (output.size() + size > limit) return@runCatching null
                            output.write(chunk, 0, size)
                        }
                        output.toByteArray()
                    }
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    if (options.outWidth !in 1..1600 || options.outHeight !in 1..1600) return@runCatching null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                } finally { connection.disconnect() }
            }.getOrNull()
        }
    }
    bitmap?.let { Image(it, null, Modifier.fillMaxWidth().heightIn(max = 150.dp), contentScale = ContentScale.Fit) }
}

internal fun validEmbed(video: LearningVideo): Boolean {
    val location = video.embed?.let(Uri::parse) ?: return false
    return location.scheme == "https" && location.host == video.source && location.userInfo == null &&
        location.port in listOf(-1, 443) && location.path?.matches(Regex("/videos/embed/[A-Za-z0-9-]+")) == true
}

internal fun timedAddress(address: String, startMs: Long): String {
    return TimedVideoLink.withStart(address, startMs)
}

internal object TimedVideoLink {
    fun withStart(address: String, startMs: Long): String {
        if (startMs < 1000) return address
        val uri = URI(address)
        val parameters = uri.rawQuery.orEmpty().split('&').filter { field ->
            field.substringBefore('=').let { name ->
                runCatching { URLDecoder.decode(name, Charsets.UTF_8.name()) }.getOrDefault(name) != "start"
            }
        }
        val query = (parameters + "start=${startMs / 1000}s").joinToString("&")
        return buildString {
            append(uri.scheme).append("://").append(uri.rawAuthority).append(uri.rawPath)
            if (query.isNotEmpty()) append('?').append(query)
            uri.rawFragment?.let { append('#').append(it) }
        }
    }
}

@Suppress("SetJavaScriptEnabled")
@Composable
private fun VideoPlayback(playback: PlaybackRequest, close: () -> Unit, original: () -> Unit) {
    val video = playback.video
    val address = video.embed?.takeIf { validEmbed(video) } ?: return
    val segment = playback.segment
    val start = timedAddress(address, segment?.startMs ?: 0)
    val embed = Uri.parse(start).buildUpon().appendQueryParameter("p2p", "0").appendQueryParameter("autoplay", "1")
        .apply { segment?.let { appendQueryParameter("stop", "${(it.endMs + 999) / 1000}s") } }.build().toString()
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.96f), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(12.dp)) {
                Text(video.title, style = MaterialTheme.typography.titleMedium)
                var playerFailed by remember(embed) { mutableStateOf(false) }
                val mainThread = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
                AndroidView(factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.allowFileAccessFromFileURLs = false
                        settings.allowUniversalAccessFromFileURLs = false
                        settings.setGeolocationEnabled(false)
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val scheme = request.url.scheme.orEmpty()
                                if (scheme in setOf("file", "content", "intent", "javascript")) return true
                                return request.isForMainFrame && request.url.toString() != embed
                            }
                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                                if (request.isForMainFrame) mainThread.post { playerFailed = true }
                            }
                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                                if (request.isForMainFrame) mainThread.post { playerFailed = true }
                            }
                        }
                        loadUrl(embed)
                    }
                }, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9), onRelease = { it.stopLoading(); it.destroy() })
                if (playerFailed) Text("播放器载入失败，可以打开原站。", color = MaterialTheme.colorScheme.error)
                Row {
                    StudyTextButton(onClick = original) { Text("打开原站") }
                    StudyTextButton(onClick = close) { Text("关闭播放") }
                }
            }
        }
    }
}

private fun openOriginal(context: Context, address: String): Boolean = runCatching {
    val uri = Uri.parse(address)
    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null)
    context.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
}.isSuccess
