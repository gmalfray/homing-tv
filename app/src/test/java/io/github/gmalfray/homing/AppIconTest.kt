package io.github.gmalfray.homing

import io.github.gmalfray.homing.ui.Festivity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class AppIconTest {
    private val aliases = Regex("""<activity-alias(.*?)</activity-alias>""", RegexOption.DOT_MATCHES_ALL)
        .findAll(File("src/main/AndroidManifest.xml").readText()).map { it.groupValues[1] }.toList()

    private fun attribute(alias: String, name: String) = Regex("""android:$name="([^"]*)"""").find(alias)?.groupValues?.get(1)

    @Test fun `chaque fête a son entrée dans le manifeste, et aucune ne manque`() {
        assertEquals((Festivity.entries + null).map { ".${aliasName(it)}" }.toSet(), aliases.map { attribute(it, "name") }.toSet())
    }

    @Test fun `à l'installation, seule l'icône de tous les jours est active`() {
        assertEquals(listOf(".${aliasName(null)}"), aliases.filter { attribute(it, "enabled") == "true" }.map { attribute(it, "name") })
    }
}
