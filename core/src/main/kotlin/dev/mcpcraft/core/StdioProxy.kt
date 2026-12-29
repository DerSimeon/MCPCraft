package dev.mcpcraft.core

import java.io.PrintStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * `java -jar mcpcraft.jar`: connects MCP clients that only speak stdio to the running game. Runs outside
 * Minecraft, so without Gson: messages are forwarded as they are, one line each. The address is read
 * for every message, so the game may start later or restart.
 */
fun main() {
    val out = PrintStream(System.out, true, Charsets.UTF_8)
    val http = HttpClient.newHttpClient()
    val calls = Executors.newVirtualThreadPerTaskExecutor()
    generateSequence { readlnOrNull() }.filter { it.isNotBlank() }.forEach { line ->
        calls.execute {
            val answer = try {
                val bridge = Files.readString(dataDir.resolve(BRIDGE_FILE))
                fun field(name: String) = Regex("\"$name\"\\s*:\\s*\"([^\"]+)\"").find(bridge)!!.groupValues[1]
                val request = HttpRequest.newBuilder(URI(field("url")))
                    .header("Authorization", "Bearer ${field("token")}")
                    .header("Content-Type", "application/json")
                    .header(McpHttpServer.STDIO_HEADER, "1")
                    .POST(HttpRequest.BodyPublishers.ofString(line)).build()
                http.send(request, HttpResponse.BodyHandlers.ofString()).body()
            } catch (e: Exception) {
                System.err.println("mcpcraft: $e")
                // Only requests have an id, and only they get an answer.
                requestId(line)?.let { """{"jsonrpc":"2.0","id":$it,"error":{"code":-32000,"message":"Minecraft with MCPCraft is not running"}}""" }
            }
            if (!answer.isNullOrBlank()) synchronized(out) { out.println(answer) }
        }
    }
    calls.shutdown()
    calls.awaitTermination(1, TimeUnit.MINUTES)
}

const val BRIDGE_FILE = "bridge.json"

/** The top-level "id" of a JSON-RPC message as JSON text: the only one outside nested braces. */
internal fun requestId(line: String): String? {
    var depth = 0
    var i = 0
    while (i < line.length) {
        when (line[i]) {
            '{', '[' -> depth++
            '}', ']' -> depth--
            '"' -> {
                val start = i++
                while (i < line.length && line[i] != '"') i += if (line[i] == '\\') 2 else 1
                if (depth == 1 && line.substring(start, minOf(i + 1, line.length)) == "\"id\"") {
                    Regex("""^\s*:\s*("(?:[^"\\]|\\.)*"|-?\d+)""").find(line.substring(i + 1))?.let { return it.groupValues[1] }
                }
            }
        }
        i++
    }
    return null
}
