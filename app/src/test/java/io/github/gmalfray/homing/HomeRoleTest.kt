package io.github.gmalfray.homing

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRoleTest {
    private val self = "io.github.gmalfray.homing"
    private val homing = HomeApp(self, "$self.LauncherActivity", 0, "Homing")
    private val fallback = HomeApp("com.android.settings", "com.android.settings.FallbackHome", -1000, "Réglages")
    private val setup = HomeApp("com.google.android.tungsten.setupwraith", "com.google.android.tungsten.setupwraith.MainActivity", 5, "Configuration")
    private val oqee = HomeApp("net.oqee.launcher", "net.oqee.launcher.HomeActivity", 0, "Oqee")

    @Test fun `Oqee desactive, il ne reste aucun autre accueil`() {
        assertEquals(emptyList<HomeApp>(), otherHomes(listOf(homing, fallback, setup), self))
    }

    @Test fun `un vrai launcher peut prendre le relais`() {
        assertEquals(listOf(oqee), otherHomes(listOf(homing, fallback, oqee), self))
    }

    @Test fun `une app prioritaire s'impose, une app ordinaire laisse le choix`() {
        val dispatch = HomeApp("com.spauldhaliwal.dispatch", "com.spauldhaliwal.dispatch.MainActivity", 0, "Dispatch")
        assertEquals(null, imposedHome(listOf(dispatch)))
        assertEquals("Oqee", imposedHome(listOf(dispatch, oqee.copy(priority = 3)))?.label)
    }

    @Test fun `priorite negative ecartee quel que soit son nom`() {
        assertEquals(emptyList<HomeApp>(), otherHomes(listOf(oqee.copy(priority = -1)), self))
    }
}
