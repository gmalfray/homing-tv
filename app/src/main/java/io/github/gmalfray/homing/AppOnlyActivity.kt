package io.github.gmalfray.homing

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity

/**
 * Passe Homing en app seule quand les réglages ont été ouverts par le launcher. En désactivant celui-ci, Android
 * ferme toute sa tâche : [HomeRole.withdrawFrom] l'a donc déjà fermée, et cet écran vide, dans la sienne, rouvre
 * les réglages dans une tâche neuve.
 */
class AppOnlyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HomeRole(applicationContext).withdraw()
        (application as HomingApp).showHomeRole = true
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse("homing://open/${Routes.SETTINGS}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        finish()
    }
}
