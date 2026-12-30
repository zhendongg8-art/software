package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject

internal data class EntityKey(val kind: String, val id: String)
internal data class Revision(val version: Long, val value: JSONObject, val deleted: Boolean = false) {
    fun json() = JSONObject().put("version", version).put("value", value).put("deleted", deleted)

    companion object {
        fun decode(json: JSONObject) = Revision(json.getLong("version"), json.getJSONObject("value"), json.getBoolean("deleted"))
    }
}

internal data class Change(
    val key: EntityKey, val id: String, val base: Long, val action: String, val fields: JSONObject,
    val local: JSONObject?
) {
    fun request() = JSONObject().put("kind", key.kind).put("entity_id", key.id).put("operation_id", id)
        .put("base_version", base).put("action", action).put("fields", fields)
}

internal data class SyncConflict(val key: EntityKey, val remote: Revision)

internal class WorkspaceSync(raw: JSONObject = JSONObject()) {
    var cursor = if (raw.has("cursor")) raw.getLong("cursor") else 0L
    private val baseline = records(raw.optJSONArray("baseline")) { Revision.decode(it.getJSONObject("revision")) }
    private val pending = records(raw.optJSONArray("pending")) {
        Change(key(it), it.getString("operation_id"), it.getLong("base_version"), it.getString("action"),
            it.getJSONObject("fields"), it.optJSONObject("local"))
    }
    private val conflicts = records(raw.optJSONArray("conflicts")) { SyncConflict(key(it), Revision.decode(it.getJSONObject("remote"))) }
    val attention: List<SyncConflict> get() = conflicts.values.toList()

    fun encode() = JSONObject().put("cursor", cursor)
        .put("baseline", JSONArray(baseline.map { (key, rev) -> key.json().put("revision", rev.json()) }))
        .put("pending", JSONArray(pending.values.map { it.request().put("local", it.local ?: JSONObject.NULL) }))
        .put("conflicts", JSONArray(conflicts.values.map { it.key.json().put("remote", it.remote.json()) }))

    fun prepare(data: StudyData): List<Change> {
        if (pending.isNotEmpty()) return pending.values.toList()
        val local = entities(data)
        val result = mutableListOf<Change>()
        for (key in baseline.keys + local.keys) {
            if (key in conflicts) continue
            val before = baseline[key]
            val current = local[key]
            if (current == null && (before == null || before.deleted)) continue
            val action = when {
                current == null -> "delete"
                before?.deleted == true -> "restore"
                else -> "patch"
            }
            val fields = if (current == null) JSONObject() else diff(before?.value, current)
            if (action == "patch" && fields.length() == 0) continue
            val change = Change(key, newId(), before?.version ?: 0, action, fields, current)
            pending[key] = change
            result += change
            if (result.size == 8) break
        }
        return result
    }

    fun acknowledge(data: StudyData, results: JSONArray): StudyData {
        val local = entities(data)
        require(results.length() == pending.size) { "同步服务未返回完整确认。" }
        val changes = pending.values.associateBy { it.id }
        val seen = mutableSetOf<String>()
        for (index in 0 until results.length()) {
            val result = results.getJSONObject(index)
            val operation = result.getString("operation_id")
            require(seen.add(operation)) { "同步服务重复确认同一操作。" }
            val change = checkNotNull(changes[operation]) { "同步确认与本机队列不匹配。" }
            pending.remove(change.key)
            val revision = Revision.decode(result)
            when (result.getString("status")) {
                "applied" -> receive(local, change.key, revision, change.local)
                "conflict" -> conflicts[change.key] = SyncConflict(change.key, revision)
                else -> error("同步服务返回未知结果。")
            }
        }
        return compose(data, local)
    }

    fun pull(data: StudyData, page: JSONObject): StudyData {
        val local = entities(data)
        val changes = page.getJSONArray("changes")
        for (index in 0 until changes.length()) {
            val change = changes.getJSONObject(index)
            val key = key(change)
            if (key.kind !in STUDY_ENTITIES) continue
            val revision = Revision.decode(change)
            val previousVersion = baseline[key]?.version
            if (previousVersion != null && revision.version <= previousVersion) continue
            val conflict = conflicts[key]
            if (conflict != null) {
                if (revision.version > conflict.remote.version) conflicts[key] = SyncConflict(key, revision)
            } else receive(local, key, revision, baseline[key]?.takeIf { it.version > 0 && !it.deleted }?.value)
        }
        cursor = page.getLong("cursor")
        return compose(data, local)
    }

    fun resolve(data: StudyData, key: EntityKey, keepLocal: Boolean): StudyData {
        val remote = conflicts.remove(key)?.remote ?: return data
        baseline[key] = remote
        if (keepLocal) return data
        val local = entities(data)
        if (remote.deleted) local.remove(key) else local[key] = remote.value
        return compose(data, local)
    }

    private fun receive(local: MutableMap<EntityKey, JSONObject>, key: EntityKey, remote: Revision, ancestor: JSONObject?) {
        val mine = local[key]
        val theirs = remote.value.takeUnless { remote.deleted }
        when {
            same(mine, ancestor) || same(mine, theirs) -> if (theirs == null) local.remove(key) else local[key] = theirs
            same(theirs, ancestor) -> Unit
            mine == null || theirs == null || ancestor == null -> {
                conflicts[key] = SyncConflict(key, remote)
                return
            }
            else -> {
                val localEdits = diff(ancestor, mine)
                val remoteEdits = diff(ancestor, theirs)
                if (localEdits.keys().asSequence().any { remoteEdits.has(it) && !equivalent(localEdits.get(it), remoteEdits.get(it)) }) {
                    conflicts[key] = SyncConflict(key, remote)
                    return
                }
                local[key] = JSONObject(theirs.toString()).apply { localEdits.keys().forEach { put(it, localEdits.get(it)) } }
            }
        }
        baseline[key] = remote
    }
}

private val reviewCollections = mapOf("mistake" to "mistakes", "review" to "practice", "topic_preference" to "topicPreferences",
    "plan" to "plans", "plan_session" to "planSessions", "tutoring" to "tutoring",
    "knowledge_schedule" to "spacedRepetition", "study_outline" to "studyOutline",
    "learning_issue" to "learningIssues", "topic_progress" to "topicProgress", "knowledge_card" to "knowledgeCards",
    "knowledge_merge" to "knowledgeMerges", "topic_review" to "topicReviews", "catalog_selection" to "catalogSelections")
private val STUDY_ENTITIES = setOf("course", "material", "note", "learning_card", "attempt", "event", "draft", "attachment") + reviewCollections.keys
internal fun StudyData.syncValue(key: EntityKey): String = entities(this)[key]?.toString(2) ?: "已删除"
private fun key(json: JSONObject) = EntityKey(json.getString("kind"), json.getString("entity_id"))
private fun EntityKey.json() = JSONObject().put("kind", kind).put("entity_id", id)
private fun <T> records(array: JSONArray?, read: (JSONObject) -> T): MutableMap<EntityKey, T> = linkedMapOf<EntityKey, T>().apply {
    array?.objects()?.forEach { put(key(it), read(it)) }
}
private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
private fun equivalent(a: Any?, b: Any?): Boolean = when {
    a is JSONObject && b is JSONObject -> a.length() == b.length() && a.keys().asSequence().all { b.has(it) && equivalent(a.get(it), b.get(it)) }
    a is JSONArray && b is JSONArray -> a.length() == b.length() && (0 until a.length()).all { equivalent(a.get(it), b.get(it)) }
    else -> a == b
}
private fun same(a: JSONObject?, b: JSONObject?) = equivalent(a, b)
private fun diff(before: JSONObject?, after: JSONObject) = JSONObject().apply {
    val keys = after.keys().asSequence().toSet() + before?.keys()?.asSequence().orEmpty().toSet()
    keys.forEach { key -> if (!equivalent(before?.opt(key), after.opt(key))) put(key, after.opt(key) ?: JSONObject.NULL) }
}

private fun entities(data: StudyData): MutableMap<EntityKey, JSONObject> {
    val snapshot = JSONObject(StateCodec.encode(data))
    val entities = linkedMapOf<EntityKey, JSONObject>()
    fun add(kind: String, item: JSONObject) { entities[EntityKey(kind, item.getString("id"))] = item }
    snapshot.getJSONArray("courses").objects().forEach { add("course", it) }
    reviewCollections.forEach { (kind, field) -> snapshot.getJSONArray(field).objects().forEach { add(kind, it) } }
    snapshot.getJSONArray("materials").objects().forEach { material ->
        val materialId = material.getString("id")
        val notes = material.remove("notes") as JSONArray
        val media = material.remove("media") as JSONArray
        add("material", material)
        notes.objects().forEach { add("note", it.put("material", materialId)) }
        media.objects().filter { it.optString("checksum").isNotBlank() }.forEach {
            it.remove("file")
            add("attachment", it.put("material", materialId))
        }
    }
    snapshot.getJSONArray("cards").objects().forEach { card ->
        val cardId = card.getString("id")
        val attempts = card.remove("attempts") as JSONArray
        add("learning_card", card)
        attempts.objects().forEach { item ->
            val stableId = item.optString("id").ifBlank { fingerprint("$cardId:${item}") }
            add("attempt", item.put("id", stableId).put("card", cardId))
        }
    }
    snapshot.getJSONArray("events").objects().forEach { event ->
        val id = fingerprint("${event.getString("kind")}:${event.getString("target")}:${event.getLong("at")}")
        add("event", event.put("id", id))
    }
    if (data.draft.isNotEmpty()) entities[EntityKey("draft", "current")] = JSONObject().put("id", "current").put("text", data.draft)
    return entities
}

private fun compose(data: StudyData, entities: Map<EntityKey, JSONObject>): StudyData {
    fun values(kind: String) = entities.filterKeys { it.kind == kind }.values
    val notes = values("note").groupBy { it.getString("material") }
    val media = JSONObject(StateCodec.encode(data)).getJSONArray("materials").objects()
        .associate { it.getString("id") to it.getJSONArray("media").objects() }
    val attachments = values("attachment").groupBy { it.getString("material") }
    val attempts = values("attempt").groupBy { it.getString("card") }
    val materials = values("material").map { material ->
        val id = material.getString("id")
        val onDevice = media[id].orEmpty()
        val synchronized = attachments[id].orEmpty().map { entry ->
            val attachmentId = entry.getString("id")
            val checksum = entry.getString("checksum")
            val existing = onDevice.firstOrNull { it.getString("id") == attachmentId && it.optString("checksum") == checksum }
            JSONObject(entry.toString()).put("file", existing?.getString("file") ?: "synced-${fingerprint("$attachmentId:$checksum")}.media")
        }
        val publishedIds = synchronized.map { it.getString("id") }.toSet()
        JSONObject(material.toString()).put("notes", JSONArray(notes[id].orEmpty()))
            .put("media", JSONArray(onDevice.filter { it.optString("checksum").isBlank() && it.getString("id") !in publishedIds } + synchronized))
    }
    val cards = values("learning_card").map { card ->
        JSONObject(card.toString()).put("attempts", JSONArray(attempts[card.getString("id")].orEmpty()
            .sortedWith(compareBy({ it.getLong("at") }, { it.getString("id") }))))
    }
    val events = values("event").sortedBy { it.optLong("at") }.takeLast(1000)
    val draft = values("draft").firstOrNull()?.optString("text").orEmpty()
    val snapshot = JSONObject(StateCodec.encode(data)).put("courses", JSONArray(values("course").toList()))
        .put("materials", JSONArray(materials)).put("cards", JSONArray(cards)).put("events", JSONArray(events)).put("draft", draft)
    reviewCollections.forEach { (kind, field) -> snapshot.put(field, JSONArray(values(kind).toList())) }
    if (materials.none { it.getString("id") == data.selected }) snapshot.put("selected", "")
    return StateCodec.decode(snapshot.toString())
}
