package com.example.studyflow

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun TutoringDialog(vm: StudyModel, material: Material, initialSessionId: String? = null,
                            target: TutoringTarget? = null, introduction: String = "", close: () -> Unit) {
    val question = target?.initialQuestion?.takeIf { it.isNotBlank() }
        ?: target?.topicId?.let(TongjiCatalog::find)?.title
        ?: material.knowledge.ifBlank { material.title }
    val matching = run {
        val topicId = target?.topicId?.ifBlank { material.knowledgeId } ?: material.knowledgeId
        val planSessionId = target?.planSessionId.orEmpty()
        vm.data.tutoring.lastOrNull { !it.finished && it.purpose == (target?.purpose ?: "study") &&
            it.matchesContext(material.id, topicId, planSessionId) &&
            (topicId.isNotBlank() || Review.key(it.question) == Review.key(question)) }
            ?: vm.data.tutoring.lastOrNull {
                target?.purpose != "review" && it.materialId == material.id && (topicId.isBlank() || it.topicId == topicId) &&
                    LearningProgress.mastered(vm.data, it.courseId, topicId)
            }
    }
    var active by rememberSaveable(material.id, initialSessionId, target?.topicId, target?.planSessionId, question) {
        mutableStateOf(initialSessionId ?: matching?.id)
    }
    val session = vm.demoTutoringSession?.takeIf { it.id == active }
        ?: vm.data.tutoring.firstOrNull { it.id == active }
    LaunchedEffect(session?.id, session?.planSessionId, target?.planSessionId) {
        session?.let { active ->
            if (target != null && !active.localDemo && active.finished && LearningProgress.validSession(vm.data, active))
                vm.completePlanFromExistingMastery(active, target.planSessionId, target.topicId)
        }
    }
    val outstanding = vm.data.tutoring.firstOrNull { it.review != null && !it.finished }
    if (session != null) {
        TutoringSessionPanel(vm, session, outstanding, close = close, restart = {
            if (session.localDemo) vm.restartOfflineTutoringDemo()
            else vm.startTutoring(session.materialId, session.question,
                planSessionId = target?.planSessionId.orEmpty(), topicId = target?.topicId ?: session.topicId) { active = it }
        })
        return
    }

    TeachingChatPage(question, close, turnKey = material.id to question, sourceText = material.text,
        composer = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TutoringStatus(vm)
                StudyButton(modifier = Modifier.fillMaxWidth(),
                    enabled = vm.busy.isBlank() && question.isNotBlank() && material.text.isNotBlank(), onClick = {
                        vm.startTutoring(material.id, question,
                            planSessionId = target?.planSessionId.orEmpty(),
                            topicId = target?.topicId ?: material.knowledgeId) { active = it }
                    }) { Text("开始学习") }
            }
        }) {
        if (outstanding != null) item {
            StudyInfoCard(Modifier.fillMaxWidth(), onClick = { active = outstanding.id }) {
                Text("继续待完成的答案讲解", style = MaterialTheme.typography.titleMedium)
                Text("完成错因、考点和同类题复盘", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            TutoringBubble(false) { OriginalText(question, style = MaterialTheme.typography.bodyLarge) }
        }
        item {
            TutoringBubble(true) {
                if (introduction.isNotBlank()) OriginalText(introduction, style = MaterialTheme.typography.bodyLarge)
                Text("从这个知识点开始，逐步讲解并通过选项检查理解。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TutoringSessionPanel(vm: StudyModel, session: TutoringSession, outstanding: TutoringSession?, close: () -> Unit,
                                 restart: () -> Unit) {
    val prompt = session.prompts.getOrNull(session.responses.size)
    val hint = session.responses.size in session.hintedPrompts
    val review = session.review
    val verificationStarted = session.verificationStartIndex >= 0
    val verificationStep = if (verificationStarted) session.responses.size - session.verificationStartIndex else -1
    val reduceMotion = LocalVisualPolicy.current?.reduceMotion ?: false
    val finalBoardStep = prompt?.steps?.lastIndex ?: -1
    val visibleBoardStep = if (reduceMotion) finalBoardStep else session.boardStepIndex
    var selected by rememberSaveable(session.id, session.responses.size) { mutableStateOf(emptySet<Int>()) }
    var confirmD by remember(session.id) { mutableStateOf(false) }
    val canReveal = session.canReviewAnswer && outstanding == null && vm.busy.isBlank()
    val material = vm.data.materials.firstOrNull { it.id == session.materialId }

    if (session.preparing) {
        TeachingChatPage(session.topic.ifBlank { "学习" }, close,
            turnKey = "${session.id}-preparing",
            sourceText = session.source,
            composer = { TutoringStatus(vm) }) {
            item { TutoringBubble(true) {
                Text("学习会话已打开", style = MaterialTheme.typography.titleMedium)
                Text(vm.tutoringStreamText.ifBlank { "正在准备第一轮教学内容，准备完成后会直接显示在这里。你可以离开页面，稍后回来继续。" },
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } }
        }
        return
    }

    if (session.prompts.isEmpty() && session.review == null && !session.finished) {
        TeachingChatPage(session.topic.ifBlank { "学习" }, close,
            turnKey = "${session.id}-preparation-failed",
            sourceText = session.source,
            composer = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    TutoringStatus(vm)
                    StudyButton(modifier = Modifier.fillMaxWidth(), enabled = vm.busy.isBlank(),
                        onClick = { vm.retryTutoringPreparation(session) }) { Text("重新准备学习内容") }
                }
            }) {
            item { TutoringBubble(true) {
                Text("学习会话已保存", style = MaterialTheme.typography.titleMedium)
                Text("准备内容时遇到问题。再次准备会继续使用当前学习模式和会话。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } }
        }
        return
    }

    LaunchedEffect(session.id, session.responses.size, prompt?.options) {
        if (review == null && session.verificationStartIndex < 0 && prompt != null && prompt.options.isEmpty() &&
            vm.busy.isBlank() && vm.canPrepareTutoringStage(session.id, "choices"))
            vm.ensureTutoringChoices(session)
    }
    LaunchedEffect(session.id, session.responses.size, hint, visibleBoardStep) {
        if (!verificationStarted && !hint && prompt != null && prompt.hint.isNotBlank() && prompt.options.isNotEmpty() &&
            visibleBoardStep >= prompt.steps.lastIndex && vm.busy.isBlank() && vm.autoHintFor(session))
            vm.showTutoringHint(session)
    }
    LaunchedEffect(session.id, prompt?.text, session.boardStepIndex, session.boardPaused, session.boardAutoAdvance, session.boardDelayMs, vm.busy, reduceMotion) {
        val steps = prompt?.steps.orEmpty()
        if (!reduceMotion && !session.finished && session.boardAutoAdvance && !session.boardPaused &&
            vm.busy.isBlank() && session.boardStepIndex < steps.lastIndex) {
            delay(session.boardDelayMs.toLong())
            vm.setBoardStep(session, session.boardStepIndex + 1)
        }
    }
    LaunchedEffect(session.id, session.responses.size, session.verificationStartIndex, session.finished, session.review, vm.busy) {
        if (!session.finished && session.verificationStartIndex < 0 && (prompt == null || review != null) &&
            vm.busy.isBlank() && vm.canPrepareTutoringStage(session.id, "verification"))
            vm.ensureTutoringVerification(session)
        if (!session.finished && session.verificationStartIndex >= 0 && session.responses.size - session.verificationStartIndex >= 3 &&
            vm.busy.isBlank() && vm.canPrepareTutoringStage(session.id, "finish"))
            vm.finishTutoring(session, session.responses.takeLast(3).map(TutoringResponse::answer))
    }

    TeachingChatPage(session.topic.ifBlank { "学习" }, close,
        turnKey = "${session.id}-${session.responses.size}-${session.finished}-${session.review != null}",
        sourceText = session.source,
        composer = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TutoringStatus(vm)
                when {
                    session.finished -> StudyButton(modifier = Modifier.fillMaxWidth(), onClick = close) { Text("完成") }
                    prompt != null && visibleBoardStep >= prompt.steps.lastIndex &&
                        prompt.options.isNotEmpty() && (review == null || verificationStarted) -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!verificationStarted && !hint && prompt.hint.isNotBlank())
                                StudyTextButton(enabled = vm.busy.isBlank(), onClick = { vm.showTutoringHint(session) }) { Text("给点提示") }
                            if (!verificationStarted) StudyTextButton(enabled = vm.busy.isBlank(), onClick = {
                                vm.submitTutoring(session, "", fromHint = hint, skip = true)
                            }) { Text("先跳过") }
                            if (!verificationStarted && session.canReviewAnswer)
                                StudyTextButton(enabled = canReveal, onClick = { confirmD = true }) { Text("看讲解") }
                        }
                        ChoiceSelector(prompt.options, selected, enabled = vm.busy.isBlank(), multi = prompt.interactionType == "multi",
                            onSelection = { selected = it })
                        StudyButton(modifier = Modifier.fillMaxWidth(), enabled = selected.isNotEmpty() && vm.busy.isBlank(), onClick = {
                            val answer = selected.sorted().joinToString("、") { prompt.options[it] }
                            vm.submitTutoring(session, answer, hint)
                        }) { Text(if (verificationStarted) "确认答案" else "确认选择") }
                    }
                    prompt != null && prompt.options.isEmpty() && vm.canPrepareTutoringStage(session.id, "choices").not() -> {
                        StudyButton(enabled = vm.busy.isBlank(), onClick = { vm.retryTutoringStage(session, "choices") }) {
                            Text("重新准备选项")
                        }
                    }
                    prompt == null && !session.finished && vm.canPrepareTutoringStage(session.id, "verification").not() -> {
                        StudyButton(enabled = vm.busy.isBlank(), onClick = { vm.retryTutoringStage(session, "verification") }) {
                            Text("重新准备掌握检验")
                        }
                    }
                    session.verificationStartIndex >= 0 && session.responses.size - session.verificationStartIndex >= 3 &&
                        !vm.canPrepareTutoringStage(session.id, "finish") -> {
                        StudyButton(enabled = vm.busy.isBlank(), onClick = { vm.retryTutoringStage(session, "finish") }) {
                            Text("重新核对掌握结果")
                        }
                    }
                    else -> Text(if (vm.busy.isNotBlank()) vm.busy else "正在准备掌握检验题…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (prompt != null && !session.finished && prompt.steps.size > 1 && !reduceMotion) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyTextButton(enabled = session.boardStepIndex > 0, onClick = {
                            vm.setBoardStep(session, session.boardStepIndex - 1)
                        }) { Text("上一步") }
                        StudyTextButton(enabled = vm.busy.isBlank(), onClick = {
                            vm.setBoardAutoAdvance(session, !session.boardAutoAdvance)
                        }) { Text(if (session.boardAutoAdvance) "读完再继续" else "自动播放") }
                        StudyTextButton(enabled = !session.boardAutoAdvance && session.boardStepIndex < prompt.steps.lastIndex,
                            onClick = { vm.setBoardStep(session, session.boardStepIndex + 1) }) { Text("下一步") }
                        Text("${session.boardStepIndex + 1} / ${prompt.steps.size}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (session.boardAutoAdvance) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("讲解速度 ${"%.1f".format(session.boardDelayMs / 1000f)} 秒/步",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        StudyTextButton(enabled = session.boardDelayMs < 4000, onClick = { vm.setBoardDelay(session, 300) }) { Text("慢") }
                        StudyTextButton(enabled = session.boardDelayMs > 500, onClick = { vm.setBoardDelay(session, -300) }) { Text("快") }
                    }
                }
            }
        }) {
        if (material != null && vm.learningImage(material.id) != null) item {
            TutoringBubble(true) { MaterialImageEvidence(material, vm) }
        }
        if (vm.busy.isNotBlank() && vm.tutoringStreamText.isNotBlank()) item {
            TutoringBubble(true) { OriginalText(vm.tutoringStreamText, style = MaterialTheme.typography.bodyLarge) }
        }
        session.responses.forEachIndexed { index, answer ->
            item {
                session.prompts.getOrNull(index)?.let { previous ->
                    TutoringBubble(true) {
                        if (session.verificationStartIndex >= 0 && index >= session.verificationStartIndex)
                            Text("掌握检验 · ${index - session.verificationStartIndex + 1} / 3",
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        OriginalText(previous.text, style = MaterialTheme.typography.bodyLarge)
                        TeachingFigure(previous.visual)
                    }
                    if (index in session.hintedPrompts && previous.hint.isNotBlank())
                        TutoringBubble(true) { OriginalText(previous.hint, style = MaterialTheme.typography.bodyLarge) }
                }
            }
            item { TutoringBubble(false) { OriginalText(answer.answer.ifBlank { "先跳过这一题。" }, style = MaterialTheme.typography.bodyLarge) } }
            item { TutoringBubble(true) {
                answer.steps.forEach { step ->
                    OriginalText(step.text, style = MaterialTheme.typography.bodyLarge)
                    if (step.formula.isNotBlank()) OriginalText(step.formula, style = MaterialTheme.typography.bodyLarge)
                    TeachingFigure(step.visual)
                }
                if (answer.steps.isEmpty()) {
                    OriginalText(answer.feedback, style = MaterialTheme.typography.bodyLarge)
                    TeachingFigure(answer.visual)
                }
                if (answer.quote.isNotBlank()) SourceQuote(answer.quote)
            } }
        }
        if (review != null) item {
            TutoringBubble(true) {
                review.steps.forEach { step ->
                    OriginalText(step.text, style = MaterialTheme.typography.bodyLarge)
                    if (step.formula.isNotBlank()) OriginalText(step.formula, style = MaterialTheme.typography.bodyLarge)
                    TeachingFigure(step.visual)
                }
                if (review.steps.isEmpty()) {
                    OriginalText(review.answer, style = MaterialTheme.typography.bodyLarge)
                    TeachingFigure(review.visual)
                }
                OriginalText(review.keyPoint, style = MaterialTheme.typography.bodyLarge)
                SourceQuote(review.quote)
            }
        }
        if (!session.finished && prompt != null && (review == null || verificationStarted)) {
            item {
                TutoringBubble(true) {
                    if (verificationStarted) Text("掌握检验 · ${(verificationStep + 1).coerceIn(1, 3)} / 3",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    prompt.steps.take(visibleBoardStep + 1).forEach { step ->
                        OriginalText(step.text, style = MaterialTheme.typography.bodyLarge)
                        if (step.formula.isNotBlank()) OriginalText(step.formula, style = MaterialTheme.typography.bodyLarge)
                        TeachingFigure(step.visual)
                    }
                    if (visibleBoardStep >= prompt.steps.lastIndex) {
                        OriginalText(prompt.text, style = MaterialTheme.typography.bodyLarge)
                        TeachingFigure(prompt.visual)
                    }
                }
            }
            if (hint && prompt.hint.isNotBlank()) item {
                TutoringBubble(true) { OriginalText(prompt.hint, style = MaterialTheme.typography.bodyLarge) }
            }
        }
        if (session.finished) item {
            val passed = session.resultVerdict == "supported"
            TutoringBubble(true) {
                val result = when {
                    passed && !session.independentChecksPassed -> "三项检验都通过了，但本次学习使用过提示，还需要独立验证。"
                    passed -> "三项检验都通过了，这个知识点已记录为掌握。"
                    session.resultVerdict == "uncertain" -> "目前还没有足够证据确认掌握情况，可以换个例子继续学习。"
                    else -> "这次检验发现了还需要巩固的地方，我们换个例子再学一遍。"
                }
                Text(result, style = MaterialTheme.typography.bodyLarge)
                if (session.methodSummary.isNotBlank()) OriginalText(session.methodSummary)
                if (!session.localDemo) StudyTextButton(onClick = { vm.bookmarkTutoring(session.id) }) {
                    Text(if (session.bookmarked) "取消收藏" else "收藏方法归纳")
                }
            }
            if (!passed) StudyButton(modifier = Modifier.fillMaxWidth(), enabled = vm.busy.isBlank(), onClick = restart) {
                Text("换个例子继续学习")
            }
        }
    }
    if (confirmD) AlertDialog(onDismissRequest = { confirmD = false }, title = { Text("看答案讲解？") },
        text = { Text("讲解后，我们会一起回顾错因、关键考点，并独立完成一道同类题。") },
        confirmButton = { StudyTextButton(enabled = canReveal, onClick = {
            confirmD = false
            vm.revealHomeworkReview(session)
        }) { Text("看讲解") } }, dismissButton = { StudyTextButton(onClick = { confirmD = false }) { Text("继续尝试") } })
}

@Composable
internal fun ChoiceSelector(options: List<String>, selected: Set<Int>, enabled: Boolean, multi: Boolean,
                            onSelection: (Set<Int>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { index, option ->
            val checked = index in selected
            Surface(
                modifier = Modifier.fillMaxWidth().clickable(enabled) {
                    onSelection(if (multi) {
                        if (checked) selected - index else selected + index
                    } else setOf(index))
                },
                shape = MaterialTheme.shapes.large,
                color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = androidx.compose.foundation.BorderStroke(1.dp,
                    if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (multi) Checkbox(checked, null, enabled = enabled)
                    else RadioButton(checked, null, enabled = enabled)
                    OriginalText(option, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
internal fun TeachingChatPage(
    title: String, close: () -> Unit, turnKey: Any?, sourceText: String = "",
    composer: @Composable () -> Unit,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    var viewingSource by rememberSaveable(title) { mutableStateOf(false) }
    val reduceMotion = LocalVisualPolicy.current?.reduceMotion ?: false
    LaunchedEffect(turnKey) {
        androidx.compose.runtime.withFrameNanos { }
        val count = state.layoutInfo.totalItemsCount
        if (count > 0) {
            if (reduceMotion) state.scrollToItem(count - 1) else state.animateScrollToItem(count - 1)
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = close, properties = androidx.compose.ui.window.DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    StudyTextButton(onClick = close) { Text("返回") }
                    Text(title, Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium)
                    if (sourceText.isNotBlank()) StudyTextButton(onClick = { viewingSource = true }) { Text("原文出处") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                androidx.compose.foundation.lazy.LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(), state = state,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
                Surface(tonalElevation = 2.dp) { composer() }
            }
        }
        if (viewingSource) AlertDialog(onDismissRequest = { viewingSource = false },
            title = { Text("原文出处") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OriginalText(sourceText, style = MaterialTheme.typography.bodyLarge)
                }
            },
            confirmButton = { StudyTextButton(onClick = { viewingSource = false }) { Text("返回对话") } })
    }
}

@Composable
internal fun TutoringBubble(isAi: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isAi) Arrangement.Start else Arrangement.End) {
        Surface(
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(if (isAi) .94f else .84f),
            shape = MaterialTheme.shapes.medium,
            color = if (isAi) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primaryContainer
        ) {
            Column(Modifier.padding(if (isAi) 4.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

@Composable
internal fun MaterialImageEvidence(material: Material, vm: StudyModel) {
    val images = remember(material.id, material.media) {
        listOfNotNull(vm.learningImage(material.id))
    }
    val bitmaps by produceState<List<Bitmap>>(emptyList(), images.map { it.path to it.lastModified() }) {
        value = withContext(Dispatchers.IO) {
            images.mapNotNull { file ->
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.path, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
                    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                }.getOrNull()
            }
        }
    }
    var preview by remember(material.id) { mutableStateOf(false) }
    if (preview) ImagePreview(images.firstOrNull()) { preview = false }
    bitmaps.forEachIndexed { index, bitmap ->
        Image(bitmap.asImageBitmap(), "${material.title} 的材料图片 ${index + 1}",
            Modifier.fillMaxWidth().heightIn(max = 320.dp).clickable { preview = true }, contentScale = ContentScale.Fit)
    }
}

@Composable
private fun SourceQuote(quote: String) {
    Text("原文依据 ·「$quote」", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TutoringStatus(vm: StudyModel) {
    if (vm.busy.isNotBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
    vm.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
