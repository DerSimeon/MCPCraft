plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlinx.kover")
}

repositories {
    mavenCentral()
}

// The oldest supported Minecraft runs on Java 21.
kotlin {
    jvmToolchain(21)
}

dependencies {
    // Rhino's engine only; Minecraft provides Gson at runtime.
    implementation(libs.rhino)
    compileOnly(libs.gson)
    testImplementation(libs.gson)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test {
    useJUnitPlatform()
}
