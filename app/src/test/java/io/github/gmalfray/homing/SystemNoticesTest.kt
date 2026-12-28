package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.launcher.NoticeTraits
import io.github.gmalfray.homing.data.launcher.isUpdater
import io.github.gmalfray.homing.data.launcher.visibleNotices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemNoticesTest {
    private val update = NoticeTraits(groupKey = "maj")

    @Test fun `une mise a jour est montree`() =
        assertEquals(setOf("maj"), visibleNotices(mapOf("maj" to update)))

    @Test fun `musique, recommandations, services et notifications minimales ou vides sont ecartes`() =
        assertEquals(
            setOf("maj"),
            visibleNotices(
                mapOf(
                    "maj" to update,
                    "musique" to NoticeTraits("a", media = true),
                    "reco" to NoticeTraits("b", recommendation = true),
                    "service" to NoticeTraits("c", foregroundService = true),
                    "minimale" to NoticeTraits("d", silentMinimum = true),
                    "vide" to NoticeTraits("e", blank = true),
                ),
            ),
        )

    @Test fun `une mise a jour qui travaille en service est montree`() =
        assertEquals(setOf("maj"), visibleNotices(mapOf("maj" to update.copy(foregroundService = true, updater = true))))

    @Test fun `reconnait les outils de mise a jour, pas les autres services de la Freebox`() {
        assertTrue(isUpdater("fr.freebox.fbx8lc.fbxupdater", "UpdateService"))
        assertTrue(isUpdater("com.google.android.gms", "system_update.default_notification_channel"))
        assertFalse(isUpdater("fr.freebox.fbxinfo", "MdnsService"))
        assertFalse(isUpdater("com.google.android.gms", null))
    }

    @Test fun `l'en-tete d'un groupe s'efface devant ses elements`() =
        assertEquals(
            setOf("un", "deux"),
            visibleNotices(mapOf("tete" to NoticeTraits("g", groupSummary = true), "un" to NoticeTraits("g"), "deux" to NoticeTraits("g"))),
        )

    @Test fun `seul, ou si ses elements sont ecartes, l'en-tete reste`() =
        assertEquals(
            setOf("tete"),
            visibleNotices(mapOf("tete" to NoticeTraits("g", groupSummary = true), "vide" to NoticeTraits("g", blank = true))),
        )
}
