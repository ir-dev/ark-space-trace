// The catalogue ingestion job: downloads CelesTrak GP + SATCAT, validates, normalizes and publishes
// a static snapshot (docs/data.md). Plain JVM, packaged by `installDist` and the Dockerfile here.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

application {
    mainClass.set("ark.spacetrace.ingest.MainKt")
    applicationName = "catalog-ingestion"
}

dependencies {
    implementation(project(":catalog"))
    implementation(project(":orbit-core"))
    testImplementation(libs.junit)
}
