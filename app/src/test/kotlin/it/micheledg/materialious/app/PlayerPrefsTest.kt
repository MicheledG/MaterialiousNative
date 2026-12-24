package it.micheledg.materialious.app

import it.micheledg.materialious.app.data.LocalValues
import it.micheledg.materialious.app.ui.playerPrefs
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.settings.CaptionSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerPrefsTest {
    @Test fun `account and device settings reach the player`() {
        val s = SyncedSettings.fromRaw(
            mapOf(
                "defaultPlaybackSpeed" to "1.5", "autoplayNextByDefault" to "true", "subtitleSettings" to """{"fontSize":4.5,"backgroundOpacity":0.4}""",
                "sponsorBlockCategoriesv2" to """{"intro":"manual"}""", "sponsorBlockDisplayToast" to "true", "sponsorBlockUrl" to "https://sb.example/",
            ),
        )
        val p = playerPrefs(s, LocalValues(backgroundPlay = false, pictureInPicture = false, captionSize = CaptionSize.Small))
        assertEquals(1.5f, p.speed)
        assertEquals(true, p.autoplayNext)
        assertFalse(p.backgroundPlay)
        assertFalse(p.pictureInPicture)
        assertEquals(2.0, p.captionStyle.size, 0.0)
        assertEquals(0.4, p.captionStyle.background, 0.0)
        assertEquals("https://sb.example", p.sponsorBlock!!.url)
        assertEquals(setOf("intro"), p.sponsorBlock!!.categories.keys)
        assertEquals(true, p.sponsorBlock!!.notify)
    }

    @Test fun `sponsorblock off gives none and defaults hold`() {
        val p = playerPrefs(SyncedSettings.fromRaw(mapOf("sponsorBlock" to "false", "subtitleSettings" to """{"fontSize":4.5}""")), LocalValues())
        assertNull(p.sponsorBlock)
        assertEquals(1f, p.speed)
        // The size picked for the television stays there.
        assertEquals(3.0, p.captionStyle.size, 0.0)
    }
}
