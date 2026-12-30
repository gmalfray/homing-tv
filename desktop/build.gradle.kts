import java.util.Properties
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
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

/** Moteur du lecteur pour l'ordinateur qui compile : un paquet se fabrique sur le système qu'il vise. */
val mpvTarget: String = System.getProperty("os.name").lowercase().let {
    when {
        it.startsWith("windows") -> "windows-x64"
        it.startsWith("mac") -> "macos-arm64"
        else -> "linux-x64"
    }
}

sourceSets.main {
    kotlin.srcDir("../commun/src/main/java")
    kotlin.srcDir(buildConfig)
}

// Polices de l'app, prises là où elles sont déjà.
tasks.processResources {
    from("../app/src/main/res/font") { into("font") }
    from("paquet/homing.png")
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
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.ui:ui:1.13.0")
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.material3:material3:1.9.0")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("org.jetbrains.androidx.navigation:navigation-compose:2.10.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("com.google.zxing:core:3.6.0")
    // Lecteur : mpv, dessiné dans la fenêtre de l'app. Le moteur Linux est sous licence GPL 3.
    implementation("org.openani.mediamp:mediamp-api:0.7.1")
    implementation("org.openani.mediamp:mediamp-mpv:0.7.1")
    runtimeOnly("org.openani.mediamp:mediamp-mpv-runtime-$mpvTarget:0.7.1")
    // Déjà apporté par le lecteur. Sert à garder l'écran allumé sous Windows.
    implementation("net.java.dev.jna:jna:5.13.0")
    implementation("androidx.datastore:datastore-preferences-core:1.3.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
}

// La CI lance `assembleDebug` : elle vérifie ainsi que le code commun se compile toujours sans Android.
tasks.register("assembleDebug") { dependsOn("classes") }

compose.desktop.application {
    mainClass = "io.github.gmalfray.homing.MainKt"
    nativeDistributions {
        packageName = "Homing"
        // Modules de Java en plus de ceux de Compose (liste donnée par la tâche suggestRuntimeModules).
        modules("java.instrument", "jdk.unsupported")
        // Les systèmes n'acceptent que des nombres : « 1.0.0-beta5 » devient « 1.0.0 » pour eux, l'app garde le nom complet.
        // Le Mac refuse une version qui commence par 0 : une compilation d'essai devient 1.0.0.
        packageVersion = versionLabel.substringBefore('-').takeUnless { it.startsWith("0.") } ?: "1.0.0"
        // Chaque système ne fabrique que ses propres paquets. Linux : voir paquet/appimage.sh.
        targetFormats(TargetFormat.Msi, TargetFormat.Dmg)
        description = "Tes films et séries Plex"
        vendor = "gmalfray"
        licenseFile.set(rootProject.file("LICENSE"))
        linux { iconFile.set(project.file("paquet/homing.png")) }
        windows {
            iconFile.set(project.file("paquet/homing.ico"))
            // Installé pour cet utilisateur, sans mot de passe d'administrateur.
            perUserInstall = true
            menu = true
            menuGroup = "Homing"
            shortcut = true
            // Ne jamais changer : c'est ce qui fait remplacer l'ancienne version par la nouvelle.
            upgradeUuid = "9b54881e-40c3-4429-a8aa-da36088fa1b4"
        }
        macOS {
            iconFile.set(project.file("paquet/homing.icns"))
            bundleID = "io.github.gmalfray.homing"
        }
    }
}
