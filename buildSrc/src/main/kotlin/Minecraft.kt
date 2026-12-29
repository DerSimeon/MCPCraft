import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Copy
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register

val Project.catalog: VersionCatalog get() = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")

fun Project.catalogVersion(name: String): String = catalog.findVersion(name).get().requiredVersion

/** The Minecraft version of a node project, e.g. "26.4.1" for ":fabric-26.4.1". */
val Project.targetMinecraft: String get() = name.substringAfter('-')

/** Minecraft 26.1 is the first unobfuscated release, and the first that needs Java 25. */
val Project.obfuscated: Boolean get() = compareVersions(targetMinecraft, "26.1") < 0

val Project.javaRelease: Int get() = if (obfuscated) 21 else 25

/** Releases one jar covers: 26.1.2 also runs on 26.1 and 26.1.1. */
val Project.minecraftFloor: String get() = if (targetMinecraft == "26.1.2") "26.1" else targetMinecraft

/** Versions in which Minecraft changed an API this mod uses. */
private val breaks = listOf("26.1", "26.2", "26.3", "26.4")

/** For each API break, the source directory from before or after it. */
fun Project.compatDirs(): List<String> = breaks.map {
    if (compareVersions(targetMinecraft, it) < 0) "until-$it" else "since-$it"
}

fun compareVersions(a: String, b: String): Int {
    val x = a.split('.').map(String::toInt)
    val y = b.split('.').map(String::toInt)
    for (i in 0 until maxOf(x.size, y.size)) {
        val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
        if (c != 0) return c
    }
    return 0
}

/** Copies the finished jar to build/release under its public name, e.g. mcpcraft-fabric-0.1.0+26.4.1.jar. */
fun Project.registerRelease(finished: Provider<RegularFile>) {
    val release = tasks.register<Copy>("release") {
        from(finished)
        rename { "mcpcraft-${this@registerRelease.name.substringBefore('-')}-${this@registerRelease.version}+$targetMinecraft.jar" }
        into(layout.buildDirectory.dir("release"))
    }
    tasks.named("assemble") { dependsOn(release) }
}
