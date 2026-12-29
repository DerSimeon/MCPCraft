package dev.mcpcraft.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.BindException
import java.net.InetSocketAddress
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Streamable HTTP on /mcp: one JSON answer per POST, behind a bearer token. */
class McpHttpServer(private val protocol: McpProtocol, private val config: Config) {
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private lateinit var http: HttpServer
    val port: Int get() = http.address.port

    fun start() {
        http = bind()
        http.executor = executor
        http.createContext("/", ::handle)
        // Its own thread is a daemon only when started from one, and otherwise keeps a game that gave up from exiting.
        thread(isDaemon = true) { http.start() }.join()
    }

    fun stop() {
        http.stop(0)
        executor.shutdownNow()
    }

    private fun bind(): HttpServer {
        var last: BindException? = null
        val ports = if (config.port == 0) 0..0 else config.port..minOf(config.port + 9, 65_535)
        for (port in ports) {
            try {
                return HttpServer.create(InetSocketAddress(config.host, port), 0)
            } catch (e: BindException) {
                last = e
            }
        }
        throw last!!
    }

    private fun handle(exchange: HttpExchange) = exchange.use {
        val headers = exchange.requestHeaders
        when {
            // A web page must not reach the game, not even through a DNS name that points at this computer.
            !fromHere(headers.getFirst("Host")?.let { "http://$it" }) || headers.containsKey("Origin") && !fromHere(headers.getFirst("Origin")) ->
                exchange.send(403, "Forbidden origin")
            exchange.requestURI.path != "/mcp" -> exchange.send(404, "Not found")
            !authorized(headers.getFirst("Authorization")) -> {
                exchange.responseHeaders["WWW-Authenticate"] = "Bearer"
                exchange.send(401, "Missing or wrong bearer token")
            }
            // No server-to-client stream and no sessions to delete.
            exchange.requestMethod != "POST" -> {
                exchange.responseHeaders["Allow"] = "POST"
                exchange.send(405, "Use POST")
            }
            else -> {
                val body = exchange.requestBody.readNBytes(MAX_BODY + 1)
                if (body.size > MAX_BODY) return@use exchange.send(413, "Request too large")
                // The stdio proxy forwards messages as they are, without the per-request MCP headers.
                val header: ((String) -> String?)? = if (headers.containsKey(STDIO_HEADER)) null else headers::getFirst
                val reply = protocol.handle(String(body), header)
                exchange.responseHeaders["Content-Type"] = "application/json"
                exchange.send(reply.status, reply.body?.let(gson::toJson))
            }
        }
    }

    private fun fromHere(url: String?): Boolean {
        val host = try { URI(url ?: return false).host } catch (_: Exception) { null } ?: return false
        return host == config.host || host == "localhost" || host == "127.0.0.1" || host == "[::1]"
    }

    private fun authorized(header: String?): Boolean =
        header != null && MessageDigest.isEqual(header.toByteArray(), "Bearer ${config.token}".toByteArray())

    private operator fun com.sun.net.httpserver.Headers.set(name: String, value: String) = set(name, listOf(value))

    private fun HttpExchange.send(status: Int, text: String?) {
        val bytes = text?.toByteArray()
        sendResponseHeaders(status, bytes?.size?.toLong() ?: -1)
        if (bytes != null) responseBody.write(bytes)
    }

    companion object {
        const val STDIO_HEADER = "X-MCPCraft-Stdio"
        private const val MAX_BODY = 4 * 1024 * 1024
    }
}
