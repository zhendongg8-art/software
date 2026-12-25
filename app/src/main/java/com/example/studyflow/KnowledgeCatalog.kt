package com.example.studyflow

import java.net.URI
import java.time.LocalDate
import java.time.ZoneId

internal data class SeedQuestion(val prompt: String, val choices: List<String>, val correct: Int, val reason: String)
internal data class SeedAnswer(val topic: SeedTopic, val question: Int, val choice: Int, val diagnostic: Boolean = false)

internal data class SeedTopic(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val prerequisites: List<String>,
    val lesson: String,
    val simpler: String,
    val reference: String,
    val questions: List<SeedQuestion>
)

internal data class SeedPack(val id: String, val title: String, val version: Int, val publisher: String, val topics: List<SeedTopic>) {
    val courseId: String get() = "seed-$id"
    fun materialId(topic: SeedTopic) = fingerprint("seed:$id:${topic.id}")
}

internal data class CourseUnit(val title: String, val chapters: List<SeedTopic>)

internal data class RelatedKnowledge(
    val name: String,
    val seed: SeedTopic?,
    val shared: List<Topic>,
    val prerequisites: List<SeedTopic>,
    val next: List<SeedTopic>,
    val related: List<String>
)

internal object KnowledgeCatalog {
    private const val NIST = "https://xlinux.nist.gov/dads/HTML/"
    private const val UNC = "https://writingcenter.unc.edu/tips-and-tools/"

    private val computing = SeedPack("computing", "数据结构与算法入门", 1, "NIST DADS", listOf(
        SeedTopic("binary-search", "二分查找", listOf("折半查找", "binary search"), emptyList(),
            "在按同一规则排好序的序列中，先看当前范围的中间项。相等就找到。目标更小就缩到左半段，更大就缩到右半段。范围为空时结束。每轮丢掉约一半候选项。若还要找第一个重复项，命中后要继续检查左侧。",
            "查字典时先翻中间。根据目标词在字母表中的位置，决定只翻前半本还是后半本。",
            NIST + "binarySearch.html", listOf(
                SeedQuestion("二分查找依赖什么条件？", listOf("序列按比较规则有序", "所有值互不相等", "序列长度是偶数"), 0, "有序性才能保证丢弃的半段没有目标。"),
                SeedQuestion("升序序列中，目标比中间值大。下一步看哪边？", listOf("左侧", "右侧", "同时查两侧"), 1, "左侧元素都不大于中间值，所以目标只可能在右侧。"),
                SeedQuestion("普通二分查找命中一个重复值时，能保证它是第一个吗？", listOf("总能", "只要元素个数为偶数就能", "要额外保留向左检查的步骤"), 2, "一次命中只证明目标存在。求最左位置需要继续缩小范围。")
            )),
        SeedTopic("queue", "队列", listOf("先进先出队列", "FIFO", "queue"), emptyList(),
            "队列按进入的先后顺序取出元素。通常从队尾加入，从队首取出。依次加入甲、乙、丙，首次取出的是甲。若甲取出后加入丁，顺序变为乙、丙、丁。",
            "想象在窗口排队。新来的人站到队尾，工作人员先接待队首的人。",
            NIST + "queue.html", listOf(
                SeedQuestion("依次加入甲、乙、丙，第一次取出谁？", listOf("丙", "乙", "甲"), 2, "队列先取出最早加入的甲。"),
                SeedQuestion("队列还有甲、乙，从队尾加入丙，再取出一次。接下来队首是谁？", listOf("乙", "甲", "丙"), 0, "甲先离开，乙成为队首。"),
                SeedQuestion("哪个场景符合普通队列的处理顺序？", listOf("最新消息优先弹出", "按打印任务提交顺序处理", "每次先处理用时最短的任务"), 1, "按提交先后处理对应先进先出。")
            )),
        SeedTopic("graph", "图的表示", listOf("图", "图结构", "graph"), emptyList(),
            "图用顶点表示对象、用边表示对象间的关系。有向边只表示指定的方向。邻接表为每个顶点记录与它相邻的顶点。A 指向 B 的边表示可以从 A 沿该边到达 B，反向可达需要另有路径。",
            "把地点画成点，能从一个地点走到另一个地点就画一条边，单行道用箭头。",
            NIST + "graph.html", listOf(
                SeedQuestion("在道路图中，路口通常对应什么？", listOf("边", "顶点", "队列"), 1, "顶点表示路口，边表示连接路口的道路。"),
                SeedQuestion("图中只有 A → B 这一条有向边。哪段移动有边可走？", listOf("A 到 B", "B 到 A", "两个方向都可走"), 0, "有向边表示 A 到 B。"),
                SeedQuestion("一个顶点的邻接表记录什么？", listOf("全图所有顶点", "该顶点被访问的时间", "由相邻边连到的顶点"), 2, "邻接表按顶点存储相邻关系。")
            )),
        SeedTopic("bfs", "广度优先搜索", listOf("广度优先遍历", "宽度优先搜索", "BFS", "breadth-first search"), listOf("queue", "graph"),
            "广度优先搜索把起点标记为已发现并放入队列。每次取出队首，检查它的邻居，把首次发现的邻居标记并入队。这样先访问距离起点一条边的顶点，再访问两条边的顶点。在无权图中，首次发现时的层数等于最少边数。",
            "从起点出发，先登记一站能到的地点，再登记两站能到的地点。每登记一个新地点就做记号。",
            NIST + "breadthfirst.html", listOf(
                SeedQuestion("广度优先搜索用什么保存待访问顶点？", listOf("队列", "二分查找", "栈"), 0, "先进先出让先发现的同层顶点先处理。"),
                SeedQuestion("同一个顶点可能由两个顶点发现。什么时候做已发现标记？", listOf("遍历所有顶点之后", "首次入队时", "第二次入队时"), 1, "首次入队就标记可以避免重复入队。"),
                SeedQuestion("无权图中，某点第一次出现在第 3 层，起点为第 0 层。最少经过几条边？", listOf("1 条", "2 条", "3 条"), 2, "各层按最少边数递增，第三层对应三条边。")
            ))
    ))

    private val humanities = SeedPack("humanities", "论证阅读与写作入门", 1, "UNC Writing Center", listOf(
        SeedTopic("thesis", "中心论点", listOf("论点", "论文主张", "thesis statement"), emptyList(),
            "中心论点给出作者对问题的具体回答，读者可以提出异议。好的论点限定范围，并让读者看出正文会支持什么主张。若发现证据只支持较窄的结论，可以收窄论点。",
            "把主题变成一个可争论的回答。例如从「大学读书」缩到「在新生讨论课中，小组共读比单独摘要更容易暴露理解分歧」。",
            UNC + "thesis-statements/", listOf(
                SeedQuestion("哪一句最像一个可以论证的中心论点？", listOf("本文谈论在线学习", "每周一次口头互评有助于新生发现论证漏洞", "在线学习有哪些形式？"), 1, "第二项有明确范围和可被检验的主张。"),
                SeedQuestion("材料只涉及某一门课，却写成「所有课程都有效」。先怎么修改？", listOf("增加感叹号", "换一个更长的标题", "把主张缩到材料支持的范围"), 2, "论点范围应当与可提供的证据匹配。"),
                SeedQuestion("论点对正文有什么作用？", listOf("说明正文要支持的主张", "代替证据", "规定所有段落的长度"), 0, "读者据此判断各部分在支持什么。")
            )),
        SeedTopic("evidence", "论证证据", listOf("证据", "论据", "evidence"), listOf("thesis"),
            "证据可以来自数据、文本、档案或观察。判断某项证据时，先问它对应哪个主张，再评估出处和适用范围。写作时还要解释这项证据如何支持主张，让读者看见从材料到结论的推理。",
            "找一句你要说服别人的话，再找一项材料。用「它能支持这句话，因为……」把两者连起来。",
            UNC + "evidence/", listOf(
                SeedQuestion("一份数据真实，但与当前论点无关。怎样处理？", listOf("仍用来支持当前论点", "仅因数据真实而增加分量", "找与当前论点相关的材料"), 2, "证据的可靠性和相关性都需要判断。"),
                SeedQuestion("引用表格后，下一步通常是什么？", listOf("解释表格怎样支持当前主张", "直接换一个主题", "重复表格标题"), 0, "分析说明证据与主张之间的关系。"),
                SeedQuestion("哪种证据最适合检验「本班到课率变化」？", listOf("另一学校的宣传语", "本班前后时段的可比较到课记录", "同学喜欢哪种表情包"), 1, "同一班级两个时段的可比较记录与主张直接相关。")
            )),
        SeedTopic("quotation", "直接引用", listOf("原文引用", "引述", "quotation"), listOf("evidence"),
            "直接引用保留原文措辞，并标出出处。仅在具体措辞对分析有用时选取足够短的原句。选择引用边界时要核对上下文，确保省略不会改变原句含义，再解释这段话与论点的关系。",
            "圈出必须保留原话的部分，旁边写下出处和你引用它的理由。",
            UNC + "quotations/", listOf(
                SeedQuestion("要分析作者为什么选了一个特殊用词，怎样保留证据？", listOf("换成同义词", "只描述大意", "逐字引用含该词的短句并标出处"), 2, "分析措辞时需要看见原来的用词。"),
                SeedQuestion("省掉限定词会改变原句的结论。该怎么处理？", listOf("恢复限定，保留完整含义", "省掉以后不标明", "替作者改成更强结论"), 0, "引用要保持原意并可回查。"),
                SeedQuestion("引文进了正文，哪一步有助于读者理解用途？", listOf("删除出处", "解释该句与当前主张的关系", "加长旁边无关引文"), 1, "分析让读者理解你为什么引用这句话。")
            )),
        SeedTopic("counterargument", "回应反方", listOf("反驳", "反论证", "counterargument"), listOf("thesis", "evidence"),
            "先准确说明一项可能的异议，再判断它挑战的是主张、证据还是推理。可以补足证据、回应推理，或者承认异议成立并缩小结论的适用范围。使用能代表反方本意的表述。",
            "请一位持不同意见的同学先确认你复述准确，然后逐条回应。",
            UNC + "argument/", listOf(
                SeedQuestion("反方指出你的样本只来自一所学校。它直接挑战什么？", listOf("主张外推所需的证据", "文章字体", "引用的标点"), 0, "有限样本难以支持对所有学校的结论。"),
                SeedQuestion("处理异议的第一步通常是什么？", listOf("把对方观点说弱一点", "准确说明异议", "跳过其理由"), 1, "准确呈现异议后，读者才能判断回应是否成立。"),
                SeedQuestion("异议确实成立，而且暂时无法补齐证据。可以怎样修改？", listOf("重复原结论", "删掉异议", "承认限制并缩小主张范围"), 2, "缩小范围能让结论回到已有证据能支持的程度。")
            ))
    ))

    val packs = listOf(computing, humanities)
    private val topics = packs.flatMap(SeedPack::topics)
    private val topicsById = topics.associateBy(SeedTopic::id)
    private val names = topics.flatMap { topic -> (topic.aliases + topic.name).map { Review.key(it) to topic } }.toMap()

    init {
        require(topicsById.size == topics.size)
        for (pack in packs) {
            val seen = mutableSetOf<String>()
            for (topic in pack.topics) {
                require(topic.prerequisites.all { it in seen } && seen.add(topic.id))
                require(URI(topic.reference).scheme == "https" && topic.questions.size == 3)
                require(topic.questions.all { it.correct in it.choices.indices && it.choices.distinct().size == it.choices.size })
            }
        }
    }

    fun related(data: StudyData, courseId: String): List<RelatedKnowledge> {
        val all = data.courses.flatMap { course -> Review.topics(data, course.id) }
        fun key(topic: Topic) = names[Review.key(topic.name)]?.id ?: Review.key(topic.name)
        val others = all.filterNot { it.courseId == courseId }.groupBy(::key)
        val scoped = data.materials.filter { it.courseId == courseId && !it.archived }
        return all.filter { it.courseId == courseId }.distinctBy(::key).map { topic ->
            val seed = names[Review.key(topic.name)]
            val related = scoped.filter { key(Topic(it.knowledge, it.chapter, courseId)) == key(topic) }
                .flatMap(Material::relatedKnowledge).distinct()
            RelatedKnowledge(topic.name, seed, others[key(topic)].orEmpty(),
                seed?.prerequisites.orEmpty().map(topicsById::getValue),
                topics.filter { seed?.id in it.prerequisites }, related)
        }
    }

    fun units(pack: SeedPack): List<CourseUnit> {
        val groups = when (pack.id) {
            "computing" -> listOf(
                "基础结构" to setOf("queue", "graph"),
                "查找方法" to setOf("binary-search"),
                "图的遍历" to setOf("bfs")
            )
            "humanities" -> listOf(
                "建立论点" to setOf("thesis", "evidence"),
                "使用材料" to setOf("quotation"),
                "回应异议" to setOf("counterargument")
            )
            else -> emptyList()
        }
        return groups.mapNotNull { (title, ids) ->
            val chapters = pack.topics.filter { it.id in ids }
            chapters.takeIf { it.isNotEmpty() }?.let { CourseUnit(title, it) }
        }
    }

    fun topic(pack: SeedPack, chapter: String): SeedTopic? =
        pack.topics.firstOrNull { it.name == chapter }

    fun photoCandidates(data: StudyData, material: Material): List<String> {
        val source = material.text.lowercase(java.util.Locale.ROOT)
        if (source.isBlank()) return emptyList()
        val known = (if (material.courseId.isBlank()) emptyList() else Review.topics(data, material.courseId).map(Topic::name))
            .filter { it.length >= 2 && Review.key(it) in source }
        val seeded = topics.filter { topic ->
            (topic.aliases + topic.name).any { name ->
                val term = Review.key(name)
                if (term.all { it.code < 128 }) Regex("(?<![a-z0-9])${Regex.escape(term)}(?![a-z0-9])").containsMatchIn(source)
                else term.length >= 2 && term in source
            }
        }.map(SeedTopic::name)
        return (known + seeded).distinctBy { names[Review.key(it)]?.id ?: Review.key(it) }.take(12)
    }

    fun suggestedLinks(name: String): List<String> {
        val topic = names[Review.key(name)] ?: return emptyList()
        return (topic.prerequisites.map(topicsById::getValue) + topics.filter { topic.id in it.prerequisites }).map(SeedTopic::name)
    }

    fun publicTopic(name: String): String? = names[Review.key(name)]?.id

    fun import(data: StudyData, pack: SeedPack): StudyData {
        val existing = data.courses.find { it.id == pack.courseId }
        val course = existing?.copy(seedVersion = pack.version) ?: Course(id = pack.courseId, name = pack.title, seedVersion = pack.version)
        val materials = if (existing?.seedVersion == pack.version) emptyList() else pack.topics.map { topic ->
            Material(id = pack.materialId(topic), title = topic.name, text = topic.lesson, courseId = course.id,
                chapter = "公开知识种子包", knowledge = topic.name, updated = 0).let { it.copy(seedHash = seedHash(it)) }
        }.filter { item -> data.materials.none { it.id == item.id } }
        return data.copy(courses = if (existing == null) data.courses + course else data.courses.map { if (it.id == course.id) course else it },
            materials = data.materials + materials)
    }

    fun remove(data: StudyData, pack: SeedPack): StudyData {
        val ids = pack.topics.map(pack::materialId).toSet()
        val imported = data.materials.filter { it.id in ids && it.seedHash.isNotBlank() }
        val unchanged = imported.filter {
            it.seedHash == seedHash(it) && it.notes.isEmpty() && it.media.isEmpty() && it.relatedKnowledge.isEmpty()
        }.map(Material::id).toSet()
        val retained = data.materials.filterNot { it.id in unchanged }.map { if (it.id in ids) it.copy(seedHash = "") else it }
        val keepCourse = retained.any { it.courseId == pack.courseId } || data.cards.any { it.courseId == pack.courseId } ||
            data.practice.any { it.courseId == pack.courseId } || data.mistakes.any { it.courseId == pack.courseId } ||
            data.plans.any { it.id == pack.courseId } || data.topicPreferences.any { it.courseId == pack.courseId } ||
            data.tutoring.any { it.courseId == pack.courseId } || data.spacedRepetition.any { it.courseId == pack.courseId }
        val courses = data.courses.mapNotNull { if (it.id != pack.courseId) it else if (keepCourse) it.copy(seedVersion = 0) else null }
        return data.copy(courses = courses, materials = retained, selected = data.selected.takeUnless { it in unchanged }.orEmpty())
    }

    private fun seedHash(material: Material): String =
        fingerprint(listOf(material.title, material.text, material.courseId, material.chapter, material.knowledge).joinToString("\u0000"))

    fun dailyTopics(data: StudyData, pack: SeedPack, date: LocalDate): List<SeedTopic> {
        val end = date.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return pack.topics.filter { topic ->
            Review.mastery(data, Topic(topic.name, "", pack.courseId)).dueAt?.let { it < end } == true
        }
    }

    fun record(data: StudyData, pack: SeedPack, answers: List<SeedAnswer>, now: Long): StudyData {
        val attempts = mutableListOf<PracticeAttempt>()
        val mistakes = mutableListOf<Mistake>()
        for ((topic, index, choice, diagnostic) in answers) {
            require(topic in pack.topics && index in topic.questions.indices)
            val question = topic.questions[index]
            require(choice in question.choices.indices)
            val correct = choice == question.correct
            val outcome = when {
                !correct -> "retry"
                diagnostic -> "self_report"
                else -> "supported"
            }
            val key = "seed:${topic.id}:$index"
            val repeated = data.practice.any {
                it.courseId == pack.courseId && it.questionId.removeSuffix(":diagnostic") == key
            }
            val attempt = PracticeAttempt(courseId = pack.courseId, topic = topic.name,
                questionId = if (diagnostic) "$key:diagnostic" else key,
                answer = question.choices[choice], outcome = outcome, consulted = repeated, feedback = question.reason,
                quote = topic.lesson, at = now)
            attempts += attempt
            if (!correct) mistakes += Mistake(id = attempt.id, courseId = pack.courseId, topic = topic.name,
                question = question.prompt, wrongAnswer = attempt.answer, materialId = pack.materialId(topic),
                quote = topic.lesson, cause = question.reason, reason = if (diagnostic) "零资料摸底错答" else "种子包验证错答", at = now,
                questionType = ExamType.SINGLE.name)
        }
        return data.copy(practice = data.practice + attempts, mistakes = data.mistakes + mistakes)
    }

    fun schedule(data: StudyData, pack: SeedPack, plan: StudyPlan, today: LocalDate): List<PlanSession> {
        val todayDay = today.toEpochDay()
        val lastDay = plan.start + plan.days - 1
        val preserved = data.planSessions.filter {
            it.kind == LEARNING_PLAN && it.courseId == pack.courseId && (it.completedAt != null || it.date < todayDay)
        }
        val reserved = preserved.map(PlanSession::date).toSet()
        val practice = data.practice.filter { it.courseId == pack.courseId }
        val covered = pack.topics.filter { topic ->
            val latest = practice.filter { it.topic == topic.name && !it.questionId.endsWith(":diagnostic") }
                .groupBy(PracticeAttempt::at).maxByOrNull { it.key }?.value.orEmpty()
            latest.size == topic.questions.size && latest.all { it.outcome == "supported" } ||
                preserved.any { it.topic == topic.name && it.completedAt != null }
        }.map(SeedTopic::id).toMutableSet()
        val due = dailyTopics(data, pack, today).toMutableList()
        val generated = buildList {
            val pending = pack.topics.filterNot { it.id in covered }.toMutableList()
            for (day in maxOf(plan.start, todayDay)..minOf(lastDay, todayDay + 27)) {
                if (day in reserved) continue
                val ready = pending.filter { covered.containsAll(it.prerequisites) }
                val topic = ready.minByOrNull { item ->
                    if (plan.seedLevel == 0) 0
                    else if (practice.lastOrNull { it.questionId == "seed:${item.id}:0:diagnostic" }?.outcome == "retry") 0 else 1
                } ?: due.firstOrNull() ?: continue
                pending.remove(topic)
                covered.add(topic.id)
                val dueText = due.removeFirstOrNull()?.let { "先复习「${it.name}」。" }.orEmpty()
                val focus = if (plan.seedDepth == 1) "读讲解，说明一个变式，再完成三道验证题。" else "读一段讲解，完成三道验证题。"
                add(PlanSession(fingerprint("${pack.courseId}:$day"), pack.courseId, topic.name, day, plan.minutes, dueText + focus))
            }
        }
        return (preserved + generated).sortedBy(PlanSession::date)
    }
}
