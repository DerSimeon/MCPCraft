import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import net.fabricmc.loom.api.LoomGradleExtensionAPI
import net.fabricmc.loom.task.RemapJarTask
import net.fabricmc.loom.task.prod.ClientProductionRunTask

plugins {
    id("mcpcraft.mod")
}

apply(plugin = if (obfuscated) "net.fabricmc.fabric-loom-remap" else "net.fabricmc.fabric-loom")

val loom = extensions.getByType<LoomGradleExtensionAPI>()

dependencies {
    "minecraft"("com.mojang:minecraft:$targetMinecraft")
    val fabricLoader = "net.fabricmc:fabric-loader:${catalogVersion("fabric-loader")}"
    if (obfuscated) {
        "mappings"(loom.officialMojangMappings())
        "modImplementation"(fabricLoader)
    } else {
        "implementation"(fabricLoader)
    }
}

val shadowJar = tasks.named<ShadowJar>("shadowJar")
val finished = if (obfuscated) {
    tasks.named<RemapJarTask>("remapJar") { inputFile = shadowJar.flatMap { it.archiveFile } }.flatMap { it.archiveFile }
} else {
    shadowJar.flatMap { it.archiveFile }
}

registerRelease(finished)

// Starts the game with the finished jar, the way players run it.
tasks.register<ClientProductionRunTask>("runRelease") {
    mods.setFrom(finished)
    runDir = layout.projectDirectory.dir("run-release")
}
