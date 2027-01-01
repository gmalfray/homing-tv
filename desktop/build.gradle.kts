import java.net.URI
import java.nio.file.FileSystems
import java.nio.file.Files
import java.util.Properties
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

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

// Chromium, pour les bandes-annonces : Windows et Linux seulement.
val chromiumVersion = "jcef-17e805a+cef-152.0.6+g708dc14+chromium-152.0.7977.83"
val chromiumTarget: String? = mapOf("windows-x64" to "windows-amd64", "linux-x64" to "linux-amd64")[mpvTarget]
val chromium by configurations.creating { isTransitive = false }
val chromiumResources = layout.buildDirectory.dir("ressources-paquet")

val unpackChromium = tasks.register<Sync>("unpackChromium") {
    if (chromiumTarget != null) from({ chromium.map { jar -> zipTree(jar).matching { include("*.tar.gz") }.map { tarTree(it) } } }) {
        into("$mpvTarget/chromium")
        // Une langue de secours est obligatoire ; les autres pèsent 50 Mo.
        exclude { it.path.contains("locales/") && it.name !in setOf("fr.pak", "en-US.pak") }
        // Programme à droits d'administrateur, inutilisable dans une AppImage et jamais appelé par java-cef.
        exclude("**/chrome-sandbox")
    }
    into(chromiumResources)
}

sourceSets.main {
    kotlin.srcDir("../commun/src/main/java")
    kotlin.srcDir(buildConfig)
}

// Polices de l'app, prises là où elles sont déjà.
tasks.processResources {
    from("../app/src/main/res/font") { into("font") }
    from("paquet/homing.png")
    from("../app/src/main/assets/trailer.html")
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
    // Bandes-annonces : Chromium, par java-cef.
    implementation("me.friwi:jcef-api:$chromiumVersion")
    if (chromiumTarget != null) chromium("me.friwi:jcef-natives-$chromiumTarget:$chromiumVersion")
    // Déjà apporté par le lecteur. Sert à garder l'écran allumé sous Windows.
    implementation("net.java.dev.jna:jna:5.13.0")
    implementation("androidx.datastore:datastore-preferences-core:1.3.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
}

// La CI lance `assembleDebug` : elle vérifie ainsi que le code commun se compile toujours sans Android.
tasks.register("assembleDebug") { dependsOn("classes") }

/** Réglages d'un Homing d'essai relié au faux serveur Plex, voir paquet/essai-mac.sh. */
tasks.register<JavaExec>("prepareEssai") {
    mainClass = "io.github.gmalfray.homing.RecetteKt"
    classpath = sourceSets.test.get().runtimeClasspath
}

/**
 * Windows ne remplace une version que si son numéro change, et ignore « -beta5 » : 1.0.0-beta5 devient 1.0.5, 1.0.0 devient
 * 1.0.999. Un essai prend le numéro du lancement de GitHub.
 */
fun windowsVersion(label: String): String {
    val version = Regex("""(\d+)\.(\d+)\.(\d+)(?:-(beta|rc)(\d+))?""").matchEntire(label)
    if (version == null || label.startsWith("0.")) return "0.0.${System.getenv("GITHUB_RUN_NUMBER") ?: "1"}"
    val (major, minor, patch, stage, number) = version.destructured
    val step = when (stage) { "beta" -> number.toInt(); "rc" -> 500 + number.toInt(); else -> 999 }
    return "$major.$minor.${patch.toInt() * 1000 + step}"
}

compose.desktop.application {
    mainClass = "io.github.gmalfray.homing.MainKt"
    nativeDistributions {
        packageName = "Homing"
        // Modules de Java en plus de ceux de Compose (liste donnée par la tâche suggestRuntimeModules).
        modules("java.instrument", "jdk.unsupported")
        // Les systèmes n'acceptent que des nombres : « 1.0.0-beta5 » devient « 1.0.0 » pour eux, l'app garde le nom complet.
        // Le Mac refuse une version qui commence par 0 : une compilation d'essai devient 1.0.0.
        packageVersion = versionLabel.substringBefore('-').takeUnless { it.startsWith("0.") } ?: "1.0.0"
        appResourcesRootDir.set(chromiumResources)
        // Chaque système ne fabrique que ses propres paquets. Linux : voir paquet/appimage.sh.
        targetFormats(TargetFormat.Msi, TargetFormat.Dmg)
        description = "Tes films et séries Plex"
        vendor = "gmalfray"
        // Pas sur Mac : l'image disque s'ouvrirait sur une licence à accepter, en anglais.
        if (mpvTarget != "macos-arm64") licenseFile.set(rootProject.file("LICENSE"))
        linux { iconFile.set(project.file("paquet/homing.png")) }
        windows {
            packageVersion = windowsVersion(versionLabel)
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
            // Affiché par macOS au premier lancement, quand il demande l'accès au réseau local.
            infoPlist {
                extraKeysRawXml = """
                    <key>NSLocalNetworkUsageDescription</key>
                    <string>Homing lit tes films et tes séries sur ton serveur Plex, qui est souvent sur ton réseau.</string>
                """.trimIndent()
            }
        }
    }
}

tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(unpackChromium) }

// Installateur Windows aux couleurs de Homing et en français. Compose n'ouvre pas ces réglages de jpackage : la tâche garde
// son nom, ses préparatifs et son dossier de sortie, seul l'appel à jpackage change.
tasks.withType<AbstractJPackageTask>().matching { it.name == "packageMsi" }.configureEach {
    dependsOn("createDistributable")
    val look = project.file("paquet/windows")
    val licence = rootProject.file("LICENSE")
    val appImage = layout.buildDirectory.dir("compose/binaries/main/app/Homing")
    val resources = layout.buildDirectory.dir("paquet-windows")
    inputs.dir(look)
    inputs.dir(appImage)
    actions = emptyList()
    doLast {
        val folder = resources.get().asFile.apply { deleteRecursively(); mkdirs() }
        look.listFiles { f -> f.extension in setOf("wxl", "wxi") }!!.forEach { it.copyTo(folder.resolve(it.name)) }
        folder.resolve("main.wxs").writeText(brandedInstaller(look))

        val out = destinationDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        val windows = compose.desktop.application.nativeDistributions.windows
        val command = listOf(
            File(javaHome.get(), "bin/jpackage").path, "--type", "msi", "--app-image", appImage.get().asFile.path, "--dest", out.path,
            "--name", "Homing", "--app-version", windows.packageVersion!!, "--vendor", "gmalfray", "--description", "Tes films et séries Plex",
            "--license-file", licence.path, "--resource-dir", folder.path,
            "--win-per-user-install", "--win-menu", "--win-menu-group", "Homing", "--win-shortcut", "--win-upgrade-uuid", windows.upgradeUuid!!,
            "--verbose",
        )
        val process = ProcessBuilder(command).redirectErrorStream(true)
        process.environment().let { env ->
            val path = env.keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
            env[path] = wixToolsetDir.get().asFile.path + File.pathSeparator + env[path].orEmpty()
        }
        val running = process.start()
        val log = running.inputStream.bufferedReader().readText()
        if (running.waitFor() != 0) throw GradleException("jpackage a échoué :\n$log")
        logger.info(log)
    }
}

/** Modèle d'installateur du Java qui compile, avec les images de Homing et les étapes écrites dans la langue choisie. */
fun brandedInstaller(look: File): String {
    val model = Files.readString(FileSystems.getFileSystem(URI("jrt:/")).getPath("modules/jdk.jpackage/jdk/jpackage/internal/resources/main.wxs"))
    val place = """<UIRef Id="JpUI"/>"""
    check(place in model) { "Le modèle d'installateur de Java a changé : revoir brandedInstaller()." }
    return model.replace(
        place,
        """
        <WixVariable Id="WixUIBannerBmp" Value="${look.resolve("bandeau.bmp").path}"/>
        <WixVariable Id="WixUIDialogBmp" Value="${look.resolve("fond.bmp").path}"/>
        <UIRef Id="WixUI_ErrorProgressText"/>
        $place
        """.trimIndent(),
    ).replace(Regex("""!\(loc\.(Downgrade|DisallowUpgrade)ErrorMessage\)"""), "!(loc.Homing.$1ErrorMessage)")
}
