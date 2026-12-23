package com.example.studyflow

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate

@Composable
internal fun CourseKnowledgeGraph(vm: StudyModel, courseId: String, close: () -> Unit, openCourse: (String) -> Unit) {
    val links = remember(vm.data, courseId) { KnowledgeCatalog.related(vm.data, courseId) }
    val uri = LocalUriHandler.current
    var selected by remember(courseId) { mutableStateOf<SeedTopic?>(null) }
    StudyPanel("知识点关联", close) {
        if (links.isEmpty()) item { Text("给材料关联知识点后，可在此查看关系。") }
        items(links, key = RelatedKnowledge::name) { node ->
            ElevatedCard {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(node.name, style = MaterialTheme.typography.titleMedium)
                    node.shared.groupBy(Topic::courseId).forEach { (id, topics) ->
                        val name = vm.data.courses.firstOrNull { it.id == id }?.name ?: return@forEach
                        StudyTextButton(onClick = { openCourse(id) }) {
                            Text("共享于 $name · ${topics.joinToString("、", transform = Topic::name)}")
                        }
                    }
                    if (node.prerequisites.isNotEmpty()) Text("前置知识点", style = MaterialTheme.typography.labelMedium)
                    node.prerequisites.forEach { topic -> StudyTextButton(onClick = { selected = topic }) { Text(topic.name) } }
                    if (node.next.isNotEmpty()) Text("可接着学", style = MaterialTheme.typography.labelMedium)
                    node.next.forEach { topic -> StudyTextButton(onClick = { selected = topic }) { Text(topic.name) } }
                    if (node.related.isNotEmpty()) Text("已确认关联 · ${node.related.joinToString("、")}")
                    node.seed?.let { seed ->
                        StudyTextButton(onClick = { selected = seed }) { Text("查看公开讲解和来源") }
                    }
                    if (node.shared.isEmpty() && node.seed == null) Text("其他课程暂无同名知识点。")
                }
            }
        }
    }
    selected?.let { topic ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(topic.name) }, text = { Text(topic.lesson) },
            confirmButton = { StudyTextButton(onClick = { uri.openUri(topic.reference) }) { Text("查看来源") } },
            dismissButton = { StudyTextButton(onClick = { selected = null }) { Text("关闭") } })
    }
}

@Composable
internal fun SeedLearning(vm: StudyModel, close: () -> Unit, initialPack: SeedPack? = null) {
    var chosenPack by rememberSaveable(initialPack?.id) { mutableStateOf(initialPack?.id) }
    var settingUp by rememberSaveable(initialPack?.id) { mutableStateOf(false) }
    var removing by remember { mutableStateOf<SeedPack?>(null) }
    val pack = KnowledgeCatalog.packs.firstOrNull { it.id == chosenPack }
    val plan = pack?.let { selected -> vm.data.plans.firstOrNull { it.id == selected.courseId } }
    val installed = vm.data.courses.firstOrNull { it.id == pack?.courseId }?.seedVersion ?: 0
    if (pack == null) {
        StudyPanel("零资料启动", close) {
            items(KnowledgeCatalog.packs, key = SeedPack::id) { available ->
                ElevatedCard(onClick = { chosenPack = available.id }) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(available.title, style = MaterialTheme.typography.titleMedium)
                        Text(available.topics.joinToString("、", transform = SeedTopic::name))
                        val imported = vm.data.courses.any { it.id == available.courseId && it.seedVersion > 0 }
                        Text("${available.publisher} · 第 ${available.version} 版${if (imported) " · 已导入" else ""}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        return
    }

    fun back() {
        if (initialPack != null) close() else chosenPack = null
    }
    if (settingUp) {
        SeedPlanSetup(vm, pack, plan, close = { settingUp = false })
    } else if (plan != null && installed > 0) {
        SeedToday(vm, pack, plan, close = ::back, edit = { settingUp = true }, remove = { removing = pack })
    } else {
        val uri = LocalUriHandler.current
        StudyPanel(pack.title, ::back) {
            item {
                Text("公开知识小样 · ${pack.publisher} · 第 ${pack.version} 版")
                StudyButton(onClick = { settingUp = true }) { Text("按目标开始学习") }
                if (installed != pack.version) StudyTextButton(onClick = { vm.importSeedPack(pack) }) {
                    Text(if (installed > 0) "导入新版种子包" else "仅导入种子包")
                }
                if (installed > 0) StudyTextButton(onClick = { removing = pack }) { Text("移除种子包") }
            }
            items(pack.topics, key = SeedTopic::id) { topic ->
                ElevatedCard {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(topic.name, style = MaterialTheme.typography.titleMedium)
                        Text(topic.simpler)
                        StudyTextButton(onClick = { uri.openUri(topic.reference) }) { Text("查看出处") }
                    }
                }
            }
        }
    }
    removing?.let { target ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("移除${target.title}的种子包？") },
            text = { Text("会删除未修改的示例材料。已编辑的材料、笔记、作答和复习记录会继续保留。") },
            confirmButton = { StudyTextButton(onClick = { vm.removeSeedPack(target); removing = null }) { Text("确认移除") } },
            dismissButton = { StudyTextButton(onClick = { removing = null }) { Text("取消") } })
    }
}

@Composable
private fun SeedPlanSetup(vm: StudyModel, pack: SeedPack, plan: StudyPlan?, close: () -> Unit) {
    val today = LocalDate.now()
    var goal by rememberSaveable { mutableStateOf(plan?.goal.orEmpty()) }
    var level by rememberSaveable { mutableIntStateOf(plan?.seedLevel ?: 0) }
    var depth by rememberSaveable { mutableIntStateOf(plan?.seedDepth ?: 0) }
    var minutes by rememberSaveable { mutableStateOf((plan?.minutes ?: 25).toString()) }
    var deadline by rememberSaveable {
        val existing = plan?.let { LocalDate.ofEpochDay(it.start + it.days - 1) }
        mutableStateOf((existing?.takeIf { it >= today } ?: today.plusDays(6)).toString())
    }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var diagnostic by rememberSaveable { mutableStateOf(false) }
    var choices by rememberSaveable { mutableStateOf(IntArray(pack.topics.size) { -1 }) }
    val minutesValue = minutes.toIntOrNull()
    val date = runCatching { LocalDate.parse(deadline.trim()) }.getOrNull()

    fun start() {
        val answers = if (diagnostic) pack.topics.mapIndexed { index, topic ->
            SeedAnswer(topic, 0, choices[index], diagnostic = true)
        } else emptyList()
        vm.startSeedPlan(pack, goal, level, depth, minutesValue ?: return, date ?: return, answers, close)
    }
    StudyPanel("设置学习目标", close) {
        when (step) {
            0 -> item {
                Text("想学会什么？", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(goal, { goal = it.take(500) }, modifier = Modifier.fillMaxWidth(), label = { Text("学习目标") })
                StudyButton(onClick = { step++ }, enabled = goal.isNotBlank()) { Text("下一步") }
            }
            1 -> item {
                Text("目前学到哪了？", style = MaterialTheme.typography.titleMedium)
                SelectOptions(listOf("从零开始", "学过一些", "想查漏补缺"), level) { level = it }
                Text("想学到什么程度？", style = MaterialTheme.typography.titleMedium)
                SelectOptions(listOf("理解核心概念", "能解释变式"), depth) { depth = it }
                StudyTextButton(onClick = { step-- }) { Text("上一步") }
                StudyButton(onClick = { step++ }) { Text("下一步") }
            }
            2 -> item {
                OutlinedTextField(minutes, { if (it.length <= 3 && it.all(Char::isDigit)) minutes = it }, Modifier.fillMaxWidth(),
                    label = { Text("每日分钟数") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                    supportingText = { Text("10–180 分钟") })
                OutlinedTextField(deadline, { deadline = it.take(10) }, Modifier.fillMaxWidth(), label = { Text("截止日期 · YYYY-MM-DD") }, singleLine = true)
                if (date != null && date.toEpochDay() - today.toEpochDay() + 1 < pack.topics.size) {
                    Text("剩余天数少于知识点数量，计划会先安排前置知识和已发现的薄弱点。")
                }
                StudyTextButton(onClick = { step-- }) { Text("上一步") }
                StudyButton(onClick = { step++ }, enabled = minutesValue in 10..180 && date != null && date >= today) { Text("下一步") }
            }
            3 -> {
                item {
                    Text("先做四道摸底题？", style = MaterialTheme.typography.titleMedium)
                    if (!diagnostic) {
                        StudyButton(onClick = { diagnostic = true }) { Text("开始摸底") }
                        StudyTextButton(onClick = ::start, enabled = vm.busy.isBlank()) { Text("跳过并生成计划") }
                    } else {
                        Text("摸底用于调整计划和收录错题。")
                    }
                    StudyTextButton(onClick = { step--; diagnostic = false }) { Text("上一步") }
                }
                if (diagnostic) {
                    items(pack.topics.size) { index ->
                        val question = pack.topics[index].questions.first()
                        Text(question.prompt, style = MaterialTheme.typography.titleMedium)
                        SelectOptions(question.choices, choices[index]) { choice -> choices = choices.copyOf().apply { set(index, choice) } }
                    }
                    item { StudyButton(onClick = ::start, enabled = choices.all { it >= 0 } && vm.busy.isBlank()) { Text("保存摸底并生成计划") } }
                }
            }
        }
    }
}

@Composable
private fun SeedToday(vm: StudyModel, pack: SeedPack, plan: StudyPlan, close: () -> Unit, edit: () -> Unit, remove: () -> Unit) {
    val today = LocalDate.now()
    val days = remember(vm.data, pack, plan, today) { KnowledgeCatalog.schedule(vm.data, pack, plan, today) }
    val due = remember(vm.data, pack, today) { KnowledgeCatalog.dailyTopics(vm.data, pack, today) }
    val current = days.firstOrNull { it.date == today.toEpochDay() }
    var topic by remember(pack) { mutableStateOf<SeedTopic?>(null) }
    StudyPanel(pack.title, close) {
        item {
            Text(plan.goal, style = MaterialTheme.typography.titleMedium)
            Text("每日 ${plan.minutes} 分钟 · 截止 ${LocalDate.ofEpochDay(plan.start + plan.days - 1)}")
            if (due.isNotEmpty()) Text("先做已到期复习", style = MaterialTheme.typography.titleMedium)
        }
        items(due, key = SeedTopic::id) { item -> StudyTextButton(onClick = { topic = item }) { Text("复习 ${item.name}") } }
        item {
            if (current == null) {
                Text("今天暂无新任务。")
            } else {
                Text("今日任务 · ${current.topic}", style = MaterialTheme.typography.titleMedium)
                Text(current.reason)
                val item = pack.topics.firstOrNull { it.name == current.topic }
                if (current.completedAt != null) Text("已完成今日任务")
                else if (item != null) StudyButton(onClick = { topic = item }) { Text("开始今日任务") }
            }
            StudyTextButton(onClick = edit) { Text("调整目标与日期") }
        }
        val diagnostic = vm.data.practice.filter { it.courseId == pack.courseId && it.questionId.endsWith(":diagnostic") }
        if (diagnostic.isNotEmpty()) item {
            Text("摸底结果", style = MaterialTheme.typography.titleMedium)
            for (item in pack.topics) {
                val latest = diagnostic.lastOrNull { it.topic == item.name }
                val outcome = when (latest?.outcome) {
                    "retry" -> "待学"
                    "self_report" -> "自评已会"
                    else -> "待学"
                }
                Text("${item.name} · $outcome")
            }
        }
        item { Text("知识点讲解与验证", style = MaterialTheme.typography.titleMedium) }
        items(pack.topics, key = { "lesson-${it.id}" }) { item ->
            StudyTextButton(onClick = { topic = item }) { Text(item.name) }
        }
        items(days.filter { it.date > today.toEpochDay() }.take(14), key = PlanSession::id) { day ->
            Text("${LocalDate.ofEpochDay(day.date)} · ${day.topic}", style = MaterialTheme.typography.bodyMedium)
        }
        item { StudyTextButton(onClick = remove) { Text("移除种子包") } }
    }
    topic?.let { selected -> SeedTopicStudy(vm, pack, selected, close = { topic = null }) }
}

@Composable
private fun SeedTopicStudy(vm: StudyModel, pack: SeedPack, topic: SeedTopic, close: () -> Unit) {
    var simpler by rememberSaveable(topic.id) { mutableStateOf(false) }
    var practicing by rememberSaveable(topic.id) { mutableStateOf(false) }
    var picks by rememberSaveable(topic.id) { mutableStateOf(IntArray(topic.questions.size) { -1 }) }
    var submitted by rememberSaveable(topic.id) { mutableStateOf(false) }
    var reviewSeen by rememberSaveable(topic.id) { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    StudyPanel(topic.name, close) {
        if (!practicing) item {
            Text(if (simpler) topic.simpler else topic.lesson)
            Text("依据公开参考编写 · ${pack.publisher} · 第 ${pack.version} 版", style = MaterialTheme.typography.bodySmall)
            StudyTextButton(onClick = { uri.openUri(topic.reference) }) { Text("阅读公开出处") }
            StudyTextButton(onClick = { simpler = !simpler }) { Text(if (simpler) "查看完整讲解" else "完全没懂，换个例子") }
            StudyButton(onClick = { practicing = true }) { Text("开始三题验证") }
            StudyTextButton(onClick = { practicing = true }) { Text("我会了，直接验证") }
        }
        if (practicing) {
            items(topic.questions.size) { index ->
                val question = topic.questions[index]
                Text(question.prompt, style = MaterialTheme.typography.titleMedium)
                if (submitted) {
                    Text(if (picks[index] == question.correct) "正确" else "需要复习 · 正确选项为 ${question.choices[question.correct]}")
                    Text(question.reason)
                } else {
                    SelectOptions(question.choices, picks[index]) { choice -> picks = picks.copyOf().apply { set(index, choice) } }
                }
            }
            item {
                if (!submitted) {
                    StudyButton(enabled = picks.all { it >= 0 } && vm.busy.isBlank(), onClick = {
                        vm.recordSeedReview(pack, picks.mapIndexed { index, value -> SeedAnswer(topic, index, value) }) { submitted = true }
                    }) { Text("提交三道验证题") }
                } else {
                    if (picks.indices.any { picks[it] != topic.questions[it].correct }) {
                        Text("错答已记入错题本，安排到下一次复习。")
                        StudyTextButton(onClick = { reviewSeen = !reviewSeen }) { Text("回顾讲解") }
                        if (reviewSeen) Text(topic.simpler)
                    }
                    StudyButton(onClick = close) { Text("返回每日计划") }
                }
            }
        }
    }
}

@Composable
private fun SelectOptions(options: List<String>, selected: Int, choose: (Int) -> Unit) {
    Column {
        options.forEachIndexed { index, value ->
            Row(Modifier.fillMaxWidth().selectable(selected = selected == index, role = Role.RadioButton, onClick = { choose(index) })
                .padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected == index, onClick = null)
                Text(value)
            }
        }
    }
}

@Composable
internal fun StudyPanel(title: String, close: () -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.92f), shape = MaterialTheme.shapes.large) {
            LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        StudyTextButton(onClick = close) { Text("关闭") }
                    }
                }
                content()
            }
        }
    }
}
