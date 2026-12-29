package dev.mcpcraft.core

import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/** Reads the game's log and crash reports, without addresses and the user's home folder. */
class Logs(private val gameDir: Path) {
    fun read(file: String, level: String?, contains: String?, limit: Int): List<String> {
        val path = gameDir.resolve("logs/$file.log")
        if (!path.exists()) notFound("There is no logs/$file.log.")
        val entries = mutableListOf<StringBuilder>()
        for (line in tail(path).lineSequence()) {
            // A line without a timestamp belongs to the entry before it: stack traces.
            if (line.startsWith("[") || entries.isEmpty()) entries += StringBuilder(line) else entries.last().append('\n').append(line)
        }
        val minimum = level?.let(LEVELS::indexOf) ?: 0
        return entries.asSequence().map { it.toString().trimEnd() }.filter { it.isNotEmpty() }
            .filter { e -> level == null || (LEVEL.find(e.lineSequence().first())?.groupValues?.get(1)?.let(LEVELS::indexOf) ?: -1) >= minimum }
            .filter { contains == null || it.contains(contains, ignoreCase = true) }
            .toList().takeLast(limit).map { redact(if (it.length > 8_000) it.take(8_000) + "\n...(cut)" else it) }
    }

    fun crashReport(index: Int, maxChars: Int): Pair<List<String>, String?> {
        val dir = gameDir.resolve("crash-reports")
        val files = if (dir.exists()) Files.list(dir).use { s -> s.filter { it.isRegularFile() && it.name.endsWith(".txt") }.toList() } else emptyList()
        val newest = files.sortedByDescending { Files.getLastModifiedTime(it) }
        return newest.take(10).map { it.name } to newest.getOrNull(index)?.let { redact(Files.readString(it)).take(maxChars) }
    }

    private fun tail(path: Path): String = RandomAccessFile(path.toFile(), "r").use { f ->
        val size = minOf(f.length(), MAX_TAIL)
        f.seek(f.length() - size)
        ByteArray(size.toInt()).also(f::readFully).toString(Charsets.UTF_8)
    }

    companion object {
        private const val MAX_TAIL = 8L * 1024 * 1024
        private val LEVELS = listOf("TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL")
        private val LEVEL = Regex("""/(TRACE|DEBUG|INFO|WARN|ERROR|FATAL)]""")
        private val ADDRESS = Regex("""\b(?!127\.0\.0\.1)\d{1,3}(?:\.\d{1,3}){3}(?::\d+)?\b""")
        private val SERVER = Regex("""(Connecting to |Disconnected from )\S+(, \d+)?""")

        fun redact(text: String, home: String = System.getProperty("user.home")): String = text
            .replace(home, "~", ignoreCase = true).replace(home.replace('\\', '/'), "~", ignoreCase = true)
            .replace(SERVER, "$1<server>").replace(ADDRESS, "<ip>")
    }
}
