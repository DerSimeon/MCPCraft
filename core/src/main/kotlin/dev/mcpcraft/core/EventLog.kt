package dev.mcpcraft.core

import com.google.gson.JsonObject

/** The newest game events, each with a growing id so a client can ask for what it has not seen. */
class EventLog(private val capacity: Int = 1000) {
    private class Event(val id: Long, val time: Long, val type: String, val data: JsonObject)

    private val events = ArrayDeque<Event>()
    private var lastId = 0L

    @Synchronized
    fun emit(type: String, vararg data: Pair<String, Any?>) {
        if (events.size == capacity) events.removeFirst()
        events.addLast(Event(++lastId, System.currentTimeMillis(), type, obj(*data)))
    }

    @Synchronized
    fun recent(limit: Int, types: Set<String> = emptySet(), sinceId: Long = 0): JsonObject {
        val matching = events.filter { it.id > sinceId && (types.isEmpty() || it.type in types) }
        // With sinceId the oldest unseen ones come first, so nothing is skipped between polls.
        val page = if (sinceId > 0) matching.take(limit) else matching.takeLast(limit)
        return obj(
            "events" to page.map { obj("id" to it.id, "time" to it.time, "type" to it.type, "data" to it.data) },
            "lastId" to (page.lastOrNull()?.id ?: maxOf(sinceId, if (matching.isEmpty()) lastId else 0)),
            "more" to (matching.size > page.size),
        )
    }
}
