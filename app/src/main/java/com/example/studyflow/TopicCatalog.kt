package com.example.studyflow

import java.util.Locale

/** Helpers for matching photo text and difficulty reports to the built-in calculus directory. */
internal object TopicCatalog {
    fun photoCandidates(data: StudyData, material: Material): List<String> {
        val source = material.text.lowercase(Locale.ROOT)
        if (source.isBlank()) return emptyList()

        val existing = if (material.courseId.isBlank()) emptyList() else
            Review.topics(data, material.courseId).map(Topic::name)
        val known = existing.filter { name ->
            name.length >= 2 && Review.key(name) in source
        }
        val builtIn = TongjiCatalog.points.filter { point ->
            val title = Review.key(point.title)
            title.length >= 2 && title in source
        }.map(CatalogPoint::title)

        return (known + builtIn).distinctBy(Review::key).take(12)
    }

    fun suggestedLinks(name: String): List<String> {
        val point = TongjiCatalog.find(name) ?: return emptyList()
        return TongjiCatalog.points.filter { it.section == point.section && it.id != point.id }
            .map(CatalogPoint::title).distinct().take(12)
    }

    fun publicTopic(name: String): String? = TongjiCatalog.find(name)?.id
}
