package dev.mcpcraft.core

import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.EvaluatorException
import org.mozilla.javascript.JavaScriptException
import org.mozilla.javascript.NativeJSON
import org.mozilla.javascript.RhinoException
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined

/**
 * Runs JavaScript that drives the game through the tools: `mc.get_self()`, `mc.call(name, args)`,
 * `mc.sleep(ms)`, `mc.log(...)`, `mc.args`. The sandbox has no Java access, files or network.
 *
 * ponytail: time, calls and log are limited but memory is not, since Rhino shares the game's heap.
 * Callers hold the token and can already run any command; isolate in a second JVM if that changes.
 */
class ScriptEngine(private val tools: ToolRegistry) {
    class Run(val ok: Boolean, val text: String, val calls: Int)

    private class Stopped(message: String) : Error(message)

    private inner class Session(val deadline: Long) {
        var calls = 0
        val log = StringBuilder()

        fun check() {
            if (System.currentTimeMillis() > deadline) throw Stopped("the time limit was reached")
            if (Thread.currentThread().isInterrupted) throw Stopped("the script was stopped")
        }

        fun note(line: String) {
            if (log.length < MAX_LOG) log.append(line.take(MAX_LOG - log.length)).append('\n')
        }
    }

    private val factory = object : ContextFactory() {
        override fun makeContext(): Context = super.makeContext().apply {
            languageVersion = Context.VERSION_ES6
            isInterpretedMode = true // compiled code would need a class loader inside the game's
            instructionObserverThreshold = 10_000
            maximumInterpreterStackDepth = 1_000
            setClassShutter { false }
        }

        override fun observeInstructionCount(cx: Context, count: Int) {
            (cx.getThreadLocal(SESSION) as Session?)?.check()
        }
    }

    /** Rhino finds its regular expressions through the thread's class loader, which mod loaders point elsewhere. */
    private fun <T> inRhino(body: (Context) -> T): T {
        val thread = Thread.currentThread()
        val before = thread.contextClassLoader
        thread.contextClassLoader = ScriptEngine::class.java.classLoader
        try {
            return factory.call { body(it) }
        } finally {
            thread.contextClassLoader = before
        }
    }

    /** Null when [code] compiles, else what is wrong with it. */
    fun check(code: String): String? = inRhino { cx ->
        try {
            cx.compileString(wrap(code), "script", 1, null)
            null
        } catch (e: EvaluatorException) {
            describe(e, code)
        }
    }

    fun run(code: String, args: JsonElement?, timeoutSeconds: Double): Run {
        val started = System.currentTimeMillis()
        val session = Session(started + (timeoutSeconds * 1000).toLong())
        var ok = false
        val outcome = inRhino { cx ->
            cx.putThreadLocal(SESSION, session)
            try {
                val scope = cx.initSafeStandardObjects()
                install(cx, scope, session, args)
                val value = toJson(cx, scope, cx.evaluateString(scope, wrap(code), "script", 1, null))
                ok = true
                "result: " + gson.toJson(value).let { if (it.length > MAX_RESULT) it.take(MAX_RESULT) + " ...(cut)" else it }
            } catch (e: Stopped) {
                "error: ${e.message}"
            } catch (e: RhinoException) {
                "error: ${describe(e, code)}"
            } catch (e: StackOverflowError) {
                "error: too much recursion"
            }
        }
        val seconds = "%.1f".format(java.util.Locale.ROOT, (System.currentTimeMillis() - started) / 1000.0)
        val log = if (session.log.isEmpty()) "" else "\nlog:\n${session.log.trimEnd()}"
        return Run(ok, "${if (ok) "ok" else "failed"}, ${session.calls} calls, $seconds s\n$outcome$log", session.calls)
    }

    // On one line, so line numbers in errors are the script's own. In Rhino a `const` in a loop keeps its
    // first value and `for (const x of y)` does not parse, so every const outside strings becomes a let.
    private fun wrap(code: String) = "(function(){${CONST.replace(code) { if (it.value == "const") "let" else it.value }}\n})()"

    private fun describe(e: RhinoException, code: String): String {
        val message = if (e is JavaScriptException) (e.value as? ScriptableObject)?.let { "${it["name"] ?: "Error"}: ${it["message"]}" } ?: e.details() else e.details()
        val hint = if (e is EvaluatorException && Regex("""\bawait\b|\basync\b""").containsMatchIn(code)) " (calls are synchronous here: leave out async and await)" else ""
        return "$message (line ${e.lineNumber()})$hint"
    }

    private operator fun ScriptableObject.get(key: String): Any? = ScriptableObject.getProperty(this, key).takeIf { it !== Scriptable.NOT_FOUND }

    private fun install(cx: Context, scope: ScriptableObject, session: Session, args: JsonElement?) {
        fun function(body: (Array<Any?>) -> Any?) = object : BaseFunction(scope, getFunctionPrototype(scope)) {
            override fun call(cx: Context, scope: Scriptable, self: Scriptable?, args: Array<Any?>): Any? {
                session.check()
                return body(args)
            }
        }

        fun callTool(name: String, params: Any?): Any? {
            if (++session.calls > MAX_CALLS) throw Stopped("the limit of $MAX_CALLS calls was reached")
            try {
                val tool = tools[name] ?: fail("unknown_tool", "Unknown tool: $name")
                if (tool.group == "supervised" || tool.group == "scripts") fail("forbidden", "$name cannot be called from a script")
                val arguments = if (params == null || Undefined.isUndefined(params)) JsonObject() else toJson(cx, scope, params) as? JsonObject ?: badRequest("$name takes an object")
                val result = tools.call(name, arguments)
                return toScript(cx, scope, if (result is Image) result.info else json(result ?: obj("ok" to true)))
            } catch (e: ToolError) {
                val error = cx.newObject(scope, "Error", arrayOf(e.message))
                ScriptableObject.putProperty(error, "code", e.code)
                throw JavaScriptException(error, "script", 0)
            } catch (_: InterruptedException) {
                throw Stopped("the script was stopped")
            }
        }

        val log = function { values -> session.note(values.joinToString(" ") { if (it is CharSequence) it.toString() else gson.toJson(toJson(cx, scope, it)) }); Undefined.instance }
        val mc = cx.newObject(scope) as ScriptableObject
        fun put(name: String, value: Any?) = ScriptableObject.putConstProperty(mc, name, value)
        for (tool in tools.all) if (tool.group != "supervised" && tool.group != "scripts") put(tool.name, function { callTool(tool.name, it.getOrNull(0)) })
        put("call", function { callTool(Context.toString(it.getOrNull(0)), it.getOrNull(1)) })
        put("log", log)
        put("sleep", function {
            val until = minOf(System.currentTimeMillis() + Context.toNumber(it.getOrNull(0)).toLong().coerceAtLeast(0), session.deadline + 1)
            try {
                Thread.sleep((until - System.currentTimeMillis()).coerceAtLeast(0))
            } catch (_: InterruptedException) {
                throw Stopped("the script was stopped")
            }
            Undefined.instance
        })
        put("args", toScript(cx, scope, args ?: JsonNull.INSTANCE))
        ScriptableObject.putConstProperty(scope, "mc", mc)
        val console = cx.newObject(scope)
        ScriptableObject.putProperty(console, "log", log)
        ScriptableObject.putProperty(scope, "console", console)
    }

    // JSON text both ways: no Java object is ever reachable from the script.
    private fun toScript(cx: Context, scope: Scriptable, value: JsonElement): Any? =
        NativeJSON.parse(cx, scope, gson.toJson(value), object : BaseFunction() {
            override fun call(cx: Context, scope: Scriptable, self: Scriptable?, args: Array<Any?>): Any? = args[1]
        })

    private fun toJson(cx: Context, scope: Scriptable, value: Any?): JsonElement =
        (NativeJSON.stringify(cx, scope, value, null, null) as? CharSequence)?.let { JsonParser.parseString(it.toString()) } ?: JsonNull.INSTANCE

    companion object {
        private val CONST = Regex("""//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\])*`|\bconst\b(?=\s*[\w${'$'}\[{])""")
        private const val SESSION = "mcpcraft.session"
        const val MAX_CALLS = 1_000
        const val MAX_LOG = 16_000
        const val MAX_RESULT = 32_000
    }
}
