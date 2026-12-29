package dev.mcpcraft.core

import com.sun.net.httpserver.HttpExchange

private inline fun HttpExchange.use(block: (HttpExchange) -> Unit) = try { block(this) } finally { close() }
