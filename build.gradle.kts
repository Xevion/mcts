plugins {
    kotlin("jvm") version "2.0.21"
    application
}

group = "dev.xevion"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    // Terminal UI library for the demo
    implementation("com.github.ajalt.mordant:mordant:3.0.2")
    implementation("com.github.ajalt.mordant:mordant-coroutines:3.0.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    
    // Testing
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("dev.xevion.mcts.MainKt")
}

// Configure default run task to use stdin
tasks.named<JavaExec>("run") {
    standardInput = System.`in`
}

tasks.jar {
    manifest {
        attributes["Main-Class"] = "dev.xevion.mcts.MainKt"
    }
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

// Convenient run tasks (use ./run for interactive mode with proper terminal)
tasks.register<JavaExec>("simple") {
    group = "application"
    description = "Run the simple (non-interactive) MCTS demo"
    mainClass.set("dev.xevion.mcts.MainKt")
    classpath = sourceSets["main"].runtimeClasspath
    args("--simple")
}

tasks.register<JavaExec>("benchmark") {
    group = "application"
    description = "Run MCTS performance benchmarks"
    mainClass.set("dev.xevion.mcts.MainKt")
    classpath = sourceSets["main"].runtimeClasspath
    args("--benchmark")
}

tasks.register<Exec>("demo") {
    group = "application"
    description = "Run the interactive MCTS demo (builds and launches with proper terminal)"
    dependsOn("installDist")
    commandLine("./build/install/mc-mcts/bin/mc-mcts")
}
