package dev.mcpcraft.core

import com.google.gson.JsonObject

/**
 * Narrow actions under authority that runs out: each call gets a grant for exactly one target in the
 * current world, valid for two seconds and one use. While the outcome of an action is unknown, no
 * other one starts, and nothing is retried.
 */
class Supervisor(private val context: () -> String, private val now: () -> Long = System::currentTimeMillis) {
    inner class Action internal constructor(val id: String, val operation: String, val target: String, private val generation: Int) {
        private val context = context()
        private val expires = now() + GRANT_MS
        private var used = false
        var outcome = "granted"; internal set
        var reason: String? = null; internal set
        /** Reads the game again; returns the settled outcome, or null when that is still unknown. */
        var readback: (() -> Pair<String, String?>?)? = null

        /** Called on the game thread right before acting. */
        fun admit() = synchronized(this@Supervisor) {
            val refusal = when {
                generation != this@Supervisor.generation -> "stopped"
                used -> "grant already used"
                now() > expires -> "grant expired"
                context != context() -> "the world or dimension changed"
                else -> null
            }
            if (refusal != null) throw NotApplied(refusal)
            used = true
        }

        val stopped: Boolean get() = generation != this@Supervisor.generation

        internal fun settle(outcome: String, reason: String? = null) {
            this.outcome = outcome
            this.reason = reason
        }

        fun json() = obj("actionId" to id, "operation" to operation, "target" to target, "outcome" to outcome, "reason" to reason)
    }

    /** The action did nothing: refused at admission or a precondition did not hold. */
    class NotApplied(message: String) : Exception(message)

    /** Started, but the outcome has to be read later. */
    class Pending(message: String) : Exception(message)

    private var generation = 0
    private var lastId = 0
    private val actions = ArrayDeque<Action>()

    @get:Synchronized
    val open: Action? get() = actions.lastOrNull { it.outcome in UNSETTLED }

    /** Runs one action. [effect] must call [Action.admit] on the game thread and return what it read back. */
    fun run(operation: String, target: String, readback: (() -> Pair<String, String?>?)? = null, effect: (Action) -> JsonObject): JsonObject {
        val action = synchronized(this) {
            open?.let { fail("unreconciled", "Action ${it.id} (${it.operation}) is ${it.outcome}. Call supervised_reconcile first.") }
            Action("a${++lastId}", operation, target, generation).also {
                it.readback = readback
                if (actions.size == 50) actions.removeFirst()
                actions.addLast(it)
            }
        }
        var details = JsonObject()
        try {
            details = effect(action)
            action.settle(details.string("outcome") ?: "applied", details.string("reason"))
        } catch (e: NotApplied) {
            action.settle("not_applied", e.message)
        } catch (e: Pending) {
            action.settle("pending", e.message)
        } catch (e: ToolError) {
            if (e.code == "timeout") action.settle("uncertain", e.message)
            else action.settle("not_applied", e.message)
        } catch (e: Exception) {
            action.settle("uncertain", e.toString())
            throw e
        }
        return action.json().apply { details.entrySet().forEach { (k, v) -> if (!has(k)) add(k, v) } }
    }

    fun reconcile(id: String, acknowledge: Boolean): JsonObject {
        val action = synchronized(this) { actions.find { it.id == id } } ?: notFound("No supervised action $id.")
        if (action.outcome in UNSETTLED) {
            val settled = action.readback?.invoke()
            if (settled != null) action.settle(settled.first, settled.second)
            else if (acknowledge) action.settle("acknowledged", "accepted without knowing the outcome")
        }
        return action.json()
    }

    @Synchronized
    fun stop() {
        generation++
    }

    @Synchronized
    fun recent(): List<JsonObject> = actions.takeLast(10).map { it.json() }

    companion object {
        const val GRANT_MS = 2_000L
        private val UNSETTLED = setOf("granted", "pending", "uncertain")
    }
}
