package dev.mcpcraft.mod.client

import dev.mcpcraft.core.obj

/** Durations of the latest frames. Written by the render thread, read by any. */
object FrameTimes {
    private const val SIZE = 1_000
    private val nanos = LongArray(SIZE)
    private var count = 0
    private var last = 0L

    @Synchronized
    fun record() {
        val now = System.nanoTime()
        if (last != 0L) nanos[count++ % SIZE] = now - last
        last = now
    }

    @Synchronized
    private fun sorted() = nanos.copyOf(minOf(count, SIZE)).apply { sort() }

    fun json() = sorted().let { times ->
        if (times.isEmpty()) return@let obj("sampledFrames" to 0)
        val slowest = times.takeLast(maxOf(1, times.size / 100))
        obj(
            "sampledFrames" to times.size,
            "averageFps" to 1e9 / times.average(), "onePercentLowFps" to 1e9 / slowest.average(),
            "averageFrameMs" to times.average() / 1e6, "medianFrameMs" to times[times.size / 2] / 1e6,
            "p99FrameMs" to times[(times.size - 1) * 99 / 100] / 1e6, "worstFrameMs" to times.last() / 1e6,
        )
    }
}
