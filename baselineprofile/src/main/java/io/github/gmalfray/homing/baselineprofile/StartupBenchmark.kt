package io.github.gmalfray.homing.baselineprofile

import android.content.Intent
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Démarrage à froid, sans pré-compilation puis avec le Baseline Profile, pour chiffrer son gain.
 * « Temps jusqu'à l'affichage complet » = premier contenu affiché, ident effacé.
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun launcherSansProfil() = startup(CompilationMode.None()) { launcherIntent() }

    @Test fun launcherAvecProfil() = startup(CompilationMode.Partial(BaselineProfileMode.Require)) { launcherIntent() }

    @Test fun appSansProfil() = startup(CompilationMode.None()) { appIntent() }

    @Test fun appAvecProfil() = startup(CompilationMode.Partial(BaselineProfileMode.Require)) { appIntent() }

    private fun startup(mode: CompilationMode, intent: MacrobenchmarkScope.() -> Intent) =
        rule.measureRepeated(
            packageName = targetPackage,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = mode,
            startupMode = StartupMode.COLD,
            iterations = 8,
        ) {
            startActivityAndWait(intent())
            // Laisse le temps au signal « affichage complet » (premier contenu chargé).
            settle(4_000)
        }
}
