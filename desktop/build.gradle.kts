import java.util.Properties

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Mêmes adresse et clé par défaut que l'app (voir app/build.gradle.kts), absentes du dépôt.
val trackingProps = Properties().apply {
    val f = rootProject.file("tracking.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val trackingUrl: String =
    trackingProps.getProperty("TRACKING_URL") ?: System.getenv("HOMING_TRACKING_URL").orEmpty()
val tmdbApiKey: String =
    trackingProps.getProperty("TMDB_API_KEY") ?: System.getenv("HOMING_TMDB_KEY").orEmpty()
val versionLabel: String = System.getenv("HOMING_VERSION_NAME") ?: "0.1.0"

/** Pendant du BuildConfig qu'Android fabrique pour l'app : le code commun lit les mêmes noms. */
val buildConfig = tasks.register("generateBuildConfig") {
    val out = layout.buildDirectory.dir("generated/buildConfig")
    val values = mapOf("TRACKING_URL" to trackingUrl, "TMDB_API_KEY" to tmdbApiKey, "VERSION_NAME" to versionLabel)
    inputs.property("values", values)
    outputs.dir(out)
    doLast {
        val file = out.get().file("io/github/gmalfray/homing/BuildConfig.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            values.entries.joinToString("\n", "package io.github.gmalfray.homing\n\nobject BuildConfig {\n", "\n}\n") {
                "    const val ${it.key} = \"${it.value}\""
            },
        )
    }
}

sourceSets.main {
    kotlin.srcDir("../commun/src/main/java")
    kotlin.srcDir(buildConfig)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation("org.jetbrains.compose.ui:ui:1.13.0")
    implementation("androidx.datastore:datastore-preferences-core:1.3.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
}

// La CI lance `assembleDebug` : elle vérifie ainsi que le code commun se compile toujours sans Android.
tasks.register("assembleDebug") { dependsOn("classes") }
