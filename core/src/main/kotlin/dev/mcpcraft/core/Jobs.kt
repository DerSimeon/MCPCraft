package dev.mcpcraft.core

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/** There is one player body: one job or script holds it at a time. */
class Jobs(private val release: () -> Unit, private val log: (String, Throwable) -> Unit) {
    private var lastId = 0
    @Volatile var last: Job? = null; private set
    val running: Job? get() = last?.takeIf { it.state == "running" }
    private val body = ReentrantLock()

    /** Runs [action] while no job can start. */
    fun <T> holdBody(action: () -> T): T {
        if (running != null) fail("busy", "Job #${running?.id} is moving the player. Wait for it or stop it with job_cancel.")
        if (!body.tryLock()) fail("busy", "A script is running. Wait for it to finish.")
        try {
            return action()
        } finally {
            body.unlock()
        }
    }

    fun start(kind: String, summary: String, waitSeconds: Double?, run: (Job) -> String): String {
        val job = holdBody {
            Job(++lastId, kind, summary).also { job ->
                last = job
                job.thread = Thread.ofVirtual().name("mcpcraft-job-${job.id}").start { work(job, run) }
            }
        }
        if (waitSeconds != null && waitSeconds > 0) job.done.await((waitSeconds * 1000).toLong(), TimeUnit.MILLISECONDS)
        return job.text()
    }

    private fun work(job: Job, run: (Job) -> String) {
        var state = "failed"
        try {
            job.result = run(job)
            state = "done"
        } catch (_: InterruptedException) {
            state = "cancelled"
        } catch (e: JobFailed) {
            job.result = e.message!!
        } catch (e: ToolError) {
            job.result = "${e.code}: ${e.message}"
        } catch (e: Exception) {
            log("Job ${job.kind} failed", e)
            job.result = "internal: $e"
        } finally {
            Thread.interrupted()
            if (state != "done") try { release() } catch (e: Exception) { log("Could not release the controls", e) }
            job.ended = System.currentTimeMillis()
            job.state = state
            job.done.countDown()
        }
    }

    fun status(id: Int?, waitSeconds: Double): String {
        val job = last?.takeIf { id == null || it.id == id } ?: return if (id == null) "No jobs yet." else "Job #$id is not known any more; only the last one is kept."
        job.done.await((waitSeconds * 1000).toLong(), TimeUnit.MILLISECONDS)
        return job.text()
    }

    fun cancel(id: Int? = null): Job? {
        val job = running?.takeIf { id == null || it.id == id } ?: return null
        job.thread?.interrupt()
        job.done.await(5, TimeUnit.SECONDS)
        return job
    }
}
