plugins {
    kotlin("jvm") version "2.2.21"
    application
}

group = "org.example"
version = "1.0.0"

repositories {
    mavenCentral()
}

dependencies {
    implementation("de.fabmax.kool:kool-core:0.19.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("chess3d.MainKt")
}

tasks.register("printCompileClasspath") {
    doLast {
        configurations.compileClasspath.get().files.forEach { println(it.absolutePath) }
    }
}
