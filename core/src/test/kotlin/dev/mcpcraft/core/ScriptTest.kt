package dev.mcpcraft.core

import com.google.gson.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScriptTest {
    private val tools = ToolRegistry { Config() }.apply {
        group("info") {
            tool("add", Effect.READ, "Adds.", { int("a"); int("b") }) { obj("sum" to it.int("a") + it.int("b")) }
            tool("broken", Effect.READ, "Fails.") { fail("no_server", "nope") }
        }
        group("supervised") { tool("supervised_x", Effect.ACT, "X.") { "x" } }
    }
    private val engine = ScriptEngine(tools)
    private fun run(code: String, args: JsonObject? = null, seconds: Double = 5.0) = engine.run(code, args, seconds)

    @Test fun `scripts call tools with loops, modern syntax and args`() {
        val r = run("let t = 0; for (const i of [1,2,3]) { const { sum } = mc.add({ a: t, b: i }); t = sum }\nmc.log(`t=\${t}`, {k: 1}); return { t, n: mc.args.n, more: [1,2].map(x => x * 2) }", obj("n" to 4))
        assertTrue(r.ok, r.text)
        assertTrue("""result: {"t":6,"n":4,"more":[2,4]}""" in r.text, r.text)
        assertTrue("t=6 {\"k\":1}" in r.text, r.text)
        assertEquals(3, r.calls)
    }

    @Test fun `const is fresh in every loop round and text is left alone`() {
        val r = run("const fs = []; for (const x of [1,2]) { const y = x * 2; fs.push(() => y) }\nreturn [fs.map(f => f()), 'const a', \"it's const b\", `const c`]")
        assertTrue("""result: [[2,4],"const a","it's const b","const c"]""" in r.text, r.text)
    }

    @Test fun `tool errors can be caught and carry their code`() {
        assertTrue("no_server: nope" in run("try { mc.broken() } catch (e) { return e.code + ': ' + e.message }").text)
        assertTrue("nope" in run("mc.broken()").text.also { assertTrue(it.startsWith("failed"), it) })
        assertTrue("missing 'b'" in run("mc.call('add', {a: 1})").text)
        assertTrue("forbidden" in run("try { mc.call('supervised_x') } catch (e) { return e.code }").text)
    }

    @Test fun `scripts cannot reach Java or run forever`() {
        for (code in listOf("return java.lang.System.getProperty('user.home')", "return Packages.java.io.File", "return mc.getClass().forName('java.lang.Runtime')", "return ''.getClass()", "return mc.add.constructor('return java')()"))
            assertFalse(run(code).ok, code)
        assertTrue("time limit" in run("while (true) {}", seconds = 0.3).text)
        assertTrue("time limit" in run("try { while (true) {} } finally { while (true) {} }", seconds = 0.3).text)
        assertFalse(run("function f() { f() } f()").ok)
    }

    @Test fun `syntax errors name the line`() {
        assertNull(engine.check("return 1"))
        assertTrue("line 2" in engine.check("let a = 1\nlet = = 2")!!)
        assertTrue("leave out async" in engine.check("await mc.add({a:1,b:2})")!!)
    }
}
