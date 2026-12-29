package dev.mcpcraft.core

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.Base64

/** `config/mcpcraft.json`. Every field has a default, so a missing one keeps working after an update. */
class Config {
    var host: String = "127.0.0.1"
    /** The next nine ports are tried when this one is taken, e.g. by a second game. */
    var port: Int = 25599
    var token: String = newToken()

    var enableWorldWrite = true
    var enableCommands = true
    var enablePlayerAdmin = true
    var enableChat = true
    var enablePlayerControl = true
    var enableVision = true
    var enableAgent = true
    var enableScripts = true

    var enableUiControl = false
    var enableDevTools = false
    var enableSupervisedControl = false
    /** Save folders supervised_enter_world may open. */
    var supervisedWorlds: List<String> = emptyList()
    /** First words of the commands supervised_command may run. */
    var supervisedCommands: List<String> = listOf("time", "weather")

    var maxFillVolume = 32_768
    var callTimeoutMs = 10_000L

    /** The setting that locks a tool group, or null when it is always on. */
    fun switchOf(group: String): Pair<String, Boolean>? = when (group) {
        "world_write", "entity_write" -> "enableWorldWrite" to enableWorldWrite
        "command" -> "enableCommands" to enableCommands
        "players" -> "enablePlayerAdmin" to enablePlayerAdmin
        "chat" -> "enableChat" to enableChat
        "control", "interact", "inventory", "navigation", "recording", "session" -> "enablePlayerControl" to enablePlayerControl
        "vision" -> "enableVision" to enableVision
        "agent" -> "enableAgent" to enableAgent
        "scripts" -> "enableScripts" to enableScripts
        "ui" -> "enableUiControl" to enableUiControl
        "devtools" -> "enableDevTools" to enableDevTools
        "supervised" -> "enableSupervisedControl" to enableSupervisedControl
        else -> null
    }

    fun requireGroup(group: String) {
        val (setting, on) = switchOf(group) ?: return
        if (!on) fail("capability_disabled", "The $group tools are turned off. The player can turn them on with \"$setting\": true in config/mcpcraft.json and a restart.")
    }

    companion object {
        fun load(file: Path): Config {
            // A broken file must not silently become the defaults: that would re-enable what the player locked.
            val config = if (Files.exists(file)) {
                gson.fromJson(Files.readString(file), Config::class.java) ?: Config()
            } else Config()
            if (config.token.isBlank()) config.token = newToken()
            writePrivate(file, prettyGson.toJson(config))
            return config
        }

        private fun newToken(): String =
            ByteArray(24).also(SecureRandom()::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    }
}

/** Replaces [file] in one step, readable by its owner only where the file system supports that. */
fun writePrivate(file: Path, text: String) {
    Files.createDirectories(file.toAbsolutePath().parent)
    val temp = file.resolveSibling("${file.fileName}.tmp")
    Files.deleteIfExists(temp)
    try {
        Files.createFile(temp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    } catch (_: UnsupportedOperationException) {
        // Windows: the user's profile and game folder are private already.
        Files.createFile(temp)
    }
    Files.writeString(temp, text, StandardOpenOption.TRUNCATE_EXISTING)
    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
}

/** Folder for memory, schematics and the address of the running game. */
val dataDir: Path get() = Path.of(System.getProperty("mcpcraft.home") ?: "${System.getProperty("user.home")}/.mcpcraft")
