package com.example.studyflow

import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

internal data class VideoCaptionTrack(
    val language: String, val automatic: Boolean, val truncated: Boolean, val cues: List<SpeechSegment>
)

internal data class VideoStudySegment(val startMs: Long, val endMs: Long, val text: String)
internal data class VideoExplanation(val summary: String, val explanation: String, val quote: String)

internal fun captionSegments(cues: List<SpeechSegment>): List<VideoStudySegment> = buildList {
    val pending = mutableListOf<SpeechSegment>()
    var characters = 0
    fun flush() {
        if (pending.isEmpty()) return
        add(VideoStudySegment(pending.first().start, pending.maxOf { it.end }, pending.joinToString(" ") { it.text }))
        pending.clear()
        characters = 0
    }
    for (cue in cues) {
        if (pending.isNotEmpty() && (cue.start - pending.first().start >= 45_000 ||
                cue.start - pending.last().end >= 15_000 || characters + cue.text.length + 1 > 1600)) flush()
        pending.add(cue)
        characters += cue.text.length + 1
    }
    flush()
}

@Composable
internal fun VideoStudyDialog(video: LearningVideo, topic: String, vm: StudyModel, close: () -> Unit, play: (VideoStudySegment) -> Unit, open: (Long) -> Unit) {
    var attempt by remember(video) { mutableIntStateOf(0) }
    var busy by remember(video) { mutableStateOf(true) }
    var track by remember(video) { mutableStateOf<VideoCaptionTrack?>(null) }
    var failure by remember(video) { mutableStateOf<String?>(null) }
    var selected by remember(video) { mutableStateOf<VideoStudySegment?>(null) }
    LaunchedEffect(video, attempt) {
        busy = true
        failure = null
        try {
            track = vm.videoCaptions(video)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = (error as? WorkspaceApi.Failure)?.message ?: "联网读取字幕失败，请重试。"
        } finally {
            busy = false
        }
    }
    val segments = remember(track) { captionSegments(track?.cues.orEmpty()) }
    val terms = remember(topic) { topic.lowercase().split(Regex("[\\s\\p{Punct}]+")).filter { it.length > 1 }.distinct() }
    val relevant = remember(segments, terms) {
        segments.map { it to terms.count { term -> it.text.contains(term, ignoreCase = true) } }
            .filter { (_, count) -> count > 0 }.sortedByDescending { (_, count) -> count }.take(3).map { (segment, _) -> segment }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.92f), shape = MaterialTheme.shapes.large) {
            LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(video.title, style = MaterialTheme.typography.titleLarge)
                    Text(video.source, style = MaterialTheme.typography.bodySmall)
                    track?.let {
                        val kind = if (it.automatic) "平台自动字幕，可能有误" else "平台发布字幕"
                        Text("$kind · ${it.language}", style = MaterialTheme.typography.bodySmall)
                        if (it.truncated) Text("此处显示视频前段字幕，完整内容见原站。")
                    }
                    StudyTextButton(onClick = close) { Text("关闭字幕") }
                }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                failure?.let { message -> item {
                    Text(message, color = MaterialTheme.colorScheme.error)
                    StudyTextButton(onClick = { attempt++ }) { Text("重试字幕") }
                } }
                if (!busy && failure == null && segments.isEmpty()) item {
                    Text("原站没有可读取的公开字幕。")
                    StudyTextButton(onClick = { open(0) }) { Text("打开原站") }
                }
                if (relevant.isNotEmpty()) {
                    item { Text("关键词匹配片段", style = MaterialTheme.typography.titleMedium) }
                    items(relevant, key = { "matched-${it.startMs}-${it.endMs}" }) { segment ->
                        CaptionSegmentCard(segment) { selected = segment }
                    }
                }
                if (segments.isNotEmpty()) item { Text("按播放顺序查看字幕", style = MaterialTheme.typography.titleMedium) }
                items(segments) { segment -> CaptionSegmentCard(segment) { selected = segment } }
            }
        }
    }
    selected?.let { segment ->
        VideoSegmentDialog(video, segment, vm, close = { selected = null }, play = { play(segment) }, open = { open(segment.startMs) })
    }
}

@Composable
private fun CaptionSegmentCard(segment: VideoStudySegment, select: () -> Unit) {
    ElevatedCard(onClick = select) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(segment.timeRange(), style = MaterialTheme.typography.titleSmall)
            Text(segment.text, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun VideoSegmentDialog(video: LearningVideo, segment: VideoStudySegment, vm: StudyModel, close: () -> Unit, play: () -> Unit, open: () -> Unit) {
    val scope = rememberCoroutineScope()
    var explanation by remember(segment) { mutableStateOf<VideoExplanation?>(null) }
    var busy by remember(segment) { mutableStateOf(false) }
    var failure by remember(segment) { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.85f), shape = MaterialTheme.shapes.large) {
            LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(segment.timeRange(), style = MaterialTheme.typography.titleLarge)
                    Text("${video.source} · 视频字幕", style = MaterialTheme.typography.bodySmall)
                    Text(segment.text)
                    WrappingStudyActions {
                        if (validEmbed(video)) StudyTextButton(onClick = play) { Text("从此处播放") }
                        StudyTextButton(onClick = open) { Text("打开原站时间点") }
                        StudyTextButton(onClick = close) { Text("关闭片段") }
                    }
                }
                if (explanation == null) item {
                    Text("生成讲解会将这一段公开字幕发给模型服务。", style = MaterialTheme.typography.bodySmall)
                    StudyButton(enabled = !busy, onClick = {
                        busy = true
                        failure = null
                        scope.launch {
                            try {
                                explanation = vm.explainVideoSegment(segment)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                failure = error.message ?: "讲解生成失败，请重试。"
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text("生成摘要与讲解") }
                }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                failure?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                explanation?.let { result -> item {
                    Text("AI 摘要", style = MaterialTheme.typography.titleMedium)
                    Text(result.summary)
                    Text("AI 讲解", style = MaterialTheme.typography.titleMedium)
                    Text(result.explanation)
                    Text("字幕依据", style = MaterialTheme.typography.titleSmall)
                    Text("「${result.quote}」")
                    VideoReadAloud(result.explanation)
                } }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WrappingStudyActions(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(content = content)
}

@Composable
private fun VideoReadAloud(text: String) {
    val context = LocalContext.current.applicationContext
    var engine by remember { mutableStateOf<TextToSpeech?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    DisposableEffect(context) {
        val main = Handler(Looper.getMainLooper())
        lateinit var speaker: TextToSpeech
        var disposed = false
        speaker = TextToSpeech(context) { init ->
            main.post {
                if (disposed) return@post
                val voice = if (init == TextToSpeech.SUCCESS) speaker.voices.orEmpty().filter {
                    it.locale.language == Locale.CHINESE.language && !it.isNetworkConnectionRequired &&
                        "notInstalled" !in it.features.orEmpty()
                }.maxByOrNull { it.quality } else null
                if (voice != null && speaker.setVoice(voice) == TextToSpeech.SUCCESS) engine = speaker
                else status = "设备上暂无可用的离线中文语音。"
            }
        }
        onDispose {
            disposed = true
            speaker.stop()
            speaker.shutdown()
        }
    }
    Row {
        StudyTextButton(enabled = engine != null, onClick = {
            if (engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "video-explanation") == TextToSpeech.ERROR) {
                status = "朗读失败，仍可阅读讲解文字。"
            }
        }) { Text("朗读讲解") }
        StudyTextButton(enabled = engine != null, onClick = { engine?.stop() }) { Text("停止朗读") }
    }
    status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

private fun VideoStudySegment.timeRange() = "${videoTime(startMs)}–${videoTime(endMs)}"

private fun videoTime(millis: Long): String {
    val seconds = millis / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
