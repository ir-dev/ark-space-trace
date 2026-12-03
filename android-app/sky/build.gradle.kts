// Pure Kotlin/JVM module: what is in the sky for an observer (objects, Moon, stars, visibility
// states) and the exact screen geometry of the sky chart. No Android dependency.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":orbit-core"))
    api(project(":pose"))
    api(project(":catalog"))
    testImplementation(libs.junit)
}

tasks.test {
    // The bundled demo catalogue (manifest.json + gzip JSON payload), read by the engine tests.
    systemProperty("ark.demoDir", rootProject.file("content/demo").path)
    inputs.dir(rootProject.file("content/demo"))
}
