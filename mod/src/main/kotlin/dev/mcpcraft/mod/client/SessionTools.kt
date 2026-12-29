package dev.mcpcraft.mod.client

import dev.mcpcraft.core.Effect.ACT
import dev.mcpcraft.core.Effect.READ
import dev.mcpcraft.core.Effect.STEER
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.badRequest
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.group
import dev.mcpcraft.core.notFound
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.call
import dev.mcpcraft.mod.compat.openScreen
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.ConnectScreen
import net.minecraft.client.gui.screens.DeathScreen
import net.minecraft.client.gui.screens.DisconnectedScreen
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.gui.screens.GenericMessageScreen
import net.minecraft.client.gui.screens.LevelLoadingScreen
import net.minecraft.client.gui.screens.ProgressScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.client.multiplayer.ServerList
import net.minecraft.client.multiplayer.resolver.ServerAddress
import net.minecraft.world.level.storage.LevelSummary
import java.util.concurrent.TimeUnit

private var lastServer: ServerData? = null
private var lastWorld: String? = null

fun registerSessionTools(tools: ToolRegistry) = tools.group("session") {
    tool("get_screen", READ, "Which screen is open: none, pause, chat, container, death, title, singleplayer, multiplayer, disconnected, connecting, loading or other; whether you are in a world; and whether join_world can run.", untrusted = true) {
        onClient { mc -> obj("screen" to kind(mc), "title" to mc.openScreen?.title?.string, "inWorld" to (mc.level != null && mc.player != null), "worldId" to ClientGame.worldId, "gamePaused" to mc.isPaused, "canJoin" to canJoin(mc)) }
    }

    tool("close_screen", STEER, "Closes the open menu, or respawns on the death screen.") {
        onClient { mc ->
            val p = mc.player ?: fail("not_in_world", "The player is not in a world. Use join_world.")
            val was = kind(mc)
            when (was) {
                "loading", "connecting" -> fail("busy", "The world is still loading.")
                "death" -> { p.respawn(); mc.openScreen = null }
                "container" -> p.closeContainer()
                else -> mc.openScreen = null
            }
            obj("closed" to was, "screen" to kind(mc))
        }
    }

    tool("list_worlds", READ, "What join_world can enter: saved worlds (sp:...), newest first, and entries of the server list (mp:...), whose names and addresses are not shown.", untrusted = true) {
        val worlds = savedWorlds()
        onClient { mc ->
            obj(
                "worlds" to worlds.map { obj("worldId" to "sp:${it.levelId}", "name" to it.levelName, "lastPlayed" to it.lastPlayed, "joinable" to joinable(it)) },
                "servers" to servers(mc).map { obj("worldId" to publicId("mp:${it.ip}")) }, "lastWorldId" to lastWorld,
            )
        }
    }

    tool("join_world", ACT, "Enters a saved world or a server from the menus, by worldId from list_worlds; without one, the world played last since the game started. Returns at once: call get_screen until inWorld is true.", { string("worldId", optional = true) }, openWorld = true) { a ->
        if (ClientGame.paused) fail("paused", "The player paused the AI.")
        val id = a.strOrNull("worldId") ?: lastWorld ?: badRequest("No world was played yet; give worldId from list_worlds.")
        val saved = if (id.startsWith("sp:")) savedWorlds().find { "sp:${it.levelId}" == id } ?: notFound("No saved world $id.") else null
        onClient { mc ->
            if (!canJoin(mc)) fail("busy", "A world is open or loading. This works from the menus.")
            if (saved != null) {
                openSaved(mc, saved)
            } else {
                val server = (servers(mc) + listOfNotNull(lastServer)).find { publicId("mp:${it.ip}") == id } ?: notFound("No server $id in the server list.")
                ConnectScreen.startConnecting(TitleScreen(), mc, ServerAddress.parseString(server.ip), server, false, null)
            }
            obj("joining" to id)
        }
    }
}

fun <T> onClient(body: (Minecraft) -> T): T {
    val mc = ClientGame.thread ?: fail("not_in_world", "The game is still starting.")
    return mc.call { body(mc) }
}

/** Remembers the world for a later join_world. Called every tick. */
fun rememberWorld(mc: Minecraft) {
    lastWorld = ClientGame.worldId ?: return
    lastServer = mc.currentServer ?: lastServer
}

fun openSaved(mc: Minecraft, world: LevelSummary) {
    if (!joinable(world)) fail("not_joinable", "World ${world.levelId} needs a decision by the player first (backup, upgrade or lock). Ask them to open it.")
    mc.createWorldOpenFlows().openWorld(world.levelId) { mc.openScreen = TitleScreen() }
}

fun savedWorlds(): List<LevelSummary> {
    val mc = ClientGame.thread ?: fail("not_in_world", "The game is still starting.")
    return mc.levelSource.loadLevelSummaries(mc.levelSource.findLevelCandidates()).get(30, TimeUnit.SECONDS).sortedByDescending { it.lastPlayed }
}

private fun joinable(world: LevelSummary) = !world.isDisabled && !world.isLocked && !world.backupStatus().shouldBackup()

private fun servers(mc: Minecraft): List<ServerData> = ServerList(mc).apply { load() }.let { list -> List(list.size()) { list.get(it) } }

/** Server addresses stay private: the agent sees a hash. */
fun publicId(world: String?): String? = if (world == null || world.startsWith("sp:")) world else
    "mp:" + java.security.MessageDigest.getInstance("SHA-256").digest(world.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

fun canJoin(mc: Minecraft) = mc.level == null && kind(mc) !in setOf("loading", "connecting", "none")

fun kind(mc: Minecraft): String {
    val screen: Screen = mc.openScreen ?: return if (mc.level != null) "none" else "loading"
    return when (screen) {
        is PauseScreen -> "pause"
        is ChatScreen -> "chat"
        is AbstractContainerScreen<*> -> "container"
        is DeathScreen -> "death"
        is TitleScreen -> "title"
        is SelectWorldScreen -> "singleplayer"
        is JoinMultiplayerScreen -> "multiplayer"
        is DisconnectedScreen -> "disconnected"
        is ConnectScreen -> "connecting"
        is LevelLoadingScreen, is ProgressScreen, is GenericMessageScreen, is ServerReconfigScreen -> "loading"
        // The world upgrade of newer versions.
        else -> if ("Progress" in screen.javaClass.simpleName) "loading" else "other"
    }
}
