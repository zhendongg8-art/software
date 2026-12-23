package com.example.studyflow

enum class InterruptionSignal(val label: String, internal val weight: Int) {
    PAUSE("在当前学习内容停留较久", 1),
    REREAD("多次回看前面的段落", 1),
    RETURN("短时间内多次离开并回到学习页", 1),
    LONG_ANSWER("这次独立作答耗时较长", 1),
    REPEATED_QUESTION("再次提出相同疑问", 2),
    RETRY("近期作答需要再想一步", 2)
}

enum class InterruptionResponse(val label: String) {
    SHOWN("待反馈"), HELP("已选择获取支持"), SKIPPED("已跳过"), INCORRECT("已标记误判"), PAUSED("已暂停提示")
}

data class InterruptionRecord(
    val id: String = newId(),
    val at: Long = System.currentTimeMillis(),
    val signals: List<InterruptionSignal>,
    val response: InterruptionResponse = InterruptionResponse.SHOWN
)

/** Uses elapsed time so clock changes and time spent outside the app never count as reading. */
internal class InterruptionDetector {
    private data class Observation(val signal: InterruptionSignal, val at: Long)

    private val observations = mutableListOf<Observation>()
    private var material: String? = null
    private var lastAction = 0L
    private var paused = false
    private var lastPrompt: Long? = null

    fun enter(target: String?, now: Long) {
        if (material != target) observations.clear()
        material = target
        pauseClock(now)
    }

    fun pauseClock(now: Long) {
        lastAction = now
        paused = false
    }

    fun reset() {
        material = null
        observations.clear()
        lastPrompt = null
    }

    fun observe(signal: InterruptionSignal, now: Long): List<InterruptionSignal>? {
        if (material == null) return null
        observations.removeAll { now - it.at > WINDOW }
        val previous = observations.lastOrNull { it.signal == signal }
        if (previous == null || now - previous.at >= MIN_SPACING) observations += Observation(signal, now)
        return decision(now)
    }

    fun tick(now: Long): List<InterruptionSignal>? {
        if (material == null || paused || now - lastAction < PAUSE_AFTER) return null
        paused = true
        return observe(InterruptionSignal.PAUSE, now)
    }

    fun resolved(now: Long) {
        observations.clear()
        lastPrompt = now
    }

    fun clearSignals(now: Long) {
        observations.clear()
        pauseClock(now)
    }

    private fun decision(now: Long): List<InterruptionSignal>? {
        if (lastPrompt?.let { now - it < COOLDOWN } == true) return null
        val counts = observations.groupingBy(Observation::signal).eachCount()
        val score = counts.entries.sumOf { (signal, count) -> signal.weight * count.coerceAtMost(2) }
        if (score < 4) return null
        val reasons = counts.keys.toList()
        resolved(now)
        return reasons
    }

    companion object {
        const val LONG_ANSWER_AFTER = 90_000L
        const val SHORT_RETURN = 45_000L
        const val PAUSE_AFTER = 60_000L
        const val COOLDOWN = 10 * 60_000L
        private const val WINDOW = 4 * 60_000L
        private const val MIN_SPACING = 1_000L
    }
}
