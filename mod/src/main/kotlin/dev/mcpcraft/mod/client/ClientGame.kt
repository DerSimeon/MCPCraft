package dev.mcpcraft.mod.client

import com.google.gson.JsonObject
import dev.mcpcraft.core.Resource
import dev.mcpcraft.core.ToolRegistry
import dev.mcpcraft.core.fail
import dev.mcpcraft.core.obj
import dev.mcpcraft.mod.ClientSide
import dev.mcpcraft.mod.McpCraft
import dev.mcpcraft.mod.call
import dev.mcpcraft.mod.compat.gpuName
import dev.mcpcraft.mod.compat.openScreen
import dev.mcpcraft.mod.id
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.LevelResource
import java.util.UUID

object ClientGame : ClientSide {
    private val mc: Minecraft get() = Minecraft.getInstance()

    /** The player took over: nothing may act until they resume. */
    @Volatile var paused = false; private set

    // Minecraft is created after the mod entrypoints ran.
    @Suppress("UNNECESSARY_SAFE_CALL", "USELESS_ELVIS")
    override val thread: Minecraft? get() = Minecraft.getInstance() ?: null
    override val level: Level? get() = thread?.level
    override val playerId: UUID? get() = thread?.player?.uuid
    override val resources: List<Resource> get() = listOf(dashboardResource)

    override val worldId: String? get() {
        val game = thread ?: return null
        if (game.level == null) return null
        val local = game.singleplayerServer
        return if (local != null) "sp:${local.getWorldPath(LevelResource.ROOT).normalize().fileName}" else publicId("mp:${game.currentServer?.ip ?: "unknown"}")
    }

    override fun sees(pos: BlockPos) = Sight.sees(pos)
    override fun sees(entity: Entity) = Sight.sees(entity)

    override fun register(tools: ToolRegistry) {
        registerSelfTools(tools)
        registerControlTools(tools)
        registerInteractTools(tools)
        registerInventoryTools(tools)
        registerVisionTools(tools)
        registerSessionTools(tools)
        registerUiTools(tools)
        registerRecordingTools(tools)
        registerNavigationTools(tools)
        registerMemoryTools(tools)
        registerJobTools(tools)
        registerContainerTools(tools)
        registerBuildTools(tools)
        registerDashboardTools(tools)
        registerSupervisedClientTools(tools)
    }

    override fun release() {
        thread?.call { Bot.release() }
    }

    fun pause(on: Boolean) {
        paused = on
        if (on) stopEverything()
    }

    fun stopEverything() {
        McpCraft.supervisor.stop()
        Bot.release()
        // Cancelling waits for the job, which may itself be waiting for this thread.
        Thread.ofVirtual().start { McpCraft.jobs.cancel() }
    }

    /** Runs [body] on the render thread with the player, who must be alive in a world. */
    fun <T> withPlayer(body: (Minecraft, LocalPlayer) -> T): T {
        val game = thread ?: fail("not_in_world", "The game is still starting.")
        return game.call { body(game, game.player ?: fail("not_in_world", "The player is not in a world. See list_worlds and join_world.")) }
    }

    /** Like [withPlayer], for actions: refused while the player paused the AI or a job moves the body. */
    fun <T> act(body: (Minecraft, LocalPlayer) -> T): T {
        if (paused) fail("paused", "The player paused the AI. Talk with show_message and wait for them to resume.")
        return McpCraft.jobs.holdBody {
            withPlayer { game, player ->
                if (!player.isAlive) fail("dead", "The player is dead. close_screen respawns.")
                body(game, player)
            }
        }
    }

    override fun status(): JsonObject = obj(
        "world" to worldId, "dimension" to level?.id, "aiPaused" to paused,
        "hiddenBlocks" to if (level == null) null else if (Sight.unlimited) "allowed" else "only visible blocks: this server does not allow more",
        "hiddenEntities" to if (level == null) null else if (Sight.allEntities) "allowed" else "only visible mobs, players and items: this server does not allow more",
        "pvp" to if (level == null) null else if (Sight.pvp) "allowed" else "not allowed by this server",
        "screen" to thread?.openScreen?.let { it.title.string.ifEmpty { it.javaClass.simpleName } },
        "job" to McpCraft.jobs.running?.let { "#${it.id} ${it.kind}" },
    )

    override fun diagnostic(): JsonObject {
        val game = thread ?: return obj("error" to "The game is still starting.")
        return try {
            game.call { readDiagnostic() }
        } catch (e: dev.mcpcraft.core.ToolError) {
            obj("error" to e.message)
        }
    }

    private fun readDiagnostic(): JsonObject = obj("fps" to mc.fps).apply {
        FrameTimes.json().entrySet().forEach { (k, v) -> add(k, v) }
        val more = obj(
            "fpsLimit" to mc.framerateLimitTracker.framerateLimit, "vsync" to mc.options.enableVsync().get(), "windowFocused" to mc.isWindowActive,
            "resolution" to "${mc.window.width}x${mc.window.height}", "guiScale" to mc.window.guiScale,
            "gpu" to gpuName, "gpuLoadPercent" to mc.gpuUtilization.takeIf { it > 0 },
            "viewDistance" to mc.options.renderDistance().get(), "simulationDistance" to mc.options.simulationDistance().get(),
            "loadedChunks" to mc.level?.chunkSource?.loadedChunksCount, "entities" to mc.level?.entityCount,
            "particles" to mc.particleEngine.countParticles(), "paused" to mc.isPaused,
            "pingMs" to mc.player?.let { mc.connection?.getPlayerInfo(it.uuid)?.latency },
        )
        more.entrySet().forEach { (k, v) -> add(k, v) }
    }
}
