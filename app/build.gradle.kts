import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("androidx.baselineprofile")
}

// Service de suivi : tuyauterie interne, l'adresse n'est pas dans le dépôt. Elle est lue depuis
// tracking.properties (non versionné) ou des variables d'environnement. Absente, elle vaut une chaîne
// vide : la build compile, mais la fonction de suivi reste inerte tant qu'elle n'est pas configurée.
val trackingProps = Properties().apply {
    val f = rootProject.file("tracking.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val trackingUrl: String =
    trackingProps.getProperty("TRACKING_URL") ?: System.getenv("HOMING_TRACKING_URL").orEmpty()

// Clé TMDb embarquée par défaut (lue depuis tracking.properties non versionné ou une variable d'env), pour
// que l'app marche sans saisie sur chaque appareil. Les Réglages peuvent toujours la remplacer. Vide, la
// fonction reste inerte tant qu'une clé n'est pas renseignée dans les Réglages.
val tmdbApiKey: String =
    trackingProps.getProperty("TMDB_API_KEY") ?: System.getenv("HOMING_TMDB_KEY").orEmpty()

// Signature de la build release. Lue depuis keystore.properties (local, non versionné) ou, à défaut,
// depuis des variables d'environnement (CI). Si rien n'est fourni, la build release sort NON signée :
// pratique pour un essai local, mais inutilisable pour une distribution.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    keystoreProps.getProperty(key) ?: System.getenv(env)?.takeIf { it.isNotBlank() }

val releaseStorePath: String? = signingValue("storeFile", "HOMING_KEYSTORE_FILE")
// -Phoming.debugSigning : la release (et ses variantes de mesure) est signée avec la clé debug, pour
// s'installer par-dessus l'app debug de l'émulateur sans la désinstaller (réglages conservés). Sert à
// générer le Baseline Profile et à mesurer le démarrage ; jamais pour une build distribuée.
val forceDebugSigning: Boolean = providers.gradleProperty("homing.debugSigning").isPresent
val hasReleaseSigning: Boolean =
    !forceDebugSigning && releaseStorePath != null && file(releaseStorePath).exists()

android {
    namespace = "io.github.gmalfray.homing"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.gmalfray.homing"
        minSdk = 26
        targetSdk = 36
        // Version fixée par le tag en CI (variables d'environnement) ; valeurs de repli pour un build local.
        versionCode = System.getenv("HOMING_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("HOMING_VERSION_NAME") ?: "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "TRACKING_URL", "\"$trackingUrl\"")
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbApiKey\"")
        // Build de mesure (Baseline Profile, démarrage) : l'émulateur peut s'y faire passer pour une télé, comme en debug.
        buildConfigField("boolean", "MEASURE", forceDebugSigning.toString())
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = signingValue("storePassword", "HOMING_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "HOMING_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "HOMING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signée avec la clé release en CI ; à défaut (build locale), on retombe sur la clé debug
            // pour pouvoir installer et tester la build minifiée.
            signingConfig =
                if (hasReleaseSigning) signingConfigs.getByName("release")
                else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Code sans Android, compilé aussi par :desktop. Un dossier partagé plutôt qu'un module : rien ne change dans
    // l'APK, et le compilateur voit toujours l'app d'un seul tenant.
    sourceSets.getByName("main").kotlin.directories.add("../commun/src/main/java")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.add("-opt-in=androidx.compose.ui.text.ExperimentalTextApi")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.2")
    implementation("androidx.media3:media3-ui:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    implementation("androidx.media3:media3-inspector:1.11.2")
    // Diffusion vers un appareil Google Cast, depuis le téléphone seulement (voir CastCenter).
    implementation("com.google.android.gms:play-services-cast-framework:23.0.0")
    implementation("androidx.mediarouter:mediarouter:1.9.1")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("com.google.zxing:core:3.6.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.tvprovider:tvprovider:1.1.0")
    // Installe le Baseline Profile (code pré-compilé) sur les appareils sans Play Store, comme les box.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    baselineProfile(project(":baselineprofile"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.5.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")

    // Tests d'interface (émulateur) : navigation à la télécommande.
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
