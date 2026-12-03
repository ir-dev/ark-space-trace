// Pure Kotlin/JVM: provider adapters (CelesTrak GP/OMM CSV, SATCAT CSV), the normalized catalogue
// record, snapshot manifest + validation, and search. Shared by the app and the ingestion job, so
// both read and write exactly the same snapshot format.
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
