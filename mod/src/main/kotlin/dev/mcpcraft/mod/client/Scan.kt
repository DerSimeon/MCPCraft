package dev.mcpcraft.mod.client

import dev.mcpcraft.core.ChunkNote
import dev.mcpcraft.core.Place
import dev.mcpcraft.mod.id
import dev.mcpcraft.mod.text
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.levelgen.Heightmap

/** The loaded chunks around the player: terrain, ore and log counts, places worth knowing, and wanted blocks. */
class Scan(val chunks: List<ChunkNote>, val places: Map<Place, String>, val found: List<Found>) {
    class Found(val pos: BlockPos, val id: String, val exposed: Boolean)

    fun covers(p: Place) = chunks.any { it.x == Math.floorDiv(p.x.toInt(), 16) && it.z == Math.floorDiv(p.z.toInt(), 16) }

    companion object {
        private val PLACE = Regex("chest|barrel|shulker_box|furnace|smoker|hopper|dispenser|dropper|crafter|brewing_stand|crafting_table|smithing_table|stonecutter|grindstone|:loom|cartography_table|anvil|enchanting_table|beacon|lectern|spawner|vault|end_portal_frame|end_gateway|_bed$")

        /** Render thread only. */
        fun around(p: LocalPlayer, radius: Int, find: Set<String> = emptySet(), limit: Int = 64): Scan {
            val level = p.level()
            val center = p.blockPosition()
            val chunks = mutableListOf<ChunkNote>()
            val places = LinkedHashMap<Place, String>()
            val found = mutableListOf<Found>()
            val notable = HashMap<BlockState, Boolean>()
            val all = Sight.unlimited
            for (cx in (center.x shr 4) - radius..(center.x shr 4) + radius) for (cz in (center.z shr 4) - radius..(center.z shr 4) + radius) {
                val chunk = level.chunkSource.getChunk(cx, cz, ChunkStatus.FULL, false) as? LevelChunk ?: continue
                if (chunk.isEmpty) continue
                val counts = HashMap<String, Int>()
                chunk.sections.forEachIndexed { i, section ->
                    if (section.hasOnlyAir()) return@forEachIndexed
                    section.states.count { s, n -> if (s.`is`(BlockTags.LOGS) || all && ore(s)) counts.merge(s.id, n, Int::plus) }
                    val wanted = { s: BlockState -> notable.getOrPut(s) { s.id in find || PLACE.containsMatchIn(s.id) || !all && ore(s) } }
                    if (!section.maybeHas(wanted)) return@forEachIndexed
                    val base = chunk.getSectionYFromSectionIndex(i) shl 4
                    for (y in 0..15) for (z in 0..15) for (x in 0..15) {
                        val s = section.getBlockState(x, y, z)
                        if (!wanted(s)) continue
                        val pos = BlockPos(cx * 16 + x, base + y, cz * 16 + z)
                        if (!all && !Sight.sees(pos)) continue
                        if (!all && ore(s)) counts.merge(s.id, 1, Int::plus)
                        if (s.id in find) found += Found(pos, s.id, exposed(level, pos))
                        if (PLACE.containsMatchIn(s.id) && places.size < MAX_PLACES) places[place(level, pos)] = s.id
                    }
                }
                chunks += note(level, chunk, cx, cz, counts)
            }
            return Scan(chunks, places, found.sortedBy { it.pos.distSqr(center) }.take(limit))
        }

        fun place(level: Level, pos: BlockPos) = Place(level.id, pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble())

        private fun ore(s: BlockState) = s.id.endsWith("_ore") || s.id == "minecraft:ancient_debris"

        private const val MAX_PLACES = 400

        private fun exposed(level: Level, pos: BlockPos) = Direction.entries.any { pos.relative(it).let { n -> level.getBlockState(n).getCollisionShape(level, n).isEmpty } }

        private fun note(level: Level, chunk: LevelChunk, cx: Int, cz: Int, counts: Map<String, Int>): ChunkNote {
            val m = BlockPos.MutableBlockPos(cx * 16 + 8, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, 8, 8), cz * 16 + 8)
            while (m.y > level.minY && level.getBlockState(m).let { it.isAir || it.`is`(BlockTags.LEAVES) || it.`is`(BlockTags.LOGS) }) m.move(Direction.DOWN)
            // No surface to walk on in water, nor under the Nether's roof.
            val y = if (level.getFluidState(m).isEmpty && !level.dimensionType().hasCeiling()) m.y + 1 else null
            return ChunkNote(cx, cz, y, level.getBiome(m).unwrapKey().map { it.text }.orElse(""), counts)
        }
    }
}
