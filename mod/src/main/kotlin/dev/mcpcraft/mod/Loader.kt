package dev.mcpcraft.mod

import java.nio.file.Path

/** What the two loaders do differently. */
class Loader(val name: String, val version: String, val gameDir: Path, val configDir: Path, val mods: () -> List<ModInfo>)
