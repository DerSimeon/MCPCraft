package dev.mcpcraft.core

import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Opens each world's memory once and writes changes to disk every few seconds. */
class MemoryStore(private val dir: Path, private val log: (String, Throwable) -> Unit) {
    private val worlds = HashMap<String, WorldMemory>()
    private val writer = Executors.newSingleThreadScheduledExecutor { Thread(it, "mcpcraft-memory").apply { isDaemon = true } }

    init {
        writer.scheduleWithFixedDelay(::flush, 5, 5, TimeUnit.SECONDS)
    }

    @Synchronized
    fun world(id: String): WorldMemory = worlds.getOrPut(id) {
        // The readable part can clash after cleaning, the hash cannot.
        val name = id.replace(Regex("[^A-Za-z0-9_-]+"), "_").take(60)
        WorldMemory(dir.resolve("$name-${Integer.toHexString(id.hashCode())}.json"))
    }

    @Synchronized
    fun flush() = worlds.values.forEach {
        try {
            it.flush()
        } catch (e: Exception) {
            log("Could not save the agent's memory", e)
        }
    }
}
