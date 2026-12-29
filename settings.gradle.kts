pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "MCPCraft"

include("core")

// Every Minecraft version gets one project per loader. They share the sources in mod/ and only
// differ in the compat directories they compile (see buildSrc/src/main/kotlin/Minecraft.kt).
for (minecraft in listOf("1.21.11", "26.1.2", "26.2", "26.3", "26.4", "26.4.1")) {
    for (loader in listOf("fabric", "neoforge")) {
        val name = "$loader-$minecraft"
        val dir = file("versions/$name").apply { mkdirs() }
        include(name)
        project(":$name").apply {
            projectDir = dir
            buildFileName = "../../mod/$loader.gradle.kts"
        }
    }
}
