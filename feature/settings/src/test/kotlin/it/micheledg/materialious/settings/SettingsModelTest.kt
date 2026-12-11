package it.micheledg.materialious.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsModelTest {
    @Test fun `a stored caption size lands on the nearest step`() {
        assertEquals(CaptionSize.Medium, CaptionSize.nearest(3.0))
        assertEquals(CaptionSize.Large, CaptionSize.nearest(4.2))
        assertEquals(CaptionSize.ExtraLarge, CaptionSize.nearest(9.0))
        assertEquals(CaptionBackground.Medium, CaptionBackground.nearest(0.8))
        assertEquals(CaptionBackground.None, CaptionBackground.nearest(0.1))
    }

    @Test fun `speeds are written without a trailing zero`() {
        assertEquals("1", speedText(1f))
        assertEquals("1.25", speedText(1.25f))
        assertEquals("1.5", speedText(1.5f))
    }

    @Test fun `diagnostics end with the last crash when there is one`() {
        val text = Diagnostics.text(aboutInfo.copy(lastCrash = "java.lang.Boom\n  at a.B.c(B.kt:1)\n"), SettingsState())
        assertTrue(text.endsWith("Last crash:\njava.lang.Boom\n  at a.B.c(B.kt:1)"))
    }

    @Test fun `diagnostics list versions and changed settings but no secrets`() {
        val text = Diagnostics.text(aboutInfo, SettingsState(quality = 720, themeMode = ThemeMode.Dark))
        assertTrue(text.contains("0.4.0 (4)"))
        assertTrue(text.contains("quality=720"))
        assertTrue(text.contains("theme=Dark"))
        assertTrue(text.contains("yt.example.org"))
        assertFalse(text.contains("alice"))
        assertFalse(text.lowercase().contains("token"))
        assertTrue(Diagnostics.text(aboutInfo, SettingsState()).endsWith("Settings changed: none"))
    }

    @Test fun `a PIN is exactly four digits`() {
        assertTrue(isValidPin("0042"))
        assertFalse(isValidPin("42"))
        assertFalse(isValidPin("12a4"))
    }
}
