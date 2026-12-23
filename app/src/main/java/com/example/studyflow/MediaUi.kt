package com.example.studyflow

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.media.MediaPlayer
import android.media.MediaRecorder
import androidx.activity.ComponentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun InkDialog(vm: StudyModel, close: () -> Unit) {
    var strokes by remember { mutableStateOf(listOf<List<Offset>>()) }
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.95f).fillMaxHeight(.85f), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("写下你的思路", style = MaterialTheme.typography.titleLarge)
                Text("原图先存本机，识别文字前另行确认。", style = MaterialTheme.typography.bodySmall)
                Canvas(Modifier.fillMaxWidth().weight(1f).background(Color.White).border(1.dp, Color.LightGray)
                    .semantics { contentDescription = "手写画布" }
                    .onSizeChanged { size = it }.pointerInput(Unit) {
                        detectDragGestures(onDragStart = { start -> strokes = strokes + listOf(listOf(start)) }, onDrag = { change, _ ->
                            change.consume(); if (strokes.isNotEmpty()) strokes = strokes.dropLast(1) + listOf(strokes.last() + change.position)
                        })
                    }) {
                    strokes.forEach { line ->
                        if (line.size == 1) drawCircle(Color(0xFF202922), 2.5f, line[0])
                        line.zipWithNext().forEach { (a, b) -> drawLine(Color(0xFF202922), a, b, 5f, StrokeCap.Round) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StudyTextButton(enabled = strokes.isNotEmpty(), onClick = { strokes = strokes.dropLast(1) }) { Text("撤销一笔") }
                    StudyTextButton(onClick = { strokes = emptyList() }) { Text("清空") }
                    StudyTextButton(onClick = close) { Text("取消") }
                    StudyButton(enabled = strokes.isNotEmpty(), onClick = {
                        val bitmap = Bitmap.createBitmap(size.width.coerceAtLeast(1), size.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        val canvas = AndroidCanvas(bitmap); canvas.drawColor(android.graphics.Color.WHITE)
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(32, 41, 34); strokeWidth = 5f; strokeCap = Paint.Cap.ROUND }
                        strokes.forEach { line ->
                            if (line.size == 1) canvas.drawCircle(line[0].x, line[0].y, 2.5f, paint)
                            line.zipWithNext().forEach { (a, b) -> canvas.drawLine(a.x, a.y, b.x, b.y, paint) }
                        }
                        vm.saveInk(bitmap); close()
                    }) { Text("保存") }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
private class AudioCapture(private val file: File) {
    private var recorder: MediaRecorder? = null
    fun start() {
        val r = MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96000); r.setAudioSamplingRate(44100)
            r.setOutputFile(file.path); r.setMaxDuration(300000); r.setMaxFileSize(25L * 1024 * 1024)
            r.prepare(); r.start(); recorder = r
        } catch (e: Exception) { r.release(); file.delete(); throw e }
    }
    fun finish(): File? {
        val r = recorder ?: return null
        recorder = null
        var valid = true
        try { r.stop() } catch (_: Exception) { valid = false } finally { r.release() }
        if (!valid || file.length() == 0L) { file.delete(); return null }
        return file
    }
}

@Composable
fun AudioDialog(vm: StudyModel, close: () -> Unit) {
    val context = LocalContext.current
    val capture = remember { AudioCapture(File(vm.mediaDir, "${newId()}.m4a")) }
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    fun finish() {
        val file = capture.finish()
        recording = false
        if (file != null) vm.acceptAudio(file)
        close()
    }
    DisposableEffect(Unit) {
        val lifecycle = (context as ComponentActivity).lifecycle
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) finish() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); capture.finish()?.let(vm::acceptAudio) }
    }
    LaunchedEffect(recording) {
        while (recording) { delay(1000); seconds++; if (seconds >= 300) { finish(); break } }
    }
    AlertDialog(onDismissRequest = { finish() }, title = { Text("本地录音") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", style = MaterialTheme.typography.displaySmall)
            Text(if (vm.syncOriginals) "最长 5 分钟。保存后随学习记录同步。离开应用或关闭窗口会停止录音。"
                else "最长 5 分钟。录音保存在本机。离开应用或关闭窗口会停止录音。")
            if (recording) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = {
        StudyButton(onClick = {
            if (recording) finish() else try { capture.start(); recording = true }
            catch (_: Exception) { vm.inform("无法开始录音，请检查麦克风权限或是否被其他应用占用。") }
        }) { Text(if (recording) "停止并保存" else "开始录音") }
    }, dismissButton = { StudyTextButton(onClick = { finish() }) { Text("关闭") } })
}

@Composable
fun MediaItem(a: Attachment, vm: StudyModel, onRecognize: () -> Unit, onRemove: () -> Unit) {
    var preview by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val context = LocalContext.current
    val available = remember(a.file, vm.downloadedOriginal) { vm.mediaFile(a.file)?.isFile == true }
    DisposableEffect(Unit) { onDispose { player?.release() } }
    Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium).padding(12.dp)) {
        Text(a.name, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            if (!available && a.checksum.isNotBlank()) {
                StudyTextButton(enabled = vm.busy.isBlank(), onClick = { vm.downloadOriginal(a) }) { Text("下载原始素材") }
            } else if (a.type == "document") {
                StudyTextButton(enabled = available, onClick = {
                    try {
                        val file = vm.mediaFile(a.file) ?: error("文件不存在")
                        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "application/octet-stream"
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, mime)
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    } catch (_: Exception) { vm.inform("此设备没有可打开该文件的应用。") }
                }) { Text("打开原文件") }
                if (a.file.endsWith(".pdf")) StudyTextButton(enabled = available && vm.busy.isBlank(), onClick = {
                    vm.material?.let { vm.recognizePdf(it.id, a) }
                }) { Text("逐页识别") }
            } else if (a.type == "audio") StudyTextButton(enabled = available, onClick = {
                if (playing) { player?.pause(); playing = false } else try {
                    val p = player ?: MediaPlayer().also { p ->
                        player = p; p.setDataSource(vm.mediaFile(a.file)?.path ?: error("素材不存在")); p.prepare()
                        p.setOnCompletionListener { playing = false }; p.setOnErrorListener { _, _, _ -> playing = false; vm.inform("录音无法播放。"); true }
                    }
                    p.start(); playing = true
                } catch (_: Exception) { player?.release(); player = null; playing = false; vm.inform("录音无法播放，请确认素材仍存在。") }
            }) { Text(if (playing) "暂停" else "播放录音") }
            else {
                StudyTextButton(enabled = available, onClick = { preview = true }) { Text("查看原图") }
                StudyTextButton(enabled = available && vm.busy.isBlank(), onClick = onRecognize) { Text("识别文字") }
            }
            StudyTextButton(enabled = vm.busy.isBlank(), onClick = { remove = true }) { Text("移除素材") }
            if (a.type == "audio" && available && vm.account != null)
                StudyTextButton(enabled = vm.busy.isBlank(), onClick = onRecognize) { Text("转写录音") }
        }
        Text(when {
            a.checksum.isNotBlank() && available -> "已同步 · 已保存在本机"
            a.checksum.isNotBlank() -> "已同步 · 可按需下载"
            available -> "保存在此设备"
            else -> "此设备没有原始文件"
        }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (remove) AlertDialog(onDismissRequest = { remove = false }, title = { Text("移除原始素材？") }, text = {
        Text(if (a.checksum.isBlank()) "将删除本机原始文件。已有识别文字和学习记录保留。"
            else "将从学习材料中移除此素材，并同步到其他设备。已有识别文字和学习记录保留。")
    }, confirmButton = { StudyTextButton(onClick = { player?.release(); player = null; playing = false; remove = false; onRemove() }) { Text("确认移除") } }, dismissButton = { StudyTextButton(onClick = { remove = false }) { Text("取消") } })
    if (preview) ImagePreview(vm.mediaFile(a.file)) { preview = false }
}

@Composable
internal fun SpeechReviewDialog(
    speech: SpeechDraft, vm: StudyModel, onAsk: (String) -> Unit, onAnswer: (LearningCard, String) -> Unit
) {
    val edits = remember(speech) { mutableStateListOf(*speech.segments.map { it.text }.toTypedArray()) }
    val text = edits.joinToString("\n") { it.trim() }.trim()
    val canAsk = text.isNotBlank() && text.length <= 1000 &&
        vm.data.materials.any { it.id == speech.materialId && it.text.isNotBlank() }
    var player by remember(speech) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(speech) { mutableIntStateOf(-1) }
    var choosingTask by remember(speech) { mutableStateOf(false) }
    val cards = vm.data.cards.filter { it.materialId == speech.materialId && !it.revoked }
    val lifecycle = (LocalContext.current as ComponentActivity).lifecycle
    DisposableEffect(speech, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player?.pause()
                playing = -1
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player?.release()
        }
    }
    fun time(ms: Long) = "${ms / 60_000}:${(ms / 1000 % 60).toString().padStart(2, '0')}"
    LaunchedEffect(playing) {
        val segment = speech.segments.getOrNull(playing) ?: return@LaunchedEffect
        val active = player ?: return@LaunchedEffect
        while (active.isPlaying && active.currentPosition < segment.end) delay(75)
        if (active.isPlaying) active.pause()
        playing = -1
    }
    fun play(index: Int) {
        try {
            if (playing == index) {
                player?.pause()
                playing = -1
                return
            }
            val active = player ?: MediaPlayer().also {
                player = it
                it.setDataSource(checkNotNull(vm.mediaFile(speech.file)).path)
                it.prepare()
            }
            active.seekTo(speech.segments[index].start, MediaPlayer.SEEK_CLOSEST)
            active.start()
            playing = index
        } catch (_: Exception) {
            player?.release()
            player = null
            playing = -1
            vm.inform("原录音无法播放。")
        }
    }
    AlertDialog(onDismissRequest = vm::dismissSpeechDraft, title = { Text("校对录音转写") }, text = {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("可以对照录音修正文字。")
            speech.segments.forEachIndexed { index, segment ->
                val range = "${time(segment.start)}–${time(segment.end)}"
                StudyTextButton(onClick = { play(index) }) { Text(if (playing == index) "暂停 $range" else "播放 $range") }
                OutlinedTextField(edits[index], { edits[index] = it.take(TextCapacity.MATERIAL) }, label = { Text("校对文字 $range") },
                    modifier = Modifier.fillMaxWidth(), minLines = 2)
            }
            StudyTextButton(onClick = { onAsk(text.trim()) }, enabled = canAsk) { Text("用校对文字提问") }
            if (cards.isNotEmpty()) {
                StudyTextButton(onClick = { choosingTask = !choosingTask }, enabled = text.isNotBlank() && text.length <= 6000) {
                    Text(if (choosingTask) "收起学习任务" else "用校对文字作答")
                }
                if (choosingTask) cards.asReversed().forEach { card ->
                    StudyTextButton(onClick = { onAnswer(card, text) }, enabled = text.isNotBlank() && text.length <= 6000) {
                        Text(card.task)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = {
        val verified = speech.segments.zip(edits).filter { (_, edited) -> edited.isNotBlank() }.joinToString("\n\n") { (segment, edited) ->
            "[${time(segment.start)}–${time(segment.end)}] ${edited.trim()}"
        }
        vm.saveSpeechTranscript(verified)
    }, enabled = text.isNotBlank() && vm.busy.isBlank()) {
        Text("加入材料")
    } }, dismissButton = { TextButton(onClick = vm::dismissSpeechDraft) { Text("取消") } })
}

@Composable private fun ImagePreview(file: File?, close: () -> Unit) {
    val bitmap by produceState<Bitmap?>(null, file?.path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val path = file?.path ?: return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(path, bounds)
                var sample = 1; while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1800) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull()
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.95f).fillMaxHeight(.85f), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("本机原始素材", style = MaterialTheme.typography.titleLarge)
                bitmap?.let { Image(it.asImageBitmap(), "原始学习素材", Modifier.fillMaxWidth().weight(1f)) }
                    ?: Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text("图片加载中；若持续无法显示，请重新选择图片。") }
                StudyTextButton(onClick = close) { Text("关闭") }
            }
        }
    }
}
