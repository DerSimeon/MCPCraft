import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    id("mcpcraft.mod")
    id("net.neoforged.moddev")
}

neoForge {
    enable {
        version = catalogVersion("neoforge-" + targetMinecraft.replace('.', '-'))
        // Compile against patched binaries; decompiling Minecraft six times takes far longer.
        isDisableRecompilation = true
    }
    runs {
        create("client") { client() }
        create("server") {
            server()
            programArgument("--nogui")
        }
        // Starts the game with the finished jar, the way players run it.
        create("release") {
            client()
            loadedMods.empty()
            gameDirectory = layout.projectDirectory.dir("run-release")
        }
    }
    mods.create("mcpcraft") { sourceSet(sourceSets.main.get()) }
}

val finished = tasks.named<ShadowJar>("shadowJar").flatMap { it.archiveFile }
registerRelease(finished)

val installRelease = tasks.register<Sync>("installRelease") {
    from(finished)
    into(layout.projectDirectory.dir("run-release/mods"))
}
tasks.matching { it.name == "runRelease" }.configureEach { dependsOn(installRelease) }
