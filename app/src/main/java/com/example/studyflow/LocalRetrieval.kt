package com.example.studyflow

import java.security.MessageDigest
import java.util.Locale
import kotlin.math.ln

/** A source is a versioned snapshot of real text, never an inferred page number. */
data class SourceRef(
    val materialId: String, val title: String, val version: String,
    val paragraph: Int, val start: Int, val end: Int, val text: String
) {
    val id: String get() = "$materialId:$version:$start:$end"
    val label: String get() = "$title · 段落 $paragraph · 字符 ${start + 1}–$end"
    fun matches(material: Material): Boolean = material.id == materialId && fingerprint(material.text) == version &&
        start >= 0 && end <= material.text.length && start < end && material.text.substring(start, end) == text
}
fun fingerprint(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    .take(12).joinToString("") { "%02x".format(it) }

object TextCapacity {
    const val MATERIAL = 100_000
    const val TOTAL = 5_000_000
    fun check(text: String) { require(text.length <= MATERIAL) { "每份材料最多 100000 字符；本次内容未截断，请拆成多份材料保存。" } }
    fun append(original: String, addition: String): String = listOf(original, addition).filter { it.isNotBlank() }.joinToString("\n\n").also(::check)
}

/** Rebuildable in-memory index; main learning data and credentials are never sent here. */
class LocalRetrieval {
    private data class Indexed(val version: String, val title: String, val chunks: List<SourceRef>, val terms: List<Set<String>>)
    private val cache = mutableMapOf<String, Indexed>()
    @Synchronized fun chunks(material: Material): List<SourceRef> = index(material).chunks
    private fun index(material: Material): Indexed {
        val version = fingerprint(material.text)
        cache[material.id]?.takeIf { it.version == version && it.title == material.title }?.let { return it }
        val chunks = split(material, version)
        return Indexed(version, material.title, chunks, chunks.map { tokens(it.text) }).also { cache[material.id] = it }
    }
    @Synchronized fun search(materials: List<Material>, current: Material, query: String, focus: SourceRef? = null, limit: Int = 6): List<SourceRef> {
        require(query.isNotBlank()) { "请输入要查找的问题或关键词。" }
        val permitted = materials.filter { inScope(current, it) }
        cache.keys.retainAll(materials.map { it.id }.toSet())
        val all = permitted.flatMap { m -> val indexed = index(m); indexed.chunks.zip(indexed.terms) }
        val terms = tokens(query)
        val documentFrequency = terms.associateWith { term -> all.count { term in it.second } }
        val normalized = query.trim().lowercase(Locale.ROOT)
        val ranked = all.mapNotNull { (ref, words) ->
            val overlap = terms.intersect(words)
            if (overlap.isEmpty()) null else {
                val score = overlap.sumOf { 1.0 + ln((all.size + 1.0) / (documentFrequency[it]!! + 1.0)) } /
                    kotlin.math.sqrt(words.size.coerceAtLeast(1).toDouble()) +
                    (if (normalized.length >= 2 && ref.text.lowercase(Locale.ROOT).contains(normalized)) 2.0 else 0.0)
                score to ref
            }
        }.sortedWith(compareByDescending<Pair<Double, SourceRef>> { it.first }.thenBy { it.second.materialId }.thenBy { it.second.start })
        val pinned = focus?.takeIf { ref -> permitted.any { ref.matches(it) } }
        return (listOfNotNull(pinned) + ranked.map { it.second }).distinctBy { it.id }.take(limit.coerceIn(1, 8))
    }
    companion object {
        fun inScope(current: Material, candidate: Material): Boolean = candidate.id == current.id ||
            !candidate.archived && current.courseId.isNotBlank() && candidate.courseId == current.courseId
        fun tokens(text: String): Set<String> {
            val normalized = text.lowercase(Locale.ROOT)
            val result = Regex("[a-z0-9_]+(?:[.+#-][a-z0-9_]+)*").findAll(normalized).map { it.value }.toMutableSet()
            Regex("[\\p{IsHan}]+").findAll(normalized).forEach { run ->
                val s = run.value
                if (s.length == 1) result.add(s) else for (i in 0 until s.lastIndex) result.add(s.substring(i, i + 2))
            }
            return result
        }
        fun split(material: Material, version: String = fingerprint(material.text)): List<SourceRef> {
            val result = mutableListOf<SourceRef>()
            var paragraph = 0
            Regex("[^\\r\\n]+(?:\\r?\\n(?!\\s*\\r?\\n)[^\\r\\n]+)*").findAll(material.text).forEach { match ->
                paragraph++
                var cursor = match.range.first
                val stop = match.range.last + 1
                while (cursor < stop) {
                    var end = (cursor + 640).coerceAtMost(stop)
                    if (end < stop && Character.isHighSurrogate(material.text[end - 1])) end--
                    val text = material.text.substring(cursor, end)
                    if (text.isNotBlank()) result.add(SourceRef(material.id, material.title, version, paragraph, cursor, end, text))
                    cursor = end
                }
            }
            return result
        }
        fun validateSelection(materials: List<Material>, current: Material, selected: List<SourceRef>) {
            require(selected.isNotEmpty()) { "没有匹配依据。请换用材料中的关键词，或从具体段落发起支持。" }
            require(selected.size <= 8 && selected.distinctBy { it.id }.size == selected.size && selected.sumOf { it.text.length } <= 8000) { "引用范围过大或重复，请重新选择。" }
            require(selected.all { ref -> materials.any { inScope(current, it) && ref.matches(it) } }) {
                "所选资料已修改、删除或移出当前课程，请重新检索并确认。"
            }
        }
        fun prompt(selected: List<SourceRef>) = selected.mapIndexed { i, ref -> "[S${i + 1}] ${ref.label}\n${ref.text}" }.joinToString("\n\n")
    }
}
