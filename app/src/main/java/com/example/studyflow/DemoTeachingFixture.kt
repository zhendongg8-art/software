package com.example.studyflow

/** Offline-only sample used by debug builds and UI regression tests. */
internal object DemoTeachingFixture {
    val material = Material(
        id = "local-demo-calculus-material",
        title = "函数极限·分步讲题演示",
        text = "函数 f(x)=x² 在 x 趋近于 1 时，函数值趋近于 1。左右两侧都趋近同一个有限值，因此极限存在。",
        courseId = TongjiCatalog.courseId,
        chapter = TongjiCatalog.chapters.first().title,
        knowledge = "函数极限",
        knowledgeId = "demo-function-limit"
    )

    fun session(): TutoringSession = TutoringSession(
        materialId = material.id,
        courseId = material.courseId,
        topic = material.knowledge,
        question = "当 x 从左右两侧靠近 1 时，f(x)=x² 的极限是多少？",
        source = material.text,
        prompts = listOf(
            TutoringPrompt(
                text = "根据左右两侧的变化，应该怎样判断极限？",
                hint = "先分别观察 x<1 和 x>1 时的函数值。",
                options = listOf("左右两侧趋近同一个有限值", "只要函数在 1 有定义", "只观察右侧即可", "我不确定，换个例子"),
                correctChoices = listOf(0),
                steps = listOf(
                    TeachingStep("先看函数表达式。平方函数在 x=1 附近连续。", "f(x)=x^2"),
                    TeachingStep("让 x 从左右两侧靠近 1，函数值都会靠近 1。", "1^2=1",
                        TeachingVisual.CoordinatePlane("抛物线在 x=1 附近趋近于点 (1, 1)",
                            -1.0, 3.0, -1.0, 8.0,
                            curves = listOf(GraphCurve(listOf(0.0, 0.0, 1.0))),
                            points = listOf(GraphPoint(1.0, 1.0, "(1,1)")),
                            segments = emptyList(), intervals = listOf(0.7 to 1.3)))
                )
            )
        ),
        topicId = material.knowledgeId,
        localDemo = true
    )

    fun verificationPrompts(): List<TutoringPrompt> = listOf(
        TutoringPrompt("判断函数 g(x)=2x+1 在 x=3 处的极限。", "把 x=3 代入连续函数。",
            options = listOf("7", "6", "极限不存在", "我不确定"), correctChoices = listOf(0),
            steps = listOf(TeachingStep("这是连续的一次函数。"), TeachingStep("代入趋近点得到函数值。", "2×3+1=7"))),
        TutoringPrompt("若左右极限分别为 2 和 5，双侧极限是否存在？", "比较左右极限是否相同。",
            options = listOf("存在，等于 2", "存在，等于 5", "不存在", "我不确定"), correctChoices = listOf(2),
            steps = listOf(TeachingStep("双侧极限要求左右极限一致。"), TeachingStep("2 与 5 不相等，因此双侧极限不存在。"))),
        TutoringPrompt("有人说函数在 x=0 有定义，就能说明极限存在。这个判断如何？", "检查极限定义关注的是附近取值。",
            options = listOf("正确，有定义就够了", "不正确，还要比较左右趋近值", "只看函数图像经过原点", "我不确定"), correctChoices = listOf(1),
            steps = listOf(TeachingStep("极限考察的是 x 靠近 0 时的函数值。"), TeachingStep("单独知道 f(0) 不能保证左右趋近值相同。")))
    )

    fun response(prompt: TutoringPrompt, answer: String, usedHint: Boolean): TutoringResponse {
        val selected = prompt.options.indexOf(answer)
        val correct = selected in prompt.correctChoices
        val feedback = if (correct) "这个判断符合左右趋近的定义。我们继续检查下一种情况。"
            else "先把左右两侧分开观察，再比较它们是否趋近同一个值。"
        return TutoringResponse(answer, if (correct) "supported" else "retry", feedback,
            material.text, steps = listOf(TeachingStep(feedback)))
            .let { if (usedHint && it.verdict == "supported") it.copy(verdict = "supported_with_hint") else it }
    }
}
