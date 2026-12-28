package io.github.gmalfray.homing

import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Signale à Android que l'écran est réellement prêt (premier contenu affiché, ident de démarrage effacé),
 * et pas seulement sa première image. C'est ce moment que mesurent les tests de démarrage
 * (« temps jusqu'à l'affichage complet ») et la console Play.
 */
fun ComponentActivity.reportFullyDrawnWhenReady() {
    val ready = (application as HomingApp).firstContentReady
    lifecycleScope.launch {
        ready.first { it }
        reportFullyDrawn()
    }
}
