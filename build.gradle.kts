plugins {
    base
    id("dev.detekt")
}

repositories {
    mavenCentral()
}

// Once over the shared sources, not once per Minecraft version.
detekt {
    source.setFrom("core/src", "mod/src", "buildSrc/src")
    config.setFrom("config/detekt.yml")
    buildUponDefaultConfig = true
    parallel = true
}

tasks.check { dependsOn("detekt") }

// `./gradlew buildAll` puts every loader and Minecraft version's jar in build/libs.
tasks.register<Copy>("buildAll") {
    group = "build"
    description = "Builds all mod jars into build/libs"
    val nodes = subprojects.filter { it.name != "core" }
    dependsOn("check", ":core:check")
    nodes.forEach { node ->
        dependsOn("${node.path}:build")
        from(node.layout.buildDirectory.dir("release"))
    }
    into(layout.buildDirectory.dir("libs"))
}
