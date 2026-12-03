// Pure Kotlin/JVM: the curriculum schema and loader, the content validator, and the six labs'
// deterministic simulations. The lesson files themselves live in /content and are checked here.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

// The content tests read the real files in /content (the same files the app ships as assets).
tasks.test {
    systemProperty("ark.contentDir", rootProject.file("content").absolutePath)
    inputs.dir(rootProject.file("content")).withPropertyName("content").withPathSensitivity(PathSensitivity.RELATIVE)
}

// Writes docs/content-review-ledger.md from the lesson files: ./gradlew :learning:writeLedger
tasks.register<JavaExec>("writeLedger") {
    group = "documentation"
    description = "Regenerates docs/content-review-ledger.md from content/"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("ark.spacetrace.learning.LedgerKt")
    args(rootProject.file("content").absolutePath, rootProject.file("docs/content-review-ledger.md").absolutePath)
}

// Prints every content issue: ./gradlew :learning:checkContent
tasks.register<JavaExec>("checkContent") {
    group = "verification"
    description = "Checks content/ against the curriculum rules and prints every issue"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("ark.spacetrace.learning.CheckContentKt")
    args(rootProject.file("content").absolutePath)
}

// Copies the checker and its libraries to build/content-check for running without Gradle.
tasks.register<Sync>("contentCheckDist") {
    from(tasks.named("jar"))
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("content-check"))
}
