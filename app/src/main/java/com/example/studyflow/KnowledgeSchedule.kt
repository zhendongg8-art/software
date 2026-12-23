package com.example.studyflow

import com.example.studyflow.scheduling.FSRS
import com.example.studyflow.scheduling.FSRSCard
import com.example.studyflow.scheduling.Rating
import com.example.studyflow.scheduling.Status
import java.util.Date

data class KnowledgeSchedule(
    val id: String,
    val courseId: String,
    val topic: String,
    val status: String,
    val due: Long,
    val stability: Double,
    val difficulty: Double,
    val elapsedDays: Double,
    val scheduledDays: Double,
    val reps: Int,
    val lapses: Int,
    val lastReview: Long,
    val verifiedStreak: Int
) {
    fun card() = FSRSCard().apply {
        status = Status.from(this@KnowledgeSchedule.status)
        due = Date(this@KnowledgeSchedule.due)
        stability = this@KnowledgeSchedule.stability
        difficulty = this@KnowledgeSchedule.difficulty
        elapsedDays = this@KnowledgeSchedule.elapsedDays
        scheduledDays = this@KnowledgeSchedule.scheduledDays
        reps = this@KnowledgeSchedule.reps
        lapses = this@KnowledgeSchedule.lapses
        lastReview = Date(this@KnowledgeSchedule.lastReview)
    }

    companion object {
        fun key(courseId: String, topic: String) =
            fingerprint("fsrs:${courseId.ifBlank { "local" }}:${KnowledgeCatalog.publicTopic(topic) ?: Review.key(topic)}")

        fun rate(
            schedules: List<KnowledgeSchedule>,
            courseId: String,
            topic: String,
            rating: Rating,
            reviewAt: Long,
            independent: Boolean
        ): List<KnowledgeSchedule> {
            require(topic.isNotBlank())
            val identity = key(courseId, topic)
            val previous = schedules.firstOrNull { it.id == identity }
            val source = previous?.card() ?: FSRSCard().apply {
                due = Date(reviewAt)
                lastReview = Date(reviewAt)
            }
            val updated = FSRS().repeat(source, Date(reviewAt)).getValue(rating).card
            val streak = when {
                rating == Rating.Again -> 0
                independent && rating in setOf(Rating.Good, Rating.Easy) -> (previous?.verifiedStreak ?: 0) + 1
                else -> previous?.verifiedStreak ?: 0
            }
            val next = KnowledgeSchedule(identity, courseId, topic, updated.status.value, updated.due.time,
                updated.stability, updated.difficulty, updated.elapsedDays, updated.scheduledDays,
                updated.reps, updated.lapses, updated.lastReview.time, streak)
            return schedules.filterNot { it.id == identity } + next
        }
    }
}
