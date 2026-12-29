import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

// Shared by the Fabric and NeoForge nodes: sources, dependencies bundled into the jar, metadata.
plugins {
    kotlin("jvm")
    id("com.gradleup.shadow")
}

val loader = name.substringBefore('-')
val shared = rootDir.resolve("mod/src")

group = "dev.mcpcraft"
version = catalogVersion("mcpcraft")

repositories {
    mavenCentral()
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(javaRelease)
}

sourceSets.main {
    java.srcDir(shared.resolve("main/java"))
    resources.srcDirs(shared.resolve("main/resources"), shared.resolve("$loader/resources"))
}

kotlin.sourceSets.main {
    kotlin.srcDirs(shared.resolve("main/kotlin"), shared.resolve("$loader/kotlin"))
    kotlin.srcDirs(compatDirs().map { shared.resolve("compat/$it") })
}

val bundled = configurations.create("bundled") {
    // Minecraft ships Gson.
    exclude(group = "com.google.code.gson")
    exclude(group = "org.jetbrains", module = "annotations")
}

dependencies {
    implementation(project(":core"))
    bundled(project(":core"))
}

tasks.processResources {
    val values = mapOf(
        "version" to version,
        "minecraft" to targetMinecraft,
        "minecraftFloor" to minecraftFloor,
        "java" to javaRelease,
        "fabricLoader" to catalogVersion("fabric-loader"),
        "neoforge" to catalogVersion("neoforge-" + targetMinecraft.replace('.', '-')),
        // NeoForge 26.2 and up shows players a warning for the old logoFile.
        "iconKey" to if (compareVersions(targetMinecraft, "26.2") < 0) "logoFile" else "iconFile",
    )
    inputs.properties(values)
    filesMatching(listOf("fabric.mod.json", "META-INF/neoforge.mods.toml", "mcpcraft.mixins.json")) { expand(values) }
}

// Kotlin and Rhino are relocated, so the mod needs no language mod and cannot clash with one.
tasks.named<ShadowJar>("shadowJar") {
    configurations = listOf(bundled)
    archiveClassifier = "bundled"
    relocate("kotlin", "dev.mcpcraft.libs.kotlin")
    relocate("org.mozilla", "dev.mcpcraft.libs.mozilla")
    mergeServiceFiles()
    exclude("META-INF/maven/**", "META-INF/versions/**", "META-INF/*.kotlin_module", "**/*.kotlin_builtins", "module-info.class")
    from(rootDir.resolve("LICENSE"), rootDir.resolve("THIRD_PARTY_NOTICES.md"))
    // `java -jar` bridges stdio-only MCP clients to the running game.
    manifest.attributes("Main-Class" to "dev.mcpcraft.core.StdioProxyKt")
}

// Test clients start with half the volume and no music, and keep running in the background.
tasks.matching { it.name == "runClient" || it.name == "runRelease" }.configureEach {
    val folder = if (name == "runClient") "run" else "run-release"
    val options = layout.projectDirectory.file("$folder/options.txt").asFile
    doFirst {
        val wanted = mapOf("soundCategory_master" to "0.5", "soundCategory_music" to "0.0", "pauseOnLostFocus" to "false")
        val kept = if (options.exists()) options.readLines().filter { it.substringBefore(':') !in wanted } else emptyList()
        options.parentFile.mkdirs()
        options.writeText((kept + wanted.map { (key, value) -> "$key:$value" }).joinToString("\n", postfix = "\n"))
    }
}
