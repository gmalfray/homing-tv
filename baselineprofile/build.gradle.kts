// Génération du Baseline Profile et mesures de démarrage, sur l'émulateur.
//
//   ANDROID_SERIAL=emulator-5554 ./gradlew :app:generateBaselineProfile -Phoming.debugSigning
//   ANDROID_SERIAL=emulator-5554 ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest \
//       -Phoming.debugSigning -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark
//
// ANDROID_SERIAL est indispensable : sans lui, Gradle installe aussi sur les autres appareils branchés.
// L'app doit déjà être installée et configurée (Plex) sur l'émulateur : les parcours passent par les
// vrais écrans. -Phoming.debugSigning lui garde sa signature debug, donc ses réglages.
plugins {
    id("com.android.test")
    id("androidx.baselineprofile")
}

android {
    namespace = "io.github.gmalfray.homing.baselineprofile"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // L'émulateur n'est pas un appareil de mesure fiable : on l'accepte en connaissance de cause.
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    targetProjectPath = ":app"
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

baselineProfile {
    useConnectedDevices = true
}

dependencies {
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.test.uiautomator:uiautomator:2.4.1")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
}

androidComponents {
    onVariants { v ->
        val artifactsLoader = v.artifacts.getBuiltArtifactsLoader()
        v.instrumentationRunnerArguments.put(
            "targetAppId",
            v.testedApks.map { artifactsLoader.load(it)?.applicationId ?: "" },
        )
    }
}

// Garde-fou : ces tests installent l'app sur chaque appareil branché. Sans ANDROID_SERIAL, on refuse,
// pour ne jamais toucher une box de salon (la Freebox) par mégarde.
tasks.matching { it.name.startsWith("connected") }.configureEach {
    doFirst {
        check(!System.getenv("ANDROID_SERIAL").isNullOrBlank()) {
            "ANDROID_SERIAL doit désigner l'appareil de mesure (ex. emulator-5554)."
        }
    }
}
