package dev.mcpcraft.core

import java.util.concurrent.CountDownLatch

class Job(val id: Int, val kind: String, val summary: String) {
    @Volatile var state = "running"; internal set
    @Volatile var progress = ""
    @Volatile var result = ""; internal set
    private val log = ArrayDeque<String>()
    internal val done = CountDownLatch(1)
    internal var thread: Thread? = null
    private val started = System.currentTimeMillis()
    @Volatile internal var ended = 0L

    fun note(line: String) = synchronized(log) {
        if (log.size == 30) log.removeFirst()
        log.addLast(line)
    }

    fun sleep(ms: Long) = Thread.sleep(ms)

    fun text(): String {
        val seconds = ((if (ended > 0) ended else System.currentTimeMillis()) - started) / 1000
        return buildList {
            add("job #$id $kind ($summary): $state after $seconds s")
            if (state == "running" && progress.isNotEmpty()) add("now: $progress")
            if (result.isNotEmpty()) add("result: $result")
            synchronized(log) { log.takeLast(12).forEach { add("  $it") } }
            if (state == "running") add("Follow it with job_status; job_cancel stops it.")
        }.joinToString("\n")
    }
}
